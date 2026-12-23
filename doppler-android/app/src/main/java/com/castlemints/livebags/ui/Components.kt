package com.castlemints.livebags.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.data.Candle
import com.castlemints.livebags.data.Fmt
import com.castlemints.livebags.ui.theme.LB

@Composable
fun Attribution(modifier: Modifier = Modifier, extra: String? = null) {
    Text(
        text = "Prices from Doppler pools on Base" + (extra?.let { " · $it" } ?: ""),
        style = MaterialTheme.typography.labelSmall,
        color = LB.Muted,
        modifier = modifier,
    )
}

@Composable
fun TokenLogo(url: String?, symbol: String, size: Dp = 40.dp) {
    Box(
        modifier = Modifier.size(size).clip(CircleShape).background(LB.SurfaceHi),
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol.take(1).uppercase(), color = LB.Muted, fontWeight = FontWeight.SemiBold)
        if (url != null) {
            AsyncImage(model = url, contentDescription = symbol, contentScale = ContentScale.Crop, modifier = Modifier.size(size))
        }
    }
}

/** The same stop-loss -> entry -> take-profit bar the Live Update shows, drawn in-app. */
@Composable
fun PnlBar(entry: Double, current: Double, tpPct: Double, slPct: Double, modifier: Modifier = Modifier) {
    val m = BagMath.progressModel(entry, current, tpPct, slPct)
    val max = BagMath.PROGRESS_MAX.toFloat()
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().height(22.dp)) {
            val h = 8.dp.toPx()
            val y = size.height / 2 - h / 2
            val entryX = size.width * (m.entryPosition / max)
            val gap = 2.dp.toPx()
            drawRoundRect(LB.Red, Offset(0f, y), Size(entryX - gap, h), CornerRadius(h / 2))
            drawRoundRect(LB.Green, Offset(entryX + gap, y), Size(size.width - entryX - gap, h), CornerRadius(h / 2))
            drawCircle(Color.White, radius = 3.dp.toPx(), center = Offset(entryX, size.height / 2))
            val x = size.width * (m.progress / max)
            drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(x, size.height / 2))
            drawCircle(LB.pnl(current - entry), radius = 6.dp.toPx(), center = Offset(x, size.height / 2))
        }
        Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("SL ${Fmt.usd(BagMath.stopLossPrice(entry, slPct))}", color = LB.Red, fontSize = 12.sp)
            Text("Entry ${Fmt.usd(entry)}", color = LB.Muted, fontSize = 12.sp, textAlign = TextAlign.Center)
            Text("TP ${Fmt.usd(BagMath.takeProfitPrice(entry, tpPct))}", color = LB.Green, fontSize = 12.sp)
        }
    }
}

/** Close-price line chart with optional entry / target guides. */
@Composable
fun PriceChart(
    candles: List<Candle>,
    modifier: Modifier = Modifier,
    entry: Double? = null,
    tp: Double? = null,
    sl: Double? = null,
) {
    Box(
        modifier
            .fillMaxWidth()
            .height(180.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(LB.Surface)
            .padding(12.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (candles.size < 2) {
            // Doppler pools have no candle feed here: the line draws itself from live pool prices.
            Text("The chart fills in from live Doppler pool prices", color = LB.Muted, fontSize = 13.sp)
            return@Box
        }
        val closes = candles.map { it.c }
        val guides = listOfNotNull(entry, tp, sl)
        val lo = (closes + guides).min()
        val hi = (closes + guides).max()
        val up = closes.last() >= closes.first()
        Canvas(Modifier.fillMaxWidth().height(156.dp)) {
            val span = (hi - lo).takeIf { it > 0 } ?: 1.0
            fun yOf(v: Double) = (size.height - ((v - lo) / span * size.height)).toFloat()
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
            listOf(entry to LB.Muted, tp to LB.Green, sl to LB.Red).forEach { (v, c) ->
                if (v != null) drawLine(c.copy(alpha = 0.7f), Offset(0f, yOf(v)), Offset(size.width, yOf(v)), 2f, pathEffect = dash)
            }
            val path = Path()
            closes.forEachIndexed { i, v ->
                val x = size.width * i / (closes.size - 1)
                if (i == 0) path.moveTo(x, yOf(v)) else path.lineTo(x, yOf(v))
            }
            drawPath(path, if (up) LB.Green else LB.Red, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
        }
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(LB.Surface)
            .padding(16.dp),
    ) { content() }
}

@Composable
fun Fact(label: String, value: String, valueColor: Color = LB.Text) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = LB.Muted, style = MaterialTheme.typography.bodyMedium)
        Text(value, color = valueColor, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

/** Small rounded tag, e.g. "LIQ $1.3M". */
@Composable
fun Pill(text: String, color: Color = LB.Muted) {
    Box(
        Modifier.clip(RoundedCornerShape(6.dp)).background(LB.SurfaceHi).padding(horizontal = 6.dp, vertical = 2.dp),
    ) { Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.Medium) }
}

/** ▲ 3.35% / ▼ 1.91% in green or red. */
@Composable
fun ChangeText(pct: Double?) {
    if (pct == null) {
        Text("—", color = LB.Muted, fontSize = 13.sp)
        return
    }
    RollingText(
        (if (pct >= 0) "▲ " else "▼ ") + "%.2f%%".format(java.util.Locale.US, kotlin.math.abs(pct)),
        pct,
        MaterialTheme.typography.titleSmall.copy(fontSize = 13.sp),
        LB.pnl(pct),
    )
}

/** A row of preset chips (Jumper / pump-style presets instead of typing). */
@Composable
fun ChipRow(
    options: List<Double>,
    selected: Double,
    label: (Double) -> String,
    accent: Color = LB.Gold,
    onSelect: (Double) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { v ->
            val on = v == selected
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(50))
                    .background(if (on) accent.copy(alpha = 0.22f) else LB.SurfaceHi)
                    .clickable { onSelect(v) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label(v), color = if (on) accent else LB.Text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, fontSize = 13.sp)
            }
        }
    }
}

/** A light confirm tick for taps, like the small motion details in FOMO. */
@Composable
fun rememberTap(): () -> Unit {
    val view = androidx.compose.ui.platform.LocalView.current
    return remember(view) {
        {
            val c = if (android.os.Build.VERSION.SDK_INT >= 30) android.view.HapticFeedbackConstants.CONFIRM
            else android.view.HapticFeedbackConstants.VIRTUAL_KEY
            view.performHapticFeedback(c)
        }
    }
}
