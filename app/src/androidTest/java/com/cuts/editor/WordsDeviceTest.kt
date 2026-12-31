package com.cuts.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.ExportedFile
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Background
import com.cuts.editor.model.CaptionHighlight
import com.cuts.editor.model.CaptionStyle
import com.cuts.editor.model.FontChoice
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.Stretch
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.TextReveal
import com.cuts.editor.model.Transcript
import com.cuts.editor.model.Word
import com.cuts.editor.model.addClips
import com.cuts.editor.model.cues
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.keepStretches
import com.cuts.editor.model.planSilenceCut
import com.cuts.editor.model.withTranscript
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/** Captions, fonts and text that arrives word by word, drawn and exported on a device. */
@RunWith(AndroidJUnit4::class)
class WordsDeviceTest {

    private val context = TestMedia.context
    private val app get() = context.applicationContext as CutsApp
    private val exported = ArrayList<ExportedFile>()

    // Colours that appear nowhere in the test pattern or its background.
    private val BOX = 0xFF804020.toInt()
    private val LIT = 0xFFFF00FF.toInt()

    @After
    fun cleanUp() {
        exported.forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
    }

    private fun countNear(bitmap: Bitmap, color: Int, yFrom: Int = 0, yTo: Int = bitmap.height, tolerance: Int = 48): Int {
        var count = 0
        for (y in yFrom until yTo) for (x in 0 until bitmap.width) {
            val c = bitmap.getPixel(x, y)
            if (Color.alpha(c) > 128 && abs(Color.red(c) - Color.red(color)) <= tolerance &&
                abs(Color.green(c) - Color.green(color)) <= tolerance && abs(Color.blue(c) - Color.blue(color)) <= tolerance
            ) count++
        }
        return count
    }

    private fun inked(bitmap: Bitmap): Int {
        var count = 0
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        for (p in pixels) if (Color.alpha(p) > 128) count++
        return count
    }

    private fun drawn(text: String, paint: Paint): Bitmap = Bitmap.createBitmap(900, 220, Bitmap.Config.ARGB_8888).also {
        android.graphics.Canvas(it).drawText(text, 20f, 150f, Paint(paint).apply { color = Color.WHITE; isAntiAlias = true })
    }

    private fun same(a: Bitmap, b: Bitmap): Boolean = a.width == b.width && a.height == b.height && a.sameAs(b)

    /** A talking clip with three spoken words: "one two" early on, "three" after a pause. */
    private fun spoken(): Project {
        val clip = TestMedia.clip("landscape.mp4")
        val words = listOf(
            Word("one", 300_000, 700_000, afterPause = true), Word("two", 750_000, 1_200_000),
            Word("three", 2_000_000, 2_600_000, afterPause = true),
        )
        return Project(id = "words", name = "Words", createdAt = 0, updatedAt = 0)
            .addClips(listOf(clip))
            .copy(
                ratio = AspectRatio.R9_16,
                background = Background(color = 0xFF202020.toInt()),
                // In the bar under the picture, in a box of a colour found nowhere else.
                captionStyle = CaptionStyle(look = TextLook.BOX, accent = BOX, highlight = CaptionHighlight.COLOR, highlightColor = LIT, y = -0.7f, size = 0.09f),
            )
            .withTranscript(clip.uri, Transcript(language = "en", words = words))
    }

