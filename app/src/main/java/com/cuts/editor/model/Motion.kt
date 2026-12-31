package com.cuts.editor.model

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Movement over time: keyframes, volume points and speed curves.
 *
 * Everything a clip does over time is pinned to the footage, not to the timeline. A keyframe on
 * a video clip says "at this moment of the file, the picture is here". Trimming, splitting,
 * cutting pauses and changing speed therefore never move a keyframe off the picture it was set
 * on, and never change how the part that is left looks. Photos have no time of their own, so
 * their keyframes count from the moment the photo appears, as layers' keyframes do.
 */

// ---------------------------------------------------------------------------------------------
// Keyframes

/** How a value travels from one keyframe to the next. */
@Serializable
enum class Ease(val label: String) {
    SMOOTH("Smooth"),
    LINEAR("Even"),
    /** Stays put, then jumps: a cut in the movement. */
    HOLD("Jump"),
}

/** Where something is, how big, how turned and how see-through, at one instant. */
data class Pose(val x: Float, val y: Float, val scale: Float, val rotation: Float, val opacity: Float)

@Serializable
data class Keyframe(
    /** Clips: a time in the source file. Photos and layers: time since they appeared. */
    val atUs: Long,
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    /** How the values travel from this keyframe to the next one. */
    val ease: Ease = Ease.SMOOTH,
) {
    val pose: Pose get() = Pose(x, y, scale, rotation, opacity)
}

/** Two keyframes closer together than this are the same keyframe. */
const val KEY_SNAP_US = 60_000L
const val MAX_KEYS = 64

private fun eased(ease: Ease, p: Float): Float = when (ease) {
    Ease.LINEAR -> p
    Ease.SMOOTH -> p * p * (3f - 2f * p)
    Ease.HOLD -> 0f
}

/** The pose at [atUs]; null if there are no keyframes. Before the first and after the last, they hold. */
fun List<Keyframe>.poseAt(atUs: Long): Pose? {
    if (isEmpty()) return null
    if (atUs <= first().atUs) return first().pose
    if (atUs >= last().atUs) return last().pose
    var i = 0
    while (i < size - 2 && this[i + 1].atUs <= atUs) i++
    val a = this[i]
    val b = this[i + 1]
    val span = (b.atUs - a.atUs).coerceAtLeast(1)
    val p = eased(a.ease, ((atUs - a.atUs).toFloat() / span).coerceIn(0f, 1f))
    // Zoom is felt as a ratio, so it travels evenly in ratio, not in size.
    val scale = if (a.scale > 0f && b.scale > 0f) (a.scale * exp(ln(b.scale / a.scale) * p)) else a.scale + (b.scale - a.scale) * p
    return Pose(
        a.x + (b.x - a.x) * p,
        a.y + (b.y - a.y) * p,
        scale,
        a.rotation + (b.rotation - a.rotation) * p,
        a.opacity + (b.opacity - a.opacity) * p,
    )
}

fun List<Keyframe>.keyNear(atUs: Long, toleranceUs: Long = KEY_SNAP_US): Keyframe? =
    filter { abs(it.atUs - atUs) <= toleranceUs }.minByOrNull { abs(it.atUs - atUs) }

/** With [key] added, taking the place of any keyframe at the same instant. */
fun List<Keyframe>.withKey(key: Keyframe): List<Keyframe> =
    (filterNot { it.atUs == key.atUs } + key).sortedBy { it.atUs }.takeLast(MAX_KEYS)

fun List<Keyframe>.shifted(byUs: Long): List<Keyframe> = if (byUs == 0L || isEmpty()) this else map { it.copy(atUs = it.atUs + byUs) }

/**
 * The keyframes that matter between [fromUs] and [toUs]: those inside, and the nearest one on
 * each side, which the movement at the edges is still travelling from or towards.
 */
fun List<Keyframe>.around(fromUs: Long, toUs: Long): List<Keyframe> {
    if (isEmpty()) return this
    val before = lastOrNull { it.atUs < fromUs }
    val after = firstOrNull { it.atUs > toUs }
    return listOfNotNull(before) + filter { it.atUs in fromUs..toUs } + listOfNotNull(after)
}

private fun Pose.keyAt(atUs: Long, ease: Ease) = Keyframe(atUs, x, y, scale, rotation, opacity, ease)

