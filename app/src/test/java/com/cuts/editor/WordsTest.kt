package com.cuts.editor

import com.cuts.editor.engine.RenderSnapshot
import com.cuts.editor.engine.overlayPoseAt
import com.cuts.editor.engine.revealEnd
import com.cuts.editor.engine.revealUnits
import com.cuts.editor.engine.revealedUnits
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.Clip
import com.cuts.editor.model.FontChoice
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayAnim
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.OverlayLoop
import com.cuts.editor.model.Project
import com.cuts.editor.model.ReversedFrom
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.TextReveal
import com.cuts.editor.model.Transcript
import com.cuts.editor.model.Word
import com.cuts.editor.model.cues
import com.cuts.editor.model.spokenSources
import com.cuts.editor.model.textStyle
import com.cuts.editor.model.withTextStyle
import com.cuts.editor.model.withTranscript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class WordsTest {

    private fun video(id: String, seconds: Long = 10, hasAudio: Boolean = true) = Clip(
        id = id, uri = "content://$id", kind = MediaKind.VIDEO, sourceDurationUs = seconds * 1_000_000,
        width = 1080, height = 1920, hasAudio = hasAudio, trimEndUs = seconds * 1_000_000,
    )

    private fun project(vararg clips: Clip) =
        Project(id = "p", name = "T", createdAt = 0, updatedAt = 0, ratio = AspectRatio.R9_16, clips = clips.toList())

    private fun sound(id: String, kind: AudioKind, startUs: Long = 0) =
        AudioClip(id = id, uri = "content://$id", name = id, kind = kind, sourceDurationUs = 8_000_000, trimEndUs = 8_000_000, startUs = startUs)

    private fun text(reveal: TextReveal = TextReveal.ALL) = Overlay(
        id = "o", startUs = 1_000_000, durationUs = 4_000_000, content = OverlayContent.Text("hello brave new world", reveal = reveal),
    )

    // ---- What gets listened to ----

    @Test
    fun captions_listen_to_clips_and_voice_but_not_music_stills_or_silence() {
        val p = project(
            video("a"), video("mute").copy(muted = true), video("quiet", hasAudio = false),
            video("still").copy(kind = MediaKind.IMAGE), video("back").copy(reversedFrom = ReversedFrom(uri = "content://orig", sourceDurationUs = 10_000_000, trimStartUs = 0, trimEndUs = 10_000_000)),
        ).copy(audio = listOf(sound("song", AudioKind.MUSIC), sound("voice", AudioKind.VOICE), sound("off", AudioKind.VOICE).copy(volume = 0f)))
        assertEquals(listOf("content://a", "content://voice"), p.spokenSources().map { it.uri })
    }

    @Test
    fun a_file_used_twice_is_listened_to_once_across_everything_in_use() {
        val a = video("a", 60)
        val p = project(a.copy(id = "a1", trimStartUs = 5_000_000, trimEndUs = 12_000_000), video("b"), a.copy(id = "a2", trimStartUs = 30_000_000, trimEndUs = 41_000_000))
        val sources = p.spokenSources()
        assertEquals(2, sources.size)
        assertEquals(5_000_000L to 41_000_000L, sources[0].startUs to sources[0].endUs)
        assertEquals("Clip 1", sources[0].label)
    }

    @Test
    fun a_muted_clip_shows_no_captions_and_its_detached_sound_shows_them_where_it_was_moved() {
        val words = listOf(Word("good", 1_000_000, 1_400_000), Word("morning", 1_500_000, 2_000_000))
        val heard = project(video("a")).withTranscript("content://a", Transcript(words = words))
        assertEquals(1_000_000L, heard.cues().single().startUs)
        // Sound detached: the clip goes quiet and a sound with the same file appears, here moved 3 s later.
        val detached = heard.copy(
            clips = heard.clips.map { it.copy(muted = true) },
            audio = listOf(AudioClip(id = "x", uri = "content://a", name = "a", kind = AudioKind.EXTRACTED, sourceDurationUs = 10_000_000, trimEndUs = 10_000_000, startUs = 3_000_000)),
        )
        assertEquals("once, with the sound, not twice", listOf(4_000_000L), detached.cues().map { it.startUs })
    }

    @Test
    fun the_caption_on_screen_is_found_at_any_moment() {
        val words = (0 until 40).map { Word("w$it", it * 1_000_000L, it * 1_000_000L + 400_000, afterPause = true) }
        val p = project(video("a", 60)).withTranscript("content://a", Transcript(words = words))
        val snapshot = RenderSnapshot.of(p)
        assertEquals(40, snapshot.cues.size)
        assertEquals("w0", snapshot.cueAt(0)?.text)
        assertEquals("w17", snapshot.cueAt(17_200_000)?.text)
        assertNull("between captions there is none", snapshot.cueAt(17_900_000))
        assertEquals("w39", snapshot.cueAt(39_100_000)?.text)
        assertNull(snapshot.cueAt(59_000_000))
        // Hidden captions are not drawn at all.
        assertTrue(RenderSnapshot.of(p.copy(captionStyle = p.captionStyle.copy(visible = false))).cues.isEmpty())
    }

    // ---- Text that arrives a piece at a time ----

    @Test
    fun text_counts_its_words_and_letters() {
        assertEquals(4, revealUnits("hello brave new world", TextReveal.WORDS))
        assertEquals(18, revealUnits("hello brave new world", TextReveal.LETTERS))
        assertEquals(3, revealUnits("  two\nlines here ", TextReveal.WORDS))
        assertEquals(1, revealUnits("anything at all", TextReveal.ALL))
        assertEquals(1, revealUnits("", TextReveal.WORDS))
    }

    @Test
    fun words_arrive_one_at_a_time_and_are_all_there_in_time_to_read() {
        // Four words, a word every 0.22 s.
        assertEquals(1, revealedUnits(4, TextReveal.WORDS, 0, 4_000_000))
        assertEquals(2, revealedUnits(4, TextReveal.WORDS, 230_000, 4_000_000))
        assertEquals(4, revealedUnits(4, TextReveal.WORDS, 700_000, 4_000_000))
        assertEquals(4, revealedUnits(4, TextReveal.WORDS, 3_900_000, 4_000_000))
        // Thirty words on screen for two seconds can't take 6.6 s: they are all there by 1.2 s.
        assertTrue(revealedUnits(30, TextReveal.WORDS, 600_000, 2_000_000) in 14..16)
        assertEquals(30, revealedUnits(30, TextReveal.WORDS, 1_200_000, 2_000_000))
        assertEquals("before it starts, the first piece", 1, revealedUnits(4, TextReveal.WORDS, -50_000, 4_000_000))
        assertEquals(7, revealedUnits(7, TextReveal.ALL, 0, 4_000_000))
    }

    @Test
    fun the_visible_part_of_the_text_ends_after_the_last_arrived_piece() {
        val t = "hello brave new world"
        assertEquals("hello", t.substring(0, revealEnd(t, TextReveal.WORDS, 1)))
        assertEquals("hello brave", t.substring(0, revealEnd(t, TextReveal.WORDS, 2)))
        assertEquals(t, t.substring(0, revealEnd(t, TextReveal.WORDS, 4)))
        assertEquals(t, t.substring(0, revealEnd(t, TextReveal.WORDS, 99)))
        assertEquals("h", t.substring(0, revealEnd(t, TextReveal.LETTERS, 1)))
        assertEquals("hello b", t.substring(0, revealEnd(t, TextReveal.LETTERS, 6)))
        assertEquals(t.length, revealEnd(t, TextReveal.ALL, 1))
        val lines = "one\ntwo  three"
        assertEquals("one\ntwo", lines.substring(0, revealEnd(lines, TextReveal.WORDS, 2)))
    }

    // ---- Movement ----

    @Test
    fun new_ways_in_start_off_stage_and_end_exactly_in_place() {
        for (anim in listOf(OverlayAnim.SLIDE_LEFT, OverlayAnim.SLIDE_RIGHT, OverlayAnim.SPIN, OverlayAnim.BOUNCE)) {
            val o = text().copy(x = 0.1f, y = -0.2f, rotation = 10f, animIn = anim)
            val start = overlayPoseAt(o, o.startUs)
            val settled = overlayPoseAt(o, o.startUs + Overlay.ANIM_US)
            assertTrue("$anim should start invisible", start.alpha < 0.05f)
            assertEquals("$anim x", 0.1f, settled.x, 1e-4f)
            assertEquals("$anim y", -0.2f, settled.y, 1e-4f)
            assertEquals("$anim turn", 10f, settled.rotation, 1e-3f)
            assertEquals("$anim size", 1f, settled.scale, 1e-4f)
            assertEquals("$anim alpha", 1f, settled.alpha, 1e-4f)
        }
        val left = overlayPoseAt(text().copy(animIn = OverlayAnim.SLIDE_LEFT), 1_050_000)
        val right = overlayPoseAt(text().copy(animIn = OverlayAnim.SLIDE_RIGHT), 1_050_000)
        assertTrue(left.x < -0.3f && right.x > 0.3f)
        assertTrue("a bounce comes down from above", overlayPoseAt(text().copy(animIn = OverlayAnim.BOUNCE), 1_020_000).y > 0.2f)
    }

    @Test
    fun movement_that_repeats_stays_small_and_comes_back_to_where_it_began() {
        val base = text().copy(x = 0.2f, y = 0.3f)
        fun poseAt(loop: OverlayLoop, sinceStartUs: Long) = overlayPoseAt(base.copy(loop = loop), base.startUs + sinceStartUs)
        // Still means still.
        assertEquals(overlayPoseAt(base, 2_000_000), poseAt(OverlayLoop.NONE, 1_000_000))
        // A pulse grows and shrinks by a few percent, once every 0.9 s.
        val sizes = (0..90).map { poseAt(OverlayLoop.PULSE, it * 10_000L).scale }
        assertTrue(sizes.max() in 1.04f..1.07f && sizes.min() in 0.93f..0.96f)
        assertEquals(sizes.first(), poseAt(OverlayLoop.PULSE, 900_000).scale, 1e-3f)
        // Floating moves up and down a little; wiggling turns a few degrees each way.
        assertTrue((0..240).map { poseAt(OverlayLoop.FLOAT, it * 10_000L).y }.let { it.max() - it.min() } in 0.02f..0.04f)
        assertTrue((0..50).map { poseAt(OverlayLoop.WIGGLE, it * 10_000L).rotation }.let { it.max() in 3f..4.1f && it.min() in -4.1f..-3f })
        // Blinking never disappears entirely, so the text can always be read.
        assertTrue((0..100).map { poseAt(OverlayLoop.BLINK, it * 10_000L).alpha }.min() >= 0.19f)
        // None of them moves the layer sideways.
        for (loop in OverlayLoop.entries) assertEquals(0.2f, poseAt(loop, 333_000).x, 1e-6f)
    }

    // ---- Saved styles ----

    @Test
    fun a_saved_style_carries_the_look_and_never_the_words_or_the_place() {
        val styled = text().copy(
            animIn = OverlayAnim.BOUNCE, animOut = OverlayAnim.FADE, loop = OverlayLoop.PULSE,
            content = OverlayContent.Text("SALE", font = FontChoice.POSTER, color = 0xFFFFE04A.toInt(), style = TextLook.BOX, accent = 0xFF000000.toInt(), size = 0.12f, allCaps = true, reveal = TextReveal.WORDS),
        )
        val saved = styled.textStyle()!!
        val other = Overlay(id = "other", startUs = 9_000_000, durationUs = 1_000_000, x = 0.4f, y = -0.5f, scale = 1.5f, content = OverlayContent.Text("thank you"))
        val applied = other.withTextStyle(saved)
        assertEquals("thank you", (applied.content as OverlayContent.Text).text)
        assertEquals(listOf(0.4f, -0.5f, 1.5f), listOf(applied.x, applied.y, applied.scale))
        assertEquals(9_000_000L, applied.startUs)
        assertEquals(saved, applied.textStyle())
        // Applying it to something that isn't text changes nothing.
        val sticker = other.copy(content = OverlayContent.Emoji("🔥"))
        assertEquals(sticker, sticker.withTextStyle(saved))
        assertNull(sticker.textStyle())
        assertTrue(abs((applied.content as OverlayContent.Text).size - 0.12f) < 1e-6f)
    }
}