    private fun export(project: Project): (Long) -> Bitmap = runBlocking {
        val plan = ExportPlanner.plan(project, Destination.CUSTOM, 30, CustomSettings(shortSide = 480, frameRate = 30, codec = Codec.H264, quality = Quality.BALANCED))
        val file = app.exporter.export(project, plan) { _, _ -> }.also { exported += it }.single()
        val r = MediaMetadataRetriever()
        r.setDataSource(context, file.uri)
        return@runBlocking { us: Long -> r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false) }
    }

    // ---- Captions ----

    @Test
    fun a_caption_is_drawn_with_the_spoken_word_picked_out() {
        val project = spoken()
        val cue = project.cues().first()
        assertEquals("one two", cue.text)
        val bitmaps = app.overlayBitmaps
        val style = project.captionStyle
        val none = bitmaps.captionBitmap(cue, -1, style, project.ratio)
        val first = bitmaps.captionBitmap(cue, 0, style, project.ratio)
        val second = bitmaps.captionBitmap(cue, 1, style, project.ratio)
        assertTrue("the box should be drawn", countNear(none, BOX) > 500)
        assertEquals("nothing is lit before the first word", 0, countNear(none, LIT))
        assertTrue("the first word should be lit", countNear(first, LIT) > 40)
        assertTrue("the second word should be lit", countNear(second, LIT) > 40)
        assertFalse("a different word, a different picture", same(first, second))
        assertTrue("the picture must not change size as the highlight moves", none.width == first.width && first.width == second.width && none.height == second.height)
        // The lit word is on the left for "one", on the right for "two".
        fun centreOfLit(b: Bitmap): Float {
            var sum = 0L
            var n = 0
            for (y in 0 until b.height) for (x in 0 until b.width) {
                val c = b.getPixel(x, y)
                if (Color.alpha(c) > 128 && abs(Color.red(c) - 255) < 48 && Color.green(c) < 48 && abs(Color.blue(c) - 255) < 48) { sum += x; n++ }
            }
            return sum.toFloat() / n / b.width
        }
        assertTrue("\"one\" is the left-hand word", centreOfLit(first) < 0.5f)
        assertTrue("\"two\" is the right-hand word", centreOfLit(second) > 0.5f)
        // With the highlight off, every moment of the caption is the same picture.
        val plain = style.copy(highlight = CaptionHighlight.NONE)
        assertTrue(same(bitmaps.captionBitmap(cue, 0, plain, project.ratio), bitmaps.captionBitmap(cue, 1, plain, project.ratio)))
        // Capitals and a box round the word both draw.
        assertFalse(same(none, bitmaps.captionBitmap(cue, -1, style.copy(allCaps = true), project.ratio)))
        assertTrue(countNear(bitmaps.captionBitmap(cue, 1, style.copy(highlight = CaptionHighlight.BOX), project.ratio), LIT) > 300)
    }

    @Test
    fun captions_are_burned_into_the_export_while_their_words_are_spoken() {
        val project = spoken()
        val frame = export(project)
        // The caption sits in the lower bar; look only there.
        fun box(us: Long) = frame(us).let { countNear(it, BOX, yFrom = it.height * 3 / 4) }
        fun lit(us: Long) = frame(us).let { countNear(it, LIT, yFrom = it.height * 3 / 4, tolerance = 70) }
        assertEquals("nothing before the first word", 0, box(100_000))
        assertTrue("\"one two\" should be showing at 0.9 s (${box(900_000)} box pixels)", box(900_000) > 300)
        assertTrue("the spoken word should be lit at 0.9 s (${lit(900_000)})", lit(900_000) > 15)
        assertEquals("nothing in the pause", 0, box(1_750_000))
        assertTrue("\"three\" should be showing at 2.3 s", box(2_300_000) > 300)
        // A shorter caption has a narrower box.
        assertTrue("\"three\" alone is narrower than \"one two\"", box(2_300_000) != box(900_000))
    }

    @Test
    fun captions_follow_the_footage_when_its_pauses_are_cut() {
        val project = spoken()
        val clip = project.clips.single()
        // Speech where the words are; cutting the pauses leaves two pieces.
        val plan = planSilenceCut(listOf(Stretch(300_000, 1_200_000), Stretch(2_000_000, 2_600_000)), clip.trimStartUs, clip.trimEndUs, 500_000, 100_000)
        assertEquals(2, plan.keep.size)
        val cut = project.keepStretches(clip.id, plan.keep)
        assertEquals(2, cut.clips.size)
        val cues = cut.cues()
        assertEquals(listOf("one two", "three"), cues.map { it.text })
        // "three" was at 2.0 s; with 0.6 s of pause gone before it, it is now 1.4 s in.
        assertEquals(1_400_000L, cues[1].startUs)
        val frame = export(cut)
        fun box(us: Long) = frame(us).let { countNear(it, BOX, yFrom = it.height * 3 / 4) }
        assertTrue("\"one two\" at 0.5 s", box(500_000) > 300)
        assertTrue("\"three\" at 1.7 s, where it now is", box(1_700_000) > 300)
        assertTrue("the export is as long as what was kept", abs(cut.durationUs - (plan.keep.sumOf { it.lengthUs })) < 1000)
    }

    @Test
    fun a_second_line_is_drawn_under_the_caption_and_can_be_switched_off() {
        val project = spoken()
        val bitmaps = app.overlayBitmaps
        val style = project.captionStyle
        val plain = project.cues().first()
        val lined = plain.copy(second = "एक दो")
        val one = bitmaps.captionBitmap(plain, 0, style, project.ratio)
        val two = bitmaps.captionBitmap(lined, 0, style, project.ratio)
        assertTrue("a second line makes the caption taller (${one.height} then ${two.height})", two.height > one.height + 20)
        // The first line is still there, lit word and all, and the new line adds its own ink below it.
        assertTrue(countNear(two, LIT) > 40)
        val below = countNear(two, 0xFFFFFFFF.toInt(), yFrom = two.height / 2, tolerance = 40)
        val belowBefore = countNear(one, 0xFFFFFFFF.toInt(), yFrom = one.height * 3 / 4, tolerance = 40)
        assertTrue("the second line should be drawn in the lower half ($below white pixels)", below > 150 && below > belowBefore)
        // Smaller than the first line: the block is less than twice as tall.
        assertTrue(two.height < one.height * 2)
        // A long second line wraps and widens the picture no further than the frame allows.
        val long = bitmaps.captionBitmap(plain.copy(second = "this is a much longer second line than the first one and it has to wrap"), 0, style, project.ratio)
        assertTrue("too wide: ${long.width}", long.width <= 1080)
        assertTrue(long.height > two.height)
        // Switched off, the caption is drawn exactly as if it had none.
        assertTrue(same(one, bitmaps.captionBitmap(lined, 0, style.copy(secondLine = false), project.ratio)))
        // Every look draws it.
        for (look in TextLook.entries) {
            val a = bitmaps.captionBitmap(plain, -1, style.copy(look = look), project.ratio)
            val b = bitmaps.captionBitmap(lined, -1, style.copy(look = look), project.ratio)
            assertTrue("$look", b.height > a.height && inked(b) > inked(a))
        }
    }

    // ---- Fonts ----

    @Test
    fun the_fonts_that_ship_with_the_app_draw_latin_and_eight_indian_scripts() {
        val bitmaps = app.overlayBitmaps
        val scripts = mapOf(
            "Latin" to ("Hello" to "World"), "Devanagari" to ("नमस्ते" to "दुनिया"), "Tamil" to ("வணக்கம்" to "உலகம்"),
            "Telugu" to ("నమస్కారం" to "ప్రపంచం"), "Malayalam" to ("നമസ്കാരം" to "ലോകം"), "Kannada" to ("ನಮಸ್ಕಾರ" to "ಜಗತ್ತು"),
            "Bengali" to ("নমস্কার" to "পৃথিবী"), "Gujarati" to ("નમસ્તે" to "દુનિયા"), "Gurmukhi" to ("ਸਤਿ" to "ਦੁਨੀਆ"),
        )
        val system = Paint().apply { textSize = 100f; typeface = Typeface.create("sans-serif", Typeface.NORMAL) }
        for (font in listOf(FontChoice.ROUNDED, FontChoice.ROUNDED_HEAVY)) {
            val paint = Paint().apply { textSize = 100f; typeface = bitmaps.typefaceFor(font) }
            for ((script, sample) in scripts) {
                val (a, b) = sample
                for (c in a) assertTrue("$font has no glyph for '$c' ($script)", paint.hasGlyph(c.toString()))
                // The app's own font is being used, not the phone's: the same word comes out a different shape.
                assertFalse("$script in $font looks exactly like the system font, so it isn't being used", same(drawn(a, paint), drawn(a, system)))
                // And these are letters, not rows of identical "missing" boxes.
                val one = bitmaps.bitmapFor(OverlayContent.Text(a, font = font, style = TextLook.PLAIN), AspectRatio.R9_16)
                val two = bitmaps.bitmapFor(OverlayContent.Text(b, font = font, style = TextLook.PLAIN), AspectRatio.R9_16)
                assertTrue("$script draws nothing in $font", inked(one) > 200 && inked(two) > 200)
                assertFalse("$script: two different words drew the same picture in $font", same(one, two))
            }
        }
        // The two weights really are two weights.
        val light = Paint().apply { textSize = 100f; typeface = bitmaps.typefaceFor(FontChoice.ROUNDED) }
        val heavy = Paint().apply { textSize = 100f; typeface = bitmaps.typefaceFor(FontChoice.ROUNDED_HEAVY) }
        assertTrue("heavier letters are wider", heavy.measureText("नमस्ते Hello") > light.measureText("नमस्ते Hello") + 2f)
        val poster = Paint().apply { textSize = 100f; typeface = bitmaps.typefaceFor(FontChoice.POSTER) }
        assertTrue("the poster font is narrow", poster.measureText("HELLO") < system.measureText("HELLO") * 0.9f)
        // A caption in Hindi and English together stays one line of real letters.
        val mixed = bitmaps.bitmapFor(OverlayContent.Text("आज का vlog 🔥", font = FontChoice.ROUNDED_HEAVY), AspectRatio.R9_16)
        assertTrue(inked(mixed) > 1500)
    }

    // ---- Word by word ----

    @Test
    fun text_that_arrives_word_by_word_fills_in_without_moving() {
        val bitmaps = app.overlayBitmaps
        for (look in TextLook.entries) {
            val text = OverlayContent.Text("hello brave new world", style = look, color = 0xFFFFFFFF.toInt(), accent = BOX, reveal = TextReveal.WORDS)
            val whole = bitmaps.bitmapFor(text, AspectRatio.R9_16)
            val steps = (1..4).map { bitmaps.bitmapFor(text, AspectRatio.R9_16, it) }
            assertTrue("$look: all four words is the finished picture", same(whole, steps[3]))
            for ((i, step) in steps.withIndex()) {
                assertEquals("$look: the picture must keep its size", whole.width to whole.height, step.width to step.height)
                if (i > 0) assertTrue("$look: word ${i + 1} adds ink", countNear(step, 0xFFFFFFFF.toInt(), tolerance = 30) > countNear(steps[i - 1], 0xFFFFFFFF.toInt(), tolerance = 30))
            }
            // What has arrived is already exactly where it will end up: the first word's
            // pixels are the same in the first step and the last.
            val left = whole.width / 5
            var differing = 0
            for (y in 0 until whole.height step 2) for (x in 0 until left step 2) {
                val a = steps[0].getPixel(x, y)
                val b = whole.getPixel(x, y)
                if (abs(Color.alpha(a) - Color.alpha(b)) > 40) differing++
            }
            assertTrue("$look: the first word moved or changed ($differing pixels differ)", differing < 12)
            // Words still to come leave no trace: no outline, no shadow.
            if (look == TextLook.PLAIN || look == TextLook.SHADOW || look == TextLook.OUTLINE) {
                var stray = 0
                for (y in 0 until whole.height step 2) for (x in whole.width * 3 / 5 until whole.width step 2) if (Color.alpha(steps[0].getPixel(x, y)) > 24) stray++
                assertEquals("$look: something is drawn where the later words will be", 0, stray)
            }
        }
        val typed = OverlayContent.Text("hi you", reveal = TextReveal.LETTERS, style = TextLook.PLAIN)
        val letters = (1..5).map { inked(bitmaps.bitmapFor(typed, AspectRatio.R9_16, it)) }
        assertTrue("each letter adds ink: $letters", letters.zipWithNext().all { (a, b) -> b > a })
    }
}