/** Sets the pose at [atUs] on a list that already has keyframes: on the keyframe there, or a new one. */
private fun List<Keyframe>.posed(atUs: Long, pose: Pose): List<Keyframe> {
    val near = keyNear(atUs)
    if (near != null) return map { if (it === near) pose.keyAt(near.atUs, near.ease) else it }
    val ease = lastOrNull { it.atUs < atUs }?.ease ?: Ease.SMOOTH
    return withKey(pose.keyAt(atUs, ease))
}

private fun Pose.forClip() = copy(
    x = x.coerceIn(-2f, 2f), y = y.coerceIn(-2f, 2f), scale = scale.coerceIn(0.1f, 8f), opacity = opacity.coerceIn(0f, 1f),
)

private fun Pose.forLayer() = copy(
    x = x.coerceIn(-1.3f, 1.3f), y = y.coerceIn(-1.3f, 1.3f), scale = scale.coerceIn(0.1f, 8f), opacity = opacity.coerceIn(0f, 1f),
)

// Clips

/** The key time for the moment [localUs] after the clip starts on the timeline. */
fun Clip.keyTimeAt(localUs: Long): Long = if (isImage) localUs.coerceIn(0, durationUs) else timing.sourceAt(localUs)

/** Where on the timeline, counted from the clip's start, the key time [atUs] falls; null if it is trimmed away. */
fun Clip.localOfKey(atUs: Long): Long? = when {
    isImage -> atUs.takeIf { it in 0..durationUs }
    atUs < trimStartUs || atUs > trimEndUs -> null
    else -> timing.localAt(atUs)
}

val Clip.restingPose: Pose get() = Pose(transform.x, transform.y, transform.scale, transform.rotation, opacity)

fun Clip.poseAt(keyTimeUs: Long): Pose = keys.poseAt(keyTimeUs) ?: restingPose

private fun Clip.resting(pose: Pose): Clip =
    copy(transform = transform.copy(x = pose.x, y = pose.y, scale = pose.scale, rotation = pose.rotation), opacity = pose.opacity)

/**
 * Puts the clip in [pose] at [keyTimeUs]. A clip without keyframes simply takes the pose. One
 * with keyframes gets it on the keyframe at that moment, or on a new one.
 */
fun Clip.withPose(keyTimeUs: Long, pose: Pose): Clip {
    val p = pose.forClip()
    return if (keys.isEmpty()) resting(p) else copy(keys = keys.posed(keyTimeUs, p))
}

/** Adds a keyframe at [keyTimeUs] holding whatever pose the clip has there. */
fun Clip.withKeyAt(keyTimeUs: Long): Clip {
    if (keys.keyNear(keyTimeUs) != null) return this
    val ease = keys.lastOrNull { it.atUs < keyTimeUs }?.ease ?: Ease.SMOOTH
    return copy(keys = keys.withKey(poseAt(keyTimeUs).keyAt(keyTimeUs, ease)))
}

/** Removes the keyframe at [keyTimeUs]. Removing the last one leaves the clip where that one had it. */
fun Clip.withoutKeyAt(keyTimeUs: Long): Clip {
    val near = keys.keyNear(keyTimeUs) ?: return this
    val left = keys.filterNot { it === near }
    return if (left.isEmpty()) resting(near.pose).copy(keys = emptyList()) else copy(keys = left)
}

/** Drops every keyframe, leaving the clip as it looks at [keyTimeUs]. */
fun Clip.withoutKeys(keyTimeUs: Long): Clip = if (keys.isEmpty()) this else resting(poseAt(keyTimeUs)).copy(keys = emptyList())

fun Clip.withKeyEase(keyTimeUs: Long, ease: Ease): Clip {
    val near = keys.keyNear(keyTimeUs) ?: return this
    return copy(keys = keys.map { if (it === near) it.copy(ease = ease) else it })
}

// Layers

val Overlay.restingPose: Pose get() = Pose(x, y, scale, rotation, opacity)

fun Overlay.poseAt(localUs: Long): Pose = keys.poseAt(localUs) ?: restingPose

private fun Overlay.resting(pose: Pose): Overlay = copy(x = pose.x, y = pose.y, scale = pose.scale, rotation = pose.rotation, opacity = pose.opacity)

