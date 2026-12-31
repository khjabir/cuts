package com.cuts.editor.model

import java.util.UUID
import kotlin.math.max
import kotlin.math.min

/**
 * Pure editing operations. Every function takes a [Project] and returns a new one, so the whole
 * editing model can be unit-tested on the JVM and replayed for undo/redo.
 */

const val MAX_OVERLAY_LANES = 12
const val MAX_AUDIO_LANES = 6

fun newId(): String = UUID.randomUUID().toString()

// ---------------------------------------------------------------------------------------------
// Queries

val Project.durationUs: Long get() = clips.sumOf { it.durationUs }

val Project.isEmpty: Boolean get() = clips.isEmpty()

/** Timeline start of every clip, plus the total duration as the last element. */
fun Project.clipBoundaries(): LongArray {
    val out = LongArray(clips.size + 1)
    var t = 0L
    clips.forEachIndexed { i, c ->
        out[i] = t
        t += c.durationUs
    }
    out[clips.size] = t
    return out
}

fun Project.clipStartUs(index: Int): Long {
    var t = 0L
    for (i in 0 until min(index, clips.size)) t += clips[i].durationUs
    return t
}

fun Project.indexOfClip(id: String): Int = clips.indexOfFirst { it.id == id }

fun Project.clip(id: String?): Clip? = clips.firstOrNull { it.id == id }

fun Project.overlay(id: String?): Overlay? = overlays.firstOrNull { it.id == id }

fun Project.audioClip(id: String?): AudioClip? = audio.firstOrNull { it.id == id }

data class ClipHit(val index: Int, val clip: Clip, val startUs: Long) {
    val endUs: Long get() = startUs + clip.durationUs
}

/** The clip under [timeUs]. The very end of the timeline resolves to the last clip. */
fun Project.clipAt(timeUs: Long): ClipHit? {
    if (clips.isEmpty()) return null
    var t = 0L
    clips.forEachIndexed { i, c ->
        val end = t + c.durationUs
        if (timeUs < end) return ClipHit(i, c, t)
        t = end
    }
    val last = clips.lastIndex
    return ClipHit(last, clips[last], t - clips[last].durationUs)
}

val Project.overlayLaneCount: Int get() = (overlays.maxOfOrNull { it.lane } ?: -1) + 1

val Project.audioLaneCount: Int get() = (audio.maxOfOrNull { it.lane } ?: -1) + 1

// ---------------------------------------------------------------------------------------------
// Main track

/** Keeps invariants that several edits can break, so callers don't have to think about them. */
fun Project.normalized(): Project {
    if (clips.isEmpty()) return this
    val first = clips.first()
    return if (first.transitionIn == Transition.NONE) this
    else copy(clips = listOf(first.copy(transitionIn = Transition.NONE)) + clips.drop(1))
}

fun Project.addClips(newClips: List<Clip>, atIndex: Int = clips.size): Project {
    if (newClips.isEmpty()) return this
    val index = atIndex.coerceIn(0, clips.size)
    val wasEmpty = clips.isEmpty()
    val merged = clips.toMutableList().apply { addAll(index, newClips) }
    val ratio = if (wasEmpty) AspectRatio.closestTo(newClips.first().width, newClips.first().height) else ratio
    return copy(clips = merged, ratio = ratio).normalized()
}

fun Project.updateClip(id: String, block: (Clip) -> Clip): Project =
    copy(clips = clips.map { if (it.id == id) block(it) else it }).normalized()

fun Project.removeClip(id: String): Project = copy(clips = clips.filterNot { it.id == id }).normalized()

fun Project.duplicateClip(id: String): Project {
    val index = indexOfClip(id)
    if (index < 0) return this
    val copy = clips[index].copy(id = newId(), transitionIn = Transition.NONE)
    return copy(clips = clips.toMutableList().apply { add(index + 1, copy) })
}

