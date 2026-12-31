package com.cuts.editor

import com.cuts.editor.engine.speech.Downsampler
import com.cuts.editor.engine.speech.Recognizer
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Clip
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Project
import com.cuts.editor.model.Stretch
import com.cuts.editor.model.Transcript
import com.cuts.editor.model.Transition
import com.cuts.editor.model.Word
import com.cuts.editor.model.cues
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.keepStretches
import com.cuts.editor.model.planSilenceCut
import com.cuts.editor.model.withTranscript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

class SilencesTest {

    private fun s(from: Double, to: Double) = Stretch(Math.round(from * 1_000_000), Math.round(to * 1_000_000))

    private fun video(id: String, seconds: Long = 20) = Clip(
        id = id, uri = "content://$id", kind = MediaKind.VIDEO, sourceDurationUs = seconds * 1_000_000,
        width = 1080, height = 1920, hasAudio = true, trimEndUs = seconds * 1_000_000,
    )

    private fun project(vararg clips: Clip) =
        Project(id = "p", name = "T", createdAt = 0, updatedAt = 0, ratio = AspectRatio.R9_16, clips = clips.toList())

    // ---- Deciding what to keep ----

    @Test
    fun pauses_between_sentences_are_cut_with_a_little_room_left_either_side() {
        // Talk from 1 to 4 s, 6 to 9 s and 9.3 to 12 s, in a 14 s clip.
        val plan = planSilenceCut(listOf(s(1.0, 4.0), s(6.0, 9.0), s(9.3, 12.0)), 0, 14_000_000, minPauseUs = 600_000, padUs = 100_000)
        // The 0.3 s breath between the last two is too short to cut; they stay as one.
        assertEquals(listOf(s(0.9, 4.1), s(5.9, 12.1)), plan.keep)
        // Three pauses go: the second of quiet before, the gap in the middle, the tail.
        assertEquals(3, plan.pauses)
        assertEquals(14_000_000L - 3_200_000L - 6_200_000L, plan.removedUs)
    }

    @Test
    fun short_quiet_at_either_end_is_left_alone() {
        val plan = planSilenceCut(listOf(s(0.3, 5.0), s(7.0, 9.8)), 0, 10_000_000, minPauseUs = 600_000, padUs = 100_000)
        assertEquals(listOf(s(0.0, 5.1), s(6.9, 10.0)), plan.keep)
        assertEquals(1, plan.pauses)
        assertEquals(1_800_000L, plan.removedUs)
    }

    @Test
    fun a_longer_minimum_keeps_more_pauses_in() {
        val speech = listOf(s(0.0, 3.0), s(3.8, 6.0), s(8.0, 10.0))
        assertEquals(3, planSilenceCut(speech, 0, 10_000_000, 500_000, 80_000).keep.size)
        assertEquals(2, planSilenceCut(speech, 0, 10_000_000, 1_000_000, 80_000).keep.size)
        assertEquals(1, planSilenceCut(speech, 0, 10_000_000, 3_000_000, 80_000).keep.size)
        assertEquals(0L, planSilenceCut(speech, 0, 10_000_000, 3_000_000, 80_000).removedUs)
    }

    @Test
    fun only_the_trimmed_part_of_the_clip_is_considered() {
        // The clip uses 5 s to 12 s of its file. Speech before and after that is not its business.
        val plan = planSilenceCut(listOf(s(1.0, 6.0), s(8.0, 20.0)), 5_000_000, 12_000_000, 600_000, 100_000)
        assertEquals(listOf(s(5.0, 6.1), s(7.9, 12.0)), plan.keep)
        assertTrue(plan.keep.all { it.startUs >= 5_000_000 && it.endUs <= 12_000_000 })
    }

