package com.castlemints.livebags.desk

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View
import com.castlemints.livebags.data.Bag
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.Fmt
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Desk mode: a calm, glanceable board for when the phone is charging on a desk or nightstand.
 * Plain Canvas drawing (no Compose) so it runs inside a DreamService without lifecycle plumbing.
 * The whole layout drifts a few pixels every minute to avoid OLED burn-in.
 */
class DeskView(context: Context) : View(context) {
    var bags: List<Bag> = emptyList()
        set(value) { field = value; invalidate() }
    var updatedAt: Long? = null
        set(value) { field = value; invalidate() }
    /** Dimmer colours for night use. */
    var night: Boolean = false
        set(value) { field = value; invalidate() }

    private val density = resources.displayMetrics.density
    private fun dp(v: Float) = v * density

    private val green = Color.parseColor("#22C55E")
    private val red = Color.parseColor("#EF4444")
    private val text = Color.parseColor("#E6EDF3")
    private val muted = Color.parseColor("#8B98A9")

    private val clockPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); color = text }
    private val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = muted }
    private val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; color = text }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val timeFmt = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val dateFmt = SimpleDateFormat("EEE d MMM", Locale.getDefault())

    init { setBackgroundColor(Color.BLACK) }

    private fun alpha(c: Int) = if (night) Color.argb(150, Color.red(c), Color.green(c), Color.blue(c)) else c

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        val minute = (System.currentTimeMillis() / 60_000L).toInt()
        val driftX = dp(((minute % 7) - 3).toFloat() * 2)
        val driftY = dp(((minute % 5) - 2).toFloat() * 2)
        canvas.translate(driftX, driftY)

        val landscape = w > h
        val pad = dp(28f)
        val open = bags.filter { it.isOpen }.sortedByDescending { it.pinned }.take(if (landscape) 4 else 6)

        // Clock
        clockPaint.color = alpha(text)
        clockPaint.textSize = if (landscape) h * 0.22f else w * 0.2f
        val now = Date()
        var y = pad + clockPaint.textSize
        canvas.drawText(timeFmt.format(now), pad, y, clockPaint)
        labelPaint.textSize = dp(16f)
        labelPaint.color = alpha(muted)
        y += dp(28f)
        canvas.drawText(dateFmt.format(now) + "  ·  LiveBags desk", pad, y, labelPaint)

        // Total PnL across open bags
        val totalPnl = open.sumOf { BagMath.pnlUsd(it.entryPriceUsd, it.lastPriceUsd ?: it.entryPriceUsd, it.amountTokens) }
        val totalSize = open.sumOf { it.sizeUsd }
        val totalPct = if (totalSize > 0) totalPnl / totalSize * 100 else 0.0
        bigPaint.textSize = dp(if (landscape) 34f else 30f)
        bigPaint.color = alpha(if (totalPnl >= 0) green else red)
        val colX = if (landscape) w * 0.48f else pad
        var listY = if (landscape) pad + dp(40f) else y + dp(64f)
        if (open.isEmpty()) {
            labelPaint.textSize = dp(18f)
            canvas.drawText("No open bags. Open one in LiveBags.", colX, listY, labelPaint)
        } else {
            canvas.drawText("${BagMath.signedPct(totalPct)}  ${Fmt.signedUsd(totalPnl)}", colX, listY, bigPaint)
            labelPaint.textSize = dp(13f)
            canvas.drawText("${open.size} open bag${if (open.size == 1) "" else "s"}", colX, listY + dp(22f), labelPaint)
            listY += dp(58f)

            val rowW = (if (landscape) w - colX - pad else w - pad * 2)
            val rowH = dp(if (landscape) 52f else 60f)
            for (bag in open) {
                val price = bag.lastPriceUsd ?: bag.entryPriceUsd
                val pct = BagMath.pnlPct(bag.entryPriceUsd, price)
                rowPaint.textSize = dp(20f)
                rowPaint.color = alpha(text)
                canvas.drawText(bag.symbol + if (bag.pinned) "  ●" else "", colX, listY, rowPaint)
                rowPaint.color = alpha(if (pct >= 0) green else red)
                val pctText = BagMath.signedPct(pct)
                canvas.drawText(pctText, colX + rowW - rowPaint.measureText(pctText), listY, rowPaint)
                // Mini stop-loss -> entry -> take-profit bar, the same one the Live Update shows.
                val m = BagMath.progressModel(bag.entryPriceUsd, price, bag.takeProfitPct, bag.stopLossPct)
                val barTop = listY + dp(12f)
                val barH = dp(6f)
                val entryX = colX + rowW * m.entryPosition / BagMath.PROGRESS_MAX
                barPaint.color = alpha(red)
                canvas.drawRoundRect(RectF(colX, barTop, entryX - dp(2f), barTop + barH), barH, barH, barPaint)
                barPaint.color = alpha(green)
                canvas.drawRoundRect(RectF(entryX + dp(2f), barTop, colX + rowW, barTop + barH), barH, barH, barPaint)
                val x = colX + rowW * m.progress / BagMath.PROGRESS_MAX
                barPaint.color = alpha(Color.WHITE)
                canvas.drawCircle(x, barTop + barH / 2, dp(7f), barPaint)
                listY += rowH
                if (listY > h - dp(40f)) break
            }
        }

        // Footer
        labelPaint.textSize = dp(12f)
        labelPaint.color = alpha(muted)
        val stamp = updatedAt?.let { "Updated " + timeFmt.format(Date(it)) + "  ·  " } ?: ""
        canvas.drawText(stamp + "Prices from Doppler pools on Base  ·  PnL by LiveBags", pad, h - dp(20f) - dp(8f), labelPaint)
    }
}