/** Moves a clip [delta] places along the main track. */
fun Project.moveClip(id: String, delta: Int): Project {
    val from = indexOfClip(id)
    if (from < 0) return this
    val to = (from + delta).coerceIn(0, clips.lastIndex)
    if (to == from) return this
    val list = clips.toMutableList()
    list.add(to, list.removeAt(from))
    return copy(clips = list).normalized()
}

/**
 * Splits the clip under [timeUs] in two. Returns null when the cut would leave a piece shorter
 * than [Clip.MIN_DURATION_US], which is how the UI knows to do nothing.
 */
fun Project.splitClipAt(timeUs: Long): Project? {
    val hit = clipAt(timeUs) ?: return null
    val local = timeUs - hit.startUs
    val clip = hit.clip
    if (local < Clip.MIN_DURATION_US || clip.durationUs - local < Clip.MIN_DURATION_US) return null
    val cutSourceUs = if (clip.isImage) clip.trimStartUs + local else clip.timing.sourceAt(local)
    // A photo's keyframes count from when it appears, so the second half's start over from there.
    val left = clip.copy(trimEndUs = cutSourceUs, audioFadeOutUs = 0)
        .let { if (clip.isImage) it.copy(trimStartUs = 0, trimEndUs = local, sourceDurationUs = local, keys = clip.keys.around(0, local)) else it }
    val right = clip.copy(
        id = newId(),
        trimStartUs = cutSourceUs,
        audioFadeInUs = 0,
        transitionIn = Transition.NONE,
    ).let {
        if (!clip.isImage) it
        else it.copy(
            trimStartUs = 0, trimEndUs = clip.durationUs - local, sourceDurationUs = clip.durationUs - local,
            keys = clip.keys.around(local, clip.durationUs).shifted(-local),
        )
    }
    val list = clips.toMutableList()
    list[hit.index] = left
    list.add(hit.index + 1, right)
    return copy(clips = list)
}

/** Sets a clip's trim window, clamped to what the source and the minimum length allow. */
fun Project.trimClip(id: String, trimStartUs: Long? = null, trimEndUs: Long? = null): Project = updateClip(id) { c ->
    // With a speed curve the fastest stretch decides how little footage still lasts long enough.
    val minSpan = (Clip.MIN_DURATION_US * (if (c.hasSpeedCurve) c.timing.fastest else c.speed).toDouble()).toLong().coerceAtLeast(1)
    if (c.isImage) {
        // A still has no "source time", so trimming either edge just changes how long it shows.
        val end = (trimEndUs ?: c.trimEndUs).coerceIn(minSpan, Clip.MAX_IMAGE_US)
        c.copy(trimStartUs = 0, trimEndUs = end, sourceDurationUs = end)
    } else {
        var start = c.trimStartUs
        var end = c.trimEndUs
        if (trimStartUs != null) start = trimStartUs.coerceIn(0, max(0, end - minSpan))
        if (trimEndUs != null) end = trimEndUs.coerceIn(min(c.sourceDurationUs, start + minSpan), c.sourceDurationUs)
        c.copy(trimStartUs = start, trimEndUs = end)
    }
}

/** Sets one speed for the whole clip, which also takes any speed curve off it. */
fun Project.setClipSpeed(id: String, speed: Float): Project =
    updateClip(id) { it.copy(speed = speed.coerceIn(Clip.MIN_SPEED, Clip.MAX_SPEED), speedCurve = emptyList()) }

/**
 * Detaches a clip's sound onto an audio lane so it can be moved, trimmed or replaced on its own.
 * The clip itself is muted. Returns null if there is nothing to extract or no lane is free.
 */
