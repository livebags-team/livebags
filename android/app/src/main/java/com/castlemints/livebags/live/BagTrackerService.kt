package com.castlemints.livebags.live

import android.app.Notification
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.castlemints.livebags.R
import com.castlemints.livebags.app
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.haptics.Haptics
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps pinned bags' Live Updates current. Runs only while at least one bag is pinned,
 * polls the proxy every [POLL_MS] with one batched price call, and stops itself when nothing is pinned.
 * The Live Update of the first pinned bag doubles as this service's foreground notification.
 */
class BagTrackerService : LifecycleService() {
    private var loop: Job? = null
    private var foregroundId: Int? = null
    private val posted = mutableSetOf<String>()
    private val lastStep = mutableMapOf<String, Int>()
    /** Last haptic step each bag crossed, shown on its card for a few seconds: "+10%" at time ms. */
    private val felt = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
    private val history = mutableMapOf<String, ArrayDeque<Double>>()
    private val logos = mutableMapOf<String, android.graphics.Bitmap?>()
    private val seeded = mutableSetOf<String>()
    private var phase = 0
    private val lastMilestone = mutableMapOf<String, Int>()
    private val burstAt = mutableMapOf<String, Int>()
    private var pulseLoop: Job? = null
    private var zipWatch: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        com.castlemints.livebags.diag.Diag.record(this, "tracker start (${app.store.pinnedOpen().size} pinned)")
        val pinned = app.store.pinnedOpen()
        if (pinned.isEmpty()) {
            // Started with nothing to track: satisfy the foreground contract, then leave.
            goForeground(PLACEHOLDER_ID, placeholder())
            shutdown()
            return START_NOT_STICKY
        }
        val first = pinned.first()
        goForeground(LiveUpdates.notificationId(first.id), LiveUpdates.build(this, first, priceOf(first), extrasFor(first)))
        if (loop?.isActive != true) loop = lifecycleScope.launch { run() }
        // Redraw straight away when Bagsy is tapped, and keep frames quick while the zipper is moving.
        if (zipWatch?.isActive != true) zipWatch = lifecycleScope.launch {
            launch { ZipState.ticks.collect { refreshNotifications() } }
            var lastDrawn = ""
            while (isActive) {
                delay(ZIP_FRAME_MS)
                if (!ZipState.active()) { lastDrawn = ""; continue }
                // Redraw only when a zipper frame actually changes: while armed the card is still,
                // so a second tap isn't swallowed by a redraw landing mid-touch.
                val sig = app.store.pinnedOpen().joinToString { "${it.id}:${ZipState.frame(it.id)}" }
                if (sig != lastDrawn) {
                    lastDrawn = sig
                    refreshNotifications()
                }
            }
        }
        // Below Android 16 the card is custom: pulse its live dot and glow between price ticks (no network).
        if (Build.VERSION.SDK_INT < 36 && pulseLoop?.isActive != true) pulseLoop = lifecycleScope.launch {
            while (isActive) {
                // Android drops notification updates above ~5 per second per app, so pace frames by bag count.
                val n = app.store.pinnedOpen().size.coerceAtLeast(1)
                delay(FRAME_MS * n)
                // Nobody sees the card with the screen off: skip frames to save battery.
                val pm = getSystemService(android.os.PowerManager::class.java)
                if (pm != null && !pm.isInteractive) continue
                phase++
                if (ZipState.active()) continue // the zipper loop is drawing; stay under the update limit
                refreshNotifications()
            }
        }
        return START_STICKY
    }

    private fun priceOf(bag: Bag): Double = bag.lastPriceUsd ?: bag.entryPriceUsd

    private fun extrasFor(bag: Bag) = LiveUpdates.Extras(
        history = history[bag.id]?.toList().orEmpty(),
        logo = logos[bag.id],
        phase = phase,
        burstAge = burstAt[bag.id]?.let { phase - it }?.takeIf { it in 0..5 } ?: -1,
        reduceMotion = reduceMotion(),
        zip = ZipState.frame(bag.id),
        felt = felt[bag.id]?.takeIf { System.currentTimeMillis() - it.second < FELT_MS }?.first,
    )

    private val securing = mutableSetOf<String>()

    /** End of the zip animation: close the paper bag at a fresh price and show the result. */
    private fun secure(bag: Bag) {
        if (!securing.add(bag.id)) return
        lifecycleScope.launch {
            try {
                val fresh = runCatching { app.proxy.prices(listOf(bag.mint))[bag.mint]?.priceUsd }.getOrNull()
                val exit = fresh ?: priceOf(bag)
                BagActions.close(this@BagTrackerService, bag.id, exit, com.castlemints.livebags.data.CloseReason.MANUAL)
                LiveUpdates.postSecured(this@BagTrackerService, bag, exit)
                // No extra buzz here: the zipper run that started on the tap ends on its own click as the bag shuts.
            } finally {
                ZipState.clear(bag.id)
                securing.remove(bag.id)
            }
        }
    }

    /** Honour the system "remove animations" setting. */
    private fun reduceMotion(): Boolean = runCatching {
        android.provider.Settings.Global.getFloat(contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
    }.getOrDefault(false)

    /** Celebrate crossing 25/50/75% of the way to take-profit (or warn toward stop-loss). */
    private fun checkMilestone(bag: Bag, price: Double) {
        val (gaining, share) = BagMath.towardTarget(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)
        val level = (share / 25).coerceAtMost(3) * (if (gaining) 1 else -1)
        val prev = lastMilestone.put(bag.id, level) ?: return // first sighting: no celebration
        val sameSide = prev == 0 || (prev > 0) == (level > 0)
        if (level != 0 && sameSide && kotlin.math.abs(level) > kotlin.math.abs(prev)) {
            burstAt[bag.id] = phase
            Haptics.play(this, if (gaining) Haptics.Cue.RISE else Haptics.Cue.FALL)
        }
    }

    private fun record(bagId: String, price: Double) {
        val h = history.getOrPut(bagId) { ArrayDeque() }
        h.addLast(price)
        while (h.size > HISTORY) h.removeFirst()
    }

    /** First time we see a bag: backfill the sparkline from CoinGecko candles and fetch the token logo. */
    private suspend fun seed(bag: Bag) {
        if (!seeded.add(bag.id)) return
        runCatching {
            val pool = bag.poolAddress ?: app.proxy.token(bag.mint).topPool?.address
            if (pool != null) {
                val closes = app.proxy.ohlcv(pool, bag.mint, "minute", 1, HISTORY).map { it.c }
                if (closes.isNotEmpty()) {
                    val h = ArrayDeque(closes.takeLast(HISTORY))
                    history[bag.id]?.let { h.addAll(it) }
                    while (h.size > HISTORY) h.removeFirst()
                    history[bag.id] = h
                }
            }
        }
        if (bag.logoUrl != null && !logos.containsKey(bag.id)) {
            logos[bag.id] = runCatching { loadLogo(bag.logoUrl) }.getOrNull()
        }
    }

    private suspend fun loadLogo(url: String): android.graphics.Bitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        app.proxy.http.newCall(okhttp3.Request.Builder().url(url).build()).execute().use { res ->
            val bytes = res.body?.bytes() ?: return@use null
            val src = android.graphics.BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@use null
            // Round 96px logo.
            val size = 96
            val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
            val c = android.graphics.Canvas(out)
            val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
            c.drawCircle(size / 2f, size / 2f, size / 2f, p)
            p.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
            c.drawBitmap(android.graphics.Bitmap.createScaledBitmap(src, size, size, true), 0f, 0f, p)
            out
        }
    }

    private suspend fun run() {
        while (lifecycleScope.isActive) {
            val pinned = app.store.pinnedOpen()
            if (pinned.isEmpty()) {
                shutdown()
                return
            }
            pinned.forEach { seed(it) }
            val quotes = runCatching { app.proxy.prices(pinned.map { it.mint }) }
                .onFailure { Log.w(TAG, "price poll failed: ${it.message}") }
                .getOrNull()
            val now = System.currentTimeMillis()
            val step = Haptics.stepPct(this)
            var cue: Haptics.Cue? = null
            for (bag in pinned) {
                val price = quotes?.get(bag.mint)?.priceUsd
                if (price != null && price > 0) {
                    app.store.update(bag.id) { it.copy(lastPriceUsd = price, lastPriceAt = now) }
                    record(bag.id, price)
                    checkMilestone(bag, price)
                    when (BagMath.outcome(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)) {
                        BagMath.Outcome.TAKE_PROFIT -> {
                            BagActions.onTargetHit(this, bag, CloseReason.TAKE_PROFIT, price); continue
                        }
                        BagMath.Outcome.STOP_LOSS -> {
                            BagActions.onTargetHit(this, bag, CloseReason.STOP_LOSS, price); continue
                        }
                        BagMath.Outcome.NONE -> Unit
                    }
                    val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
                    val c = Haptics.cueFor(lastStep[bag.id], pct, bag.takeProfitPct, bag.stopLossPct, step)
                    val prevStep = lastStep[bag.id]
                    val nowStep = Haptics.stepOf(pct, step)
                    lastStep[bag.id] = nowStep
                    if (c != null && prevStep != null && Haptics.isEnabled(this)) {
                        // The level just crossed: going up, the step's own floor; going down, the one above.
                        val level = (if (nowStep > prevStep) nowStep else nowStep + 1) * step
                        // Crossing back over the entry price isn't a step worth announcing.
                        if (kotlin.math.abs(level) >= step / 2) felt[bag.id] = Haptics.levelLabel(level) to now
                    }
                    // One cue per poll; warnings near a target beat plain step ticks.
                    if (c != null && (cue == null || c.ordinal > cue.ordinal)) cue = c
                }
            }
            cue?.let { Haptics.play(this, it) }
            refreshNotifications()
            delay(POLL_MS)
        }
    }

    /** Re-posts every pinned bag's Live Update; a drawing error is logged instead of killing the tracker. */
    private fun refreshNotifications() {
        try {
            refreshNotificationsUnsafe()
        } catch (e: Exception) {
            Log.e(TAG, "refresh failed", e)
            com.castlemints.livebags.diag.Diag.record(this, "refresh failed: ${e.javaClass.simpleName}: ${e.message}")
        }
    }

    private fun refreshNotificationsUnsafe() {
        val pinned = app.store.pinnedOpen()
        if (pinned.isEmpty()) {
            shutdown()
            return
        }
        pinned.filter { ZipState.frame(it.id).done && it.mode == com.castlemints.livebags.data.BagMode.PAPER }.forEach { secure(it) }
        val first = pinned.first()
        goForeground(LiveUpdates.notificationId(first.id), LiveUpdates.build(this, first, priceOf(first), extrasFor(first)))
        pinned.drop(1).forEach { LiveUpdates.post(this, it, priceOf(it), extrasFor(it)) }
        val ids = pinned.map { it.id }.toSet()
        (posted - ids).forEach { LiveUpdates.cancel(this, it) }
        posted.clear(); posted.addAll(ids)
    }

    private fun goForeground(id: Int, notification: Notification) {
        if (foregroundId != null && foregroundId != id) {
            // Keep the previous foreground bag's notification around as a normal Live Update.
            foregroundId = id
        }
        foregroundId = id
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, id, notification, type)
        } catch (e: Exception) {
            Log.w(TAG, "startForeground failed: ${e.message}")
            com.castlemints.livebags.diag.Diag.record(this, "startForeground failed: ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
        }
    }

    private fun placeholder(): Notification = NotificationCompat.Builder(this, LiveUpdates.CHANNEL_LIVE)
        .setSmallIcon(R.drawable.ic_stat_bag)
        .setContentTitle("LiveBags")
        .setContentText("No pinned bags")
        .setSilent(true)
        .build()

    private fun shutdown() {
        com.castlemints.livebags.diag.Diag.record(this, "tracker stop (nothing pinned)")
        pulseLoop?.cancel()
        posted.forEach { LiveUpdates.cancel(this, it) }
        posted.clear()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "BagTracker"
        const val POLL_MS = 15_000L
        /** How long the card shows "📳 +10% · you felt that" after a haptic step. */
        const val FELT_MS = 4_000L
        private const val FRAME_MS = 500L
        /** Zipper frames: 3 per second stays under Android's 5 updates/s even with the pulse loop. */
        private const val ZIP_FRAME_MS = 330L
        private const val HISTORY = 60
        private const val PLACEHOLDER_ID = 9_999

        /** Starts the tracker when something is pinned, or lets it wind down when nothing is. */
        fun sync(context: Context) {
            val intent = Intent(context, BagTrackerService::class.java)
            if (context.app.store.pinnedOpen().isNotEmpty()) {
                try {
                    ContextCompat.startForegroundService(context, intent)
                } catch (e: Exception) {
                    // Background-start restrictions: the next app open or pin will start it.
                    Log.w(TAG, "could not start tracker: ${e.message}")
                }
            } else {
                context.stopService(intent)
            }
        }
    }
}
