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
    /**
     * Motion inputs for one frame of the bar.
     * [frame] advances ~2x per second; [energy] 0..1 is how fast the price is moving;
     * [burstAge] counts frames since a 25/50/75% milestone was crossed (-1 = none); [rider] is Bagsy as the tracker.
     */
    data class Motion(
        val frame: Int = 0,
        val trend: Int = 0,
        val energy: Float = 0f,
        val burstAge: Int = -1,
        val rider: Bitmap? = null,
        val reduceMotion: Boolean = false,
    )

    fun targetBar(entry: Double, current: Double, tpPct: Double, slPct: Double, w: Int, h: Int, glow: Boolean, trend: Int = 0, phase: Int = 0): Bitmap =
        targetBar(entry, current, tpPct, slPct, w, h, Motion(frame = phase, trend = trend))

    fun targetBar(entry: Double, current: Double, tpPct: Double, slPct: Double, w: Int, h: Int, mo: Motion): Bitmap {
        val glow = mo.frame % 2 == 0
        val trend = if (mo.reduceMotion) 0 else mo.trend
        val phase = mo.frame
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

        // Idle "breathing": even when the price is flat, a soft light sweeps along the track every ~4 s
        // so the card never looks frozen (Duolingo's "every animation has a beat").
        val idle = trend == 0 && !mo.reduceMotion
        if (!mo.reduceMotion) {
            val span = right - left
            val band = span * 0.22f
            val period = if (idle) 8 else 12
            val cx = left - band + (span + 2 * band) * ((phase % period) / period.toFloat())
            val clip = Path().apply { addRoundRect(RectF(left, top, right, bottom), round, round, Path.Direction.CW) }
            c.save(); c.clipPath(clip)
            c.drawRect(cx - band, top, cx + band, bottom, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(cx - band, 0f, cx + band, 0f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(if (idle) 110 else 60, 255, 255, 255), Color.TRANSPARENT), null, Shader.TileMode.CLAMP)
            })
            c.restore()
        }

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
            // Material 3 Expressive-style wave flowing through the fill. Its height follows how fast the price moves.
            if (!mo.reduceMotion) {
                val amp = barH * (0.08f + 0.22f * mo.energy.coerceIn(0f, 1f))
                val wl = barH * 2.2f
                val shift = (phase % 8) / 8f * wl * (if (rising) 1 else -1)
                val wave = Path()
                var px = a
                wave.moveTo(px, h / 2f)
                while (px <= b) {
                    val y = h / 2f + amp * kotlin.math.sin(((px - a + shift) / wl) * 2 * Math.PI).toFloat()
                    wave.lineTo(px, y); px += 2f
                }
                c.save()
                c.clipRect(a + round * 0.3f, top, b - round * 0.3f, bottom)
                c.drawPath(wave, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE; strokeWidth = barH * 0.16f; strokeCap = Paint.Cap.ROUND
                    color = Color.argb(150, 255, 255, 255)
                })
                c.restore()
            }
        }
        // Almost there: gold sparkles twinkle at the take-profit end; a red heartbeat pulses at the stop-loss end.
        val share = BagMath.towardTarget(entry, current, tpPct, slPct)
        if (!mo.reduceMotion && share.second >= 80) {
            if (share.first) {
                val gold = 0xFFFACC15.toInt()
                for (i in 0 until 3) {
                    val on = (phase + i) % 3 == 0
                    val sx = right - r * (1.6f + i * 1.3f); val sy = h * (if (i % 2 == 0) 0.2f else 0.8f)
                    sparkle(c, sx, sy, h * (if (on) 0.24f else 0.13f), Color.argb(if (on) 255 else 120, 250, 204, 21))
                }
                c.drawRoundRect(RectF(right - r * 0.6f, top, right, bottom), round, round, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = gold })
            } else {
                val beat = if (phase % 2 == 0) 1f else 0.55f
                c.drawCircle(left, h / 2f, r * beat, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.argb((160 * beat).toInt(), 239, 68, 68)
                    maskFilter = BlurMaskFilter(r * 0.5f, BlurMaskFilter.Blur.NORMAL)
                })
            }
        }
        // Comet trail behind the tracker, opposite to the direction of travel.
        if (trend != 0) {
            val back = if (trend > 0) -1 else 1
            val tc = if (trend > 0) GREEN else RED
            for (i in 1..5) {
                val tx = x + back * r * 0.55f * i
                if (tx < left || tx > right) continue
                val alpha = (170 - i * 30).coerceAtLeast(20)
                c.drawCircle(tx, h / 2f, barH * (0.42f - i * 0.06f), Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(alpha, Color.red(tc), Color.green(tc), Color.blue(tc)) })
            }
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
        // Idle sonar: rings ripple out from the tracker while it waits for the next move.
        if (idle) {
            val step = phase % 4
            val rr = r * (0.9f + 0.28f * step)
            c.drawCircle(x, h / 2f, rr, Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE; strokeWidth = h * 0.06f
                color = Color.argb(200 - step * 45, Color.red(col), Color.green(col), Color.blue(col))
            })
        }
        // Tracker: glow, coloured ring, white core.
        if (glow) c.drawCircle(x, h / 2f, r * 1.0f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(140, Color.red(col), Color.green(col), Color.blue(col))
            maskFilter = BlurMaskFilter(r * 0.45f, BlurMaskFilter.Blur.NORMAL)
        })
        val rider = mo.rider
        if (rider != null) {
            // Bagsy rides the bar like a courier on a delivery map, with a little hop every other frame.
            val hop = when {
                mo.reduceMotion -> 0f
                trend == 0 -> if (phase % 4 == 0) -h * 0.05f else 0f // gentle bob while waiting
                else -> if (phase % 2 == 0) -h * 0.08f else 0f
            }
            val rh = h * 1.0f
            val rw = rh * rider.width / rider.height
            c.drawBitmap(rider, null, RectF(x - rw / 2, (h - rh) / 2 + hop, x + rw / 2, (h + rh) / 2 + hop), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            val breathe = if (idle && phase % 2 == 0) 1.1f else 1f
            c.drawCircle(x, h / 2f, r * 0.82f * breathe, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = col })
            c.drawCircle(x, h / 2f, r * 0.55f * breathe, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        }
        // Milestone burst (25/50/75% of the way): confetti flies out from the tracker for a few frames.
        if (!mo.reduceMotion && mo.burstAge in 0..5) {
            val t = (mo.burstAge + 1) / 6f
            val colors = intArrayOf(0xFFFACC15.toInt(), GREEN, 0xFF9945FF.toInt(), Color.WHITE, 0xFF38BDF8.toInt(), 0xFFF472B6.toInt())
            for (i in 0 until 14) {
                val ang = (i / 14f) * 2 * Math.PI + i * 0.3
                val dist = h * (0.6f + 2.6f * t)
                val px = x + (kotlin.math.cos(ang) * dist).toFloat()
                val py = h / 2f + (kotlin.math.sin(ang) * dist * 0.5f).toFloat()
                if (px < 0 || px > w) continue
                val a = (255 * (1 - t)).toInt().coerceIn(0, 255)
                val cc = colors[i % colors.size]
                if (i % 2 == 0) sparkle(c, px, py, h * 0.26f * (1 - t * 0.4f), Color.argb(a, Color.red(cc), Color.green(cc), Color.blue(cc)))
                else c.drawCircle(px, py, h * 0.1f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.argb(a, Color.red(cc), Color.green(cc), Color.blue(cc)) })
            }
        }
        return bmp
    }

    /** Four-pointed star. */
    private fun sparkle(c: Canvas, cx: Float, cy: Float, s: Float, color: Int) {
        val p = Path().apply {
            moveTo(cx, cy - s); quadTo(cx, cy, cx + s, cy); quadTo(cx, cy, cx, cy + s); quadTo(cx, cy, cx - s, cy); quadTo(cx, cy, cx, cy - s); close()
        }
        c.drawPath(p, Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color })
    }

    private val riders = mutableMapOf<Int, Bitmap>()

    /** Bagsy (in the current mood) rendered once per mood for riding the bar. */
    fun rider(context: android.content.Context, pnlPct: Double, heightPx: Int): Bitmap? {
        val res = bagsyFor(pnlPct)
        return riders.getOrPut(res * 31 + heightPx) {
            val d = androidx.core.content.ContextCompat.getDrawable(context, res) ?: return null
            val wpx = (heightPx * d.intrinsicWidth.toFloat() / d.intrinsicHeight).toInt().coerceAtLeast(1)
            val b = Bitmap.createBitmap(wpx, heightPx, Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, wpx, heightPx); d.draw(Canvas(b)); b
        }
    }

    /**
     * Bagsy with a zipper across his top. [zip] 0 = wide open with coins peeking out, 0.5 = half zipped,
     * 1 = zipped shut (coins inside). [sparkle] adds the "bag secured" twinkle and a wink.
     */
    fun zipBagsy(context: android.content.Context, pnlPct: Double, zip: Float, sparkle: Boolean, sizePx: Int, fullness: Float = 0f): Bitmap {
        val d = androidx.core.content.ContextCompat.getDrawable(context, bagsyFor(pnlPct))!!
        val w = sizePx
        val h = (sizePx * 62f / 56f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        // The bag reflects the position: it swells toward take-profit and sags toward stop-loss.
        val (sx, sy) = com.castlemints.livebags.data.BagMath.bagScale(fullness)
        c.save()
        c.scale(sx, sy, w / 2f, h.toFloat())
        d.setBounds(0, 0, w, h); d.draw(c)
        val s = w / 56f // artwork units → pixels
        val l = 10.5f * s; val r = 45.5f * s; val y = 22.5f * s
        val gold = 0xFFFACC15.toInt(); val goldDark = 0xFFCA8A04.toInt()
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // Coins peek out of the open part of the bag; they sink as the zipper closes.
        if (zip < 0.99f) {
            val sink = zip * 6f * s
            val coins = floatArrayOf(0.42f, 0.62f, 0.82f)
            coins.forEachIndexed { i, f ->
                val cx = l + (r - l) * f
                if (cx < l + (r - l) * zip + 3 * s) return@forEachIndexed // already zipped over
                val cy = y - (4.2f + (i % 2) * 2f) * s + sink
                p.color = goldDark; c.drawCircle(cx, cy + 0.7f * s, 4.9f * s, p)
                p.color = gold; c.drawCircle(cx, cy, 4.6f * s, p)
                p.color = Color.argb(160, 255, 255, 255); c.drawCircle(cx - 1.5f * s, cy - 1.5f * s, 1.3f * s, p)
            }
        }
        // The open mouth: a dark slot across the top of the bag.
        val zx = l + (r - l) * zip
        if (zip < 0.99f) {
            p.color = 0xFF2A1450.toInt()
            c.drawRoundRect(RectF(zx, y - 2.6f * s, r, y + 2.6f * s), 2.6f * s, 2.6f * s, p)
        }
        // Zipper teeth from the left edge to the slider.
        if (zip > 0.01f) {
            p.color = 0xFFE9D5FF.toInt()
            c.drawRoundRect(RectF(l, y - 1.8f * s, zx, y + 1.8f * s), 1.8f * s, 1.8f * s, p)
            p.color = 0xFF6D28D9.toInt(); p.strokeWidth = 0.9f * s
            var tx = l + 1.5f * s
            while (tx < zx - 1f * s) { c.drawLine(tx, y - 1.8f * s, tx, y + 1.8f * s, p); tx += 2.4f * s }
        }
        // Slider with a pull tab hanging off it.
        p.color = 0xFFD1D5DB.toInt()
        c.drawRoundRect(RectF(zx - 3.2f * s, y - 3.2f * s, zx + 3.2f * s, y + 3.2f * s), 1.3f * s, 1.3f * s, p)
        p.color = 0xFF9CA3AF.toInt()
        c.drawRoundRect(RectF(zx - 1.5f * s, y + 2.8f * s, zx + 1.5f * s, y + 9f * s), 1.3f * s, 1.3f * s, p)
        if (sparkle) {
            // Wink: cover the right eye and draw a happy closed-eye arc.
            p.color = 0xFF9945FF.toInt(); c.drawCircle(37f * s, 32f * s, 4.6f * s, p)
            p.color = Color.WHITE; p.style = Paint.Style.STROKE; p.strokeWidth = 1.6f * s; p.strokeCap = Paint.Cap.ROUND
            c.drawArc(RectF(33.5f * s, 29.5f * s, 40.5f * s, 34.5f * s), 200f, 140f, false, p)
            p.style = Paint.Style.FILL
            sparkle(c, 50f * s, 12f * s, 5f * s, gold)
            sparkle(c, 6f * s, 16f * s, 3.4f * s, Color.WHITE)
        }
        c.restore()
        return bmp
    }

    /** Bagsy's mood follows the bag. */
    fun bagsyFor(pnlPct: Double): Int = when {
        pnlPct >= 5.0 -> com.castlemints.livebags.R.drawable.ic_bagsy_hype
        pnlPct < -0.5 -> com.castlemints.livebags.R.drawable.ic_bagsy_sad
        else -> com.castlemints.livebags.R.drawable.ic_bagsy
    }
}
