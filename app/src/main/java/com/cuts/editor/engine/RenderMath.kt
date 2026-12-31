package com.cuts.editor.engine

import com.cuts.editor.model.Adjust
import com.cuts.editor.model.ClipTiming
import com.cuts.editor.model.Filter
import com.cuts.editor.model.FitMode
import com.cuts.editor.model.Keyframe
import com.cuts.editor.model.Motion
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayAnim
import com.cuts.editor.model.OverlayLoop
import com.cuts.editor.model.TextReveal
import com.cuts.editor.model.Transform
import com.cuts.editor.model.Transition
import com.cuts.editor.model.VolumeKey
import com.cuts.editor.model.poseAt
import com.cuts.editor.model.volumeAt
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * The maths behind every frame: colour, placement and animation. Nothing in this file touches
 * Android or OpenGL, so it runs in plain JVM unit tests and is shared by preview and export.
 */

// ---------------------------------------------------------------------------------------------
// Colour

/** Affine RGB transform `out = a * rgb + b`, with `a` stored row by row. */
class ColorTransform(private val a: FloatArray, private val b: FloatArray) {

    /** Returns the transform that applies this one first and [next] second. */
    fun then(next: ColorTransform): ColorTransform {
        val outA = FloatArray(9)
        val outB = FloatArray(3)
        for (row in 0..2) {
            for (col in 0..2) {
                var sum = 0f
                for (k in 0..2) sum += next.a[row * 3 + k] * a[k * 3 + col]
                outA[row * 3 + col] = sum
            }
            var offset = next.b[row]
            for (k in 0..2) offset += next.a[row * 3 + k] * b[k]
            outB[row] = offset
        }
        return ColorTransform(outA, outB)
    }

    /** Blends between "no change" (0) and this transform (1). */
    fun mix(strength: Float): ColorTransform {
        val t = strength.coerceIn(0f, 1f)
        val id = IDENTITY
        return ColorTransform(
            FloatArray(9) { id.a[it] + (a[it] - id.a[it]) * t },
            FloatArray(3) { b[it] * t },
        )
    }

    fun apply(r: Float, g: Float, bl: Float): FloatArray = floatArrayOf(
        a[0] * r + a[1] * g + a[2] * bl + b[0],
        a[3] * r + a[4] * g + a[5] * bl + b[1],
        a[6] * r + a[7] * g + a[8] * bl + b[2],
    )

    /** Row-major 4x5 matrix (offsets in 0..255) for Android/Compose colour filters. */
    fun toColorMatrixValues(): FloatArray = floatArrayOf(
        a[0], a[1], a[2], 0f, b[0] * 255f,
        a[3], a[4], a[5], 0f, b[1] * 255f,
        a[6], a[7], a[8], 0f, b[2] * 255f,
        0f, 0f, 0f, 1f, 0f,
    )

    /** Column-major 4x4 matrix in the layout OpenGL and Media3's RgbMatrix expect. */
    fun toGlMatrix(): FloatArray = floatArrayOf(
        a[0], a[3], a[6], 0f,
        a[1], a[4], a[7], 0f,
        a[2], a[5], a[8], 0f,
        b[0], b[1], b[2], 1f,
    )

    companion object {
        val IDENTITY = ColorTransform(floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f), floatArrayOf(0f, 0f, 0f))

        private const val LR = 0.2126f
        private const val LG = 0.7152f
        private const val LB = 0.0722f

        fun gain(r: Float, g: Float, b: Float) =
            ColorTransform(floatArrayOf(r, 0f, 0f, 0f, g, 0f, 0f, 0f, b), floatArrayOf(0f, 0f, 0f))

        fun offset(v: Float) = ColorTransform(IDENTITY.a.copyOf(), floatArrayOf(v, v, v))

        /** Scales around mid-grey so highlights and shadows move apart (or together). */
        fun contrast(factor: Float): ColorTransform {
            val o = 0.5f * (1f - factor)
            return ColorTransform(floatArrayOf(factor, 0f, 0f, 0f, factor, 0f, 0f, 0f, factor), floatArrayOf(o, o, o))
        }

        /** 0 = greyscale, 1 = unchanged, above 1 = more vivid. */
        fun saturation(s: Float): ColorTransform {
            val ir = LR * (1f - s)
            val ig = LG * (1f - s)
            val ib = LB * (1f - s)
            return ColorTransform(
                floatArrayOf(ir + s, ig, ib, ir, ig + s, ib, ir, ig, ib + s),
                floatArrayOf(0f, 0f, 0f),
            )
        }