fun Overlay.withPose(localUs: Long, pose: Pose): Overlay {
    val p = pose.forLayer()
    return if (keys.isEmpty()) resting(p) else copy(keys = keys.posed(localUs, p))
}

fun Overlay.withKeyAt(localUs: Long): Overlay {
    if (keys.keyNear(localUs) != null) return this
    val ease = keys.lastOrNull { it.atUs < localUs }?.ease ?: Ease.SMOOTH
    return copy(keys = keys.withKey(poseAt(localUs).keyAt(localUs, ease)))
}

fun Overlay.withoutKeyAt(localUs: Long): Overlay {
    val near = keys.keyNear(localUs) ?: return this
    val left = keys.filterNot { it === near }
    return if (left.isEmpty()) resting(near.pose).copy(keys = emptyList()) else copy(keys = left)
}

fun Overlay.withoutKeys(localUs: Long): Overlay = if (keys.isEmpty()) this else resting(poseAt(localUs)).copy(keys = emptyList())

fun Overlay.withKeyEase(localUs: Long, ease: Ease): Overlay {
    val near = keys.keyNear(localUs) ?: return this
    return copy(keys = keys.map { if (it === near) it.copy(ease = ease) else it })
}

// ---------------------------------------------------------------------------------------------
// Volume points

/** How loud a sound is at one moment of its file. Between points the volume travels evenly. */
@Serializable
data class VolumeKey(val atUs: Long, val volume: Float)

const val MAX_VOLUME = 2f

fun List<VolumeKey>.volumeAt(atUs: Long): Float? {
    if (isEmpty()) return null
    if (atUs <= first().atUs) return first().volume
    if (atUs >= last().atUs) return last().volume
    var i = 0
    while (i < size - 2 && this[i + 1].atUs <= atUs) i++
    val a = this[i]
    val b = this[i + 1]
    val p = (atUs - a.atUs).toFloat() / (b.atUs - a.atUs).coerceAtLeast(1)
    return a.volume + (b.volume - a.volume) * p
}

fun List<VolumeKey>.pointNear(atUs: Long, toleranceUs: Long = KEY_SNAP_US): VolumeKey? =
    filter { abs(it.atUs - atUs) <= toleranceUs }.minByOrNull { abs(it.atUs - atUs) }

/** With the volume at [atUs] set to [volume]: on the point there, or on a new one. */
fun List<VolumeKey>.withVolume(atUs: Long, volume: Float): List<VolumeKey> {
    val v = volume.coerceIn(0f, MAX_VOLUME)
    val near = pointNear(atUs)
    if (near != null) return map { if (it === near) it.copy(volume = v) else it }
    return (this + VolumeKey(atUs, v)).sortedBy { it.atUs }.takeLast(MAX_KEYS)
}

fun List<VolumeKey>.withoutPoint(atUs: Long): List<VolumeKey> {
    val near = pointNear(atUs) ?: return this
    return filterNot { it === near }
}

/** How loud the clip is at [keyTimeUs], before mute and fades. */
fun Clip.volumeAt(keyTimeUs: Long): Float = volumeKeys.volumeAt(keyTimeUs) ?: volume

/** How loud the sound is at the moment [sourceUs] of its file, before fades. */
fun AudioClip.volumeAt(sourceUs: Long): Float = volumeKeys.volumeAt(sourceUs) ?: volume

// ---------------------------------------------------------------------------------------------
// Speed curves

/** The speed the footage plays at when it reaches the moment [atUs] of its file. */
@Serializable
data class SpeedPoint(val atUs: Long, val speed: Float)

/** Ready-made speed curves, as (how far through the clip, speed) pairs. */
enum class SpeedShape(val label: String, val points: List<Pair<Float, Float>>) {
    RAMP_UP("Speed up", listOf(0f to 0.6f, 0.45f to 0.8f, 1f to 3.5f)),
    RAMP_DOWN("Slow down", listOf(0f to 3.5f, 0.55f to 0.8f, 1f to 0.6f)),
    HERO("Hero", listOf(0f to 3f, 0.3f to 3f, 0.44f to 0.45f, 0.6f to 0.45f, 0.74f to 3f, 1f to 3f)),
    DIP("Slow middle", listOf(0f to 1f, 0.3f to 1f, 0.45f to 0.4f, 0.6f to 0.4f, 0.75f to 1f, 1f to 1f)),
    MONTAGE("Montage", listOf(0f to 0.7f, 0.14f to 3f, 0.3f to 0.6f, 0.46f to 3f, 0.62f to 0.6f, 0.8f to 3f, 1f to 0.7f)),
    FLASH_IN("Flash in", listOf(0f to 4f, 0.22f to 4f, 0.4f to 1f, 1f to 1f)),
    FLASH_OUT("Flash out", listOf(0f to 1f, 0.6f to 1f, 0.78f to 4f, 1f to 4f));

