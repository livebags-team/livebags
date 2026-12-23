package com.castlemints.livebags.haptics

import android.content.Context
import android.media.AudioAttributes
import android.os.Build
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.content.edit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * The haptic ticker: a small vibration language so you can feel your bags without looking.
 *
 *  - rising  — each new +step% of PnL: a quick rise and a click
 *  - falling — each new −step% of PnL: a quick fall and a thud
 *  - near TP — three light ticks when within 1% of take-profit
 *  - near SL — two heavy thuds when within 1% of stop-loss
 *  - TP hit  — a slow rise and two clicks;  SL hit — three long thuds
 *  - readout — "Feel my bags": one tap per percent of PnL (up to 10), rising taps for profit, low thuds for loss
 *
 * Uses composed haptic primitives where the vibrator supports them, plain waveforms otherwise.
 */
object Haptics {
    enum class Cue { RISE, FALL, NEAR_TP, NEAR_SL, HIT_TP, HIT_SL }

    private const val PREFS = "haptics"
    private const val KEY_ON = "ticker_on"
    private const val KEY_STEP = "step_pct"
    private const val KEY_SOUND = "sound_on"

    /** Step sizes the user can pick for the ticker. */
    val STEP_OPTIONS = listOf(5.0, 10.0, 25.0, 50.0, 100.0)

    /** Range allowed for a custom step. */
    const val MIN_STEP = 0.1
    const val MAX_STEP = 100.0

    fun isSoundOn(context: Context): Boolean = context.getSharedPreferences(PREFS, 0).getBoolean(KEY_SOUND, false)

    fun setSoundOn(context: Context, on: Boolean) = context.getSharedPreferences(PREFS, 0).edit { putBoolean(KEY_SOUND, on) }

