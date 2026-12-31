package com.cuts.editor.model

import kotlin.math.max
import kotlin.math.min

/**
 * Cutting the pauses out of a clip of someone talking.
 *
 * The voice detector says where speech is. From that, this works out which stretches of the clip
 * to keep: each stretch of talk with a little room either side so words aren't clipped, joined
 * to its neighbour when the pause between them is too short to be worth a cut.
 */

/** A stretch of a source file, in microseconds: [startUs, endUs). */
data class Stretch(val startUs: Long, val endUs: Long) {
    val lengthUs: Long get() = endUs - startUs
}

/** What cutting would do, for showing before it is done. */
data class SilencePlan(val keep: List<Stretch>, val pauses: Int, val removedUs: Long)

/**
 * [speech] is where talk was heard, in the source file's time. Only [trimStartUs, trimEndUs) is
 * considered. Pauses shorter than [minPauseUs] are left in; [padUs] of quiet is kept on each side
 * of every stretch of talk.
 */
fun planSilenceCut(speech: List<Stretch>, trimStartUs: Long, trimEndUs: Long, minPauseUs: Long, padUs: Long): SilencePlan {
    val whole = Stretch(trimStartUs, trimEndUs)
    val heard = speech
        .map { Stretch(max(it.startUs, trimStartUs), min(it.endUs, trimEndUs)) }
        .filter { it.lengthUs > 0 }
        .sortedBy { it.startUs }
    // No speech at all: there is nothing to tell a pause from, so nothing is cut.
    if (heard.isEmpty()) return SilencePlan(listOf(whole), 0, 0)

    val keep = ArrayList<Stretch>()
    var current = Stretch(max(trimStartUs, heard.first().startUs - padUs), min(trimEndUs, heard.first().endUs + padUs))
    // Quiet before the first word counts as a pause like any other.
    if (current.startUs - trimStartUs < minPauseUs) current = current.copy(startUs = trimStartUs)
    for (next in heard.drop(1)) {
        val padded = Stretch(max(trimStartUs, next.startUs - padUs), min(trimEndUs, next.endUs + padUs))
        // What would actually be cut is the gap left once both sides have their padding.
        if (next.startUs - current.endUs + padUs < minPauseUs || padded.startUs - current.endUs < MIN_CUT_US) {
            current = current.copy(endUs = max(current.endUs, padded.endUs))
        } else {
            keep += current
            current = padded
        }
    }
    if (trimEndUs - current.endUs < minPauseUs) current = current.copy(endUs = trimEndUs)
    keep += current

    // A sliver too short to be a clip is not worth keeping on its own.
    val solid = keep.filter { it.lengthUs >= Clip.MIN_DURATION_US * 2 }
    if (solid.isEmpty()) return SilencePlan(listOf(whole), 0, 0)
    val kept = solid.sumOf { it.lengthUs }
    val pauses = solid.size - 1 + (if (solid.first().startUs > trimStartUs) 1 else 0) + (if (solid.last().endUs < trimEndUs) 1 else 0)
    return SilencePlan(solid, pauses, whole.lengthUs - kept)
}

/**
 * Replaces a clip with one piece per stretch in [keep] (source time, in order). The first piece
 * keeps the clip's identity, its way in and its fade in; the last keeps its fade out. Anything
 * that depends on the footage's own time, captions and all, simply follows.
 */
fun Project.keepStretches(clipId: String, keep: List<Stretch>): Project {
    val index = indexOfClip(clipId)
    if (index < 0 || keep.isEmpty()) return this
    val clip = clips[index]
    if (clip.isImage) return this
    val inside = keep
        .map { Stretch(max(it.startUs, clip.trimStartUs), min(it.endUs, clip.trimEndUs)) }
        .filter { it.lengthUs > 0 && clip.lengthOf(it.startUs, it.endUs) >= Clip.MIN_DURATION_US }
        .sortedBy { it.startUs }
    if (inside.isEmpty() || (inside.size == 1 && inside.first() == Stretch(clip.trimStartUs, clip.trimEndUs))) return this
    val pieces = inside.mapIndexed { i, stretch ->
        clip.copy(
            id = if (i == 0) clip.id else newId(),
            trimStartUs = stretch.startUs,
            trimEndUs = stretch.endUs,
            transitionIn = if (i == 0) clip.transitionIn else Transition.NONE,
            audioFadeInUs = if (i == 0) clip.audioFadeInUs else 0,
            audioFadeOutUs = if (i == inside.lastIndex) clip.audioFadeOutUs else 0,
        )
    }
    val list = clips.toMutableList()
    list.removeAt(index)
    list.addAll(index, pieces)
    return copy(clips = list).normalized()
}

private const val MIN_CUT_US = 150_000L