fun Project.extractAudio(clipId: String): Project? {
    val index = indexOfClip(clipId)
    if (index < 0) return null
    val clip = clips[index]
    if (!clip.hasAudio || clip.isImage) return null
    val start = clipStartUs(index)
    val length = clip.trimEndUs - clip.trimStartUs
    val lane = freeAudioLane(start, start + length) ?: return null
    val detached = AudioClip(
        id = newId(),
        uri = clip.uri,
        name = clip.name.ifBlank { "Clip audio" },
        kind = AudioKind.EXTRACTED,
        sourceDurationUs = clip.sourceDurationUs,
        trimStartUs = clip.trimStartUs,
        trimEndUs = clip.trimEndUs,
        startUs = start,
        lane = lane,
        volume = clip.volume,
    )
    return updateClip(clipId) { it.copy(muted = true) }.copy(audio = audio + detached)
}

// ---------------------------------------------------------------------------------------------
// Overlays

private fun firstFreeLane(taken: List<Triple<Int, Long, Long>>, startUs: Long, endUs: Long, maxLanes: Int): Int? {
    for (lane in 0 until maxLanes) {
        val clash = taken.any { (l, s, e) -> l == lane && s < endUs && startUs < e }
        if (!clash) return lane
    }
    return null
}

fun Project.freeOverlayLane(startUs: Long, endUs: Long, ignoreId: String? = null): Int? =
    firstFreeLane(
        overlays.filter { it.id != ignoreId }.map { Triple(it.lane, it.startUs, it.endUs) },
        startUs, endUs, MAX_OVERLAY_LANES,
    )

fun Project.freeAudioLane(startUs: Long, endUs: Long, ignoreId: String? = null): Int? =
    firstFreeLane(
        audio.filter { it.id != ignoreId }.map { Triple(it.lane, it.startUs, it.endUs) },
        startUs, endUs, MAX_AUDIO_LANES,
    )

/** Adds an overlay at [atUs]. Returns null when every lane is already busy at that moment. */
fun Project.addOverlay(content: OverlayContent, atUs: Long, lengthUs: Long = Overlay.DEFAULT_DURATION_US): Pair<Project, Overlay>? {
    val total = durationUs
    val start = atUs.coerceIn(0, max(0, total - Overlay.MIN_DURATION_US))
    val length = if (total > 0) min(lengthUs, max(Overlay.MIN_DURATION_US, total - start)) else lengthUs
    val lane = freeOverlayLane(start, start + length) ?: return null
    val overlay = Overlay(id = newId(), startUs = start, durationUs = length, lane = lane, content = content)
    return copy(overlays = overlays + overlay) to overlay
}

fun Project.updateOverlay(id: String, block: (Overlay) -> Overlay): Project =
    copy(overlays = overlays.map { if (it.id == id) block(it) else it })

fun Project.removeOverlay(id: String): Project = copy(overlays = overlays.filterNot { it.id == id })

fun Project.duplicateOverlay(id: String): Pair<Project, Overlay>? {
    val src = overlay(id) ?: return null
    val lane = freeOverlayLane(src.startUs, src.endUs) ?: return null
    val copy = src.copy(
        id = newId(),
        lane = lane,
        x = (src.x + 0.08f).coerceIn(-1f, 1f),
        y = (src.y - 0.08f).coerceIn(-1f, 1f),
    )
    return copy(overlays = overlays + copy) to copy
}

/** Moves and/or resizes an overlay in time, hopping to another lane if its own is now blocked. */
fun Project.placeOverlay(id: String, startUs: Long, durationUs: Long): Project {
    val src = overlay(id) ?: return this
    val length = durationUs.coerceAtLeast(Overlay.MIN_DURATION_US)
    val start = startUs.coerceAtLeast(0)
    val keepsLane = overlays.none { it.id != id && it.lane == src.lane && it.startUs < start + length && start < it.endUs }
    val lane = if (keepsLane) src.lane else freeOverlayLane(start, start + length, ignoreId = id) ?: return this
    // Dragging the front edge shortens the layer from the front: its keyframes stay at the
    // moments they were set at. Sliding the whole layer carries them along.
    val frontTrim = start != src.startUs && start + length == src.endUs
    return updateOverlay(id) {
        it.copy(startUs = start, durationUs = length, lane = lane, keys = if (frontTrim) it.keys.shifted(src.startUs - start) else it.keys)
    }
}

