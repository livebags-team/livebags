package com.castlemints.livebags.ui

import android.os.Build
import android.view.HapticFeedbackConstants
import android.view.SoundEffectConstants
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.castlemints.livebags.data.BagMath
import com.castlemints.livebags.live.NotificationArt
import com.castlemints.livebags.ui.theme.LB
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

// ---------------------------------------------------------------- Rolling numbers

/**
 * A number that rolls like an odometer instead of jumping: each changed character slides up when
 * the value rises and down when it falls. Characters are keyed from the right so the units digit
 * stays the units digit when the number gets longer. TalkBack reads the whole value at once.
 */
@Composable
fun RollingText(text: String, value: Double, style: TextStyle, color: Color, modifier: Modifier = Modifier) {
    var last by remember { mutableDoubleStateOf(value) }
    val rising = value >= last
    SideEffect { last = value }
    val tint by animateColorAsState(color, tween(400), label = "rollColor")
    Row(modifier.clearAndSetSemantics { contentDescription = text }) {
        val n = text.length
        for (i in 0 until n) {
            key(n - i) {
                AnimatedContent(
                    targetState = text[i],
                    transitionSpec = {
                        val dir = if (rising) 1 else -1
                        (slideInVertically(tween(280, easing = FastOutSlowInEasing)) { it * dir } + fadeIn(tween(220))) togetherWith
                            (slideOutVertically(tween(280, easing = FastOutSlowInEasing)) { -it * dir } + fadeOut(tween(180))) using
                            SizeTransform(clip = true)
                    },
                    label = "digit",
                ) { c -> Text(c.toString(), style = style, color = tint) }
            }
        }
    }
}

// ---------------------------------------------------------------- Skeletons

@Composable
private fun pulseAlpha(): Float {
    val t = rememberInfiniteTransition(label = "skeleton")
    val a by t.animateFloat(0.5f, 1f, infiniteRepeatable(tween(850, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "skeletonAlpha")
    return a
}

/** A soft placeholder block in the shape of what's coming, so a screen is never blank while it loads. */
@Composable
fun SkeletonBox(modifier: Modifier, shape: Shape = RoundedCornerShape(8.dp)) {
    val a = pulseAlpha()
    Box(modifier.graphicsLayer { alpha = a }.clip(shape).background(LB.Skeleton))
}

/** Placeholder for a token or holding row: logo, two lines, value on the right. */
@Composable
fun SkeletonRow(modifier: Modifier = Modifier) {
    Row(modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        SkeletonBox(Modifier.size(44.dp), CircleShape)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            SkeletonBox(Modifier.width(72.dp).height(14.dp))
            Spacer(Modifier.height(8.dp))
            SkeletonBox(Modifier.width(140.dp).height(11.dp))
        }
        Column(horizontalAlignment = Alignment.End) {
            SkeletonBox(Modifier.width(68.dp).height(14.dp))
            Spacer(Modifier.height(8.dp))
            SkeletonBox(Modifier.width(44.dp).height(11.dp))
        }
    }
}

// ---------------------------------------------------------------- Living Bagsy

/**
 * Bagsy as a picture of the position: he swells as the bag fills toward take-profit and sags
 * toward stop-loss, with a slow breath so he reads as alive. Same scale rule as the Live Update.
 */
@Composable
fun LiveBagsy(pnlPct: Double, fullness: Float, size: Dp, modifier: Modifier = Modifier) {
    val (tx, ty) = BagMath.bagScale(fullness)
    val sx by animateFloatAsState(tx, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "bagX")
    val sy by animateFloatAsState(ty, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow), label = "bagY")
    val breath by rememberInfiniteTransition(label = "breath")
        .animateFloat(1f, 1.018f, infiniteRepeatable(tween(1700, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breathScale")
    Image(
        painter = painterResource(NotificationArt.bagsyFor(pnlPct)),
        contentDescription = null,
        modifier = modifier
            .size(width = size, height = size * 62f / 56f)
            .graphicsLayer {
                scaleX = sx * breath
                scaleY = sy * breath
                transformOrigin = TransformOrigin(0.5f, 1f)
            },
    )
}

// ---------------------------------------------------------------- Hold to zip

private const val ZIP_TICKS = 14
private const val HOLD_MS = 1_000f
private const val RELEASE_MS = 260f

/**
 * Press and hold to close: a zipper runs along the track under your thumb with a light tick every
 * few teeth, and it shuts with a click. Let go early and it slides back open; nothing happens.
 * Timing follows the clock, not the animation scale, so the hold is the same length for everyone.
 * TalkBack users get a regular double-tap action.
 */
@Composable
fun HoldToZip(label: String, onZipped: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableFloatStateOf(0f) }
    var holding by remember { mutableStateOf(false) }
    var done by remember { mutableStateOf(false) }
    val zipped by rememberUpdatedState(onZipped)
    val tick = if (Build.VERSION.SDK_INT >= 34) HapticFeedbackConstants.SEGMENT_FREQUENT_TICK else HapticFeedbackConstants.CLOCK_TICK
    val shut = if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS

    fun finish() {
        if (done) return
        done = true
        holding = false
        progress = 1f
        view.playSoundEffect(SoundEffectConstants.CLICK)
        view.performHapticFeedback(shut)
        zipped()
    }

    val gesture = Modifier.pointerInput(enabled, done) {
        if (!enabled || done) return@pointerInput
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false)
            holding = true
            val run: Job = scope.launch {
                val from = progress
                val start = withFrameNanos { it }
                var lastTick = (from * ZIP_TICKS).toInt()
                while (isActive) {
                    val now = withFrameNanos { it }
                    val p = (from + (now - start) / 1_000_000f / HOLD_MS).coerceAtMost(1f)
                    progress = p
                    val t = (p * ZIP_TICKS).toInt()
                    if (t > lastTick) {
                        lastTick = t
                        view.performHapticFeedback(tick)
                    }
                    if (p >= 1f) {
                        finish()
                        break
                    }
                }
            }
            waitForUpOrCancellation()
            holding = false
            if (!done) {
                run.cancel()
                scope.launch {
                    // Let go early: the zipper slides back open.
                    val from = progress
                    val start = withFrameNanos { it }
                    while (isActive && !holding) {
                        val now = withFrameNanos { it }
                        val t = ((now - start) / 1_000_000f / RELEASE_MS).coerceAtMost(1f)
                        progress = from * (1f - t) * (1f - t)
                        if (t >= 1f) break
                    }
                }
            }
        }
    }

    ZipTrack(
        progress = progress,
        label = when {
            done -> "Zipped"
            holding -> "Keep holding…"
            else -> label
        },
        enabled = enabled,
        modifier = modifier
            .then(gesture)
            .semantics {
                contentDescription = label
                role = Role.Button
                onClick(label) {
                    if (enabled && !done) finish()
                    true
                }
            },
    )
}

