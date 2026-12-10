package com.castlemints.livebags.live

import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.castlemints.livebags.data.BagMath

/** Small bitmaps drawn for the custom notification: a live sparkline and the glowing target bar. */
object NotificationArt {
    private const val GREEN = 0xFF22C55E.toInt()
    private const val RED = 0xFFEF4444.toInt()
    private const val AMBER = 0xFFF59E0B.toInt()

    /** Price line with a soft gradient fill; the last point gets a glowing dot. */
    fun sparkline(prices: List<Double>, entry: Double?, w: Int, h: Int, glow: Boolean): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        if (prices.size < 2) return bmp
        val c = Canvas(bmp)
        val lo = (prices + listOfNotNull(entry)).min()
        val hi = (prices + listOfNotNull(entry)).max()
        val span = (hi - lo).takeIf { it > 0 } ?: (hi * 0.001).coerceAtLeast(1e-12)
        val pad = h * 0.12f
        fun x(i: Int) = i * (w - pad) / (prices.size - 1)
        fun y(v: Double) = (pad + (h - 2 * pad) * (1 - (v - lo) / span)).toFloat()
        val up = prices.last() >= (entry ?: prices.first())
        val color = if (up) GREEN else RED

        entry?.let {
            val dash = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                this.color = Color.argb(90, 255, 255, 255); strokeWidth = h * 0.025f
                pathEffect = android.graphics.DashPathEffect(floatArrayOf(h * 0.08f, h * 0.08f), 0f)
            }
            c.drawLine(0f, y(it), w.toFloat(), y(it), dash)
        }
        val line = Path()
        prices.forEachIndexed { i, v -> if (i == 0) line.moveTo(x(i), y(v)) else line.lineTo(x(i), y(v)) }
        val fill = Path(line).apply { lineTo(x(prices.size - 1), h.toFloat()); lineTo(0f, h.toFloat()); close() }
        c.drawPath(fill, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(0f, 0f, 0f, h.toFloat(), Color.argb(110, Color.red(color), Color.green(color), Color.blue(color)), Color.TRANSPARENT, Shader.TileMode.CLAMP)
        })
        c.drawPath(line, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE; strokeWidth = h * 0.05f; this.color = color
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        })
        val lx = x(prices.size - 1); val ly = y(prices.last())
        if (glow) c.drawCircle(lx, ly, h * 0.16f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = Color.argb(110, Color.red(color), Color.green(color), Color.blue(color))
            maskFilter = BlurMaskFilter(h * 0.08f, BlurMaskFilter.Blur.NORMAL)
        })
        c.drawCircle(lx, ly, h * 0.075f, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = Color.WHITE })
        return bmp
    }

    /** Stop-loss -> entry -> take-profit bar with a red-to-green gradient and a glowing tracker. */
    fun targetBar(entry: Double, current: Double, tpPct: Double, slPct: Double, w: Int, h: Int, glow: Boolean, trend: Int = 0, phase: Int = 0): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val m = BagMath.progressModel(entry, current, tpPct, slPct)
        val max = BagMath.PROGRESS_MAX.toFloat()
        val r = h * 0.5f
        val barH = h * 0.34f
        val top = (h - barH) / 2
        val left = r; val right = w - r
        val entryX = left + (right - left) * m.entryPosition / max
        val x = left + (right - left) * m.progress / max
        val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(left, 0f, right, 0f, intArrayOf(RED, AMBER, GREEN), floatArrayOf(0f, m.entryPosition / max, 1f), Shader.TileMode.CLAMP)
            alpha = 90
        }
        c.drawRoundRect(RectF(left, top, right, top + barH), barH / 2, barH / 2, track)
        // Filled part from entry to the price, solid red or green.
        val col = if (current >= entry) GREEN else RED
        val a = minOf(entryX, x); val b = maxOf(entryX, x)
        if (b - a > 1f) c.drawRoundRect(RectF(a, top, b, top + barH), barH / 2, barH / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
        c.drawRect(entryX - h * 0.04f, top - h * 0.1f, entryX + h * 0.04f, top + barH + h * 0.1f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(200, 255, 255, 255) })
        // Marching chevrons ahead of the tracker: toward take-profit when rising, toward stop-loss when falling.
        if (trend != 0) {
            val dir = if (trend > 0) 1 else -1
            val chevCol = if (trend > 0) GREEN else RED
            val gap = h * 0.62f
            val size = barH * 1.15f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = h * 0.09f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            for (i in 0 until 3) {
                val cx = x + dir * (r * 0.9f + gap * (i + 0.6f))
                if (cx < left || cx > right) continue
                val lit = (phase % 3) == i
                p.color = Color.argb(if (lit) 255 else 95, Color.red(chevCol), Color.green(chevCol), Color.blue(chevCol))
                val path = Path().apply {
                    moveTo(cx - dir * size * 0.45f, h / 2f - size * 0.7f)
                    lineTo(cx + dir * size * 0.45f, h / 2f)
                    lineTo(cx - dir * size * 0.45f, h / 2f + size * 0.7f)
                }
                c.drawPath(path, p)
            }
        }
        if (glow) c.drawCircle(x, h / 2f, r * 0.95f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(120, Color.red(col), Color.green(col), Color.blue(col))
            maskFilter = BlurMaskFilter(r * 0.4f, BlurMaskFilter.Blur.NORMAL)
        })
        c.drawCircle(x, h / 2f, r * 0.55f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        c.drawCircle(x, h / 2f, r * 0.3f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
        return bmp
    }

    /** Bagsy's mood follows the bag. */
    fun bagsyFor(pnlPct: Double): Int = when {
        pnlPct >= 5.0 -> com.castlemints.livebags.R.drawable.ic_bagsy_hype
        pnlPct < -0.5 -> com.castlemints.livebags.R.drawable.ic_bagsy_sad
        else -> com.castlemints.livebags.R.drawable.ic_bagsy
    }
}