fun Project.splitOverlayAt(id: String, timeUs: Long): Project? {
    val src = overlay(id) ?: return null
    val local = timeUs - src.startUs
    if (local < Overlay.MIN_DURATION_US || src.durationUs - local < Overlay.MIN_DURATION_US) return null
    val left = src.copy(durationUs = local, animOut = OverlayAnim.NONE, keys = src.keys.around(0, local))
    val right = src.copy(
        id = newId(), startUs = timeUs, durationUs = src.durationUs - local, animIn = OverlayAnim.NONE,
        keys = src.keys.around(local, src.durationUs).shifted(-local),
    )
    return copy(overlays = overlays.map { if (it.id == id) left else it } + right)
}

// ---------------------------------------------------------------------------------------------
// Audio

fun Project.addAudio(clip: AudioClip): Project? {
    val lane = freeAudioLane(clip.startUs, clip.endUs) ?: return null
    return copy(audio = audio + clip.copy(lane = lane))
}

fun Project.updateAudio(id: String, block: (AudioClip) -> AudioClip): Project =
    copy(audio = audio.map { if (it.id == id) block(it) else it })

fun Project.removeAudio(id: String): Project = copy(audio = audio.filterNot { it.id == id })

/** Moves and/or trims an audio clip, hopping lanes if needed. */
fun Project.placeAudio(id: String, startUs: Long? = null, trimStartUs: Long? = null, trimEndUs: Long? = null): Project {
    val src = audioClip(id) ?: return this
    var tStart = (trimStartUs ?: src.trimStartUs).coerceIn(0, src.sourceDurationUs)
    var tEnd = (trimEndUs ?: src.trimEndUs).coerceIn(0, src.sourceDurationUs)
    if (tEnd - tStart < AudioClip.MIN_DURATION_US) {
        if (trimStartUs != null) tStart = max(0, tEnd - AudioClip.MIN_DURATION_US)
        else tEnd = min(src.sourceDurationUs, tStart + AudioClip.MIN_DURATION_US)
    }
    val start = (startUs ?: src.startUs).coerceAtLeast(0)
    val end = start + (tEnd - tStart)
    val keepsLane = audio.none { it.id != id && it.lane == src.lane && it.startUs < end && start < it.endUs }
    val lane = if (keepsLane) src.lane else freeAudioLane(start, end, ignoreId = id) ?: return this
    return updateAudio(id) { it.copy(startUs = start, trimStartUs = tStart, trimEndUs = tEnd, lane = lane) }
}

fun Project.duplicateAudio(id: String): Project? {
    val src = audioClip(id) ?: return null
    val start = src.endUs
    val lane = freeAudioLane(start, start + src.durationUs) ?: return null
    return copy(audio = audio + src.copy(id = newId(), startUs = start, lane = lane))
}

fun Project.splitAudioAt(id: String, timeUs: Long): Project? {
    val src = audioClip(id) ?: return null
    val local = timeUs - src.startUs
    if (local < AudioClip.MIN_DURATION_US || src.durationUs - local < AudioClip.MIN_DURATION_US) return null
    val left = src.copy(trimEndUs = src.trimStartUs + local, fadeOutUs = 0)
    val right = src.copy(id = newId(), trimStartUs = src.trimStartUs + local, startUs = timeUs, fadeInUs = 0)
    return copy(audio = audio.map { if (it.id == id) left else it } + right)
}

// ---------------------------------------------------------------------------------------------
// Slicing (used to export a long video as several platform-sized parts)