        /** Compresses the range upwards so blacks turn milky, like faded film. */
        fun lift(amount: Float): ColorTransform {
            val k = 1f - amount
            return ColorTransform(floatArrayOf(k, 0f, 0f, 0f, k, 0f, 0f, 0f, k), floatArrayOf(amount, amount, amount))
        }

        fun matrix(vararg rows: Float) = ColorTransform(rows.copyOf(), floatArrayOf(0f, 0f, 0f))
    }
}

object ColorGrade {

    fun forAdjust(adjust: Adjust): ColorTransform {
        if (adjust.isNeutral) return ColorTransform.IDENTITY
        var t = ColorTransform.IDENTITY
        if (adjust.warmth != 0f) {
            val w = adjust.warmth.coerceIn(-1f, 1f)
            t = t.then(ColorTransform.gain(1f + 0.16f * w, 1f + 0.02f * w, 1f - 0.16f * w))
        }
        if (adjust.tint != 0f) {
            val v = adjust.tint.coerceIn(-1f, 1f)
            t = t.then(ColorTransform.gain(1f + 0.07f * v, 1f - 0.12f * v, 1f + 0.07f * v))
        }
        if (adjust.saturation != 0f) t = t.then(ColorTransform.saturation(1f + adjust.saturation.coerceIn(-1f, 1f)))
        if (adjust.contrast != 0f) {
            val c = adjust.contrast.coerceIn(-1f, 1f)
            t = t.then(ColorTransform.contrast(if (c >= 0) 1f + c * 0.8f else 1f + c * 0.6f))
        }
        if (adjust.brightness != 0f) t = t.then(ColorTransform.offset(adjust.brightness.coerceIn(-1f, 1f) * 0.3f))
        if (adjust.fade > 0f) t = t.then(ColorTransform.lift(adjust.fade.coerceIn(0f, 1f) * 0.22f))
        return t
    }

    fun forFilter(filter: Filter): ColorTransform = when (filter) {
        Filter.NONE -> ColorTransform.IDENTITY
        Filter.VIVID -> ColorTransform.saturation(1.35f).then(ColorTransform.contrast(1.12f))
        Filter.WARM -> ColorTransform.gain(1.10f, 1.03f, 0.88f).then(ColorTransform.saturation(1.08f)).then(ColorTransform.offset(0.015f))
        Filter.COOL -> ColorTransform.gain(0.92f, 1.0f, 1.12f).then(ColorTransform.contrast(1.05f))
        Filter.FILM -> ColorTransform.saturation(0.85f).then(ColorTransform.contrast(1.1f))
            .then(ColorTransform.gain(1.04f, 1.0f, 0.94f)).then(ColorTransform.lift(0.05f))
        Filter.FADED -> ColorTransform.saturation(0.78f).then(ColorTransform.contrast(0.88f)).then(ColorTransform.lift(0.1f))
        Filter.MONO -> ColorTransform.saturation(0f).then(ColorTransform.contrast(1.05f))
        Filter.NOIR -> ColorTransform.saturation(0f).then(ColorTransform.contrast(1.45f)).then(ColorTransform.offset(-0.03f))
        Filter.SEPIA -> ColorTransform.matrix(
            0.393f, 0.769f, 0.189f,
            0.349f, 0.686f, 0.168f,
            0.272f, 0.534f, 0.131f,
        ).then(ColorTransform.contrast(0.95f))
        Filter.TEAL_ORANGE -> ColorTransform.matrix(
            1.10f, 0.04f, -0.14f,
            -0.03f, 1.02f, 0.01f,
            -0.10f, 0.10f, 1.00f,
        ).then(ColorTransform.contrast(1.12f)).then(ColorTransform.saturation(1.1f))
        Filter.ROSE -> ColorTransform.gain(1.08f, 0.96f, 1.02f).then(ColorTransform.saturation(0.92f)).then(ColorTransform.lift(0.05f))
        Filter.MATTE -> ColorTransform.contrast(0.82f).then(ColorTransform.saturation(0.9f)).then(ColorTransform.lift(0.08f)).then(ColorTransform.gain(1.0f, 1.01f, 1.03f))
    }

    /** Filter first, then the user's fine adjustments on top. */
    fun combined(filter: Filter, strength: Float, adjust: Adjust): ColorTransform =
        forFilter(filter).mix(strength).then(forAdjust(adjust))
}

// ---------------------------------------------------------------------------------------------
// Easing

