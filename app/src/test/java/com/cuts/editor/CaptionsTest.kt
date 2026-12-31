package com.cuts.editor

import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.CaptionStyle
import com.cuts.editor.model.Clip
import com.cuts.editor.model.CueSource
import com.cuts.editor.model.FreeCaption
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Project
import com.cuts.editor.model.Transcript
import com.cuts.editor.model.Word
import com.cuts.editor.model.addFreeCaption
import com.cuts.editor.model.cues
import com.cuts.editor.model.deleteCue
import com.cuts.editor.model.formatSrt
import com.cuts.editor.model.hasCaptions
import com.cuts.editor.model.parseSubtitles
import com.cuts.editor.model.placeFreeCaption
import com.cuts.editor.model.remapMedia
import com.cuts.editor.model.setCueText
import com.cuts.editor.model.splitClipAt
import com.cuts.editor.model.spread
import com.cuts.editor.model.withTranscript
import com.cuts.editor.model.withoutCaptions
import com.cuts.editor.model.withoutMedia
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CaptionsTest {

    private fun video(id: String, seconds: Long = 10) = Clip(
        id = id, uri = "content://$id", kind = MediaKind.VIDEO, sourceDurationUs = seconds * 1_000_000,
        width = 1080, height = 1920, hasAudio = true, trimEndUs = seconds * 1_000_000,
    )

    private fun project(vararg clips: Clip) =
        Project(id = "p", name = "T", createdAt = 0, updatedAt = 0, ratio = AspectRatio.R9_16, clips = clips.toList())

    /** "one two three ... " with a word every half second, each 0.4 s long, from [fromS] seconds. */
    private fun words(vararg texts: String, fromS: Double = 0.0, stepS: Double = 0.5) = texts.mapIndexed { i, t ->
        Word(t, ((fromS + i * stepS) * 1_000_000).toLong(), ((fromS + i * stepS + 0.4) * 1_000_000).toLong())
    }

    private val eight = words("one", "two", "three", "four", "five", "six", "seven", "eight")

    // ---- From words to captions ----

    @Test
    fun words_are_grouped_into_captions_of_the_chosen_length() {
        val p = project(video("a")).withTranscript("content://a", Transcript("en", "tiny", eight))
        val cues = p.cues()
        assertEquals(listOf("one two three four", "five six seven eight"), cues.map { it.text })
        assertEquals(0L, cues[0].startUs)
        // The first gives way exactly when the second begins.
        assertEquals(2_000_000L, cues[0].endUs)
        assertEquals(2_000_000L, cues[1].startUs)
        assertEquals(CueSource.Media("content://a", 0, 3), cues[0].source)

        val two = p.copy(captionStyle = CaptionStyle(maxWords = 2)).cues()
        assertEquals(4, two.size)
        assertEquals("three four", two[1].text)
        val one = p.copy(captionStyle = CaptionStyle(maxWords = 1)).cues()
        assertEquals(8, one.size)
    }

    @Test
    fun a_pause_always_starts_a_new_caption() {
        val spoken = words("so", "anyway") + words("here", "we", "go", fromS = 3.0)
        val cues = project(video("a")).withTranscript("content://a", Transcript(words = spoken)).cues()
        assertEquals(listOf("so anyway", "here we go"), cues.map { it.text })
        // Nothing follows closely, so the first lingers a moment after its last word, then goes.
        assertEquals(900_000L + 250_000L, cues[0].endUs)

        // The recogniser can mark a pause too short to see in the timing.
        val marked = eight.mapIndexed { i, w -> if (i == 2) w.copy(afterPause = true) else w }
        assertEquals("one two", project(video("a")).withTranscript("content://a", Transcript(words = marked)).cues().first().text)
    }

    @Test
    fun long_words_break_a_caption_before_it_gets_too_wide() {
        val long = words("internationalisation", "misunderstanding", "responsibilities", "characteristically")
        val cues = project(video("a")).copy(captionStyle = CaptionStyle(maxWords = 8)).withTranscript("content://a", Transcript(words = long)).cues()
        assertTrue(cues.size >= 2)
        assertTrue(cues.all { it.text.length <= 42 })
    }

    // ---- Captions follow the footage ----

    @Test
    fun trimming_a_clip_keeps_only_the_words_still_in_it() {
        val a = video("a").copy(trimStartUs = 1_000_000, trimEndUs = 3_000_000)   // words three..six
        val cues = project(a).withTranscript("content://a", Transcript(words = eight)).cues()
        assertEquals(listOf("three four five six"), cues.map { it.text })
        // "three" starts at 1.0 s in the file, which is now the very start of the timeline.
        assertEquals(0L, cues[0].startUs)
        assertEquals(listOf(0L, 500_000L, 1_000_000L, 1_500_000L), cues[0].words.map { it.startUs })
    }

    @Test
    fun speed_and_position_move_the_captions_with_the_clip() {
        val intro = video("intro", 4)
        val talk = video("a").copy(speed = 2f)
        val cues = project(intro, talk).withTranscript("content://a", Transcript(words = eight)).cues()
        // After a 4 s intro, at double speed: "one" at 4.0 s, "five" (2.0 s into the file) at 5.0 s.
        assertEquals(4_000_000L, cues[0].startUs)
        assertEquals(5_000_000L, cues[1].startUs)
        assertEquals(4_250_000L, cues[0].words[1].startUs)
    }

    @Test
    fun cutting_a_clip_in_two_keeps_every_word_exactly_once() {
        val p = project(video("a")).withTranscript("content://a", Transcript(words = eight))
        // The cut falls inside "three" (1.0 to 1.4 s), past its middle: it stays with the first half.
        val cut = p.splitClipAt(1_300_000)!!
        val texts = cut.cues().flatMap { it.words.map { w -> w.text } }
        assertEquals(eight.map { it.text }, texts)
        // Remove the first half: its words go, the rest slide to the start.
        val rest = cut.copy(clips = cut.clips.drop(1)).cues()
        assertEquals("four", rest.first().words.first().text)
        assertEquals(200_000L, rest.first().startUs)
    }

    @Test
    fun the_same_footage_used_twice_is_captioned_twice() {
        val a = video("a").copy(trimEndUs = 2_000_000)
        val again = a.copy(id = "a2")
        val cues = project(a, again).withTranscript("content://a", Transcript(words = eight)).cues()
        assertEquals(listOf("one two three four", "one two three four"), cues.map { it.text })
        assertEquals(2_000_000L, cues[1].startUs)
    }

    @Test
    fun a_voice_over_is_captioned_where_it_sits_on_the_timeline() {
        val voice = AudioClip(id = "v", uri = "file:///voice.m4a", name = "Voice", kind = AudioKind.VOICE, sourceDurationUs = 6_000_000, trimStartUs = 1_000_000, trimEndUs = 6_000_000, startUs = 3_000_000)
        val p = project(video("a")).copy(audio = listOf(voice)).withTranscript("file:///voice.m4a", Transcript(words = eight))
        val cues = p.cues()
        // The first two words are trimmed off; "three" (1.0 s into the file) lands at 3.0 s.
        assertEquals("three four five six", cues.first().text)
        assertEquals(3_000_000L, cues.first().startUs)
    }

    @Test
    fun captions_never_overlap_and_none_is_too_brief_to_read() {
        val p = project(video("a"))
            .withTranscript("content://a", Transcript(words = eight))
            .copy(freeCaptions = listOf(FreeCaption("f", 1_000_000, 5_000_000, "typed by hand")))
        val cues = p.cues()
        for ((a, b) in cues.zipWithNext()) assertTrue("${a.text} runs into ${b.text}", a.endUs <= b.startUs)
        assertTrue(cues.all { it.endUs - it.startUs >= 120_000 })
        assertEquals(CueSource.Free("f"), cues.first { it.text == "typed by hand" }.source)
    }

    // ---- Following the spoken word ----

    @Test
    fun the_word_being_spoken_can_be_found_at_any_moment() {
        val cue = project(video("a")).withTranscript("content://a", Transcript(words = eight)).cues().first()
        assertEquals(0, cue.wordAt(0))
        assertEquals(0, cue.wordAt(450_000))       // between words the last one stays lit
        assertEquals(1, cue.wordAt(500_000))
        assertEquals(3, cue.wordAt(1_900_000))
        assertEquals(-1, cue.wordAt(-1))
    }

    @Test
    fun words_without_their_own_timing_share_the_time_by_length() {
        val shared = spread("a considerably longer word", 0, 2_600_000)
        assertEquals(4, shared.size)
        assertEquals(0L, shared.first().startUs)
        assertEquals(2_600_000L, shared.last().endUs)
        for ((a, b) in shared.zipWithNext()) assertEquals(a.endUs, b.startUs)
        assertTrue("the long word should get more time than the short one", shared[1].endUs - shared[1].startUs > 3 * (shared[0].endUs - shared[0].startUs))
        assertTrue(spread("   ", 0, 1000).isEmpty())
    }

    // ---- Editing ----

    @Test
    fun correcting_a_caption_changes_its_words_and_nothing_else() {
        val p = project(video("a")).withTranscript("content://a", Transcript("en", "tiny", eight))
        val first = p.cues().first()
        val fixed = p.setCueText(first.source, "won too three")
        val words = fixed.transcripts.getValue("content://a").words
        assertEquals(listOf("won", "too", "three", "five", "six", "seven", "eight"), words.map { it.text })
        // The new words share the time the old four took: 0 s to 1.9 s.
        assertEquals(0L, words[0].startUs)
        assertEquals(1_900_000L, words[2].endUs)
        // "five" is as it was, except that it now has to start a caption of its own.
        assertEquals(eight[4].copy(afterPause = true), words[3])
        assertEquals(listOf("won too three", "five six seven eight"), fixed.cues().map { it.text })
        // Making it longer than fits splits it, and still leaves the next caption alone.
        val longer = fixed.setCueText(fixed.cues().first().source, "one two three and a bit more")
        assertEquals("five six seven eight", longer.cues().last().text)
        assertEquals("en", fixed.transcripts.getValue("content://a").language)
        assertEquals("won too three", fixed.cues().first().text)
    }

    @Test
    fun deleting_a_caption_removes_its_words_and_keeps_the_rest_apart() {
        val p = project(video("a")).withTranscript("content://a", Transcript(words = eight))
        val gone = p.deleteCue(p.cues().first().source)
        assertEquals(listOf("five six seven eight"), gone.cues().map { it.text })
        val both = gone.deleteCue(gone.cues().first().source)
        assertTrue(both.cues().isEmpty())
        assertFalse(both.hasCaptions)
        // A stale reference (the transcript changed underneath) does nothing.
        assertEquals(p, p.setCueText(CueSource.Media("content://a", 6, 40), "x"))
    }

    @Test
    fun captions_of_their_own_can_be_added_moved_edited_and_removed() {
        var p = project(video("a")).addFreeCaption(1_000_000, "Hello", id = "h").addFreeCaption(2_000_000, "World", id = "w")
        // "Hello" would run for two seconds but stops where "World" starts.
        assertEquals(2_000_000L, p.freeCaptions.first { it.id == "h" }.endUs)
        p = p.placeFreeCaption("w", 6_000_000, 6_100_000)
        assertEquals(6_300_000L, p.freeCaptions.first { it.id == "w" }.endUs)
        p = p.setCueText(CueSource.Free("h"), "Hi there")
        assertEquals("Hi there", p.cues().first().text)
        assertEquals(listOf("w"), p.deleteCue(CueSource.Free("h")).freeCaptions.map { it.id })
        assertFalse(p.withoutCaptions().hasCaptions)
    }

    @Test
    fun transcripts_follow_their_footage_when_it_moves_or_goes() {
        val p = project(video("a"), video("b")).withTranscript("content://a", Transcript(words = eight))
        assertEquals(setOf("file://x/a"), p.remapMedia { it.replace("content://", "file://x/") }.transcripts.keys)
        assertTrue(p.withoutMedia(setOf("content://a")).transcripts.isEmpty())
    }

    // ---- Subtitle files ----

    @Test
    fun captions_are_written_as_a_subtitle_file_and_read_back() {
        val p = project(video("a")).withTranscript("content://a", Transcript(words = eight))
        val srt = formatSrt(p.cues())
        assertTrue(srt.startsWith("1\n00:00:00,000 --> 00:00:02,000\none two three four\n\n2\n00:00:02,000 --> "))
        val back = parseSubtitles(srt)
        assertEquals(listOf("one two three four", "five six seven eight"), back.map { it.text })
        assertEquals(2_000_000L, back[1].startUs)
    }

    @Test
    fun subtitle_files_from_elsewhere_are_read_despite_their_quirks() {
        val messy = "\uFEFF1\r\n00:00:01,500 --> 00:00:03,000\r\n<i>Hello</i> there\r\nsecond line\r\n\r\n" +
            "00:01:02.25 --> 00:01:04.5\r\n{\\an8}No number above me\r\n\r\n" +
            "3\r\n01:00:00,000 --> 01:00:01,000\r\nAn hour in\r\n4\r\n01:00:02,000 --> 01:00:03,000\r\nNo blank line before me\r\n\r\n" +
            "5\r\n00:00:09,000 --> 00:00:08,000\r\nends before it starts\r\n"
        val read = parseSubtitles(messy)
        assertEquals(listOf("Hello there second line", "No number above me", "An hour in", "No blank line before me"), read.map { it.text })
        assertEquals(1_500_000L to 3_000_000L, read[0].startUs to read[0].endUs)
        assertEquals(62_250_000L to 64_500_000L, read[1].startUs to read[1].endUs)
        assertEquals(3_600_000_000L, read[2].startUs)

        val vtt = "WEBVTT\n\n00:01.000 --> 00:02.500\nShort form\n\nNOTE a comment\n\n1\n00:00:03.000 --> 00:00:04.000 align:center\nWith settings\n"
        assertEquals(listOf("Short form", "With settings"), parseSubtitles(vtt).map { it.text })
        assertEquals(1_000_000L, parseSubtitles(vtt).first().startUs)
        assertTrue(parseSubtitles("not a subtitle file at all").isEmpty())
    }
}
