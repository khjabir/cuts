package com.cuts.editor

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.cuts.editor.data.ProjectStore
import com.cuts.editor.engine.speech.SpeechCatalogue
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Project
import com.cuts.editor.model.addClips
import com.cuts.editor.model.cues
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * The 0.4 tools through the real screen: making captions with a language pack, correcting one,
 * typing one, restyling them, and cutting the pauses out of a clip. Screenshots of each step go
 * to Android/data/com.cuts.editor/files/screens.
 */
@RunWith(AndroidJUnit4::class)
class WordsSmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = TestMedia.context
    private val app get() = context.applicationContext as CutsApp
    private val store = ProjectStore(context)
    private val screens = File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }
    private val wait = 30_000L

    private fun shot(name: String) {
        val out = screen() ?: return
        File(screens, "$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    /** What is on screen: the video layer from a display capture, with the app's own drawing over it. */
    private fun screen(): Bitmap? {
        SystemClock.sleep(3000)
        val display = instrumentation.uiAutomation.takeScreenshot() ?: return null
        val out = display.copy(Bitmap.Config.ARGB_8888, true)
        instrumentation.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
            val decor = activity?.window?.decorView ?: return@runOnMainSync
            if (decor.width == 0 || decor.height == 0) return@runOnMainSync
            val ui = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            runCatching { decor.draw(Canvas(ui)) }
            Canvas(out).drawBitmap(ui, 0f, 0f, null)
        }
        return out
    }

    /** For failure messages only. The screen may be changing as it is read, so a node that has gone is skipped. */
    private fun onScreen(): String = runCatching {
        device.findObjects(By.textContains("")).mapNotNull { node -> runCatching { node.text }.getOrNull()?.takeIf(String::isNotBlank) }.take(40).joinToString(" | ")
    }.getOrDefault("(could not be read)")

    private fun tap(label: String, contains: Boolean = false) {
        fun find() = (if (contains) device.findObject(By.textContains(label)) else device.findObject(By.text(label))) ?: device.findObject(By.desc(label))
        val deadline = SystemClock.uptimeMillis() + wait
        var node = find()
        while (node == null && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(250)
            node = find()
        }
        if (node == null) fail("\"$label\" not on screen. On screen: ${onScreen()}")
        node!!.click()
        device.waitForIdle(1500)
    }

    private fun waitFor(text: String, timeoutMs: Long = wait) {
        // The message is only worked out on failure: reading the screen while it changes can itself fail.
        if (device.wait(Until.findObject(By.textContains(text)), timeoutMs) == null) fail("\"$text\" never appeared. On screen: ${onScreen()}")
    }

    private fun type(text: String) {
        val field = device.wait(Until.findObject(By.clazz("android.widget.EditText")), wait)
        assertNotNull("no text field on screen", field)
        field.text = text
        device.waitForIdle(1000)
    }

    private fun open(project: Project) {
        runBlocking { store.save(project) }
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(MainActivity.EXTRA_PROJECT_ID, project.id),
        )
        assertNotNull("editor did not open", device.wait(Until.findObject(By.text("Export")), wait))
        SystemClock.sleep(4000)
    }

    /** The draft as saved, once it shows what was just done. Edits are saved a moment after they are made. */
    private fun saved(id: String, until: (Project) -> Boolean = { true }): Project {
        val deadline = SystemClock.uptimeMillis() + wait
        while (true) {
            SystemClock.sleep(1000)
            val project = runBlocking { store.load(id) }!!
            if (until(project) || SystemClock.uptimeMillis() > deadline) return project
        }
    }

    @Test
    fun captions_are_made_corrected_typed_and_restyled() {
        val pack = SpeechCatalogue.byId("whisper-tiny")!!
        assumeTrue("the whisper-tiny pack is not on this device; download it in the app to run this test", app.packs.isInstalled(pack))
        // The first two and a half seconds only: this emulator works the model out in software.
        val clip = TestMedia.clip("talk.mp4").let { it.copy(trimEndUs = 2_600_000) }
        val project = store.newProject("Words").addClips(listOf(clip)).copy(ratio = AspectRatio.R9_16)
        open(project)

        tap("Captions")
        shot("20_captions_empty")
        tap("Auto captions")
        waitFor("On this phone")
        shot("21_caption_setup")
        tap("English")
        tap("Make captions")
        waitFor("Listening")
        shot("22_captions_listening")
        // Slow here; a phone does this faster than the clip plays.
        waitFor("nightfall", 20 * 60_000L)
        shot("23_captions_made")
        val made = saved(project.id) { it.transcripts.isNotEmpty() }
        val heard = made.cues().joinToString(" ") { it.text }.lowercase()
        assertTrue("heard: $heard", heard.contains("after early nightfall"))

        // Correct the first caption.
        tap("nightfall", contains = true)
        assertNotNull("the caption editor did not open", device.wait(Until.findObject(By.text("Caption")), wait))
        type("After EARLY nightfall")
        shot("24_caption_edit")
        tap("Done")
        waitFor("After EARLY nightfall")
        assertTrue(saved(project.id) { p -> p.cues().any { it.text == "After EARLY nightfall" } }.cues().any { it.text == "After EARLY nightfall" })

        // Restyle: a box round the spoken word, three words at a time.
        tap("Style")
        tap("Block")
        tap("Label")
        shot("25_caption_style")
        tap("Done")
        val styled = saved(project.id) { it.captionStyle.look.label == "Label" && it.captionStyle.highlight.label == "Block" }.captionStyle
        assertEquals("Block" to "Label", styled.highlight.label to styled.look.label)

        // Type a caption of our own. It lands at the playhead.
        tap("Type one")
        type("Thanks for watching")
        tap("Done")
        waitFor("Thanks for watching")
        shot("26_caption_typed")
        val all = saved(project.id) { it.freeCaptions.isNotEmpty() }
        assertEquals(1, all.freeCaptions.size)
        assertTrue(all.cues().any { it.text == "Thanks for watching" })

        // Hide them: still there, not drawn.
        tap("Showing")
        waitFor("Hidden")
        assertTrue(!saved(project.id) { !it.captionStyle.visible }.captionStyle.visible)
        tap("Hidden")
    }

    @Test
    fun the_pause_in_a_clip_is_found_and_cut() {
        val project = store.newProject("Pauses").addClips(listOf(TestMedia.clip("talk.mp4"))).copy(ratio = AspectRatio.R9_16)
        open(project)

        // This clip is more than twice as wide as the screen. Scrolled to its far end, it must
        // still be there under the playhead: a long clip once stopped short after one screen.
        val track = device.findObject(By.desc("Add media")).visibleBounds.centerY()
        val w = device.displayWidth
        // The time readout sits above the timeline; the clip's own length badge is on it.
        fun atTheEnd() = device.findObjects(By.text("0:14.4")).any { it.visibleBounds.centerY() < track - 60 }
        var swipes = 0
        while (!atTheEnd() && swipes++ < 14) {
            device.swipe(w * 3 / 4, track, w / 5, track, 12)
            SystemClock.sleep(900)
        }
        if (!atTheEnd()) fail("could not scroll to the end of the timeline. On screen: ${onScreen()}")
        val far = screen()!!
        fun lit(x: Int) = far.getPixel(x, track).let { maxOf(android.graphics.Color.red(it), android.graphics.Color.green(it), android.graphics.Color.blue(it)) }
        assertTrue("the end of a long clip is missing from the timeline", lit(w / 4) > 90 && lit(w * 2 / 5) > 90)
        assertTrue("nothing should be drawn past the end of the clip", lit(w * 5 / 8) < 40)
        far.compress(Bitmap.CompressFormat.PNG, 100, File(screens, "27a_long_clip_end.png").outputStream())
        repeat(8) {
            device.swipe(w / 5, track, w * 3 / 4, track, 12)
            SystemClock.sleep(700)
        }

        tap("Edit")
        tap("Cut pauses")
        shot("27_pauses_listening")
        // Fourteen seconds: a sentence, a pause of over two seconds, a sentence.
        waitFor("1 pause", 5 * 60_000L)
        shot("28_pauses_found")
        tap("Cut them")
        shot("29_pauses_cut")
        val cut = saved(project.id) { it.clips.size == 2 }
        assertEquals("one clip became two", 2, cut.clips.size)
        val removed = project.clips.single().durationUs - cut.clips.sumOf { it.durationUs }
        assertTrue("about two seconds should be gone, found ${removed / 1000} ms", removed in 1_700_000..2_300_000)
        // Undo puts it back.
        tap("Undo")
        assertEquals(1, saved(project.id) { it.clips.size == 1 }.clips.size)
    }

    /**
     * The whole of it in another language: choose Hindi, download the pack made for it, make
     * captions, and type a second line under one. The pack's real files are served by the
     * stand-in host (tools/pack_test_server.py with a mirror folder); a debug build told to look
     * there fetches them exactly as it would from the real host, checksums and all.
     */
    @Test
    fun a_hindi_pack_is_downloaded_in_the_app_and_writes_hindi_captions() {
        val pack = SpeechCatalogue.byId("shruti-hi")!!
        val mirror = "http://10.0.2.2:8765/mirror"
        val served = runCatching {
            (URL(pack.files.last().url.replace("https://huggingface.co", mirror)).openConnection() as HttpURLConnection).run {
                connectTimeout = 3000
                readTimeout = 5000
                setRequestProperty("Range", "bytes=0-9")
                try { responseCode == 206 } finally { disconnect() }
            }
        }.getOrDefault(false)
        assumeTrue("tools/pack_test_server.py is not serving the real Hindi pack, so downloading it in the app can't be tested", served)
        val note = File(context.filesDir, "pack_host.txt")
        note.writeText(mirror)
        try {
            app.packs.delete(pack)
            val project = store.newProject("Namaste").addClips(listOf(TestMedia.clip("hindi.mp4"))).copy(ratio = AspectRatio.R9_16)
            open(project)

            tap("Captions")
            tap("Auto captions")
            tap("Hindi")
            waitFor("Hindi · small")
            waitFor("words in 100 wrong")
            shot("30_hindi_packs")
            tap("Download")
            waitFor("On this phone", 10 * 60_000L)
            assertTrue("the pack should be on the device, whole and checked", app.packs.isInstalled(pack))
            shot("31_hindi_pack_ready")

            tap("Make captions")
            // Three seconds of speech. Slow here; see the note in the first test.
            waitFor("परिभाषा", 25 * 60_000L)
            shot("32_hindi_captions")
            val heard = saved(project.id) { it.transcripts.isNotEmpty() }.cues().joinToString(" ") { it.text }
            assertTrue("heard: $heard", heard.contains("ऐसी कोई") && heard.contains("परिभाषा नहीं है"))

            // A second line under the first caption, typed by hand.
            tap("ऐसी", contains = true)
            assertNotNull("the caption editor did not open", device.wait(Until.findObject(By.text("Caption")), wait))
            val fields = device.wait(Until.findObjects(By.clazz("android.widget.EditText")), wait)
            assertEquals("a field for the caption and one for its second line", 2, fields.size)
            fields.maxByOrNull { it.visibleBounds.top }!!.text = "There is no such"
            device.waitForIdle(1000)
            shot("33_second_line")
            tap("Done")
            val lined = saved(project.id) { p -> p.cues().any { it.second == "There is no such" } }
            assertTrue("the second line was not kept: ${lined.cues().map { it.second }}", lined.cues().any { it.second == "There is no such" })
            waitFor("There is no such")
            shot("34_two_lines")
        } finally {
            note.delete()
        }
    }
}
