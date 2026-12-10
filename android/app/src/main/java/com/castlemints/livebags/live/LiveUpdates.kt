package com.castlemints.livebags.live

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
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

    private fun openBagIntent(context: Context, bag: Bag, sell: Boolean = false): PendingIntent {
        val i = Intent(context, MainActivity::class.java)
            .setAction(MainActivity.ACTION_OPEN_BAG)
            .putExtra(MainActivity.EXTRA_BAG_ID, bag.id)
            .putExtra(MainActivity.EXTRA_SELL, sell)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            context, notificationId(bag.id) + if (sell) 1 else 0, i, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(context: Context, bag: Bag, action: String): PendingIntent {
        val i = Intent(context, BagActionReceiver::class.java).setAction(action).putExtra(BagActionReceiver.EXTRA_BAG_ID, bag.id)
        return PendingIntent.getBroadcast(
            context, notificationId(bag.id) + action.hashCode(), i,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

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

    fun build(context: Context, bag: Bag, price: Double): Notification {
        val t = texts(bag, price)
        val m = BagMath.progressModel(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)
        // Paper bags close right from the notification; real bags open the sell review (the wallet must sign).
        val closeLabel = if (bag.mode == BagMode.PAPER) "Close bag" else if (bag.decimals != null) "Sell" else "Open"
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
                .setProgressTrackerIcon(Icon.createWithResource(context, R.drawable.ic_tracker_dot))
            val builder = Notification.Builder(context, CHANNEL_LIVE)
                .setSmallIcon(R.drawable.ic_stat_bag)
                .setContentTitle(t.title)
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
            builder.extras.putBoolean(Notification.EXTRA_REQUEST_PROMOTED_ONGOING, true)
            builder.build()
        } else {
            NotificationCompat.Builder(context, CHANNEL_LIVE)
                .setSmallIcon(R.drawable.ic_stat_bag)
                .setContentTitle(t.title)
                .setContentText(t.text)
                .setSubText(t.sub)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setProgress(BagMath.PROGRESS_MAX, m.progress, false)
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

    fun post(context: Context, bag: Bag, price: Double) {
        if (!canNotify(context)) return
        try {
            NotificationManagerCompat.from(context).notify(notificationId(bag.id), build(context, bag, price))
        } catch (_: SecurityException) {
        }
    }

    fun cancel(context: Context, bagId: String) {
        NotificationManagerCompat.from(context).cancel(notificationId(bagId))
    }

    /** True when the system actually promoted the posted notification (Live Update active). */
    fun isPromoted(context: Context, bagId: String): Boolean? {
        if (Build.VERSION.SDK_INT < 36) return null
        val nm = context.getSystemService(NotificationManager::class.java)
        val sbn = nm.activeNotifications.firstOrNull { it.id == notificationId(bagId) } ?: return false
        return sbn.notification.flags and Notification.FLAG_PROMOTED_ONGOING != 0
    }
}
