package com.cuts.editor

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import androidx.core.content.FileProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.cuts.editor.data.ProjectStore
import com.cuts.editor.data.TemplateEntry
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Project
import com.cuts.editor.model.StarterTemplates
import com.cuts.editor.model.addClips
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * The 0.5 tools through the real screen: a keyframe added and a second made by moving the
 * picture, a speed curve, a punch-in on a jump cut, the edit saved as a template, and a template
 * file arriving from another app. Screenshots go to Android/data/com.cuts.editor/files/screens.
 */
@RunWith(AndroidJUnit4::class)
class MotionSmokeTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = TestMedia.context
    private val app get() = context.applicationContext as CutsApp
    private val store = ProjectStore(context)
    private val screens = File(context.getExternalFilesDir(null), "screens").apply { mkdirs() }
    private val wait = 30_000L
    private val cleanUp = ArrayList<() -> Unit>()

    @After
    fun tidy() {
        cleanUp.forEach { runCatching(it) }
    }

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
        if (device.wait(Until.findObject(By.textContains(text)), timeoutMs) == null) fail("\"$text\" never appeared. On screen: ${onScreen()}")
    }

    private val tools = listOf(
        "Split", "Speed", "Volume", "Cut pauses", "Filters", "Adjust", "Position", "Keyframes", "Motion", "Punch in",
        "Freeze", "Reverse", "Detach audio", "Duplicate", "Reorder", "Move left", "Move right", "Delete",
    )

    /** The clip tools are one row that slides sideways. Slides it until [label] shows, then taps it. */
    private fun tool(label: String) {
        fun rowY() = tools.firstNotNullOfOrNull { device.findObject(By.text(it)) }?.visibleCenter?.y
        device.wait(Until.findObject(By.text("Split")), wait)
        val w = device.displayWidth
        var tries = 0
        while (device.findObject(By.text(label)) == null && tries++ < 12) {
            val y = rowY() ?: fail("the clip tools are not on screen. On screen: ${onScreen()}").let { 0 }
            // Along towards the end first, then back towards the start.
            if (tries <= 6) device.swipe(w - 60, y, w / 3, y, 25) else device.swipe(w / 3, y, w - 60, y, 25)
            SystemClock.sleep(700)
        }
        tap(label)
    }

    private fun open(project: Project) {
        runBlocking { store.save(project) }
        cleanUp += { runBlocking { store.delete(project.id) } }
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(MainActivity.EXTRA_PROJECT_ID, project.id),
        )
        assertNotNull("editor did not open", device.wait(Until.findObject(By.text("Export")), wait))
        SystemClock.sleep(4000)
    }

    /** The draft as saved, once it shows what was just done. Edits are saved a moment after they are made. */
    private fun saved(id: String, until: (Project) -> Boolean): Project {
        val deadline = SystemClock.uptimeMillis() + wait
        while (true) {
            SystemClock.sleep(1000)
            val project = runBlocking { store.load(id) }!!
            if (until(project) || SystemClock.uptimeMillis() > deadline) return project
        }
    }

    @Test
    fun keyframes_a_speed_curve_a_punch_in_and_a_template_through_the_real_screen() {
        // One take cut in two: the second piece is a jump cut.
        val take = TestMedia.clip("landscape.mp4")
        val project = store.newProject("Motion")
            .addClips(listOf(take.copy(trimEndUs = 2_400_000), take.copy(id = "second", trimStartUs = 2_400_000)))
            .copy(ratio = AspectRatio.R9_16)
        open(project)

        // ---- Keyframes ----
        tap("Edit")
        tool("Keyframes")
        waitFor("Add a keyframe, move the playhead")
        tap("Add keyframe")
        waitFor("Keyframes · 1")
        assertEquals(1, saved(project.id) { it.clips[0].keys.size == 1 }.clips[0].keys.size)

        // Scrub about a second along, slowly enough not to fling, then drag the picture upwards.
        // The scrub is made on the ruler above the clips: on a clip, a finger that rests before
        // it moves picks the clip up for reordering, and on a busy emulator every finger rests.
        val density = context.resources.displayMetrics.density
        val ruler = device.findObject(By.desc("Add media")).visibleBounds.centerY() - (44 * density).toInt()
        val w = device.displayWidth
        val oneSecond = (64 * density).toInt()
        device.swipe(w * 3 / 4, ruler, w * 3 / 4 - oneSecond, ruler, 40)
        SystemClock.sleep(1500)
        val h = device.displayHeight
        device.swipe(w / 2, h * 24 / 100, w / 2, h * 14 / 100, 30)
        waitFor("Keyframes · 2")
        val keyed = saved(project.id) { it.clips[0].keys.size == 2 }.clips[0]
        assertEquals("moving the picture should have added a second keyframe", 2, keyed.keys.size)
        assertTrue("the second keyframe should hold the picture higher: ${keyed.keys}", keyed.keys[1].y > keyed.keys[0].y + 0.03f)
        assertTrue("the keyframes should be apart in time: ${keyed.keys}", keyed.keys[1].atUs - keyed.keys[0].atUs > 300_000)
        shot("40_keyframes")
        tap("Done")

        // ---- Speed curve ----
        tool("Speed")
        tap("Curve")
        tap("Hero")
        waitFor("Remove curve")
        val curved = saved(project.id) { it.clips[0].speedCurve.isNotEmpty() }.clips[0]
        assertEquals(6, curved.speedCurve.size)
        assertTrue("the curve should have changed the clip's length", abs(curved.durationUs - 2_400_000L) > 100_000)
        // Keyframes are pinned to the footage, so the curve hasn't taken them off the clip.
        assertEquals(2, curved.keys.size)
        shot("41_speed_curve")
        tap("Done")

        // ---- Punch in ----
        tool("Punch in")
        waitFor("How close")
        shot("42_punch_in")
        tap("On every jump cut", contains = true)
        val punched = saved(project.id) { it.clips[1].transform.scale > 1.05f }
        assertEquals(1.12f, punched.clips[1].transform.scale, 0.01f)
        tap("Done")

        // ---- Save as template ----
        tap("More")
        tap("Save as template")
        waitFor("Keeps the length of each shot")
        shot("43_save_template")
        tap("Save")
        val deadline = SystemClock.uptimeMillis() + wait
        var mine = runBlocking { app.templates.list() }.filter { !it.starter && it.template.name == "Motion" }
        while (mine.isEmpty() && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(500)
            mine = runBlocking { app.templates.list() }.filter { !it.starter && it.template.name == "Motion" }
        }
        cleanUp += { mine.forEach { runBlocking { app.templates.delete(it.id) } } }
        assertEquals("the template was not saved", 1, mine.size)
        val template = mine.single().template
        assertEquals(2, template.slots.size)
        assertEquals(2, template.slots[0].keys.size)
        assertEquals(6, template.slots[0].speedCurve.size)
        assertEquals(1.12f, template.slots[1].transform.scale, 0.01f)

        // ---- Save project file ----
        // This asks Android's own file screen where to put the file. A cut-down system has no
        // such screen, and asking for it used to close the app. Where there is one, it opens,
        // and that is as far as this test can follow.
        val whereTo = Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("application/octet-stream")
        if (context.packageManager.resolveActivity(whereTo, 0) == null) {
            tap("More")
            tap("Save project file")
            SystemClock.sleep(3000)
            assertEquals("Cuts should still be in front", context.packageName, device.currentPackageName)
            assertNotNull("the editor should still be open. On screen: ${onScreen()}", device.findObject(By.text("Export")))
        }
    }

    @Test
    fun a_template_file_from_another_app_opens_in_cuts_and_joins_the_templates() {
        val entry = TemplateEntry("incoming", StarterTemplates.all.first { it.name == "Travel day" }.copy(name = "From a friend"), starter = false)
        val file = runBlocking { app.templates.shareable(entry) }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/octet-stream")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)

        // Android offers Cuts for a file like this, which is what makes it openable by a tap.
        val offered = context.packageManager.queryIntentActivities(view, 0).map { it.activityInfo.name }
        assertTrue("Cuts is not offered for a template file: $offered", MainActivity::class.java.name in offered)

        cleanUp += {
            runBlocking { app.templates.list().filter { !it.starter && it.template.name == "From a friend" }.forEach { app.templates.delete(it.id) } }
        }
        context.startActivity(view.setClass(context, MainActivity::class.java))
        waitFor("From a friend")
        waitFor("Use template")
        waitFor("Pick up to 6 videos or photos")
        assertEquals(1, runBlocking { app.templates.list() }.count { !it.starter && it.template.name == "From a friend" })

        // Behind the card: the person's own templates, then the ones that come with the app.
        device.pressBack()
        waitFor("Yours")
        waitFor("Comes with Cuts")
        // The first of the built-in cards, by the line of text drawn on it.
        waitFor("YOUR TITLE")
        shot("44_templates")
    }
}
