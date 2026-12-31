package com.cuts.editor

import com.cuts.editor.data.DeviceInfo
import com.cuts.editor.data.DeviceTier
import com.cuts.editor.engine.ProxyPolicy
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.Clip
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.MediaUse
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.mediaRefs
import com.cuts.editor.model.relinkAudio
import com.cuts.editor.model.relinkImageLayer
import com.cuts.editor.model.relinkVisual
import com.cuts.editor.model.remapMedia
import com.cuts.editor.model.withoutMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaLinksTest {

    private fun video(id: String, uri: String, seconds: Long = 10, width: Int = 1920, height: Int = 1080, fps: Int = 30) = Clip(
        id = id, uri = uri, kind = MediaKind.VIDEO, name = id, sourceDurationUs = seconds * 1_000_000,
        width = width, height = height, hasAudio = true, frameRate = fps, trimEndUs = seconds * 1_000_000,
    )

    private fun photo(id: String, uri: String) = Clip(
        id = id, uri = uri, kind = MediaKind.IMAGE, name = id, sourceDurationUs = 3_000_000, width = 4000, height = 3000, trimEndUs = 3_000_000,
    )

    private fun music(id: String, uri: String, seconds: Long = 30) = AudioClip(
        id = id, uri = uri, name = "Song", kind = AudioKind.MUSIC, sourceDurationUs = seconds * 1_000_000,
        trimEndUs = seconds * 1_000_000, startUs = 0,
    )

    private fun project(clips: List<Clip>, audio: List<AudioClip> = emptyList(), overlays: List<Overlay> = emptyList()) =
        Project(id = "p", name = "Test", createdAt = 0, updatedAt = 0, clips = clips, audio = audio, overlays = overlays)

    private fun imageLayer(uri: String) = Overlay(
        id = "o", content = OverlayContent.Image(uri, 100, 100), startUs = 0, durationUs = 2_000_000,
    )

    @Test
    fun a_file_used_twice_is_listed_once() {
        val p = project(listOf(video("a", "content://1"), photo("b", "content://2"), video("c", "content://1")))
        val refs = p.mediaRefs()
        assertEquals(listOf("content://1", "content://2"), refs.map { it.uri })
        assertEquals(2, refs[0].uses)
        assertEquals(MediaUse.VIDEO, refs[0].use)
        assertEquals(MediaUse.PHOTO, refs[1].use)
    }

    @Test
    fun sound_detached_from_a_clip_is_found_with_its_video() {
        val p = project(
            clips = listOf(video("a", "content://1")),
            audio = listOf(music("m", "content://1").copy(kind = AudioKind.EXTRACTED), music("n", "content://song")),
            overlays = listOf(imageLayer("content://logo")),
        )
        val refs = p.mediaRefs().associateBy { it.uri }
        assertEquals(3, refs.size)
        assertEquals(MediaUse.VIDEO, refs.getValue("content://1").use)
        assertEquals(2, refs.getValue("content://1").uses)
        assertEquals(MediaUse.AUDIO, refs.getValue("content://song").use)
        assertEquals(MediaUse.IMAGE_LAYER, refs.getValue("content://logo").use)
    }

    @Test
    fun relinking_to_a_shorter_video_pulls_the_trim_in_and_keeps_the_edit() {
        val original = video("a", "content://old", seconds = 10).copy(trimStartUs = 2_000_000, trimEndUs = 9_000_000, speed = 2f, volume = 0.5f)
        val p = project(listOf(original, video("b", "content://other")))
        val shorter = video("x", "content://new", seconds = 6, width = 1280, height = 720)

        val relinked = p.relinkVisual("content://old", shorter)

        val clip = relinked.clips[0]
        assertEquals("a", clip.id)
        assertEquals("content://new", clip.uri)
        assertEquals(6_000_000, clip.sourceDurationUs)
        assertEquals(2_000_000, clip.trimStartUs)
        assertEquals(6_000_000, clip.trimEndUs)
        assertEquals(1280, clip.width)
        assertEquals(2f, clip.speed)
        assertEquals(0.5f, clip.volume)
        assertEquals("content://other", relinked.clips[1].uri)
    }

    @Test
    fun relinking_never_leaves_an_empty_or_inverted_trim() {
        val original = video("a", "content://old", seconds = 60).copy(trimStartUs = 50_000_000, trimEndUs = 55_000_000)
        val tiny = video("x", "content://new", seconds = 1)
        val clip = project(listOf(original)).relinkVisual("content://old", tiny).clips[0]
        assertTrue(clip.trimEndUs <= clip.sourceDurationUs)
        assertTrue(clip.trimStartUs >= 0)
        assertTrue("trim is ${clip.trimStartUs}..${clip.trimEndUs}", clip.trimEndUs - clip.trimStartUs >= Clip.MIN_DURATION_US)
    }

    @Test
    fun a_photo_keeps_the_length_it_was_given_when_relinked() {
        val shown = photo("a", "content://old").copy(sourceDurationUs = 5_000_000, trimEndUs = 5_000_000)
        val clip = project(listOf(shown)).relinkVisual("content://old", photo("x", "content://new")).clips[0]
        assertEquals(5_000_000, clip.durationUs)
        assertEquals("content://new", clip.uri)
    }

    @Test
    fun a_video_cannot_stand_in_for_a_photo() {
        val p = project(listOf(photo("a", "content://old")))
        assertEquals(p.clips, p.relinkVisual("content://old", video("x", "content://new")).clips)
    }

    @Test
    fun relinking_audio_and_picture_layers() {
        val p = project(
            clips = listOf(video("a", "content://v")),
            audio = listOf(music("m", "content://old", seconds = 30).copy(trimStartUs = 5_000_000, trimEndUs = 25_000_000)),
            overlays = listOf(imageLayer("content://logo")),
        )
        val audio = p.relinkAudio("content://old", "content://new", 10_000_000, "New song").audio[0]
        assertEquals("content://new", audio.uri)
        assertEquals("New song", audio.name)
        assertEquals(10_000_000, audio.trimEndUs)
        assertEquals(5_000_000, audio.trimStartUs)

        val layer = p.relinkImageLayer("content://logo", "content://logo2", 640, 480).overlays[0].content as OverlayContent.Image
        assertEquals("content://logo2", layer.uri)
        assertEquals(640, layer.width)
    }

    @Test
    fun removing_missing_media_keeps_everything_else() {
        val p = project(
            clips = listOf(video("a", "content://gone"), video("b", "content://here")),
            audio = listOf(music("m", "content://gone-song"), music("n", "content://song")),
            overlays = listOf(imageLayer("content://gone-logo")),
        )
        val left = p.withoutMedia(setOf("content://gone", "content://gone-song", "content://gone-logo"))
        assertEquals(listOf("b"), left.clips.map { it.id })
        assertEquals(listOf("n"), left.audio.map { it.id })
        assertTrue(left.overlays.isEmpty())
    }

    @Test
    fun remapping_follows_a_copied_project_folder() {
        val p = project(
            clips = listOf(video("a", "file:///data/projects/one/media/import_1.mp4"), video("b", "content://gallery/2")),
            audio = listOf(music("m", "file:///data/projects/one/media/voice.m4a")),
            overlays = listOf(imageLayer("file:///data/projects/one/media/import_2.png")),
        )
        val moved = p.remapMedia { it.replace("/projects/one/", "/projects/two/") }
        assertEquals("file:///data/projects/two/media/import_1.mp4", moved.clips[0].uri)
        assertEquals("content://gallery/2", moved.clips[1].uri)
        assertEquals("file:///data/projects/two/media/voice.m4a", moved.audio[0].uri)
        assertEquals("file:///data/projects/two/media/import_2.png", (moved.overlays[0].content as OverlayContent.Image).uri)
    }

    // ---- Which footage gets a lighter preview copy ----

    @Test
    fun phones_sold_as_4_gb_count_as_short_of_memory() {
        assertEquals(DeviceTier.LOW, DeviceInfo.tierFor(memoryMb = 3_700, lowRamFlag = false))
        assertEquals(DeviceTier.STANDARD, DeviceInfo.tierFor(memoryMb = 5_600, lowRamFlag = false))
        assertEquals(DeviceTier.LOW, DeviceInfo.tierFor(memoryMb = 7_500, lowRamFlag = true))
    }

    @Test
    fun only_heavy_video_gets_a_preview_copy() {
        val hd = video("a", "u1", width = 1920, height = 1080)
        val uhd = video("b", "u2", width = 3840, height = 2160)
        val uhdPortrait = video("c", "u3", width = 2160, height = 3840)
        val slowMo = video("d", "u4", width = 1280, height = 720, fps = 240)
        assertFalse(ProxyPolicy.needsProxy(hd, DeviceTier.STANDARD))
        assertTrue(ProxyPolicy.needsProxy(uhd, DeviceTier.STANDARD))
        assertTrue(ProxyPolicy.needsProxy(uhdPortrait, DeviceTier.STANDARD))
        assertTrue(ProxyPolicy.needsProxy(slowMo, DeviceTier.STANDARD))
        // A small phone struggles sooner.
        assertTrue(ProxyPolicy.needsProxy(hd, DeviceTier.LOW))
        assertFalse(ProxyPolicy.needsProxy(video("e", "u5", width = 1280, height = 720), DeviceTier.LOW))
        assertFalse(ProxyPolicy.needsProxy(photo("p", "u6"), DeviceTier.LOW))
    }

    @Test
    fun preview_copies_keep_the_shape_and_have_even_sides() {
        val portrait = ProxyPolicy.targetSize(video("a", "u", width = 2160, height = 3840), DeviceTier.STANDARD)
        assertEquals(720, portrait.width)
        assertEquals(1280, portrait.height)
        val wide = ProxyPolicy.targetSize(video("b", "u", width = 3840, height = 1608), DeviceTier.LOW)
        assertEquals(540, wide.height)
        assertEquals(0, wide.width % 2)
        assertEquals(3840f / 1608f, wide.width.toFloat() / wide.height, 0.01f)
        // Never enlarges.
        val small = ProxyPolicy.targetSize(video("c", "u", width = 640, height = 360, fps = 240), DeviceTier.STANDARD)
        assertEquals(640, small.width)
        assertEquals(360, small.height)
    }

    @Test
    fun a_preview_copy_is_remade_when_the_source_or_the_target_changes() {
        val clip = video("a", "content://1", width = 3840, height = 2160)
        val key = ProxyPolicy.key(clip, DeviceTier.STANDARD)
        assertEquals(key, ProxyPolicy.key(clip.copy(id = "other", trimStartUs = 1_000_000, speed = 2f), DeviceTier.STANDARD))
        assertNotEquals(key, ProxyPolicy.key(clip.copy(uri = "content://2"), DeviceTier.STANDARD))
        assertNotEquals(key, ProxyPolicy.key(clip.copy(sourceDurationUs = 5_000_000), DeviceTier.STANDARD))
        assertNotEquals(key, ProxyPolicy.key(clip, DeviceTier.LOW))
    }
}