    /** Short tick sound on the notification stream (follows the phone's volume and silent mode). */
    private fun tone(context: Context, cue: Cue) {
        if (!isSoundOn(context)) return
        val am = context.getSystemService(android.media.AudioManager::class.java)
        if (am != null && am.ringerMode != android.media.AudioManager.RINGER_MODE_NORMAL) return
        val (t, ms) = when (cue) {
            Cue.RISE -> android.media.ToneGenerator.TONE_PROP_BEEP to 90
            Cue.FALL -> android.media.ToneGenerator.TONE_PROP_NACK to 120
            Cue.NEAR_TP -> android.media.ToneGenerator.TONE_PROP_BEEP2 to 160
            Cue.NEAR_SL -> android.media.ToneGenerator.TONE_SUP_ERROR to 200
            Cue.HIT_TP -> android.media.ToneGenerator.TONE_PROP_ACK to 300
            Cue.HIT_SL -> android.media.ToneGenerator.TONE_SUP_ERROR to 400
        }
        runCatching {
            val g = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 70)
            g.startTone(t, ms)
            android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ g.release() }, ms + 100L)
        }
    }

    fun isEnabled(context: Context): Boolean = context.getSharedPreferences(PREFS, 0).getBoolean(KEY_ON, true)

    fun setEnabled(context: Context, on: Boolean) = context.getSharedPreferences(PREFS, 0).edit { putBoolean(KEY_ON, on) }

    fun stepPct(context: Context): Double = context.getSharedPreferences(PREFS, 0).getFloat(KEY_STEP, 10f).toDouble()

    fun setStepPct(context: Context, step: Double) = context.getSharedPreferences(PREFS, 0).edit { putFloat(KEY_STEP, step.toFloat()) }

    /** Which PnL "step" a bag is on, e.g. +2.4% with a 1% step is step 2. */
    fun stepOf(pnlPct: Double, step: Double): Int = floor(pnlPct / step).toInt()

    /** "+10%", "−20%", "+2.5%": the PnL level a haptic step marks, for the card's "you felt that" line. */
    fun levelLabel(level: Double): String {
        val sign = if (level >= 0) "+" else "−"
        val a = kotlin.math.abs(level)
        val body = if (a == kotlin.math.floor(a)) a.toLong().toString() else "%.1f".format(java.util.Locale.US, a)
        return "$sign$body%"
    }

    /**
     * Decides which cue (if any) to play when a bag's PnL moves from [previousStep] to [pnlPct].
     * Pure so it can be unit tested; near-target cues win over step cues.
     */
    fun cueFor(previousStep: Int?, pnlPct: Double, tpPct: Double, slPct: Double, step: Double): Cue? {
        val now = stepOf(pnlPct, step)
        if (previousStep == null || now == previousStep) return null
        val toTp = tpPct - pnlPct
        val toSl = pnlPct + slPct
        return when {
            toTp in 0.0..1.0 -> Cue.NEAR_TP
            toSl in 0.0..1.0 -> Cue.NEAR_SL
            now > previousStep -> Cue.RISE
            else -> Cue.FALL
        }
    }

    private fun vibrator(context: Context): Vibrator? =
        if (Build.VERSION.SDK_INT >= 31) context.getSystemService(VibratorManager::class.java)?.defaultVibrator
        else @Suppress("DEPRECATION") context.getSystemService(Vibrator::class.java)

    fun play(context: Context, cue: Cue) {
        tone(context, cue)
        if (!isEnabled(context)) return
        val v = vibrator(context) ?: return
        if (!v.hasVibrator()) return
        vibrate(context, v, composed(v, cue) ?: waveform(cue))
    }

    /**
     * Zipper feel for "secure the bag" on the Live Update, timed to the zipper on the card:
     * a run of ticks that climb in strength as the teeth close, then a click where the run ends.
     *  - [ZipRun.HALF]: first of two taps, open to halfway, ends on a light click
     *  - [ZipRun.SHUT]: second of two taps, halfway to shut, ends on a firm click as the bag closes
     *  - [ZipRun.FULL]: one-tap mode, open to shut in one go, ends on a firm click as the bag closes
     * Always on (it answers a tap), but the phone's own vibration settings still apply.
     */
    enum class ZipRun(val ticks: Int, val ms: Long, val from: Float, val to: Float, val firm: Boolean) {
        HALF(6, 300L, 0.7f, 0.85f, false),
        SHUT(9, 900L, 0.8f, 1f, true),
        FULL(12, 1_300L, 0.7f, 1f, true),
    }

    fun zip(context: Context, run: ZipRun) {
        com.castlemints.livebags.diag.Diag.record(context, "zip buzz: ${run.name.lowercase()}")
        val v = vibrator(context) ?: return
        if (!v.hasVibrator()) return
        vibrate(context, v, zipEffect(v, run))
    }

    /** Pure timing of a zip run, shared by both effects: gaps before each tick (ms) and their strengths. */
    internal fun zipPlan(run: ZipRun): Pair<IntArray, FloatArray> {
        val gap = (run.ms / (run.ticks - 1).coerceAtLeast(1)).toInt()
        val gaps = IntArray(run.ticks) { if (it == 0) 0 else gap }
        val levels = FloatArray(run.ticks) { run.from + (run.to - run.from) * it / (run.ticks - 1).coerceAtLeast(1) }
        return gaps to levels
    }

    /** Length of each zipper tooth pulse (ms). Long enough to be felt through a pocket or a case. */
    internal const val TOOTH_MS = 28L

    /**
     * Built as a plain waveform at near full strength rather than haptic "tick" primitives:
     * ticks are a few ms long and feel faint on many phones (Castle felt them as weak on his Seeker).
     * Each tooth is a 28 ms pulse climbing to full power, and the bag closing is a long full-power
     * clunk (two hits for a firm close), so it is clearly felt in the hand.
     */
    internal fun zipWaveform(run: ZipRun): Pair<LongArray, IntArray> {
        val (gaps, levels) = zipPlan(run)
        val timings = ArrayList<Long>()
        val amps = ArrayList<Int>()
        gaps.indices.forEach {
            timings += (if (it == 0) 0L else (gaps[it] - TOOTH_MS).coerceAtLeast(12L)); amps += 0
            timings += TOOTH_MS; amps += (levels[it] * 255).toInt().coerceIn(1, 255)
        }
        timings += 50L; amps += 0
        if (run.firm) {
            timings += 140L; amps += 255
            timings += 60L; amps += 0
            timings += 70L; amps += 255
        } else {
            timings += 90L; amps += 255
        }
        return timings.toLongArray() to amps.toIntArray()
    }

    private fun zipEffect(v: Vibrator, run: ZipRun): VibrationEffect {
        val (timings, amps) = zipWaveform(run)
        // Without amplitude control the motor runs every pulse at full power anyway.
        return VibrationEffect.createWaveform(timings, amps, -1)
    }

    /** "Feel my bags": taps out the PnL of the lead bag. */
    fun readout(context: Context, pnlPct: Double) {
        val v = vibrator(context) ?: return
        if (!v.hasVibrator()) return
        val taps = min(10, abs(pnlPct).roundToInt().coerceAtLeast(1))
        val up = pnlPct >= 0
        val effect = if (Build.VERSION.SDK_INT >= 30 && supports(v, VibrationEffect.Composition.PRIMITIVE_CLICK, VibrationEffect.Composition.PRIMITIVE_THUD)) {
            VibrationEffect.startComposition().apply {
                addPrimitive(if (up) VibrationEffect.Composition.PRIMITIVE_QUICK_RISE else VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.8f)
                repeat(taps) { i ->
                    addPrimitive(
                        if (up) VibrationEffect.Composition.PRIMITIVE_CLICK else VibrationEffect.Composition.PRIMITIVE_THUD,
                        if (up) 0.5f + 0.05f * i else 0.9f,
                        if (i == 0) 250 else 140,
                    )
                }
            }.compose()
        } else {
            val timings = LongArray(taps * 2) { if (it % 2 == 0) 120L else if (up) 25L else 70L }
            val amps = IntArray(taps * 2) { if (it % 2 == 0) 0 else if (up) 150 else 255 }
            VibrationEffect.createWaveform(timings, amps, -1)
        }
        vibrate(context, v, effect)
    }

    private fun supports(v: Vibrator, vararg primitives: Int): Boolean =
        Build.VERSION.SDK_INT >= 30 && v.areAllPrimitivesSupported(*primitives)

    private fun composed(v: Vibrator, cue: Cue): VibrationEffect? {
        if (Build.VERSION.SDK_INT < 30) return null
        val needed = when (cue) {
            Cue.RISE -> intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, VibrationEffect.Composition.PRIMITIVE_CLICK)
            Cue.FALL -> intArrayOf(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, VibrationEffect.Composition.PRIMITIVE_THUD)
            Cue.NEAR_TP -> intArrayOf(VibrationEffect.Composition.PRIMITIVE_TICK)
            Cue.NEAR_SL -> intArrayOf(VibrationEffect.Composition.PRIMITIVE_THUD)
            Cue.HIT_TP -> intArrayOf(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, VibrationEffect.Composition.PRIMITIVE_CLICK)
            Cue.HIT_SL -> intArrayOf(VibrationEffect.Composition.PRIMITIVE_THUD)
        }
        if (!supports(v, *needed)) return null
        return VibrationEffect.startComposition().apply {
            when (cue) {
                Cue.RISE -> {
                    addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_RISE, 0.7f)
                    addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 0.8f, 40)
                }
                Cue.FALL -> {
                    addPrimitive(VibrationEffect.Composition.PRIMITIVE_QUICK_FALL, 0.7f)
                    addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 0.8f, 40)
                }
                Cue.NEAR_TP -> repeat(3) { addPrimitive(VibrationEffect.Composition.PRIMITIVE_TICK, 0.6f, if (it == 0) 0 else 80) }
                Cue.NEAR_SL -> repeat(2) { addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, if (it == 0) 0 else 160) }
                Cue.HIT_TP -> {
                    addPrimitive(VibrationEffect.Composition.PRIMITIVE_SLOW_RISE, 1f)
                    addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 60)
                    addPrimitive(VibrationEffect.Composition.PRIMITIVE_CLICK, 1f, 90)
                }
                Cue.HIT_SL -> repeat(3) { addPrimitive(VibrationEffect.Composition.PRIMITIVE_THUD, 1f, if (it == 0) 0 else 220) }
            }
        }.compose()
    }

    private fun waveform(cue: Cue): VibrationEffect {
        // [off, on, off, on, ...] in ms, with matching amplitudes.
        val (timings, amps) = when (cue) {
            Cue.RISE -> longArrayOf(0, 20, 60, 35) to intArrayOf(0, 90, 0, 200)
            Cue.FALL -> longArrayOf(0, 35, 60, 20) to intArrayOf(0, 220, 0, 90)
            Cue.NEAR_TP -> longArrayOf(0, 15, 80, 15, 80, 15) to intArrayOf(0, 120, 0, 120, 0, 120)
            Cue.NEAR_SL -> longArrayOf(0, 70, 160, 70) to intArrayOf(0, 255, 0, 255)
            Cue.HIT_TP -> longArrayOf(0, 200, 60, 30, 90, 30) to intArrayOf(0, 120, 0, 255, 0, 255)
            Cue.HIT_SL -> longArrayOf(0, 300, 220, 300, 220, 300) to intArrayOf(0, 255, 0, 255, 0, 255)
        }
        return VibrationEffect.createWaveform(timings, amps, -1)
    }

    private fun vibrate(context: Context, v: Vibrator, effect: VibrationEffect) {
        // Notification usage so ticks still play from the tracker service while the screen is off.
        if (Build.VERSION.SDK_INT >= 33) {
            v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_NOTIFICATION))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(effect, AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_EVENT).build())
        }
    }
}
