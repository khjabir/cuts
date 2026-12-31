package com.cuts.editor

import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Clip
import com.cuts.editor.model.CueSource
import com.cuts.editor.model.FreeCaption
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Phrase
import com.cuts.editor.model.Project
import com.cuts.editor.model.Transcript
import com.cuts.editor.model.Word
import com.cuts.editor.model.addFreeCaption
import com.cuts.editor.model.cues
import com.cuts.editor.model.formatSrt
import com.cuts.editor.model.hasSecondLines
import com.cuts.editor.model.setCueSecond
import com.cuts.editor.model.setCueText
import com.cuts.editor.model.withSecond
import com.cuts.editor.model.withSecondLinesFrom
import com.cuts.editor.model.withTranscript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The second line of captions: a translation, or anything else, under the words that were heard. */
class SecondLineTest {

    private fun video(id: String, seconds: Long = 20) = Clip(
        id = id, uri = "content://$id", kind = MediaKind.VIDEO, sourceDurationUs = seconds * 1_000_000,
        width = 1080, height = 1920, hasAudio = true, trimEndUs = seconds * 1_000_000,
    )

    /** Twelve words in one breath from 1 s to 7 s, then four more from 9 s to 11 s. */
    private fun spoken(): Project {
        val first = (0 until 12).map { Word("w$it", 1_000_000L + it * 500_000, 1_400_000L + it * 500_000, afterPause = it == 0) }
        val then = (0 until 4).map { Word("x$it", 9_000_000L + it * 500_000, 9_400_000L + it * 500_000, afterPause = it == 0) }
        return Project(id = "p", name = "T", createdAt = 0, updatedAt = 0, ratio = AspectRatio.R9_16, clips = listOf(video("a")))
            .withTranscript("content://a", Transcript(words = first + then))
    }

    private val phrases = listOf(
        Phrase("one two three four five six seven eight nine", 1_000_000, 7_000_000),
        Phrase("ten eleven", 9_000_000, 11_000_000),
    )

    @Test
    fun a_phrase_is_shared_out_among_its_captions_in_order_with_nothing_lost_or_repeated() {
        val p = spoken().withSecond("content://a", phrases)
        val cues = p.cues()
        // Four words a caption: three captions for the first breath, one for the second.
        assertEquals(listOf("w0 w1 w2 w3", "w4 w5 w6 w7", "w8 w9 w10 w11", "x0 x1 x2 x3"), cues.map { it.text })
        // Nine words over three captions is three each; they read on from one to the next.
        assertEquals(listOf("one two three", "four five six", "seven eight nine", "ten eleven"), cues.map { it.second })
        assertEquals("one two three four five six seven eight nine", cues.take(3).joinToString(" ") { it.second })
        assertTrue(p.hasSecondLines)
        assertFalse(spoken().hasSecondLines)
    }

    @Test
    fun the_share_follows_the_words_when_fewer_or_more_show_at_once() {
        val base = spoken().withSecond("content://a", phrases)
        for (words in 1..10) {
            val cues = base.copy(captionStyle = base.captionStyle.copy(maxWords = words)).cues()
            val firstBreath = cues.filter { it.words.first().text.startsWith("w") }
            assertEquals("with $words words a caption", "one two three four five six seven eight nine", firstBreath.map { it.second }.filter { it.isNotEmpty() }.joinToString(" "))
        }
        // More captions than there are words to share: some have none, none has another's.
        val one = base.copy(captionStyle = base.captionStyle.copy(maxWords = 1)).cues().take(12)
        assertEquals(9, one.sumOf { c -> c.second.split(' ').count { it.isNotEmpty() } })
    }

    @Test
    fun trimming_the_clip_leaves_each_caption_the_same_second_line() {
        val p = spoken().withSecond("content://a", phrases)
        // Trim off the first three seconds: w0..w3 go, the rest keep what they had.
        val trimmed = p.copy(clips = p.clips.map { it.copy(trimStartUs = 3_000_000) })
        val cues = trimmed.cues()
        assertEquals("w4 w5 w6 w7", cues.first().text)
        assertEquals("four five six", cues.first().second)
        assertEquals(0L, cues.first().startUs)
    }