    @Test
    fun a_clip_with_no_speech_is_not_cut_to_nothing() {
        val quiet = planSilenceCut(emptyList(), 0, 8_000_000, 600_000, 100_000)
        assertEquals(listOf(s(0.0, 8.0)), quiet.keep)
        assertEquals(0, quiet.pauses)
        // Padding wide enough to close every gap leaves everything in, too.
        val padded = planSilenceCut(listOf(s(1.0, 2.0), s(3.0, 4.0)), 0, 4_500_000, 600_000, 500_000)
        assertEquals(1, padded.keep.size)
    }

    // ---- Doing the cut ----

    @Test
    fun the_clip_becomes_one_piece_per_stretch_and_keeps_what_belongs_at_its_ends() {
        val talk = video("a").copy(transitionIn = Transition.DIP_BLACK, audioFadeInUs = 200_000, audioFadeOutUs = 300_000, volume = 0.8f)
        val p = project(video("intro", 2), talk, video("outro", 2))
        val cut = p.keepStretches("a", listOf(s(0.9, 4.1), s(5.9, 12.1)))
        assertEquals(4, cut.clips.size)
        val (first, second) = cut.clips[1] to cut.clips[2]
        assertEquals("a", first.id)
        assertTrue(second.id != "a")
        assertEquals(900_000L to 4_100_000L, first.trimStartUs to first.trimEndUs)
        assertEquals(5_900_000L to 12_100_000L, second.trimStartUs to second.trimEndUs)
        assertEquals(Transition.DIP_BLACK to Transition.NONE, first.transitionIn to second.transitionIn)
        assertEquals(200_000L to 0L, first.audioFadeInUs to first.audioFadeOutUs)
        assertEquals(0L to 300_000L, second.audioFadeInUs to second.audioFadeOutUs)
        assertEquals(0.8f, second.volume)
        assertEquals(p.durationUs - (20_000_000 - 3_200_000 - 6_200_000), cut.durationUs)
    }

    @Test
    fun cutting_nothing_changes_nothing() {
        val p = project(video("a"))
        assertSame(p, p.keepStretches("a", listOf(s(0.0, 20.0))))
        assertSame(p, p.keepStretches("a", emptyList()))
        assertSame(p, p.keepStretches("nope", listOf(s(1.0, 2.0))))
    }

    @Test
    fun captions_stay_with_their_words_when_the_pauses_go() {
        // "hello there" at 1 s, "good morning" at 6 s; four seconds of nothing between.
        val words = listOf(
            Word("hello", 1_000_000, 1_400_000), Word("there", 1_500_000, 1_900_000),
            Word("good", 6_000_000, 6_400_000, afterPause = true), Word("morning", 6_500_000, 7_000_000),
        )
        val p = project(video("a")).withTranscript("content://a", Transcript(words = words))
        val plan = planSilenceCut(listOf(s(1.0, 1.9), s(6.0, 7.0)), 0, 20_000_000, 600_000, 100_000)
        val cut = p.keepStretches("a", plan.keep)
        val cues = cut.cues()
        assertEquals(listOf("hello there", "good morning"), cues.map { it.text })
        // "hello" was a second in; with the quiet before it gone it is 0.1 s in.
        assertEquals(100_000L, cues[0].startUs)
        // The first piece is 1.1 s long, and "good" is 0.1 s into the second.
        assertEquals(1_200_000L, cues[1].startUs)
    }

    // ---- The pieces under the recogniser ----

    @Test
    fun sound_is_brought_down_to_sixteen_thousand_samples_a_second() {
        for (rate in listOf(48_000, 44_100, 22_050, 16_000, 8_000)) {
            val out = ArrayList<Float>()
            val down = Downsampler(rate) { out += it }
            // One second of a 440 Hz tone.
            for (i in 0 until rate) down.add(sin(2 * PI * 440 * i / rate).toFloat())
            assertTrue("$rate Hz gave ${out.size} samples", abs(out.size - 16_000) <= 2)
            // Still a 440 Hz tone: it crosses zero 880 times a second.
            val crossings = out.zipWithNext().count { (a, b) -> (a < 0) != (b < 0) }
            assertTrue("$rate Hz: $crossings zero crossings", abs(crossings - 880) <= 4)
            assertTrue("level lost at $rate Hz: ${out.max()}", out.max() > 0.85f)
        }
    }