/** Start/end pairs that cut [totalUs] into parts no longer than [maxPartUs]. */
fun partRanges(totalUs: Long, maxPartUs: Long?): List<LongRange> {
    if (totalUs <= 0) return emptyList()
    if (maxPartUs == null || maxPartUs <= 0 || totalUs <= maxPartUs) return listOf(0L until totalUs)
    val out = ArrayList<LongRange>()
    var t = 0L
    while (t < totalUs) {
        var end = min(totalUs, t + maxPartUs)
        // Avoid leaving a sliver of under a second as its own part.
        if (totalUs - end in 1 until 1_000_000L) end = totalUs
        out += t until end
        t = end
    }
    return out
}

/** The part of the project between [fromUs] and [toUs], re-based so that it starts at zero. */
fun Project.slice(fromUs: Long, toUs: Long): Project {
    val outClips = ArrayList<Clip>()
    var t = 0L
    for (c in clips) {
        val s = t
        val e = t + c.durationUs
        t = e
        val a = max(s, fromUs)
        val b = min(e, toUs)
        if (b - a < 1_000) continue
        val newStart = if (c.isImage) c.trimStartUs + (a - s) else c.timing.sourceAt(a - s)
        val newEnd = if (b >= e) c.trimEndUs else min(c.trimEndUs, if (c.isImage) c.trimStartUs + (b - s) else c.timing.sourceAt(b - s))
        val cutAtHead = a > s
        outClips += c.copy(
            keys = if (c.isImage) c.keys.shifted(-(a - s)) else c.keys,
            trimStartUs = if (c.isImage) 0 else newStart,
            trimEndUs = if (c.isImage) newEnd - newStart else newEnd,
            sourceDurationUs = if (c.isImage) newEnd - newStart else c.sourceDurationUs,
            transitionIn = if (cutAtHead || outClips.isEmpty()) Transition.NONE else c.transitionIn,
            audioFadeInUs = if (cutAtHead) 0 else c.audioFadeInUs,
            audioFadeOutUs = if (b < e) 0 else c.audioFadeOutUs,
        )
    }
    val outOverlays = overlays.mapNotNull { o ->
        val a = max(o.startUs, fromUs)
        val b = min(o.endUs, toUs)
        if (b - a < 1_000) null
        else o.copy(
            keys = o.keys.shifted(-(a - o.startUs)),
            startUs = a - fromUs,
            durationUs = b - a,
            animIn = if (a > o.startUs) OverlayAnim.NONE else o.animIn,
            animOut = if (b < o.endUs) OverlayAnim.NONE else o.animOut,
        )
    }
    val outAudio = audio.mapNotNull { au ->
        val a = max(au.startUs, fromUs)
        val b = min(au.endUs, toUs)
        if (b - a < 1_000) null
        else {
            val head = a - au.startUs
            au.copy(
                startUs = a - fromUs,
                trimStartUs = au.trimStartUs + head,
                trimEndUs = au.trimStartUs + head + (b - a),
                fadeInUs = if (head > 0) 0 else au.fadeInUs,
                fadeOutUs = if (b < au.endUs) 0 else au.fadeOutUs,
            )
        }
    }
    return copy(clips = outClips, overlays = outOverlays, audio = outAudio)
}

// ---------------------------------------------------------------------------------------------
// Formatting

/** 83_400_000 -> "1:23.4" */
fun formatTime(us: Long, tenths: Boolean = true): String {
    val clamped = max(0, us)
    val totalTenths = clamped / 100_000
    val minutes = totalTenths / 600
    val seconds = (totalTenths / 10) % 60
    val base = "$minutes:${seconds.toString().padStart(2, '0')}"
    return if (tenths) "$base.${totalTenths % 10}" else base
}

// ---------------------------------------------------------------------------------------------
// Reordering, beats and snapping

/** Puts the clips in the order given by [ids], which must name every clip exactly once. */
fun Project.reorderClips(ids: List<String>): Project {
    if (ids.size != clips.size || ids.toSet().size != ids.size) return this
    val byId = clips.associateBy { it.id }
    val ordered = ids.map { byId[it] ?: return this }
    return if (ordered == clips) this else copy(clips = ordered).normalized()
}