    @Test
    fun changing_one_caption_s_second_line_leaves_its_neighbours_alone() {
        val p = spoken().withSecond("content://a", phrases)
        val middle = p.cues()[1]
        val edited = p.setCueSecond(middle.source, "  FOUR to   six ")
        assertEquals(listOf("one two three", "FOUR to six", "seven eight nine", "ten eleven"), edited.cues().map { it.second })
        // Clearing it leaves that caption bare and the others as they were.
        val cleared = edited.setCueSecond(edited.cues()[1].source, "")
        assertEquals(listOf("one two three", "", "seven eight nine", "ten eleven"), cleared.cues().map { it.second })
        // The edit survives showing fewer words at once: the line stays with its words' time.
        val two = edited.copy(captionStyle = edited.captionStyle.copy(maxWords = 2)).cues()
        assertEquals("FOUR to six", two.filter { it.text == "w4 w5" || it.text == "w6 w7" }.joinToString(" ") { it.second }.trim())
    }

    @Test
    fun a_caption_with_no_second_line_can_be_given_one() {
        val p = spoken()
        val edited = p.setCueSecond(p.cues()[3].source, "the end")
        assertEquals(listOf("", "", "", "the end"), edited.cues().map { it.second })
        // And one that was typed, not heard.
        val typed = edited.addFreeCaption(15_000_000, "Thanks", "f1").setCueSecond(CueSource.Free("f1"), "धन्यवाद")
        assertEquals("धन्यवाद", typed.cues().last().second)
        assertEquals("धन्यवाद", typed.freeCaptions.single().second)
    }

    @Test
    fun correcting_the_words_keeps_the_second_line() {
        val p = spoken().withSecond("content://a", phrases)
        val fixed = p.setCueText(p.cues()[1].source, "four and a half words here")
        val cues = fixed.cues()
        assertTrue(cues.any { it.text.startsWith("four and a half") })
        // The same nine words are still shown across the first breath, in order.
        val firstBreath = cues.filter { it.startUs < 8_000_000 }
        assertEquals("one two three four five six seven eight nine", firstBreath.map { it.second }.filter { it.isNotEmpty() }.joinToString(" "))
    }

    @Test
    fun a_subtitle_file_becomes_the_second_line_of_the_captions_it_lines_up_with() {
        val p = spoken()
        val file = listOf(
            FreeCaption("s1", 900_000, 3_100_000, "पहला"), FreeCaption("s2", 3_100_000, 5_000_000, "दूसरा\nहिस्सा"),
            FreeCaption("s3", 20_000_000, 22_000_000, "too late"),
        )
        val (lined, filled) = p.withSecondLinesFrom(file)
        assertEquals(2, filled)
        assertEquals(listOf("पहला", "दूसरा हिस्सा", "", ""), lined.cues().map { it.second })
        assertEquals(p.cues().map { it.text }, lined.cues().map { it.text })
    }

    @Test
    fun the_second_line_can_be_hidden_and_is_written_to_subtitle_files() {
        val p = spoken().withSecond("content://a", phrases)
        val srt = formatSrt(p.cues())
        assertTrue(srt, srt.startsWith("1\n00:00:01,000 --> 00:00:03,000\nw0 w1 w2 w3\none two three\n\n2\n"))
        assertFalse(formatSrt(p.cues(), withSecondLine = false).contains("one two three"))
        // Hiding is a matter of style: the lines are still there.
        assertTrue(p.copy(captionStyle = p.captionStyle.copy(secondLine = false)).hasSecondLines)
    }

    @Test
    fun phrases_that_overlap_or_say_nothing_are_tidied_on_the_way_in() {
        val messy = listOf(Phrase("b", 5_000_000, 8_000_000), Phrase("a", 1_000_000, 6_000_000), Phrase("  ", 9_000_000, 10_000_000), Phrase("c", 12_000_000, 12_000_000))
        val kept = spoken().withSecond("content://a", messy).transcripts.getValue("content://a").second
        assertEquals(listOf(Phrase("a", 1_000_000, 6_000_000), Phrase("b", 6_000_000, 8_000_000)), kept)
    }
}