/** The look of [HoldToZip] at a given progress, split out so it can be previewed at set states. */
@Composable
fun ZipTrack(progress: Float, label: String, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .fillMaxWidth()
            .height(60.dp)
            .clip(RoundedCornerShape(50))
            .background(LB.SurfaceHi)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxWidth().height(60.dp)) {
            val cy = size.height / 2
            val pad = 6.dp.toPx()
            val pullW = 20.dp.toPx()
            val pullH = size.height - pad * 2
            val minX = pad + pullW
            val edge = minX + (size.width - pad - minX) * progress.coerceIn(0f, 1f)
            // Open teeth along the whole track so it reads as a zipper before you touch it.
            val step = 9.dp.toPx()
            val tw = 3.dp.toPx()
            val th = 7.dp.toPx()
            var x = minX + 8.dp.toPx()
            var top = true
            while (x < size.width - pad - 6.dp.toPx()) {
                val closed = x < edge
                val y = if (closed) cy - th / 2 else if (top) cy - th - 3.dp.toPx() else cy + 3.dp.toPx()
                if (!closed) drawRoundRect(LB.Line, Offset(x, y), Size(tw, th), CornerRadius(tw / 2))
                x += step
                top = !top
            }
            // The closed part: gold, with its teeth meshed down the middle.
            if (progress > 0f) {
                drawRoundRect(LB.Gold, Offset(pad, pad), Size(edge - pad, size.height - pad * 2), CornerRadius(size.height / 2))
                var tx = minX + 8.dp.toPx()
                while (tx < edge - 4.dp.toPx()) {
                    drawRoundRect(LB.OnGold.copy(alpha = 0.28f), Offset(tx, cy - th / 2), Size(tw, th), CornerRadius(tw / 2))
                    tx += step / 2
                }
            }
            // The pull tab rides the edge of the zip.
            val px = (edge - pullW).coerceAtLeast(pad)
            drawRoundRect(Color.White, Offset(px, pad), Size(pullW, pullH), CornerRadius(pullW / 2))
            drawRoundRect(LB.OnGold.copy(alpha = 0.35f), Offset(px + pullW / 2 - 1.5.dp.toPx(), cy - 8.dp.toPx()), Size(3.dp.toPx(), 16.dp.toPx()), CornerRadius(1.5.dp.toPx()))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = if (progress > 0.55f) LB.OnGold else LB.Text,
            modifier = Modifier.padding(horizontal = 40.dp),
        )
    }
}

// ---------------------------------------------------------------- Debug gallery (CI screenshots)

/** Fixed states of the new pieces, so CI can capture what a flat test market or a quick hold won't show. */
@Composable
fun PolishGallery(onBack: () -> Unit) {
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
    ) {
        item { Text("Bagsy follows the bag", style = MaterialTheme.typography.titleLarge) }
        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Bottom) {
                listOf(-1f to "At SL", -0.5f to "Down", 0f to "Entry", 0.5f to "Up", 1f to "At TP").forEach { (f, l) ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        LiveBagsy(pnlPct = f * 10.0, fullness = f, size = 52.dp)
                        Text(l, style = MaterialTheme.typography.labelMedium, color = LB.Muted)
                    }
                }
            }
        }
        item { Text("Hold to zip", style = MaterialTheme.typography.titleLarge) }
        item { ZipTrack(0f, "Hold to zip & close") }
        item { ZipTrack(0.45f, "Keep holding…") }
        item { ZipTrack(1f, "Zipped") }
        item { Text("Type", style = MaterialTheme.typography.titleLarge) }
        item {
            Column {
                Text("+\$12.48", style = MaterialTheme.typography.displayLarge, color = LB.Green)
                Text("−4.20%", style = MaterialTheme.typography.headlineLarge, color = LB.Red)
                Text("Section title", style = MaterialTheme.typography.titleMedium)
                Text("Body text reads at regular weight.", style = MaterialTheme.typography.bodyMedium, color = LB.Muted)
                Text("LABEL", style = MaterialTheme.typography.labelMedium, color = LB.Muted)
            }
        }
        item { Text("Loading", style = MaterialTheme.typography.titleLarge) }
        item { SkeletonRow() }
        item { SkeletonRow() }
        item {
            androidx.compose.material3.Button(onClick = onBack, shape = RoundedCornerShape(50), modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text("Gold is the only accent")
            }
        }
    }
}
