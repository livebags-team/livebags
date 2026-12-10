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
            style = Paint.Style.STROKE; strokeWidth = h * 0.065f; this.color = color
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

    /**
     * Stop-loss -> entry -> take-profit bar: a thick dark track tinted red on the loss side and green on the
     * gain side, a bright gradient fill from entry to the price, a ringed glowing tracker and marching chevrons.
     */
    fun targetBar(entry: Double, current: Double, tpPct: Double, slPct: Double, w: Int, h: Int, glow: Boolean, trend: Int = 0, phase: Int = 0): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val m = BagMath.progressModel(entry, current, tpPct, slPct)
        val max = BagMath.PROGRESS_MAX.toFloat()
        val r = h * 0.5f
        val barH = h * 0.58f
        val top = (h - barH) / 2
        val bottom = top + barH
        val left = r; val right = w - r
        val entryX = left + (right - left) * m.entryPosition / max
        val x = left + (right - left) * m.progress / max
        val rising = current >= entry
        val col = if (rising) GREEN else RED

        // Track: dark base, then a soft red tint left of entry and a soft green tint right of it.
        val round = barH / 2
        c.drawRoundRect(RectF(left, top, right, bottom), round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF1E2532.toInt() })
        c.drawRoundRect(RectF(left, top, entryX, bottom), round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 239, 68, 68) })
        c.drawRoundRect(RectF(entryX, top, right, bottom), round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(70, 34, 197, 94) })

        // Fill from entry to the price with a bright gradient and a glow underneath.
        val a = minOf(entryX, x); val b = maxOf(entryX, x)
        if (b - a > 1f) {
            if (glow) c.drawRoundRect(RectF(a, top, b, bottom), round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.argb(150, Color.red(col), Color.green(col), Color.blue(col))
                maskFilter = BlurMaskFilter(barH * 0.6f, BlurMaskFilter.Blur.NORMAL)
            })
            val light = if (rising) 0xFF86EFAC.toInt() else 0xFFFCA5A5.toInt()
            c.drawRoundRect(RectF(a, top, b, bottom), round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = if (rising) LinearGradient(a, 0f, b, 0f, col, light, Shader.TileMode.CLAMP)
                else LinearGradient(a, 0f, b, 0f, light, col, Shader.TileMode.CLAMP)
            })
            // Glossy highlight on the upper half.
            c.drawRoundRect(RectF(a + round * 0.4f, top + barH * 0.12f, b - round * 0.4f, top + barH * 0.42f), round, round,
                Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(60, 255, 255, 255) })
        }
        // Entry marker.
        c.drawRoundRect(RectF(entryX - h * 0.05f, top - h * 0.06f, entryX + h * 0.05f, bottom + h * 0.06f), h * 0.05f, h * 0.05f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(230, 255, 255, 255) })

        // Marching chevrons ahead of the tracker: toward take-profit when rising, toward stop-loss when falling.
        if (trend != 0) {
            val dir = if (trend > 0) 1 else -1
            val chevCol = if (trend > 0) GREEN else RED
            val gap = h * 0.7f
            val size = barH * 0.9f
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = h * 0.13f; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
            for (i in 0 until 3) {
                val cx = x + dir * (r * 1.1f + gap * (i + 0.5f))
                if (cx < left || cx > right) continue
                val lit = (phase % 3) == i
                p.color = if (lit) Color.WHITE else Color.argb(150, Color.red(chevCol), Color.green(chevCol), Color.blue(chevCol))
                val path = Path().apply {
                    moveTo(cx - dir * size * 0.35f, h / 2f - size * 0.5f)
                    lineTo(cx + dir * size * 0.35f, h / 2f)
                    lineTo(cx - dir * size * 0.35f, h / 2f + size * 0.5f)
                }
                c.drawPath(path, p)
            }
        }
        // Tracker: glow, coloured ring, white core.
        if (glow) c.drawCircle(x, h / 2f, r * 1.0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, Color.red(col), Color.green(col), Color.blue(col))
            maskFilter = BlurMaskFilter(r * 0.45f, BlurMaskFilter.Blur.NORMAL)
        })
        c.drawCircle(x, h / 2f, r * 0.82f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
        c.drawCircle(x, h / 2f, r * 0.55f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        return bmp
    }

    /** Bagsy's mood follows the bag. */
    fun bagsyFor(pnlPct: Double): Int = when {
        pnlPct >= 5.0 -> com.castlemints.livebags.R.drawable.ic_bagsy_hype
        pnlPct < -0.5 -> com.castlemints.livebags.R.drawable.ic_bagsy_sad
        else -> com.castlemints.livebags.R.drawable.ic_bagsy
    }
}