fun smooth(t: Float): Float {
    val x = t.coerceIn(0f, 1f)
    return x * x * (3f - 2f * x)
}

private fun easeOutBounce(t: Float): Float {
    val n = 7.5625f
    val d = 2.75f
    var x = t.coerceIn(0f, 1f)
    return when {
        x < 1f / d -> n * x * x
        x < 2f / d -> { x -= 1.5f / d; n * x * x + 0.75f }
        x < 2.5f / d -> { x -= 2.25f / d; n * x * x + 0.9375f }
        else -> { x -= 2.625f / d; n * x * x + 0.984375f }
    }
}

private fun easeOutBack(t: Float): Float {
    val x = t.coerceIn(0f, 1f) - 1f
    val s = 1.70158f
    return x * x * ((s + 1f) * x + s) + 1f
}

// ---------------------------------------------------------------------------------------------
// Clip placement

/** Everything the renderer needs to know about one main-track clip at any moment. */
class ClipRender(
    val startUs: Long,
    val endUs: Long,
    val color: FloatArray,
    val transform: Transform,
    val motion: Motion,
    val inTransition: Transition,
    /** How long the incoming transition occupies at the head of this clip. */
    val inUs: Long,
    val outTransition: Transition,
    /** How long the outgoing transition occupies at the tail of this clip. */
    val outUs: Long,
    val gain: Float,
    val audioFadeInUs: Long,
    val audioFadeOutUs: Long,
    /** How see-through the clip is when it has no keyframes. */
    val opacity: Float = 1f,
    /** Keyframes, and what is needed to turn a timeline moment into the time they are set at. */
    val keys: List<Keyframe> = emptyList(),
    val volumeKeys: List<VolumeKey> = emptyList(),
    val timing: ClipTiming? = null,
    /** True for photos, whose keyframes count from when the photo appears. */
    val keysFromStart: Boolean = false,
    val muted: Boolean = false,
) {
    val durationUs: Long get() = endUs - startUs

    /** The time keyframes are set at, for the timeline moment [localUs] after the clip starts. */
    fun keyTime(localUs: Long): Long = if (keysFromStart || timing == null) localUs else timing.sourceAt(localUs)

    fun opacityAt(timeUs: Long): Float =
        if (keys.isEmpty()) opacity else (keys.poseAt(keyTime(timeUs - startUs))?.opacity ?: opacity).coerceIn(0f, 1f)

    /** Volume before the fades, [localUs] after the clip starts. */
    fun volumeAt(localUs: Long): Float = when {
        muted -> 0f
        volumeKeys.isEmpty() -> gain
        else -> volumeKeys.volumeAt(keyTime(localUs)) ?: gain
    }

    /** 0 at the cut, 1 once the incoming transition has finished. */
    fun arriving(timeUs: Long): Float =
        if (inTransition == Transition.NONE || inUs <= 0) 1f else ((timeUs - startUs).toFloat() / inUs).coerceIn(0f, 1f)

    /** 1 until the outgoing transition starts, 0 at the cut. */
    fun leaving(timeUs: Long): Float =
        if (outTransition == Transition.NONE || outUs <= 0) 1f else ((endUs - timeUs).toFloat() / outUs).coerceIn(0f, 1f)
}

/**
 * Where a clip sits on the canvas. [scaleX]/[scaleY] apply to the full-canvas quad and already
 * include the fit/fill correction; [x]/[y] are canvas NDC units; [rotation] is counter-clockwise.
 */
data class Placement(val scaleX: Float, val scaleY: Float, val x: Float, val y: Float, val rotation: Float)

/** Scale that makes a quad stretched over the whole canvas show the source at its real shape. */
fun fitScale(sourceAspect: Float, canvasAspect: Float, mode: FitMode): Pair<Float, Float> {
    val wider = sourceAspect > canvasAspect
    return when (mode) {
        FitMode.FIT -> if (wider) 1f to canvasAspect / sourceAspect else sourceAspect / canvasAspect to 1f
        FitMode.FILL -> if (wider) sourceAspect / canvasAspect to 1f else 1f to canvasAspect / sourceAspect
    }
}