/** Every beat marker in the project, as timeline times, in order. */
fun Project.beatTimes(): List<Long> = audio.flatMap { it.beatsOnTimeline() }.sorted()

/** Moments worth snapping to: beats, the cuts between clips, and the two ends. */
fun Project.snapPoints(): List<Long> = (beatTimes() + clipBoundaries().toList()).distinct().sorted()

/**
 * Returns the point in [points] nearest to [timeUs] if it is within [toleranceUs], otherwise
 * [timeUs] unchanged. [points] must be sorted.
 */
fun snapTo(timeUs: Long, points: List<Long>, toleranceUs: Long): Long {
    if (points.isEmpty() || toleranceUs <= 0) return timeUs
    val index = points.binarySearch(timeUs)
    if (index >= 0) return timeUs
    val after = -index - 1
    var best = timeUs
    var bestDistance = toleranceUs + 1
    if (after < points.size && points[after] - timeUs < bestDistance) {
        best = points[after]
        bestDistance = points[after] - timeUs
    }
    if (after > 0 && timeUs - points[after - 1] < bestDistance) best = points[after - 1]
    return best
}

/** Adds a beat marker to [audioId] at timeline time [timeUs], if that moment is inside the clip. */
fun Project.markBeat(audioId: String, timeUs: Long): Project = updateAudio(audioId) { clip ->
    if (timeUs !in clip.startUs..clip.endUs) return@updateAudio clip
    val sourceUs = clip.trimStartUs + (timeUs - clip.startUs)
    // Two markers closer than a twentieth of a second are the same beat tapped twice.
    if (clip.beats.any { kotlin.math.abs(it - sourceUs) < 50_000 }) clip
    else clip.copy(beats = (clip.beats + sourceUs).sorted())
}

/**
 * Where to put a bar of [durationUs] that the finger has dragged to [startUs]: if either of its
 * ends is within [toleranceUs] of a snap point, the bar is nudged so that end lands on it. The
 * nearer end wins. Returns the start to use.
 */
fun snapSpan(startUs: Long, durationUs: Long, points: List<Long>, toleranceUs: Long): Long {
    val head = snapTo(startUs, points, toleranceUs)
    val tail = snapTo(startUs + durationUs, points, toleranceUs)
    val headMove = kotlin.math.abs(head - startUs)
    val tailMove = kotlin.math.abs(tail - (startUs + durationUs))
    return when {
        head != startUs && (tail == startUs + durationUs || headMove <= tailMove) -> head
        tail != startUs + durationUs -> tail - durationUs
        else -> startUs
    }
}

/** The moment in the source file that is on screen at timeline time [timeUs]. */
fun ClipHit.sourceUs(timeUs: Long): Long {
    val local = (timeUs - startUs).coerceIn(0, clip.durationUs)
    return clip.timing.sourceAt(local).coerceIn(clip.trimStartUs, max(clip.trimStartUs, clip.trimEndUs - 1))
}

/** A still that carries this clip's look, for holding one of its frames on screen. */
fun Clip.frozenStill(uri: String, width: Int, height: Int, durationUs: Long = Clip.DEFAULT_FREEZE_US): Clip = Clip(
    id = newId(),
    uri = uri,
    kind = MediaKind.IMAGE,
    name = "Freeze",
    mimeType = "image/jpeg",
    sourceDurationUs = durationUs,
    width = width,
    height = height,
    hasAudio = false,
    trimEndUs = durationUs,
    filter = filter,
    filterStrength = filterStrength,
    adjust = adjust,
    transform = transform,
    opacity = opacity,
)

/**
 * Holds the picture at [timeUs]: the clip there is cut in two and [still] goes between the
 * halves. Too close to an end of the clip to cut, the still goes before or after it instead.
 * Returns the new project and the still's place on the main track.
 */
