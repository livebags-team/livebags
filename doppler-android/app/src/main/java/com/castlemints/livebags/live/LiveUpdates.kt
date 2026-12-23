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
 * Builds the Live Update card for a pinned bag: the same rich card on every Android version
 * (logo, ticker, % change, LIVE clock, PnL, bag line, Bagsy, sparkline, target bar, status line).
 * Android 16 only promotes its own ProgressStyle template to a status-bar chip, and that template
 * can't carry this card, so the card is a regular ongoing notification everywhere.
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
        if (zip) {
            // "Fingerprint to sell" on: taps open only the small see-through ZipActivity, which shows over the lock screen.
            val z = com.castlemints.livebags.ZipActivity.intent(context, bag.id)
            return PendingIntent.getActivity(context, notificationId(bag.id) + 2, z, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }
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
        /** Haptic step just felt, e.g. "+10%", shown on the card for a few seconds. */
        val felt: String? = null,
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
            sub = (if (bag.mode == BagMode.PAPER) "Paper bag" else "LiveBags wallet") + " · Doppler pool on Base",
        )
    }

    fun build(context: Context, bag: Bag, price: Double, extras: Extras = Extras()): Notification {
        val t = texts(bag, price)
        val up = price >= bag.entryPriceUsd
        // The same rich card on every Android version (custom views can't be promoted on Android 16, so this
        // is a regular ongoing notification there too): the card the demo film shows.
        val zf = extras.zip
        val wallet = bag.mode != BagMode.PAPER
        val closeLabel = when {
            zf.closing -> "Zipping shut…"
            zf.armed -> "Tap again to close"
            else -> "Close bag"
        }
        // Paper and wallet bags close the same way, from a broadcast that needs no unlock: a wallet bag's
        // second tap signs the sale on the phone (PhoneSale) while the screen stays locked.
        val closeIntent = if (wallet && zf.armed && com.castlemints.livebags.wallet.Vault.fingerprintToSell(context)) openBagIntent(context, bag, sell = true, zip = true)
            else actionIntent(context, bag, BagActionReceiver.ACTION_CLOSE)
        // The collapsed card is what the lock screen and shade show at rest. Android cuts it to 48dp, so it
        // gets its own compact layout (PnL %, PnL $, clock, target bar, "Tap the bag to close" and Bagsy)
        // rather than the tall film card, which would be cut off with the bag and the details hidden.
        val small = richViews(context, bag, price, extras, R.layout.notif_bag_small)
        val big = richViews(context, bag, price, extras, R.layout.notif_bag_big)
        return NotificationCompat.Builder(context, CHANNEL_LIVE)
            .setSmallIcon(R.drawable.ic_stat_bag)
            .setColor(if (up) GREEN else RED)
            .setContentTitle(t.title)
            .setContentText(t.text)
            // Header: "LiveBags · Doppler · Base · now", shown on every card.
            .setSubText("Doppler · Base")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            // Each bag in its own group, so the system never folds two live bags into one "2 more" row
            // that hides Bagsy on the lock screen.
            .setGroup("bag-${bag.id}")
            // The card is redrawn with every price, so the header's time is always fresh.
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(small)
            .setCustomBigContentView(big)
            .setCustomHeadsUpContentView(small)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openBagIntent(context, bag))
            .addAction(R.drawable.ic_stat_bag, closeLabel, closeIntent)
            .addAction(R.drawable.ic_stat_bag, "Unpin", actionIntent(context, bag, BagActionReceiver.ACTION_UNPIN))
            .build()
    }

    /**
     * Words on the gold "zip the bag" prompt, or null when Bagsy isn't waiting for a tap.
     * Short on the one-line card, spelled out on the expanded card. A wallet bag's second tap
     * opens the sell review, so it says sell.
     */
    internal fun zipPrompt(zf: ZipState.Frame, wallet: Boolean, big: Boolean): String? = when {
        // While a wallet bag sells, the expanded card's status line says where the sale is; the compact
        // card (what the lock screen shows) says it in the gold pill.
        wallet && (zf.held || zf.stage != null) -> if (big) null else when (zf.stage) {
            ZipState.Stage.CONFIRMING -> "Confirming on Base…"
            ZipState.Stage.CONFIRMED -> "Sold · zipped shut ✓"
            else -> "Signing on your phone… 🔐"
        }
        zf.closing -> if (big) null else "Zipping… 🤐"
        !zf.armed -> null
        else -> if (big) "Tap once more to zip & close →" else "1 more tap to zip →"
    }

    /** Dollar PnL short enough for the compact card: +$0.18, −$12.40, +$1.2K, +$0.00. */
    internal fun compactUsd(v: Double): String {
        val a = kotlin.math.abs(v)
        val sign = if (v >= 0) "+" else "−"
        fun f(fmt: String, x: Double) = fmt.format(java.util.Locale.US, x)
        return sign + when {
            a >= 1_000_000 -> "$" + f("%.1f", a / 1_000_000).removeSuffix(".0") + "M"
            a >= 1_000 -> "$" + f("%.1f", a / 1_000).removeSuffix(".0") + "K"
            a >= 0.01 -> "$" + f("%.2f", a)
            else -> "$0.00"
        }
    }

    /**
     * Details side of the compact card: "Now $0.000001899 · in $0.000001901 · 52.6M BONK".
     * The live price leads, so a narrow card cuts the bag size, not the price.
     */
    internal fun detailLine(bag: Bag, price: Double): String =
        "Now ${Fmt.usd(price)} · in ${Fmt.usd(bag.entryPriceUsd)} · ${compactAmount(bag.amountTokens)} ${bag.symbol}"

    /** The compact card's hint that Bagsy is the button. */
    internal fun tapHint(wallet: Boolean): String = if (wallet) "Tap the bag to sell →" else "Tap the bag to close →"

    /** "Wallet bag · 70.8M BONK · entry $0.000001412" */
    internal fun bagLine(bag: Bag): String =
        "${if (bag.mode == BagMode.PAPER) "Paper bag" else "Wallet bag"} · ${compactAmount(bag.amountTokens)} ${bag.symbol} · entry ${Fmt.usd(bag.entryPriceUsd)}"

    /** 70.8M, 1.2B, 891.2, 12.5K: token amounts short enough for the card. */
    internal fun compactAmount(v: Double): String {
        val a = kotlin.math.abs(v)
        fun f(x: Double) = "%.1f".format(java.util.Locale.US, x).removeSuffix(".0")
        return when {
            a >= 1e9 -> f(v / 1e9) + "B"
            a >= 1e6 -> f(v / 1e6) + "M"
            a >= 1e4 -> f(v / 1e3) + "K"
            a >= 1 -> "%,.1f".format(java.util.Locale.US, v).removeSuffix(".0")
            else -> Fmt.amount(v)
        }
    }

    private const val GOLD = 0xFFFDE68A.toInt()
    private const val LILAC = 0xFFC4B5FD.toInt()

    /** The status line squeezed to sit beside the compact card's bar: "▼ 7% to stop-loss". */
    internal fun shortStatus(line: String): String =
        line.replace(" of the way to ", " to ").replace("Close to stop-loss · ", "Near stop-loss · ").replace(" of the way", "")

    /**
     * The card's one status line, most important first: the zip-to-sell stage, a paper bag zipping shut,
     * the haptic step just felt, then the way to take-profit (or stop-loss).
     */
    internal fun statusLine(context: Context, bag: Bag, price: Double, extras: Extras): Pair<String, Int> {
        val zf = extras.zip
        when (zf.stage) {
            ZipState.Stage.APPROVE -> return "🔐 Signing on your phone…" to GOLD
            ZipState.Stage.CONFIRMING -> return "🤐 Sent · confirming on Base…" to GOLD
            ZipState.Stage.CONFIRMED -> return "✓ Confirmed · zipped shut" to GREEN
            null -> Unit
        }
        if (zf.closing) return "🤐 Zipping it shut…" to GOLD
        extras.felt?.let { return "📳 $it · you felt that" to LILAC }
        val (gaining, share) = BagMath.towardTarget(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)
        val text = when {
            !gaining && share >= 80 -> "⚠ Close to stop-loss · $share% of the way"
            extras.burstAge in 0..5 -> "🎉 $share% of the way to ${if (gaining) "take-profit" else "stop-loss"}"
            gaining -> "▲ $share% of the way to take-profit"
            else -> "▼ $share% of the way to stop-loss"
        }
        return text to (if (gaining) GREEN else RED)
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
        val zipping = zf.armed || zf.closing || zf.held
        val bagDp = if (!big) 48 else if (zipping) 80 else 64
        val bagView = if (big && zipping) R.id.bagsy_xl else R.id.bagsy
        v.setImageViewBitmap(bagView, NotificationArt.zipBagsy(context, pct, zf.zip, zf.sparkle, (bagDp * density * 1.25f).toInt(), BagMath.fullness(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)))
        if (big) {
            v.setViewVisibility(R.id.bagsy, if (zipping) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.bagsy_xl, if (zipping) View.VISIBLE else View.GONE)
        }
        val wallet = bag.mode != BagMode.PAPER
        // Bagsy is the button for every bag: first tap zips him half way, the second (within 6 s) closes the
        // bag. For a wallet bag that second tap signs the sale on the phone, still on the lock screen.
        // With "Fingerprint to sell" on, only the armed card's tap (the one that sells) goes to ZipActivity.
        val bagTap = if (wallet && zf.armed && com.castlemints.livebags.wallet.Vault.fingerprintToSell(context)) openBagIntent(context, bag, sell = true, zip = true)
            else actionIntent(context, bag, BagActionReceiver.ACTION_ZIP)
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
            // The compact card's second row: a gold hint that Bagsy is the close button, or the zip prompt.
            v.setTextViewText(R.id.tap_hint, tapHint(wallet))
            v.setViewVisibility(R.id.tap_hint, if (cta != null) View.GONE else View.VISIBLE)
            v.setTextViewText(R.id.pnl_usd, compactUsd(pnl))
            v.setTextColor(R.id.pnl_usd, col)
            // Its own expand arrow, a tab along the bottom edge. Open, the card keeps its top row and bar and
            // fits the details into the same 48dp (the system cuts a taller collapsed card off): live price,
            // entry and size under the top row, the take-profit/stop-loss line beside the bar, and an up arrow.
            // (Android can't expand a notification for an app, and some phones hide the system's arrow.)
            val details = CardDetails.isOpen(bag.id) && cta == null
            val shown = if (details) View.VISIBLE else View.GONE
            val hidden = if (details) View.GONE else View.VISIBLE
            v.setViewVisibility(R.id.detail_line, shown)
            v.setViewVisibility(R.id.detail_status, shown)
            v.setViewVisibility(R.id.less_tab, shown)
            v.setViewVisibility(R.id.more_strip, hidden)
            if (details) v.setViewVisibility(R.id.tap_hint, View.GONE)
            val flip = actionIntent(context, bag, BagActionReceiver.ACTION_DETAILS)
            v.setOnClickPendingIntent(R.id.more_strip, flip)
            v.setOnClickPendingIntent(R.id.less_tab, flip)
            if (details) {
                v.setTextViewText(R.id.detail_line, detailLine(bag, price))
                val (line, lineColor) = statusLine(context, bag, price, extras)
                v.setTextViewText(R.id.detail_status, shortStatus(line))
                v.setTextColor(R.id.detail_status, lineColor)
            }
        } else {
            v.setViewVisibility(R.id.price, if (cta != null) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.spark, if (zipping) View.GONE else View.VISIBLE)
        }
        if (layout == R.layout.notif_bag_big) {
            v.setTextViewText(R.id.pnl_usd, Fmt.signedUsd(pnl))
            v.setTextColor(R.id.pnl_usd, col)
            v.setTextViewText(R.id.price, bagLine(bag))
            v.setImageViewBitmap(
                R.id.spark,
                NotificationArt.sparkline(extras.history.ifEmpty { listOf(bag.entryPriceUsd, price) }, bag.entryPriceUsd, (320 * density).toInt(), (56 * density).toInt(), extras.pulse),
            )
            v.setImageViewBitmap(
                R.id.bar,
                NotificationArt.targetBar(
                    bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct, (320 * density).toInt(), (30 * density).toInt(),
                    motion(context, extras, pct, (30 * density).toInt()),
                ),
            )
            val (line, lineColor) = statusLine(context, bag, price, extras)
            v.setTextViewText(R.id.progress_text, line)
            v.setTextColor(R.id.progress_text, lineColor)
        } else {
            v.setImageViewBitmap(
                R.id.bar,
                NotificationArt.targetBar(
                    bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct, (200 * density).toInt(), (12 * density).toInt(),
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
        val tail = if (bag.mode == BagMode.PAPER) "Paper bag closed at ${Fmt.usd(price)}."
            else if (com.castlemints.livebags.wallet.Vault.autoSellAtTargets(context)) "Selling it from your phone now."
            else "Still in your LiveBags wallet. Tap Bagsy twice on the card to sell, no unlock needed."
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

    /** A lock-screen sale that didn't go through: say why; the bag's own card goes back to live. */
    fun postSaleFailed(context: Context, bag: Bag, why: String) {
        if (!canNotify(context)) return
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_bag)
            .setContentTitle("${bag.symbol} wasn't sold")
            .setContentText(why)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$why Your bag is still live."))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(openBagIntent(context, bag))
            .build()
        try {
            NotificationManagerCompat.from(context).notify(alertId(bag.id), n)
        } catch (_: SecurityException) {
        }
    }

    /**
     * Result card after the bag is zipped shut: winking Bagsy, "Profit bagged" (or "Bag closed"),
     * "BONK +32.40% · +$32.40", and what came back ("Sent ≈ 0.0123 ETH to your main wallet · confirmed on
     * Base") for a wallet sale, or the closing price for a paper bag.
     */
    fun postSecured(context: Context, bag: Bag, price: Double, saleDetail: String? = null) {
        if (!canNotify(context)) return
        val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
        val pnl = BagMath.pnlUsd(bag.entryPriceUsd, price, bag.amountTokens)
        val outcome = com.castlemints.livebags.data.CloseWords.outcome(pnl)
        val headline = com.castlemints.livebags.data.CloseWords.headline(outcome)
        val result = "${bag.symbol} ${BagMath.signedPct(pct)} · ${Fmt.signedUsd(pnl)}"
        val detail = saleDetail ?: com.castlemints.livebags.data.CloseWords.line(bag.symbol, Fmt.usd(price))
        val title = "$headline · $result"
        val text = detail
        val tint = when (outcome) {
            com.castlemints.livebags.data.CloseWords.Outcome.LOSS -> RED
            else -> 0xFF4ADE80.toInt()
        }
        val density = context.resources.displayMetrics.density
        fun card(layout: Int, dp: Int) = android.widget.RemoteViews(context.packageName, layout).apply {
            setTextViewText(R.id.secured_title, headline)
            setTextColor(R.id.secured_title, tint)
            setTextViewText(R.id.secured_result, result)
            setTextViewText(R.id.secured_text, detail)
            setImageViewBitmap(R.id.secured_bagsy, NotificationArt.zipBagsy(context, pct, 1f, true, (dp * density * 1.5f).toInt(), BagMath.fullness(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)))
        }
        val n = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_stat_bag)
            .setContentTitle(title)
            .setContentText(text)
            .setSubText("Doppler · Base")
            .setStyle(NotificationCompat.DecoratedCustomViewStyle())
            .setCustomContentView(card(R.layout.notif_secured_small, 48))
            .setCustomBigContentView(card(R.layout.notif_secured_big, 72))
            .setCustomHeadsUpContentView(card(R.layout.notif_secured_small, 48))
            .setColor(if (pnl >= 0) GREEN else RED)
            .setGroup("result-${bag.id}")
            // The result clears itself after a few minutes so it doesn't sit above the next live bag.
            .setTimeoutAfter(5 * 60_000L)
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
