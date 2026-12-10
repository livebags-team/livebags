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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val pinned = app.store.pinnedOpen()
        if (pinned.isEmpty()) {
            // Started with nothing to track: satisfy the foreground contract, then leave.
            goForeground(PLACEHOLDER_ID, placeholder())
            shutdown()
            return START_NOT_STICKY
        }
        val first = pinned.first()
        goForeground(LiveUpdates.notificationId(first.id), LiveUpdates.build(this, first, priceOf(first)))
        if (loop?.isActive != true) loop = lifecycleScope.launch { run() }
        return START_STICKY
    }

    private fun priceOf(bag: Bag): Double = bag.lastPriceUsd ?: bag.entryPriceUsd

    private suspend fun run() {
        while (lifecycleScope.isActive) {
            val pinned = app.store.pinnedOpen()
            if (pinned.isEmpty()) {
                shutdown()
                return
            }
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
                    lastStep[bag.id] = Haptics.stepOf(pct, step)
                    // One cue per poll; warnings near a target beat plain step ticks.
                    if (c != null && (cue == null || c.ordinal > cue.ordinal)) cue = c
                }
            }
            cue?.let { Haptics.play(this, it) }
            refreshNotifications()
            delay(POLL_MS)
        }
    }

    /** Re-posts every pinned bag's Live Update and drops the ones no longer pinned. */
    private fun refreshNotifications() {
        val pinned = app.store.pinnedOpen()
        if (pinned.isEmpty()) {
            shutdown()
            return
        }
        val first = pinned.first()
        goForeground(LiveUpdates.notificationId(first.id), LiveUpdates.build(this, first, priceOf(first)))
        pinned.drop(1).forEach { LiveUpdates.post(this, it, priceOf(it)) }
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
        posted.forEach { LiveUpdates.cancel(this, it) }
        posted.clear()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    companion object {
        private const val TAG = "BagTracker"
        const val POLL_MS = 15_000L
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