    @Test
    fun what_16_khz_cannot_hold_is_averaged_away_not_folded_back() {
        // 15 kHz is above what 16 kHz sampling can carry. Dropping samples would turn it into a
        // loud 1 kHz whistle; averaging leaves little of it.
        val out = ArrayList<Float>()
        val down = Downsampler(48_000) { out += it }
        for (i in 0 until 48_000) down.add(sin(2 * PI * 15_000 * i / 48_000).toFloat())
        assertTrue("leftover level ${out.maxOf { abs(it) }}", out.maxOf { abs(it) } < 0.4f)
    }

    @Test
    fun words_take_their_times_from_the_model_when_it_gives_them() {
        // Tokens as a model returns them: a leading space opens a word.
        val tokens = listOf(" After", " early", " night", "fall", ",", " the", " lamps")
        val times = listOf(0.2f, 0.6f, 1.0f, 1.3f, 1.5f, 1.8f, 2.1f)
        val words = Recognizer.wordsOf("After early nightfall, the lamps", tokens, times, 10_000_000, 13_000_000)
        assertEquals(listOf("After", "early", "nightfall,", "the", "lamps"), words.map { it.text })
        assertEquals(10_200_000L, words[0].startUs)
        assertEquals(11_000_000L, words[2].startUs)
        assertEquals("a word ends where the next begins", words[1].startUs, words[0].endUs)
        assertEquals(13_000_000L, words.last().endUs)
    }

    @Test
    fun without_times_from_the_model_words_share_the_stretch_by_length() {
        val words = Recognizer.wordsOf("  one considerable word  ", listOf(" one", " considerable", " word"), emptyList(), 0, 3_000_000)
        assertEquals(listOf("one", "considerable", "word"), words.map { it.text })
        assertEquals(0L, words.first().startUs)
        assertEquals(3_000_000L, words.last().endUs)
        assertTrue(words[1].endUs - words[1].startUs > words[0].endUs - words[0].startUs)
        // Tokens that don't spell out the text (scripts split mid-letter) are not trusted for timing.
        val odd = Recognizer.wordsOf("नमस्ते दुनिया", listOf("\u0928\u092e", "\u0938\u094d", "\u0924\u0947 \u0926\u0941", "\u0928\u093f\u092f\u093e"), listOf(0.1f, 0.2f, 0.3f, 0.4f), 0, 2_000_000)
        assertEquals(listOf("नमस्ते", "दुनिया"), odd.map { it.text })
        assertEquals(0L, odd.first().startUs)
        assertTrue(Recognizer.wordsOf("   ", emptyList(), emptyList(), 0, 1000).isEmpty())
    }

    @Test
    fun a_model_stuck_on_a_word_is_cut_short_and_ordinary_speech_is_left_alone() {
        assertEquals("to the state capital every every", Recognizer.collapseRepeats("to the state capital every every every every every every"))
        assertEquals("go to the to the end", Recognizer.collapseRepeats("go to the to the to the to the end"))
        assertEquals("one two three one two three x", Recognizer.collapseRepeats("one two three one two three one two three one two three x"))
        // Saying a thing twice is ordinary; so is a sentence with a word that comes back later.
        assertEquals("no no not that", Recognizer.collapseRepeats("no no not that"))
        assertEquals("the cat and the dog and the bird", Recognizer.collapseRepeats("the cat and the dog and the bird"))
        assertEquals("बहुत बहुत धन्यवाद", Recognizer.collapseRepeats("बहुत बहुत बहुत बहुत धन्यवाद"))
        assertEquals("", Recognizer.collapseRepeats("   "))
        assertEquals("spaces tidied", Recognizer.collapseRepeats("  spaces   tidied "))
    }
}
