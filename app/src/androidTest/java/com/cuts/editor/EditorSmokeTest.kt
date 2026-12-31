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
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.Transition
import com.cuts.editor.model.addAudio
import com.cuts.editor.model.addClips
import com.cuts.editor.model.addOverlay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * Drives the real editor UI: opens a prepared draft, plays it, selects a clip, opens tool panels
 * and the export screen. Screenshots of each step are saved under
 * Android/data/com.cuts.editor/files/screens so a person can look at what the test saw.
 */
@RunWith(AndroidJUnit4::class)
class EditorSmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = TestMedia.context
    private val screens = File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }
    private val wait = 30_000L

    /**
     * Saves what is on screen. The video layer comes from a real display capture; the app's own
     * UI is drawn on top in software, so the picture is complete even on GPU-less emulators that
     * cannot read back hardware-rendered windows.
     */
    private fun shot(name: String) {
        // Long enough for a software-rendered emulator to present the frame that the tap caused;
        // otherwise the two halves of the picture come from different moments.
        SystemClock.sleep(3000)
        val display = instrumentation.uiAutomation.takeScreenshot() ?: return
        val out = display.copy(Bitmap.Config.ARGB_8888, true)
        instrumentation.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance().getActivitiesInStage(Stage.RESUMED).firstOrNull()
            val decor = activity?.window?.decorView ?: return@runOnMainSync
            if (decor.width == 0 || decor.height == 0) return@runOnMainSync
            val ui = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            runCatching { decor.draw(Canvas(ui)) }
            Canvas(out).drawBitmap(ui, 0f, 0f, null)
        }
        File(screens, "$name.png").outputStream().use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun onScreen(): String =
        device.findObjects(By.textContains("")).mapNotNull { it.text?.takeIf(String::isNotBlank) }.take(25).joinToString(" | ")

    /** Taps the first thing on screen whose text or content description is [label]. */
    private fun tap(label: String) {
        val deadline = SystemClock.uptimeMillis() + wait
        var node = device.findObject(By.text(label)) ?: device.findObject(By.desc(label))
        while (node == null && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(250)
            node = device.findObject(By.text(label)) ?: device.findObject(By.desc(label))
        }
        assertNotNull("\"$label\" not on screen", node)
        node!!.click()
        device.waitForIdle(1500)
    }

    @Test
    fun open_play_edit_and_reach_export() {
        val store = ProjectStore(context)
        var project = store.newProject("Smoke test").addClips(
            listOf(
                TestMedia.clip("landscape.mp4"),
                TestMedia.clip("still.jpg").copy(transitionIn = Transition.DIP_BLACK),
                TestMedia.clip("portrait_silent.mp4"),
            ),
        ).copy(ratio = AspectRatio.R9_16)
        project = project.addOverlay(OverlayContent.Text("Hello from Cuts", style = TextLook.HIGHLIGHT, accent = 0xFFD6FF3D.toInt(), color = 0xFF000000.toInt()), 0)!!.first
        project = project.addAudio(TestMedia.audio("music.m4a"))!!
        runBlocking { store.save(project) }

        val launch = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            .putExtra(MainActivity.EXTRA_PROJECT_ID, project.id)
        context.startActivity(launch)

        assertNotNull("editor did not open", device.wait(Until.findObject(By.text("Export")), wait))
        SystemClock.sleep(4000)
        shot("01_editor")

        tap("Play")
        SystemClock.sleep(1500)
        // On a busy emulator the tap on Pause can land late, or after the eight seconds have
        // played out. One tap only (a second would start it again), then wait for the button to
        // read Play, and go back to the start so that the steps below act on the first clip.
        device.findObject(By.desc("Pause"))?.click()
        assertNotNull("playback did not stop", device.wait(Until.findObject(By.desc("Play")), 90_000))
        val track = device.findObject(By.desc("Add media")).visibleBounds.centerY()
        repeat(4) {
            device.swipe(device.displayWidth / 5, track, device.displayWidth * 4 / 5, track, 12)
            SystemClock.sleep(600)
        }
        shot("02_after_playing")

        tap("Edit")
        shot("03_clip_selected")
        tap("Filters")
        shot("04_filters")
        tap("Vivid")
        shot("05_filter_applied")
        tap("Done")
        tap("Speed")
        tap("2×")
        shot("06_speed")
        tap("Done")
        device.pressBack()

        tap("9:16")
        tap("Blur")
        shot("07_canvas_blur")
        tap("Reels")
        assertNotNull("the safe-area guide did not appear", device.wait(Until.findObject(By.text("Reels safe area")), wait))
        shot("07b_safe_area")
        tap("Off")
        tap("Done")

        // Reorder: hold the first tile and drag it two places to the right.
        // The tool is at the far end of the toolbar: slide the row along to reach it.
        val row = device.wait(Until.findObject(By.text("Edit")), wait).visibleCenter
        device.swipe(device.displayWidth - 40, row.y, 40, row.y, 25)
        SystemClock.sleep(800)
        tap("Reorder")
        assertNotNull(device.wait(Until.findObject(By.text("Hold a clip, then drag it to its new place.")), wait))
        val firstTile = device.findObject(By.descStartsWith("Clip 1 of 3"))
        assertNotNull("reorder tiles missing: ${onScreen()}", firstTile)
        // The first clip was set to 2x above, so it is the one that lasts a second and a half.
        assertNotNull("the 2x clip should start in first place: ${device.findObjects(By.descStartsWith("Clip ")).map { it.contentDescription }}", device.findObject(By.desc("Clip 1 of 3, 0:01.5")))
        val from = firstTile.visibleCenter
        val to = android.graphics.Point(from.x + (firstTile.visibleBounds.width() * 2.4f).toInt(), from.y)
        // Hold still for half a second so the tile is picked up, slide, and rest before letting go.
        device.swipe(arrayOf(from, from, to, to), 100)
        SystemClock.sleep(1500)
        shot("07c_reorder")
        // The clips ran 1.5 s, 3 s, 2 s. The first, dragged two places along, is now the last.
        assertNotNull(
            "the dragged clip did not land in third place: ${device.findObjects(By.descStartsWith("Clip ")).map { it.contentDescription }}",
            device.findObject(By.desc("Clip 3 of 3, 0:01.5")),
        )
        tap("Done")

        tap("Stickers")
        shot("08_stickers")
        tap("Done")

        tap("Export")
        assertNotNull(device.wait(Until.findObject(By.text("Where is it going?")), wait))
        shot("09_export")
        tap("WhatsApp Status")
        shot("10_export_whatsapp")
        tap("Close")

        // A software-rendered emulator can be busy rebuilding the preview for seconds after the
        // export screen closes, and Android drops key presses sent to a window that is not
        // answering. A person would press Back again; so does this.
        var home = device.wait(Until.findObject(By.text("New project")), 1_000)
        var presses = 0
        while (home == null && presses < 3) {
            device.pressBack()
            presses++
            home = device.wait(Until.findObject(By.text("New project")), 12_000)
        }
        assertNotNull("drafts screen did not appear after $presses presses of Back; on screen: ${onScreen()}", home)
        shot("11_home")

        tap("Settings")
        assertNotNull("settings did not open", device.wait(Until.findObject(By.text("Keep a copy of what I import")), wait))
        assertNotNull(device.findObject(By.text("Preview copies")))
        shot("12_settings")
        // The rest of the screen is further down: the language packs, then the diagnostics report.
        device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 4, 20)
        assertNotNull("the language packs are missing from Settings", device.wait(Until.findObject(By.text("Language packs for captions")), wait))
        device.swipe(device.displayWidth / 2, device.displayHeight * 3 / 4, device.displayWidth / 2, device.displayHeight / 4, 20)
        assertNotNull("the diagnostics report is missing from Settings", device.wait(Until.findObject(By.text("Share a diagnostics report")), wait))
        shot("12b_settings_packs")
        tap("Back")
        assertNotNull("drafts screen did not come back", device.wait(Until.findObject(By.text("New project")), wait))
        assertTrue(screens.listFiles().orEmpty().isNotEmpty())
    }
}