fun Project.insertFreeze(timeUs: Long, still: Clip): Pair<Project, Int>? {
    val hit = clipAt(timeUs) ?: return null
    val cut = splitClipAt(timeUs)
    if (cut != null) {
        val list = cut.clips.toMutableList()
        list.add(hit.index + 1, still)
        return cut.copy(clips = list).normalized() to hit.index + 1
    }
    val list = clips.toMutableList()
    val before = timeUs - hit.startUs < hit.clip.durationUs / 2
    if (before) {
        // The still takes over the way into this clip; still and clip then share a picture.
        list[hit.index] = hit.clip.copy(transitionIn = Transition.NONE)
        list.add(hit.index, still.copy(transitionIn = hit.clip.transitionIn, transitionUs = hit.clip.transitionUs))
        return copy(clips = list).normalized() to hit.index
    }
    list.add(hit.index + 1, still)
    return copy(clips = list).normalized() to hit.index + 1
}

/** The clip and source moment that make the cover picture. */
fun Project.coverSource(): Pair<Clip, Long>? {
    val hit = clipAt((coverUs ?: 0L).coerceIn(0, max(0, durationUs - 1))) ?: return null
    return hit.clip to if (hit.clip.isImage) 0L else hit.sourceUs((coverUs ?: 0L))
}


// ---------------------------------------------------------------------------------------------
// Reverse

/**
 * This clip pointing at [uri], a file holding its trimmed stretch backwards and [durationUs]
 * long. Everything about how the clip looks and sounds stays as it was.
 */
fun Clip.reversedInto(uri: String, durationUs: Long, hasAudio: Boolean): Clip = copy(
    uri = uri,
    mimeType = "video/mp4",
    sourceDurationUs = durationUs,
    trimStartUs = 0,
    trimEndUs = durationUs,
    hasAudio = hasAudio,
    // The fades stay at the ends of the clip they were set on, and what the clip does over
    // time stays in the order it was in: movement, volume and speed are not played backwards.
    keys = keys.shifted(-trimStartUs),
    volumeKeys = volumeKeys.map { it.copy(atUs = it.atUs - trimStartUs) },
    speedCurve = speedCurve.map { it.copy(atUs = it.atUs - trimStartUs) },
    reversedFrom = ReversedFrom(this.uri, name, mimeType, sourceDurationUs, trimStartUs, trimEndUs, this.hasAudio),
)

/**
 * Back to the original footage. If the reversed clip was trimmed in the meantime, the same
 * moments are kept: what is cut from the front of the backwards copy comes off the end of the
 * original, and the other way round. Null if the clip was never reversed.
 */
fun Clip.unreversed(): Clip? {
    val origin = reversedFrom ?: return null
    val minSpan = (Clip.MIN_DURATION_US * (if (hasSpeedCurve) timing.fastest else speed).toDouble()).toLong().coerceAtLeast(1)
    val end = (origin.trimEndUs - trimStartUs).coerceIn(min(origin.trimStartUs + minSpan, origin.trimEndUs), origin.trimEndUs)
    // The backwards copy is a whole number of frames long, which can be a hair shorter than
    // the stretch it was made from. Untrimmed, it stands for all of that stretch.
    val start = if (trimEndUs >= sourceDurationUs) origin.trimStartUs
    else (origin.trimEndUs - trimEndUs).coerceIn(origin.trimStartUs, max(origin.trimStartUs, end - minSpan))
    return copy(
        uri = origin.uri,
        name = origin.name,
        mimeType = origin.mimeType,
        sourceDurationUs = origin.sourceDurationUs,
        trimStartUs = start,
        trimEndUs = end,
        hasAudio = origin.hasAudio,
        keys = keys.shifted(start - trimStartUs),
        volumeKeys = volumeKeys.map { it.copy(atUs = it.atUs + start - trimStartUs) },
        speedCurve = speedCurve.map { it.copy(atUs = it.atUs + start - trimStartUs) },
        reversedFrom = null,
    )
}
