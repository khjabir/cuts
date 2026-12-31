package com.cuts.editor

import android.os.SystemClock
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cuts.editor.engine.speech.SpeechCatalogue
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Speech on a device. The test clip is fourteen seconds of someone reading: a sentence, a pause
 * of a second and a half, another sentence. (The readings are from LibriSpeech, CC BY 4.0.)
 */
@RunWith(AndroidJUnit4::class)
class SpeechDeviceTest {

    private val context = TestMedia.context
    private val app get() = context.applicationContext as CutsApp
    private val talk get() = TestMedia.uri("talk.mp4").toString()

    @Test
    fun the_voice_detector_finds_the_two_sentences_and_the_pause_between_them() {
        val started = SystemClock.uptimeMillis()
        val spans = runBlocking { app.recognizer.findSpeech(talk, 0, 14_400_000) }
        Log.i("CutsTest", "voice detection took ${SystemClock.uptimeMillis() - started} ms: $spans")
        assertNotNull("the clip's sound could not be read", spans)
        spans!!
        assertTrue("no speech found", spans.isNotEmpty())
        // The first sentence runs from about 0.4 s to 6.2 s, the second from about 8.4 s to 14.4 s.
        assertTrue("speech should start near 0.4 s, found ${spans.first().startUs}", spans.first().startUs in 100_000..900_000)
        assertTrue("nothing should be heard in the pause: $spans", spans.none { it.startUs < 7_900_000 && it.endUs > 6_800_000 })
        val firstEnd = spans.last { it.endUs < 7_000_000 }.endUs
        val secondStart = spans.first { it.startUs > 7_000_000 }.startUs
        assertTrue("the first sentence should end near 6.2 s, found $firstEnd", firstEnd in 5_700_000..6_700_000)
        assertTrue("the second should start near 8.4 s, found $secondStart", secondStart in 7_900_000..8_900_000)
        val spoken = spans.sumOf { it.endUs - it.startUs }
        assertTrue("about 11.8 s of the 14.4 s is speech, found ${spoken / 1000} ms", spoken in 10_500_000..12_800_000)
    }

    /**
     * Only the opening words, because the emulator this runs on works the model out in software
     * and takes minutes over each second of speech. (All fourteen seconds were run once, and
     * came back word for word; see the README.)
     */
    @Test
    fun a_language_pack_turns_the_speech_into_timed_words() {
        val pack = SpeechCatalogue.byId("whisper-tiny")!!
        assumeTrue("the whisper-tiny pack is not on this device; download it in the app to run this test", app.packs.isInstalled(pack))
        val started = SystemClock.uptimeMillis()
        val words = runBlocking { app.recognizer.transcribe(pack, "en", talk, 0, 2_600_000) }
        assertNotNull(words)
        val text = words!!.joinToString(" ") { it.text }.lowercase()
        Log.i("CutsTest", "recognition took ${SystemClock.uptimeMillis() - started} ms: $text")
        assertTrue("\"nightfall\" missing from: $text", text.contains("after early nightfall"))
        // Words carry times in the clip: speech starts about 0.4 s in, and none can be past what was read.
        assertTrue("first word at ${words.first().startUs}", words.first().startUs in 100_000..900_000)
        assertTrue("the first word after a silence should be marked as such", words.first().afterPause)
        assertTrue("last word ends at ${words.last().endUs}", words.last().endUs in 1_500_000..2_600_000)
        for ((a, b) in words.zipWithNext()) assertTrue("words out of order", a.startUs <= b.startUs && a.endUs <= b.endUs)
    }

    /**
     * A pack made for one language, in that language. The clip is three seconds of Hindi from a
     * public test set; on a computer the same pack hears it as "ऐसी कोई वैस्पिक परिभाषा नहीं है",
     * one word off what was said (वैश्विक).
     */
    @Test
    fun a_pack_made_for_hindi_writes_hindi() {
        val pack = SpeechCatalogue.byId("shruti-hi")!!
        assumeTrue("the Hindi pack is not on this device; download it in the app to run this test", app.packs.isInstalled(pack))
        val hindi = TestMedia.clip("hindi.mp4").uri
        val started = SystemClock.uptimeMillis()
        val words = runBlocking { app.recognizer.transcribe(pack, "hi", hindi, 0, 4_270_000) }
        assertNotNull(words)
        val text = words!!.joinToString(" ") { it.text }
        Log.i("CutsTest", "Hindi recognition took ${SystemClock.uptimeMillis() - started} ms: $text")
        assertTrue("heard: $text", text.contains("ऐसी कोई") && text.contains("परिभाषा नहीं है"))
        // The speech starts about 1.4 s into the clip.
        assertTrue("first word at ${words.first().startUs}", words.first().startUs in 1_000_000..1_900_000)
        assertTrue("last word ends at ${words.last().endUs}", words.last().endUs in 3_000_000..4_270_000)
    }
}
