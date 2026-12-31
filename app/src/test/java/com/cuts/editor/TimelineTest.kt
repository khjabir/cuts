package com.cuts.editor

import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Clip
import com.cuts.editor.model.MAX_OVERLAY_LANES
import com.cuts.editor.model.OverlayAnim
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.Transition
import com.cuts.editor.model.addAudio
import com.cuts.editor.model.addClips
import com.cuts.editor.model.addOverlay
import com.cuts.editor.model.clipAt
import com.cuts.editor.model.clipBoundaries
import com.cuts.editor.model.duplicateClip
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.extractAudio
import com.cuts.editor.model.formatTime
import com.cuts.editor.model.moveClip
import com.cuts.editor.model.partRanges
import com.cuts.editor.model.placeAudio
import com.cuts.editor.model.placeOverlay
import com.cuts.editor.model.setClipSpeed
import com.cuts.editor.model.slice
import com.cuts.editor.model.splitAudioAt
import com.cuts.editor.model.splitClipAt
import com.cuts.editor.model.splitOverlayAt
import com.cuts.editor.model.trimClip
import com.cuts.editor.model.updateClip
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TimelineTest {

    @Test
    fun `duration is the sum of trimmed, speed-adjusted clips`() {
        val p = project(video("a", 10), video("b", 6).copy(speed = 2f), video("c", 8).copy(trimStartUs = 2 * SECOND, trimEndUs = 5 * SECOND))
        assertEquals(10 * SECOND + 3 * SECOND + 3 * SECOND, p.durationUs)
        assertEquals(listOf(0L, 10 * SECOND, 13 * SECOND, 16 * SECOND), p.clipBoundaries().toList())
    }

    @Test
    fun `clipAt finds the clip under the playhead and resolves the very end to the last clip`() {
        val p = project(video("a", 4), video("b", 4))
        assertEquals("a", p.clipAt(0)!!.clip.id)
        assertEquals("a", p.clipAt(4 * SECOND - 1)!!.clip.id)
        assertEquals("b", p.clipAt(4 * SECOND)!!.clip.id)
        assertEquals("b", p.clipAt(8 * SECOND)!!.clip.id)
        assertNull(project().clipAt(0))
    }

    @Test
    fun `the first imported clip picks the canvas shape`() {
        assertEquals(AspectRatio.R9_16, project().addClips(listOf(video("a", 3, 1080, 1920))).ratio)
        assertEquals(AspectRatio.R16_9, project().addClips(listOf(video("a", 3, 3840, 2160))).ratio)
        assertEquals(AspectRatio.R1_1, project().addClips(listOf(video("a", 3, 1000, 1000))).ratio)
        // Later imports never change it.
        val portrait = project().addClips(listOf(video("a", 3, 1080, 1920)))
        assertEquals(AspectRatio.R9_16, portrait.addClips(listOf(video("b", 3, 1920, 1080))).ratio)
    }

    @Test
    fun `split cuts in source time and keeps total duration`() {
        val p = project(video("a", 10).copy(speed = 2f, audioFadeInUs = 100, audioFadeOutUs = 200))
        val split = p.splitClipAt(2 * SECOND)!!
        assertEquals(2, split.clips.size)
        assertEquals(p.durationUs, split.durationUs)
        // Two seconds of timeline at 2x is four seconds of source.
        assertEquals(4 * SECOND, split.clips[0].trimEndUs)
        assertEquals(4 * SECOND, split.clips[1].trimStartUs)
        // Fades stay on the outer edges only.
        assertEquals(100L, split.clips[0].audioFadeInUs)
        assertEquals(0L, split.clips[0].audioFadeOutUs)
        assertEquals(0L, split.clips[1].audioFadeInUs)
        assertEquals(200L, split.clips[1].audioFadeOutUs)
        assertTrue(split.clips[0].id != split.clips[1].id)
    }

    @Test
    fun `split refuses to leave a sliver`() {
        val p = project(video("a", 10))
        assertNull(p.splitClipAt(Clip.MIN_DURATION_US - 1))
        assertNull(p.splitClipAt(10 * SECOND - 10))
        assertNotNull(p.splitClipAt(5 * SECOND))
    }

    @Test
    fun `trim is clamped to the source and to a minimum length`() {
        val p = project(video("a", 10))
        assertEquals(0L, p.trimClip("a", trimStartUs = -5 * SECOND).clips[0].trimStartUs)
        assertEquals(10 * SECOND, p.trimClip("a", trimEndUs = 99 * SECOND).clips[0].trimEndUs)
        val squeezed = p.trimClip("a", trimStartUs = 99 * SECOND).clips[0]
        assertEquals(Clip.MIN_DURATION_US, squeezed.durationUs)
        val squeezedEnd = p.trimClip("a", trimEndUs = 0).clips[0]
        assertEquals(Clip.MIN_DURATION_US, squeezedEnd.durationUs)
    }

    @Test
    fun `stills can be stretched beyond their original length`() {
        val p = project(photo("a", 3))
        val longer = p.trimClip("a", trimEndUs = 9 * SECOND).clips[0]
        assertEquals(9 * SECOND, longer.durationUs)
        assertEquals(0L, longer.trimStartUs)
    }

    @Test
    fun `speed is clamped`() {
        val p = project(video("a", 8))
        assertEquals(Clip.MAX_SPEED, p.setClipSpeed("a", 100f).clips[0].speed)
        assertEquals(Clip.MIN_SPEED, p.setClipSpeed("a", 0f).clips[0].speed)
        assertEquals(4 * SECOND, p.setClipSpeed("a", 2f).durationUs)
    }

    @Test
    fun `the first clip never keeps a transition`() {
        val p = project(video("a", 4), video("b", 4).copy(transitionIn = Transition.DIP_BLACK))
        val moved = p.moveClip("b", -1)
        assertEquals(listOf("b", "a"), moved.clips.map { it.id })
        assertEquals(Transition.NONE, moved.clips[0].transitionIn)
        // Setting one on the first clip directly is ignored too.
        assertEquals(Transition.NONE, p.updateClip("a") { it.copy(transitionIn = Transition.ZOOM) }.clips[0].transitionIn)
    }

    @Test
    fun `duplicate inserts a copy right after the original`() {
        val p = project(video("a", 4), video("b", 4)).duplicateClip("a")
        assertEquals(3, p.clips.size)
        assertEquals("content://media/a", p.clips[1].uri)
        assertTrue(p.clips[1].id != "a")
    }

    @Test
    fun `overlays are packed into lanes without overlapping`() {
        var p = project(video("a", 20))
        val ids = ArrayList<String>()
        repeat(3) {
            val (next, overlay) = p.addOverlay(OverlayContent.Text("hi"), 1 * SECOND)!!
            p = next
            ids += overlay.id
        }
        assertEquals(listOf(0, 1, 2), p.overlays.map { it.lane })
        // One that doesn't overlap goes back on the first lane.
        val (later, o) = p.addOverlay(OverlayContent.Emoji("🔥"), 10 * SECOND)!!
        assertEquals(0, o.lane)
        // Dragging it onto a busy stretch moves it to a free lane rather than overlapping.
        val moved = later.placeOverlay(o.id, 1 * SECOND, o.durationUs)
        assertEquals(3, moved.overlays.first { it.id == o.id }.lane)
    }

    @Test
    fun `adding an overlay fails once every lane is busy`() {
        var p = project(video("a", 20))
        repeat(MAX_OVERLAY_LANES) { p = p.addOverlay(OverlayContent.Text("x"), 0)!!.first }
        assertNull(p.addOverlay(OverlayContent.Text("one too many"), 0))
    }

    @Test
    fun `overlay split keeps animations on the outer edges`() {
        val (p, o) = project(video("a", 20)).addOverlay(OverlayContent.Text("hi"), 0)!!
        val animated = p.copy(overlays = p.overlays.map { it.copy(animIn = OverlayAnim.POP, animOut = OverlayAnim.FADE) })
        val split = animated.splitOverlayAt(o.id, 1 * SECOND)!!
        val (left, right) = split.overlays.sortedBy { it.startUs }
        assertEquals(OverlayAnim.POP, left.animIn)
        assertEquals(OverlayAnim.NONE, left.animOut)
        assertEquals(OverlayAnim.NONE, right.animIn)
        assertEquals(OverlayAnim.FADE, right.animOut)
        assertEquals(o.durationUs, left.durationUs + right.durationUs)
    }

    @Test
    fun `audio keeps its sync when its head is trimmed`() {
        val p = project(video("a", 30)).addAudio(music("m", 20, startSeconds = 5))!!
        val trimmed = p.placeAudio("m", startUs = 7 * SECOND, trimStartUs = 2 * SECOND)
        val m = trimmed.audio[0]
        assertEquals(7 * SECOND, m.startUs)
        assertEquals(25 * SECOND, m.endUs)
        val (left, right) = trimmed.splitAudioAt("m", 10 * SECOND)!!.audio.sortedBy { it.startUs }
        assertEquals(left.trimEndUs, right.trimStartUs)
        assertEquals(10 * SECOND, right.startUs)
    }

    @Test
    fun `detaching audio mutes the clip and lines the sound up underneath it`() {
        val p = project(video("a", 4), video("b", 10).copy(trimStartUs = 2 * SECOND, trimEndUs = 6 * SECOND))
        val out = p.extractAudio("b")!!
        assertTrue(out.clips[1].muted)
        val a = out.audio.single()
        assertEquals(4 * SECOND, a.startUs)
        assertEquals(2 * SECOND, a.trimStartUs)
        assertEquals(6 * SECOND, a.trimEndUs)
        assertNull(project(photo("still")).extractAudio("still"))
    }

    @Test
    fun `part ranges cover the whole video with no sliver at the end`() {
        assertEquals(listOf(0L until 60 * SECOND), partRanges(60 * SECOND, 90 * SECOND))
        assertEquals(listOf(0L until 60 * SECOND), partRanges(60 * SECOND, null))
        val three = partRanges(200 * SECOND, 90 * SECOND)
        assertEquals(3, three.size)
        assertEquals(0L, three.first().first)
        assertEquals(200 * SECOND - 1, three.last().last)
        three.zipWithNext { a, b -> assertEquals(a.last + 1, b.first) }
        // 90.5 s must not become a 90 s part plus half a second.
        assertEquals(1, partRanges(90 * SECOND + SECOND / 2, 90 * SECOND).size)
        assertTrue(partRanges(0, 90 * SECOND).isEmpty())
    }

    @Test
    fun `slicing re-bases clips, overlays and audio`() {
        var p = project(video("a", 60), video("b", 60).copy(transitionIn = Transition.DIP_BLACK), video("c", 60))
        p = p.addOverlay(OverlayContent.Text("spans the cut"), 85 * SECOND, 10 * SECOND)!!.first
        p = p.addAudio(music("m", 180))!!

        val first = p.slice(0, 90 * SECOND)
        val second = p.slice(90 * SECOND, 180 * SECOND)
        assertEquals(90 * SECOND, first.durationUs)
        assertEquals(90 * SECOND, second.durationUs)

        // Clip b is cut in half; the second half starts 30 s into its source.
        assertEquals(listOf("a", "b"), first.clips.map { it.id })
        assertEquals(30 * SECOND, first.clips[1].trimEndUs)
        assertEquals(Transition.DIP_BLACK, first.clips[1].transitionIn)
        assertEquals(30 * SECOND, second.clips[0].trimStartUs)
        assertEquals(Transition.NONE, second.clips[0].transitionIn)

        // The caption continues across the boundary instead of vanishing.
        assertEquals(85 * SECOND, first.overlays.single().startUs)
        assertEquals(5 * SECOND, first.overlays.single().durationUs)
        assertEquals(0L, second.overlays.single().startUs)
        assertEquals(5 * SECOND, second.overlays.single().durationUs)

        // Music picks up exactly where the first part left off.
        assertEquals(90 * SECOND, second.audio.single().trimStartUs)
        assertEquals(0L, second.audio.single().startUs)
    }

    @Test
    fun `projects survive a round trip through JSON`() {
        var p = project(video("a", 5), photo("b"))
        p = p.addOverlay(OverlayContent.Text("Hello"), 0)!!.first
        p = p.addOverlay(OverlayContent.Emoji("🎬"), 0)!!.first
        p = p.addOverlay(OverlayContent.Image("content://x", 10, 20), 0)!!.first
        p = p.addAudio(music("m", 4))!!
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = false }
        val text = json.encodeToString(Project.serializer(), p)
        assertEquals(p, json.decodeFromString(Project.serializer(), text))
        // Unknown fields from a newer app version are ignored rather than fatal.
        val newer = text.replaceFirst("{", "{\"somethingNew\":42,")
        assertEquals(p, json.decodeFromString(Project.serializer(), newer))
    }

    @Test
    fun `time formatting`() {
        assertEquals("0:00.0", formatTime(0))
        assertEquals("1:23.4", formatTime(83_400_000))
        assertEquals("1:23", formatTime(83_400_000, tenths = false))
        assertFalse(formatTime(-5).contains('-'))
    }
}