fun placementAt(render: ClipRender, sourceAspect: Float, canvasAspect: Float, timeUs: Long): Placement {
    val t = render.transform
    val (fx, fy) = fitScale(sourceAspect, canvasAspect, t.mode)
    var scale = t.scale
    var x = t.x
    var y = t.y
    var rotation = t.rotation
    // Keyframes take over where the clip is; everything below is added on top of them.
    render.keys.poseAt(render.keyTime(timeUs - render.startUs))?.let {
        scale = it.scale
        x = it.x
        y = it.y
        rotation = it.rotation
    }

    // Slow, continuous movement across the whole clip.
    val progress = if (render.durationUs > 0) ((timeUs - render.startUs).toFloat() / render.durationUs).coerceIn(0f, 1f) else 0f
    when (render.motion) {
        Motion.NONE -> Unit
        Motion.ZOOM_IN -> scale *= 1f + 0.18f * progress
        Motion.ZOOM_OUT -> scale *= 1.18f - 0.18f * progress
        Motion.PAN_LEFT -> { scale *= 1.16f; x += 0.14f - 0.28f * progress }
        Motion.PAN_RIGHT -> { scale *= 1.16f; x += -0.14f + 0.28f * progress }
        Motion.PAN_UP -> { scale *= 1.16f; y += -0.14f + 0.28f * progress }
    }

    // Transitions: the clip leaves at its tail and arrives at its head.
    val leave = 1f - smooth(render.leaving(timeUs))
    if (leave > 0f) when (render.outTransition) {
        Transition.ZOOM -> scale *= 1f + 0.6f * leave
        Transition.SLIDE -> x -= 2.2f * leave
        Transition.SPIN -> { rotation += 60f * leave; scale *= 1f + 0.5f * leave }
        else -> Unit
    }
    val arrive = 1f - smooth(render.arriving(timeUs))
    if (arrive > 0f) when (render.inTransition) {
        Transition.ZOOM -> scale *= 1f + 0.6f * arrive
        Transition.SLIDE -> x += 2.2f * arrive
        Transition.SPIN -> { rotation -= 60f * arrive; scale *= 1f + 0.5f * arrive }
        else -> Unit
    }

    val sx = fx * scale * if (t.flipH) -1f else 1f
    val sy = fy * scale * if (t.flipV) -1f else 1f
    return Placement(sx, sy, x, y, rotation)
}

/** Colour and amount of the dip that hides the cut. Amount 0 means "draw the clip untouched". */
data class Dip(val white: Boolean, val amount: Float)

fun dipAt(render: ClipRender, timeUs: Long): Dip {
    var amount = 0f
    var white = false
    fun consider(transition: Transition, presence: Float) {
        val a = when (transition) {
            Transition.DIP_BLACK, Transition.DIP_WHITE -> 1f - smooth(presence)
            Transition.ZOOM, Transition.SPIN -> (1f - smooth(presence)) * 0.85f
            else -> 0f
        }
        if (a > amount) {
            amount = a
            white = transition == Transition.DIP_WHITE
        }
    }
    consider(render.inTransition, render.arriving(timeUs))
    consider(render.outTransition, render.leaving(timeUs))
    return Dip(white, amount)
}

/** Audio gain for a main-track clip or an audio clip at [localUs] from its own start. */
fun gainAt(volume: Float, fadeInUs: Long, fadeOutUs: Long, durationUs: Long, localUs: Long): Float {
    var g = volume
    if (fadeInUs > 0 && localUs < fadeInUs) g *= (localUs.toFloat() / fadeInUs).coerceIn(0f, 1f)
    if (fadeOutUs > 0 && durationUs > 0) {
        val left = durationUs - localUs
        if (left < fadeOutUs) g *= (left.toFloat() / fadeOutUs).coerceIn(0f, 1f)
    }
    return max(0f, g)
}

// ---------------------------------------------------------------------------------------------
// Overlay animation

/** Position, size and opacity of an overlay at one instant. */
data class OverlayPose(val x: Float, val y: Float, val scale: Float, val rotation: Float, val alpha: Float)