    /** This shape laid over the stretch of footage from [fromUs] to [toUs]. */
    fun over(fromUs: Long, toUs: Long): List<SpeedPoint> =
        points.map { (at, speed) -> SpeedPoint(fromUs + ((toUs - fromUs) * at.toDouble()).toLong(), speed) }
}

const val MAX_SPEED_POINTS = 32

/** The curve's speed at [sourceUs]. Between points it eases, measured in ratio. */
fun speedOn(curve: List<SpeedPoint>, sourceUs: Long): Float {
    if (curve.isEmpty()) return 1f
    if (sourceUs <= curve.first().atUs) return curve.first().speed
    if (sourceUs >= curve.last().atUs) return curve.last().speed
    var i = 0
    while (i < curve.size - 2 && curve[i + 1].atUs <= sourceUs) i++
    val a = curve[i]
    val b = curve[i + 1]
    val p = (sourceUs - a.atUs).toFloat() / (b.atUs - a.atUs).coerceAtLeast(1)
    val s = p * p * (3f - 2f * p)
    return exp(ln(a.speed) + (ln(b.speed) - ln(a.speed)) * s)
}

/**
 * How a clip's footage maps onto the timeline: which moment of the file is on screen at each
 * moment of the clip, and the other way round.
 *
 * A curve is played as a staircase: the file is divided into tenths of a second, counted from
 * the start of the file, and each plays at one speed. Counting from the start of the file, and
 * not from the trim, is what makes a split harmless: the two halves play exactly as the whole
 * did and together last exactly as long. The player and the exporter are given the same stairs,
 * so the arithmetic here is theirs too.
 */
