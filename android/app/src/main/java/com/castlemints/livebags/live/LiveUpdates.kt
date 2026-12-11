package com.castlemints.livebags.live

import com.castlemints.livebags.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.view.View
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.castlemints.livebags.MainActivity
import com.castlemints.livebags.R
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.BagMode
import com.castlemints.livebags.data.CloseReason
import com.castlemints.livebags.data.Fmt

/**
 * Builds the Android 16 Live Update for a pinned bag.
 *
 * On Android 16+ it is a ProgressStyle notification that requests promotion, so the system can
 * show it as a status-bar chip (the PnL %), at the top of the shade and on the lock screen.
 * The bar runs stop-loss -> entry -> take-profit with a tracker at the current price.
 * Older Android versions get a regular ongoing notification with a progress bar.
 */
object LiveUpdates {
    const val CHANNEL_LIVE = "live_bags"
    const val CHANNEL_ALERTS = "target_alerts"

    private const val RED = 0xFFEF4444.toInt()
    private const val GREEN = 0xFF22C55E.toInt()
    private const val WHITE = 0xFFF8FAFC.toInt()

    fun createChannels(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val live = NotificationChannel(
                CHANNEL_LIVE, context.getString(R.string.channel_live_name), NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = context.getString(R.string.channel_live_desc)
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            }
            val alerts = NotificationChannel(
                CHANNEL_ALERTS, context.getString(R.string.channel_alerts_name), NotificationManager.IMPORTANCE_HIGH,
            ).apply { description = context.getString(R.string.channel_alerts_desc) }
            nm.createNotificationChannels(listOf(live, alerts))
        }
    }

    fun notificationId(bagId: String): Int = 10_000 + (bagId.hashCode() and 0x3FFF)

    private fun alertId(bagId: String): Int = 30_000 + (bagId.hashCode() and 0x3FFF)

    /** null below Android 16, where promotion does not exist. */
    fun canPromote(context: Context): Boolean? {
        if (Build.VERSION.SDK_INT < 36) return null
        return runCatching { context.getSystemService(NotificationManager::class.java).canPostPromotedNotifications() }
            .getOrNull()
    }

    fun promotionSettingsIntent(context: Context): Intent {
        val promoted = if (Build.VERSION.SDK_INT >= 36) {
            // Android 16 QPR1+ screen for the per-app "Live updates" toggle; falls back below if absent.
            Intent("android.settings.APP_NOTIFICATION_PROMOTION_SETTINGS")
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else null
        val fallback = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        return if (promoted != null && promoted.resolveActivity(context.packageManager) != null) promoted else fallback
    }

    fun canNotify(context: Context): Boolean = NotificationManagerCompat.from(context).areNotificationsEnabled()

    private fun openBagIntent(context: Context, bag: Bag, sell: Boolean = false, zip: Boolean = false): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_BAG)
            .putExtra(MainActivity.EXTRA_BAG_ID, bag.id)
            .putExtra(MainActivity.EXTRA_SELL, sell)
            .putExtra(MainActivity.EXTRA_ZIP, zip)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context, notificationId(bag.id) + (if (zip) 2 else if (sell) 1 else 0), i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(context: Context, bag: Bag, action: String): PendingIntent {
        val i = Intent(context, BagActionReceiver::class.java).setAction(action).putExtra(BagActionReceiver.EXTRA_BAG_ID, bag.id)
        return PendingIntent.getBroadcast(
            context, notificationId(bag.id) + action.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    /** Extra material the tracker keeps per bag: recent prices for the sparkline, the token logo, and the pulse phase. */
    data class Extras(
        val history: List<Double> = emptyList(),
        val logo: android.graphics.Bitmap? = null,
        val phase: Int = 0,
        /** Frames since a milestone (25/50/75% of the way to a target) was crossed; -1 = none. */
        val burstAge: Int = -1,
        val reduceMotion: Boolean = false,
        /** "Secure the bag" zipper state for Bagsy. */
        val zip: ZipState.Frame = ZipState.Frame(),
    ) {
        val pulse: Boolean get() = phase % 2 == 0
    }

    /** 0..1: how fast the price is moving (≈1 at a 1% move over the last few ticks). */
    private fun energy(history: List<Double>): Float {
        if (history.size < 2) return 0f
        val ref = history[maxOf(0, history.size - 5)]
        if (ref <= 0) return 0f
        return (kotlin.math.abs(history.last() / ref - 1) * 100).toFloat().coerceIn(0f, 1f)
    }

    private fun motion(context: Context, extras: Extras, pct: Double, riderPx: Int?) = NotificationArt.Motion(
        frame = extras.phase,
        trend = BagMath.trend(extras.history),
        energy = energy(extras.history),
        burstAge = extras.burstAge,
        rider = riderPx?.let { NotificationArt.rider(context, pct, it) },
        reduceMotion = extras.reduceMotion,
    )

    data class Texts(val title: String, val text: String, val chip: String, val sub: String)

    fun texts(bag: Bag, price: Double): Texts {
        val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
        val pnl = BagMath.pnlUsd(bag.entryPriceUsd, price, bag.amountTokens)
        val tp = BagMath.takeProfitPrice(bag.entryPriceUsd, bag.takeProfitPct)
        val sl = BagMath.stopLossPrice(bag.entryPriceUsd, bag.stopLossPct)
        return Texts(
            title = "${bag.symbol}  ${BagMath.signedPct(pct)}  ${Fmt.signedUsd(pnl)}",
            text = "Now ${Fmt.usd(price)} · SL ${Fmt.usd(sl)} · TP ${Fmt.usd(tp)}",
            chip = BagMath.chipText(pct),
            sub = (if (bag.mode == BagMode.PAPER) "Paper bag" else "Wallet bag") + " · Data by CoinGecko API",
        )
    }

    fun build(context: Context, bag: Bag, price: Double, extras: Extras = Extras()): Notification {
        val t = texts(bag, price)
        val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
        val up = price >= bag.entryPriceUsd
        val m = BagMath.progressModel(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)
        // Paper bags close right from the notification; real bags open the sell review (the wallet must sign).
        val zf = extras.zip
        val closeLabel = when {
            bag.mode != BagMode.PAPER -> if (bag.decimals != null) "Sell" else "Open"
            zf.closing -> "Zipping shut…"
            zf.armed -> "Tap again to close"
            else -> "Close bag"
        }
        return if (Build.VERSION.SDK_INT >= 36) {
            val style = Notification.ProgressStyle()
                .setStyledByProgress(false)
                .setProgressSegments(
                    listOf(
                        Notification.ProgressStyle.Segment(m.lossLength).setColor(RED),
                        Notification.ProgressStyle.Segment(m.gainLength).setColor(GREEN),
                    ),
                )
                .setProgressPoints(listOf(Notification.ProgressStyle.Point(m.entryPosition).setColor(WHITE)))
                .setProgress(m.progress)
                .setProgressTrackerIcon(Icon.createWithResource(context, NotificationArt.bagsyFor(pct)))
                .setProgressStartIcon(Icon.createWithResource(context, R.drawable.ic_sl_shield))
                .setProgressEndIcon(Icon.createWithResource(context, R.drawable.ic_tp_flag))
            val builder = Notification.Builder(context, CHANNEL_LIVE)
                .setSmallIcon(R.drawable.ic_stat_bag)
                .setColor(if (up) GREEN else RED)
                .setContentTitle((if (up) "▲ " else "▼ ") + t.title)
                .setContentText(t.text)
                .setSubText(t.sub)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setStyle(style)
                .setShortCriticalText(t.chip)
                .setContentIntent(openBagIntent(context, bag))
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_stat_bag), closeLabel,
                        if (bag.mode == BagMode.PAPER) actionIntent(context, bag, BagActionReceiver.ACTION_CLOSE)
                        else openBagIntent(context, bag, sell = bag.decimals != null),
                    ).build(),
                )
                .addAction(
                    Notification.Action.Builder(
                        Icon.createWithResource(context, R.drawable.ic_stat_bag), "Unpin",
                        actionIntent(context, bag, BagActionReceiver.ACTION_UNPIN),
                    ).build(),
                )
            extras.logo?.let { builder.setLargeIcon(Icon.createWithBitmap(it)) }
            builder.extras.putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
            builder.build()
        } else {
            val small = richViews(context, bag, price, extras, R.layout.notif_bag_small)
            val big = richViews(context, bag, price, extras, R.layout.notif_bag_big)
            NotificationCompat.Builder(context, CHANNEL_LIVE)
                .setSmallIcon(R.drawable.ic_stat_bag)
                .setColor(if (up) GREEN else RED)
                .setContentTitle(t.title)
                .setContentText(t.text)
                .setSubText(t.sub)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setStyle(NotificationCompat.DecoratedCustomViewStyle())
                .setCustomContentView(small)
                .setCustomBigContentView(big)
                .setCustomHeadsUpContentView(small)
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setContentIntent(openBagIntent(context, bag))
                .addAction(
                    R.drawable.ic_stat_bag, closeLabel,
                    if (bag.mode == BagMode.PAPER) actionIntent(context, bag, BagActionReceiver.ACTION_CLOSE)
                    else openBagIntent(context, bag, sell = bag.decimals != null),
                )
                .addAction(R.drawable.ic_stat_bag, "Unpin", actionIntent(context, bag, BagActionReceiver.ACTION_UNPIN))
                .build()
        }
    }

    /**
     * Words on the gold "zip the bag" prompt, or null when Bagsy isn't waiting for a tap.
     * Short on the one-line card, spelled out on the expanded card. A wallet bag's second tap
     * opens the sell review, so it says sell.
     */
    internal fun zipPrompt(zf: ZipState.Frame, wallet: Boolean, big: Boolean): String? = when {
        zf.closing -> if (big) "🤐 Zipping the bag shut…" else "Zipping… 🤐"
        !zf.armed -> null
        wallet -> if (big) "Tap once more to zip & sell →" else "1 more tap to sell →"
        else -> if (big) "Tap once more to zip & close →" else "1 more tap to zip →"
    }

    /** Fills one of the custom layouts: logo, coloured PnL, ticking LIVE clock, pulsing dot, sparkline, bar, Bagsy. */
    private fun richViews(context: Context, bag: Bag, price: Double, extras: Extras, layout: Int): android.widget.RemoteViews {
        val v = android.widget.RemoteViews(context.packageName, layout)
        val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
        val pnl = BagMath.pnlUsd(bag.entryPriceUsd, price, bag.amountTokens)
        val up = price >= bag.entryPriceUsd
        val col = if (up) GREEN else RED
        val density = context.resources.displayMetrics.density
        if (extras.logo != null) v.setImageViewBitmap(R.id.logo, extras.logo) else v.setImageViewResource(R.id.logo, R.drawable.ic_bagsy)
        v.setTextViewText(R.id.symbol, bag.symbol)
        v.setTextViewText(R.id.pnl_pct, (if (up) "▲ " else "▼ ") + BagMath.signedPct(pct))
        v.setTextColor(R.id.pnl_pct, col)
        // A real ticking clock: Chronometer updates itself every second inside the notification.
        val base = android.os.SystemClock.elapsedRealtime() - (System.currentTimeMillis() - bag.openedAt)
        // Compact card: just the ticking time next to the pulsing dot; expanded card spells out LIVE.
        v.setChronometer(R.id.live_clock, base, if (layout == R.layout.notif_bag_big) "LIVE · %s" else "%s", true)
        v.setInt(R.id.live_dot, "setImageAlpha", if (extras.pulse) 255 else 70)
        // Bagsy doubles as the close button: tap to zip him halfway, tap again to zip shut and close the bag.
        val big = layout == R.layout.notif_bag_big
        val zf = extras.zip
        // On the expanded card Bagsy grows while he waits for the second tap and while he zips shut.
        val zipping = zf.armed || zf.closing
        val bagDp = if (!big) 48 else if (zipping) 80 else 52
        val bagView = if (big && zipping) R.id.bagsy_xl else R.id.bagsy
        v.setImageViewBitmap(bagView, NotificationArt.zipBagsy(context, pct, zf.zip, zf.sparkle, (bagDp * density * 1.25f).toInt(), BagMath.fullness(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)))
        if (big) {
            v.setViewVisibility(R.id.bagsy, if (zipping) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.bagsy_xl, if (zipping) View.VISIBLE else View.GONE)
        }
        val wallet = bag.mode != BagMode.PAPER
        // A wallet bag needs the wallet's approval, so its first tap opens zip-to-sell: the zipper goes half
        // way, the approval opens at once, and the zip finishes when the sale confirms on chain.
        val bagTap = if (wallet) openBagIntent(context, bag, sell = true, zip = true) else actionIntent(context, bag, BagActionReceiver.ACTION_ZIP)
        v.setOnClickPendingIntent(R.id.bagsy, bagTap)
        if (big) v.setOnClickPendingIntent(R.id.bagsy_xl, bagTap)
        // While Bagsy waits for the second tap, a gold "Zip the bag" prompt takes the ticker's place
        // (collapsed) or the price line's place beside Bagsy (expanded). Visibilities are set both ways every
        // time because the shade may reapply these views onto the ones it already shows.
        val cta = zipPrompt(zf, wallet, big)
        val breathe = cta != null && zf.armed && !extras.reduceMotion
        v.setViewVisibility(R.id.zip_cta, if (breathe) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.zip_cta_still, if (cta != null && !breathe) View.VISIBLE else View.GONE)
        if (cta != null) {
            v.setTextViewText(R.id.zip_cta_on, cta)
            v.setTextViewText(R.id.zip_cta_off, cta)
            v.setTextViewText(R.id.zip_cta_still, cta)
        }
        if (!big) {
            // Make room on the one-line card: the sparkline steps aside for the few seconds of the prompt.
            v.setViewVisibility(R.id.symbol, if (cta != null) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.spark, if (cta != null) View.GONE else View.VISIBLE)
        } else {
            v.setViewVisibility(R.id.price, if (cta != null) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.spark, if (zipping) View.GONE else View.VISIBLE)
        }
        if (layout == R.layout.notif_bag_big) {
            v.setTextViewText(R.id.pnl_usd, Fmt.signedUsd(pnl))
            v.setTextColor(R.id.pnl_usd, col)
            v.setTextViewText(R.id.price, "Now ${Fmt.usd(price)} · ${if (bag.mode == BagMode.PAPER) "Paper bag" else "Wallet bag"}")
            v.setImageViewBitmap(
                R.id.spark,
                NotificationArt.sparkline(extras.history.ifEmpty { listOf(bag.entryPriceUsd, price) }, bag.entryPriceUsd, (320 * density).toInt(), (64 * density).toInt(), extras.pulse),
            )
            v.setImageViewBitmap(
                R.id.bar,
                NotificationArt.targetBar(
                    bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct, (320 * density).toInt(), (30 * density).toInt(),
                    motion(context, extras, pct, (30 * density).toInt()),
                ),
            )
            val (gaining, share) = BagMath.towardTarget(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)
            v.setTextViewText(
                R.id.progress_text,
                when {
                    gaining && share >= 80 -> "✨ Almost there · $share% of the way to take-profit"
                    !gaining && share >= 80 -> "⚠ Close to stop-loss · $share% of the way"
                    extras.burstAge in 0..5 -> "🎉 $share% of the way to ${if (gaining) "take-profit" else "stop-loss"}"
                    gaining -> "▲ $share% of the way to take-profit"
                    else -> "▼ $share% of the way to stop-loss"
                },
            )
            v.setTextColor(R.id.progress_text, if (gaining) GREEN else RED)
            v.setTextViewText(R.id.sl, "🛡 SL ${Fmt.usd(BagMath.stopLossPrice(bag.entryPriceUsd, bag.stopLossPct))}")
            v.setTextViewText(R.id.tp, "TP ${Fmt.usd(BagMath.takeProfitPrice(bag.entryPriceUsd, bag.takeProfitPct))} 🏁")
        } else {
            v.setImageViewBitmap(
                R.id.spark,
                NotificationArt.sparkline(extras.history.ifEmpty { listOf(bag.entryPriceUsd, price) }, bag.entryPriceUsd, (64 * density).toInt(), (22 * density).toInt(), extras.pulse),
            )
            v.setImageViewBitmap(
                R.id.bar,
                NotificationArt.targetBar(
                    bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct, (250 * density).toInt(), (16 * density).toInt(),
                    motion(context, extras, pct, null),
                ),
            )
        }
        return v
    }

    fun postTargetHit(context: Context, bag: Bag, reason: CloseReason, price: Double) {
        if (!canNotify(context)) return
        val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
        val what = if (reason == CloseReason.TAKE_PROFIT) "hit take-profit" else "hit stop-loss"
        val tail = if (bag.mode == BagMode.PAPER) "Paper bag closed at ${Fmt.usd(price)}." else "Your wallet still holds it. Open to decide."
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_bag)
            .setContentTitle("${bag.symbol} $what  ${BagMath.signedPct(pct)}")
            .setContentText(tail)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .setContentIntent(openBagIntent(context, bag))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(alertId(bag.id), n)
        } catch (_: SecurityException) {
        }
    }

    /** Result card after the bag is zipped shut from the notification. */
    fun postSecured(context: Context, bag: Bag, price: Double) {
        if (!canNotify(context)) return
        val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
        val pnl = BagMath.pnlUsd(bag.entryPriceUsd, price, bag.amountTokens)
        val outcome = com.castlemints.livebags.data.CloseWords.outcome(pnl)
        val title = "${com.castlemints.livebags.data.CloseWords.headline(outcome)} · ${bag.symbol} ${BagMath.signedPct(pct)} · ${Fmt.signedUsd(pnl)}"
        val text = com.castlemints.livebags.data.CloseWords.line(bag.symbol, Fmt.usd(price))
        // The system caps the large icon at a small size, so Bagsy gets his own view: the full card
        // height when collapsed, bigger again when expanded.
        val density = context.resources.displayMetrics.density
        fun card(layout: Int, dp: Int) = android.widget.RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.secured_title, title)
            setTextViewText(R.id.secured_text, text)
            setImageViewBitmap(R.id.secured_bagsy, NotificationArt.zipBagsy(context, pct, 1f, true, (dp * density * 1.5f).toInt(), BagMath.fullness(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)))
        }
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_bag)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(card(R.layout.notif_secured_small, 48))
            .setCustomBigContentView(card(R.layout.notif_secured_big, 72))
            .setCustomHeadsUpContentView(card(R.layout.notif_secured_small, 48))
            .setColor(if (pnl >= 0) GREEN else RED)
            .setAutoCancel(true)
            .setContentIntent(openBagIntent(context, bag))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(alertId(bag.id), n)
        } catch (_: SecurityException) {
        }
    }

    fun post(context: Context, bag: Bag, price: Double, extras: Extras = Extras()) {
        if (!canNotify(context)) return
        try {
            NotificationManagerCompat.from(context).notify(notificationId(bag.id), build(context, bag, price, extras))
        } catch (_: SecurityException) {
        }
    }

    fun cancel(context: Context, bagId: String) {
        NotificationManagerCompat.from(context).cancel(notificationId(bagId))
    }

    /** Clears every bag's Live Update (not the alerts), e.g. after an app update so the new code redraws them. */
    fun cancelAll(context: Context) {
        context.app.store.bags.value.forEach { cancel(context, it.id) }
    }

    /** True when the system actually promoted the posted notification (Live Update active). */
    fun isPromoted(context: Context, bagId: String): Boolean? {
        if (Build.VERSION.SDK_INT < 36) return null
        val nm = context.getSystemService(NotificationManager::class.java)
        val sbn = nm.activeNotifications.firstOrNull { it.id == notificationId(bagId) } ?: return false
        return sbn.notification.flags and Notification.FLAG_PROMOTED_ONGOING != 0
    }
}