fun overlayPoseAt(overlay: Overlay, timeUs: Long): OverlayPose {
    val keyed = overlay.keys.poseAt(timeUs - overlay.startUs)
    var x = keyed?.x ?: overlay.x
    var y = keyed?.y ?: overlay.y
    var scale = keyed?.scale ?: overlay.scale
    var rotation = keyed?.rotation ?: overlay.rotation
    var alpha = keyed?.opacity ?: overlay.opacity
    val animUs = min(Overlay.ANIM_US, overlay.durationUs / 2).coerceAtLeast(1)

    fun apply(anim: OverlayAnim, presence: Float) {
        // presence: 0 = fully hidden, 1 = settled
        val p = presence.coerceIn(0f, 1f)
        when (anim) {
            OverlayAnim.NONE -> Unit
            OverlayAnim.FADE -> alpha *= smooth(p)
            OverlayAnim.POP -> { scale *= max(0.001f, easeOutBack(p)); alpha *= smooth(min(1f, p * 2f)) }
            OverlayAnim.SLIDE_UP -> { y -= 0.18f * (1f - smooth(p)); alpha *= smooth(p) }
            OverlayAnim.SLIDE_DOWN -> { y += 0.18f * (1f - smooth(p)); alpha *= smooth(p) }
            OverlayAnim.ZOOM -> { scale *= 1f + 0.8f * (1f - smooth(p)); alpha *= smooth(p) }
            OverlayAnim.SLIDE_LEFT -> { x -= 0.5f * (1f - smooth(p)); alpha *= smooth(min(1f, p * 1.5f)) }
            OverlayAnim.SLIDE_RIGHT -> { x += 0.5f * (1f - smooth(p)); alpha *= smooth(min(1f, p * 1.5f)) }
            OverlayAnim.SPIN -> { rotation += 200f * (1f - smooth(p)); scale *= 0.4f + 0.6f * smooth(p); alpha *= smooth(p) }
            OverlayAnim.BOUNCE -> { y += 0.35f * (1f - easeOutBounce(p)); alpha *= smooth(min(1f, p * 3f)) }
        }
    }

    // Movement that repeats runs on the layer's own clock, so it looks the same wherever the
    // layer is put, and the same in the export as in the preview.
    val seconds = (timeUs - overlay.startUs).coerceAtLeast(0) / 1_000_000.0
    when (overlay.loop) {
        OverlayLoop.NONE -> Unit
        OverlayLoop.PULSE -> scale *= 1f + 0.06f * sin(2 * PI * seconds / 0.9).toFloat()
        OverlayLoop.FLOAT -> y += 0.014f * sin(2 * PI * seconds / 2.4).toFloat()
        OverlayLoop.WIGGLE -> rotation += 4f * sin(2 * PI * seconds / 0.5).toFloat()
        OverlayLoop.BLINK -> alpha *= 0.6f + 0.4f * cos(2 * PI * seconds / 1.0).toFloat()
    }

    val sinceStart = timeUs - overlay.startUs
    val untilEnd = overlay.endUs - timeUs
    if (sinceStart < animUs) apply(overlay.animIn, sinceStart.toFloat() / animUs)
    if (untilEnd < animUs) apply(overlay.animOut, untilEnd.toFloat() / animUs)
    return OverlayPose(x, y, scale, rotation, alpha.coerceIn(0f, 1f))
}

// ---------------------------------------------------------------------------------------------
// Text that arrives a piece at a time

private const val WORD_US = 220_000L
private const val LETTER_US = 45_000L

/** How many pieces (words or letters) [text] arrives in. */
fun revealUnits(text: String, reveal: TextReveal): Int = when (reveal) {
    TextReveal.ALL -> 1
    TextReveal.WORDS -> text.split(Regex("\\s+")).count { it.isNotEmpty() }
    TextReveal.LETTERS -> text.count { !it.isWhitespace() }
}.coerceAtLeast(1)

/**
 * How many of [units] pieces are showing [sinceStartUs] after the text appears. The first is
 * there from the start. However long the text, it is all there by six tenths of the way
 * through, so there is time to read it.
 */
fun revealedUnits(units: Int, reveal: TextReveal, sinceStartUs: Long, durationUs: Long): Int {
    if (reveal == TextReveal.ALL || units <= 1) return units
    val natural = if (reveal == TextReveal.WORDS) WORD_US else LETTER_US
    val each = min(natural, max(1L, durationUs * 6 / 10 / units))
    return (sinceStartUs.coerceAtLeast(0) / each + 1).coerceIn(1, units.toLong()).toInt()
}

/** Where in [text] the first [shown] pieces end: everything before that index is visible. */
fun revealEnd(text: String, reveal: TextReveal, shown: Int): Int {
    if (reveal == TextReveal.ALL) return text.length
    var seen = 0
    var inWord = false
    for ((i, c) in text.withIndex()) {
        val blank = c.isWhitespace()
        when (reveal) {
            TextReveal.LETTERS -> if (!blank) {
                seen++
                if (seen == shown) return i + 1
            }
            else -> {
                if (blank && inWord && seen == shown) return i
                if (!blank && !inWord) seen++
                inWord = !blank
            }
        }
    }
    return text.length
}