class ClipTiming private constructor(
    private val trimStartUs: Long,
    /** Step edges, counted from the trim start; one more than there are steps. */
    private val bounds: LongArray,
    private val speeds: FloatArray,
) {
    private val outStart = DoubleArray(bounds.size)

    init {
        for (i in speeds.indices) outStart[i + 1] = outStart[i] + (bounds[i + 1] - bounds[i]) / speeds[i].toDouble()
    }

    val stepCount: Int get() = speeds.size
    private val spanUs: Long get() = bounds[bounds.size - 1]

    /** Length on the timeline. Rounded down, as the player does. */
    val durationUs: Long = floor(outStart[outStart.size - 1]).toLong()

    val fastest: Float get() = speeds.max()

    private fun stepOfLocal(local: Double): Int {
        var lo = 0
        var hi = speeds.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (outStart[mid] <= local) lo = mid else hi = mid - 1
        }
        return lo
    }

    private fun stepOfSource(rel: Long): Int {
        var lo = 0
        var hi = speeds.size - 1
        while (lo < hi) {
            val mid = (lo + hi + 1) ushr 1
            if (bounds[mid] <= rel) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** The moment of the file on screen [localUs] after the clip starts. */
    fun sourceAt(localUs: Long): Long {
        val local = localUs.coerceIn(0, max(0, durationUs)).toDouble()
        val i = stepOfLocal(local)
        val rel = bounds[i] + ((local - outStart[i]) * speeds[i]).toLong()
        return trimStartUs + rel.coerceIn(0, spanUs)
    }

    /** How long after the clip starts the moment [sourceUs] of the file comes up. */
    fun localAt(sourceUs: Long): Long {
        val rel = (sourceUs - trimStartUs).coerceIn(0, spanUs)
        val i = stepOfSource(rel)
        return (outStart[i] + (rel - bounds[i]) / speeds[i].toDouble()).toLong().coerceIn(0, max(0, durationUs))
    }

    /** Speed while the moment [relUs] after the trim start is playing. This is what the player asks. */
    fun speedAtRel(relUs: Long): Float = speeds[stepOfSource(relUs.coerceIn(0, max(0, spanUs - 1)))]

    /** The next moment after [relUs] (counted from the trim start) at which the speed changes; -1 if none. */
    fun nextChangeAfterRel(relUs: Long): Long {
        if (relUs < 0) return if (speeds.size > 1) bounds[1] else -1
        val i = stepOfSource(relUs.coerceAtMost(spanUs))
        return if (i + 1 < speeds.size) bounds[i + 1] else -1
    }

    val isConstant: Boolean get() = speeds.size == 1

    companion object {
        const val STEP_US = 100_000L

        fun of(trimStartUs: Long, trimEndUs: Long, speed: Float, curve: List<SpeedPoint>): ClipTiming {
            val span = max(0, trimEndUs - trimStartUs)
            if (curve.isEmpty() || span == 0L) {
                return ClipTiming(trimStartUs, longArrayOf(0, span), floatArrayOf(speed.coerceIn(Clip.MIN_SPEED, Clip.MAX_SPEED)))
            }
            val sorted = curve.sortedBy { it.atUs }
            val bounds = ArrayList<Long>()
            val speeds = ArrayList<Float>()
            var cell = Math.floorDiv(trimStartUs, STEP_US)
            var from = trimStartUs
            while (from < trimEndUs) {
                val stepSpeed = stairSpeed(speedOn(sorted, cell * STEP_US + STEP_US / 2))
                if (speeds.isEmpty() || speeds.last() != stepSpeed) {
                    bounds += from - trimStartUs
                    speeds += stepSpeed
                }
                cell++
                from = min(trimEndUs, cell * STEP_US)
            }
            bounds += span
            return ClipTiming(trimStartUs, bounds.toLongArray(), speeds.toFloatArray())
        }

        /** Speeds are kept to hundredths, so neighbouring steps of a flat stretch are one step. */
        private fun stairSpeed(speed: Float): Float = ((speed.coerceIn(Clip.MIN_SPEED, Clip.MAX_SPEED) * 100f).roundToInt() / 100f)
    }
}

val Clip.hasSpeedCurve: Boolean get() = speedCurve.isNotEmpty() && !isImage

/** Footage used per second of timeline, over the whole clip. With no curve this is the speed. */
val Clip.averageSpeed: Float
    get() {
        val length = durationUs
        return if (length <= 0) speed else ((trimEndUs - trimStartUs).toDouble() / length).toFloat()
    }

/** How long the stretch of this clip's footage from [fromUs] to [toUs] lasts on the timeline. */
fun Clip.lengthOf(fromUs: Long, toUs: Long): Long =
    ClipTiming.of(fromUs, max(fromUs, toUs), speed, if (isImage) emptyList() else speedCurve).durationUs

private fun Clip.wholeFileTiming(): ClipTiming = ClipTiming.of(0, sourceDurationUs, speed, if (isImage) emptyList() else speedCurve)

/** Where the trim start has to be for the clip, ending where it ends now, to last [lengthUs]. */
fun Clip.trimStartForLength(lengthUs: Long): Long {
    val whole = wholeFileTiming()
    return whole.sourceAt(whole.localAt(trimEndUs) - lengthUs)
}

/** Where the trim end has to be for the clip, starting where it starts now, to last [lengthUs]. */
fun Clip.trimEndForLength(lengthUs: Long): Long {
    val whole = wholeFileTiming()
    return whole.sourceAt(whole.localAt(trimStartUs) + lengthUs)
}

fun Project.setSpeedShape(id: String, shape: SpeedShape): Project = updateClip(id) { c ->
    if (c.isImage) c else c.copy(speedCurve = shape.over(c.trimStartUs, c.trimEndUs))
}

fun Project.clearSpeedCurve(id: String): Project = updateClip(id) { it.copy(speedCurve = emptyList()) }

/** Changes the speed at one point of the curve, by its place in the list. */
fun Project.setSpeedPoint(id: String, index: Int, speed: Float): Project = updateClip(id) { c ->
    if (index !in c.speedCurve.indices) c
    else c.copy(speedCurve = c.speedCurve.mapIndexed { i, p -> if (i == index) p.copy(speed = speed.coerceIn(Clip.MIN_SPEED, Clip.MAX_SPEED)) else p })
}

// ---------------------------------------------------------------------------------------------
// Punch-ins

const val DEFAULT_PUNCH = 0.12f
const val MAX_PUNCH = 0.3f

// Sentences shorter than this don't get a punch of their own: the picture would flicker.
private const val MIN_PUNCH_GAP_US = 1_200_000L
// A gap this long between two words is a new thought even without a full stop.
private const val SENTENCE_PAUSE_US = 500_000L

private val SENTENCE_END = charArrayOf('.', '?', '!', '।', '॥', '۔', '。', '？', '！')

/**
 * The moments in a clip's footage where a new sentence starts, from what was heard in it: after
 * a full stop, a question mark or a pause. The first is the start of the clip. In source time.
 */
fun Project.sentenceStarts(clip: Clip): List<Long> {
    val words = transcripts[clip.uri]?.words.orEmpty().filter { (it.startUs + it.endUs) / 2 in clip.trimStartUs until clip.trimEndUs }
    if (words.isEmpty()) return emptyList()
    val out = arrayListOf(clip.trimStartUs)
    for (i in 1 until words.size) {
        val before = words[i - 1]
        val word = words[i]
        val newSentence = before.text.trimEnd().lastOrNull()?.let { it in SENTENCE_END } == true ||
            word.startUs - before.endUs >= SENTENCE_PAUSE_US
        if (!newSentence) continue
        // Cut in a hair before the word, so its first sound is already in the new framing.
        val at = max(before.endUs, word.startUs - 60_000)
        if (at - out.last() >= MIN_PUNCH_GAP_US && clip.trimEndUs - at >= MIN_PUNCH_GAP_US / 2) out += at
    }
    return out
}

/**
 * Punches in on every other sentence of a clip: the picture jumps a little closer when a new
 * sentence starts and back out at the next, so one long take reads as a cut sequence. Replaces
 * the clip's keyframes. Null if nothing was heard in the clip, or it is all one sentence.
 */
fun Project.punchInOnSentences(clipId: String, amount: Float = DEFAULT_PUNCH): Project? {
    val clip = clip(clipId) ?: return null
    if (clip.isImage) return null
    val starts = sentenceStarts(clip)
    if (starts.size < 2) return null
    val base = clip.withoutKeys(clip.trimStartUs).restingPose
    val closer = base.copy(scale = (base.scale * (1f + amount.coerceIn(0.02f, MAX_PUNCH))).coerceIn(0.1f, 8f))
    val keys = starts.mapIndexed { i, at ->
        val pose = if (i % 2 == 1) closer else base
        Keyframe(at, pose.x, pose.y, pose.scale, pose.rotation, pose.opacity, Ease.HOLD)
    }
    return updateClip(clipId) { it.copy(keys = keys.takeLast(MAX_KEYS)) }
}

/** Runs of neighbouring clips cut from the same file: the jump cuts. Each run as clip indices. */
fun Project.jumpCutRuns(): List<IntRange> {
    val runs = ArrayList<IntRange>()
    var start = 0
    for (i in 1..clips.size) {
        val same = i < clips.size && !clips[i].isImage && clips[i].uri == clips[start].uri
        if (!same) {
            if (i - start >= 2 && !clips[start].isImage) runs += start until i
            start = i
        }
    }
    return runs
}

/**
 * Punches in on every other clip of each run of jump cuts, so the jumps look meant. Clips with
 * keyframes are left alone. Null if there are no jump cuts.
 */
fun Project.punchInOnJumpCuts(amount: Float = DEFAULT_PUNCH): Project? {
    val runs = jumpCutRuns()
    if (runs.isEmpty()) return null
    val factor = 1f + amount.coerceIn(0.02f, MAX_PUNCH)
    val list = clips.toMutableList()
    for (run in runs) {
        val base = clips[run.first].transform.scale
        for ((n, i) in run.withIndex()) {
            val clip = clips[i]
            if (clip.keys.isNotEmpty()) continue
            val scale = if (n % 2 == 1) (base * factor).coerceIn(0.1f, 8f) else base
            list[i] = clip.copy(transform = clip.transform.copy(scale = scale))
        }
    }
    return copy(clips = list)
}
