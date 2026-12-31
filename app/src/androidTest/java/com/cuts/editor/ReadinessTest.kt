package com.cuts.editor

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.cuts.editor.data.CrashLog
import com.cuts.editor.data.DeviceTier
import com.cuts.editor.engine.Proxies
import com.cuts.editor.engine.ProxyPolicy
import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.ExportState
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Project
import com.cuts.editor.model.addAudio
import com.cuts.editor.model.addClips
import com.cuts.editor.model.durationUs
import com.cuts.editor.ui.editor.EditorViewModel
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import kotlin.math.abs

/**
 * Checks for the things that make the app dependable rather than capable: an export that carries
 * on when the app is left, drafts that survive their footage being deleted, lighter preview
 * copies of heavy footage, and crash reports that wait for the next launch.
 */
@RunWith(AndroidJUnit4::class)
class ReadinessTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = TestMedia.context
    private val app get() = context.applicationContext as CutsApp
    private val cleanUp = ArrayList<() -> Unit>()

    @After
    fun tidy() {
        cleanUp.forEach { runCatching(it) }
    }

    private fun waitFor(what: String, timeoutMs: Long, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        while (!condition()) {
            assertTrue("Timed out waiting for $what", SystemClock.uptimeMillis() < deadline)
            SystemClock.sleep(200)
        }
    }

    private fun shell(command: String): String {
        val descriptor = instrumentation.uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(descriptor).use { FileInputStream(it.fd).bufferedReader().readText() }
    }

    private fun save(project: Project): Project {
        runBlocking { app.store.save(project) }
        cleanUp += { runBlocking { app.store.delete(project.id) } }
        return project
    }

    private fun open(projectId: String) {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                .putExtra(MainActivity.EXTRA_PROJECT_ID, projectId),
        )
    }

    private fun tap(text: String) {
        val node = device.wait(Until.findObject(By.text(text)), 30_000)
        assertNotNull("\"$text\" not on screen", node)
        node.click()
        device.waitForIdle(1500)
    }

    // -----------------------------------------------------------------------------------------

    @Test
    fun an_export_carries_on_after_leaving_the_app_and_reports_back() {
        if (Build.VERSION.SDK_INT >= 33) {
            instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        }
        val project = save(
            app.store.newProject("Away export")
                .addClips(listOf(TestMedia.clip("landscape.mp4"), TestMedia.clip("portrait_silent.mp4")))
                .copy(ratio = AspectRatio.R9_16),
        )
        open(project.id)
        tap("Export")
        tap("WhatsApp Status")
        val button = device.wait(Until.findObject(By.textStartsWith("Export ·")), 30_000)
        assertNotNull("export button missing", button)
        button.click()

        waitFor("the export to start", 60_000) { app.exports.state.value is ExportState.Running }
        // Leave, the way someone checking a message would.
        device.pressHome()
        SystemClock.sleep(2500)

        val running = app.exports.state.value
        if (running is ExportState.Running) {
            // Still rendering, with the app off screen: Android must see a foreground service.
            val services = shell("dumpsys activity services ${context.packageName}")
            assertTrue("export service not in the foreground:\n$services", services.contains("isForeground=true"))
            val shown = (context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).activeNotifications
            assertTrue("no progress notification", shown.any { it.notification.extras.getInt("android.progressMax") == 100 })
        }

        waitFor("the export to finish in the background", 240_000) { app.exports.state.value !is ExportState.Running }
        val done = app.exports.state.value
        assertTrue("export ended as $done", done is ExportState.Done)
        done as ExportState.Done
        cleanUp += { done.files.forEach { context.contentResolver.delete(it.uri, null, null) } }
        assertEquals(1, done.files.size)
        assertTrue(done.files.single().bytes > 10_000)
        assertTrue("speed was ${done.stats.speed}", done.stats.speed > 0f)
        assertEquals(project.durationUs / 1000, done.stats.mediaMs)
        assertNull("a finished export must not look interrupted", app.exports.interrupted.value)
        assertEquals(done.stats, runBlocking { app.exports.recentStats() }.first())

        // The file is a real video of the right length.
        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, done.files.single().uri)
        val lengthMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        retriever.release()
        assertTrue("length was $lengthMs", abs(lengthMs - project.durationUs / 1000) < 200)

        // Coming back, as the notification would bring you, shows the result.
        context.startActivity(
            context.packageManager.getLaunchIntentForPackage(context.packageName)!!.putExtra(MainActivity.EXTRA_PROJECT_ID, project.id),
        )
        assertNotNull("result screen not shown", device.wait(Until.findObject(By.text("Saved to your gallery")), 30_000))
        assertNotNull("render speed not shown", device.findObject(By.textStartsWith("Rendered in")))
        tap("Done")
        waitFor("the result to be put away", 15_000) { app.exports.state.value == ExportState.Idle }
    }

    @Test
    fun an_export_can_be_cancelled_and_leaves_nothing_behind() {
        val project = app.store.newProject("Cancelled").addClips(listOf(TestMedia.clip("landscape.mp4")))
        val plan = ExportPlanner.plan(project, Destination.CUSTOM, 30, CustomSettings(shortSide = 480, frameRate = 30, codec = Codec.H264, quality = Quality.BALANCED))
        instrumentation.runOnMainSync { assertTrue(app.exports.start(project, plan)) }
        waitFor("the export to start", 60_000) { (app.exports.state.value as? ExportState.Running)?.let { it.fraction > 0f } == true }
        instrumentation.runOnMainSync { app.exports.cancel() }
        waitFor("the export to stop", 30_000) { app.exports.state.value == ExportState.Idle }
        SystemClock.sleep(1500)
        assertTrue("half-written files left in the cache", File(context.cacheDir, "export").listFiles().orEmpty().isEmpty())
        assertNull(app.exports.interrupted.value)
    }

    @Test
    fun a_draft_whose_footage_was_deleted_can_be_repaired() {
        // Private copies stand in for gallery items; deleting one is what a gallery clean-up does.
        val folder = File(context.filesDir, "test-media/missing").apply { mkdirs() }
        val gone = File(folder, "gone.mp4").also { TestMedia.file("landscape.mp4").copyTo(it, overwrite = true) }
        val replacement = TestMedia.file("portrait_silent.mp4")
        fun clipAt(file: File) = runBlocking { app.probe.visual(Uri.fromFile(file)) }!!
        val project = save(
            app.store.newProject("Missing footage")
                .addClips(
                    listOf(
                        clipAt(gone).copy(trimStartUs = 500_000, trimEndUs = 1_500_000, speed = 2f),
                        TestMedia.clip("still.jpg"),
                    ),
                )
                .addAudio(TestMedia.audio("music.m4a"))!!,
        )
        assertTrue(gone.delete())

        lateinit var vm: EditorViewModel
        instrumentation.runOnMainSync { vm = EditorViewModel(context.applicationContext as Application, project.id) }
        cleanUp += { instrumentation.runOnMainSync { vm.engine.release() } }
        waitFor("the draft to load", 20_000) { vm.loaded.value }
        assertEquals("only the deleted file should be reported", listOf(Uri.fromFile(gone).toString()), vm.missing.value.map { it.uri })
        assertFalse("the preview must wait for the repair", vm.engine.isLoaded)

        // Point the gap at another video. The cut and the speed belong to the edit and must stay.
        instrumentation.runOnMainSync { vm.relink(vm.missing.value.single(), Uri.fromFile(replacement)) }
        waitFor("the repair", 20_000) { vm.missing.value.isEmpty() }
        val repaired = vm.project.value!!.clips.first()
        assertEquals(Uri.fromFile(replacement).toString(), repaired.uri)
        assertEquals(360, repaired.width)
        assertEquals(500_000, repaired.trimStartUs)
        assertEquals(1_500_000, repaired.trimEndUs)
        assertEquals(2f, repaired.speed)
        waitFor("the preview to come up", 20_000) { vm.engine.isLoaded }
        instrumentation.runOnMainSync { vm.flush() }
        waitFor("the repaired draft to be saved", 10_000) { runBlocking { app.store.load(project.id) }?.clips?.first()?.uri == repaired.uri }
    }

    @Test
    fun missing_footage_is_explained_and_can_be_dropped_from_the_editor() {
        val folder = File(context.filesDir, "test-media/missing").apply { mkdirs() }
        val gone = File(folder, "gone2.mp4").also { TestMedia.file("landscape.mp4").copyTo(it, overwrite = true) }
        val project = save(
            app.store.newProject("Dropped footage").addClips(
                listOf(runBlocking { app.probe.visual(Uri.fromFile(gone)) }!!, TestMedia.clip("portrait_silent.mp4")),
            ),
        )
        assertTrue(gone.delete())
        open(project.id)
        assertNotNull("no explanation shown", device.wait(Until.findObject(By.text("One file is missing")), 30_000))
        assertNotNull(device.findObject(By.text("Find")))
        tap("Remove it")
        assertNotNull("editor did not come back", device.wait(Until.findObject(By.text("Export")), 30_000))
        waitFor("the draft to be saved without the clip", 15_000) { runBlocking { app.store.load(project.id) }?.clips?.size == 1 }
        device.pressBack()
    }

    @Test
    fun heavy_footage_gets_a_lighter_copy_the_timeline_can_cut() {
        // Full HD counts as heavy on a phone that is short of memory.
        val clip = TestMedia.clip("full_hd.mp4")
        assertTrue(ProxyPolicy.needsProxy(clip, DeviceTier.LOW))
        val scope = MainScope()
        cleanUp += { scope.cancel() }
        lateinit var proxies: Proxies
        instrumentation.runOnMainSync { proxies = Proxies(context, scope, DeviceTier.LOW) }
        runBlocking { proxies.clear() }
        assertEquals("before a copy exists the original is used", clip.uri, proxies.sourceOf(clip))

        instrumentation.runOnMainSync { proxies.request(listOf(clip)) }
        waitFor("the preview copy", 240_000) { proxies.ready.value[clip.uri] != null }
        cleanUp += { runBlocking { proxies.clear() } }
        val copy = proxies.sourceOf(clip)
        assertTrue(copy != clip.uri)

        val retriever = MediaMetadataRetriever()
        retriever.setDataSource(context, copy.toUri())
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
        val lengthMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        retriever.release()
        assertEquals(960, width)
        assertEquals(540, height)
        // Same length as the source, so a time on the timeline means the same thing in both.
        assertTrue("copy is $lengthMs ms, source is ${clip.sourceDurationUs / 1000}", abs(lengthMs - clip.sourceDurationUs / 1000) < 120)

        // The copy stands in for the original inside a real edit, here a one-second cut.
        val project = app.store.newProject("Proxy").addClips(listOf(clip.copy(trimStartUs = 500_000, trimEndUs = 1_500_000)))
        val plan = ExportPlanner.plan(project, Destination.CUSTOM, 30, CustomSettings(shortSide = 480, frameRate = 30, codec = Codec.H264, quality = Quality.BALANCED))
        val out = File(context.cacheDir, "proxy-cut.mp4")
        cleanUp += { out.delete() }
        runBlocking { app.exporter.renderPart(project, plan, out, sourceOf = proxies::sourceOf) { } }
        val cut = MediaMetadataRetriever()
        cut.setDataSource(out.absolutePath)
        val cutMs = cut.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        cut.release()
        assertTrue("cut from the copy is $cutMs ms", abs(cutMs - 1000) < 120)

        // A second request finds the finished copy instead of making it again.
        lateinit var again: Proxies
        instrumentation.runOnMainSync { again = Proxies(context, scope, DeviceTier.LOW).also { it.request(listOf(clip)) } }
        assertEquals(copy, again.sourceOf(clip))
        assertNull(again.working.value)
    }

    @Test
    fun imports_are_copied_into_the_draft_when_asked() {
        // A gallery item: only reachable as a content:// address, like anything the picker returns.
        val source = TestMedia.file("portrait_silent.mp4")
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "cuts_copy_test_${System.nanoTime()}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/CutsTest")
        }
        val resolver = context.contentResolver
        val galleryItem = resolver.insert(MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)!!
        cleanUp += { resolver.delete(galleryItem, null, null) }
        resolver.openOutputStream(galleryItem)!!.use { out -> source.inputStream().use { it.copyTo(out) } }

        val project = save(app.store.newProject("Copies"))
        val before = app.settings.copyOnImport.value
        cleanUp += { app.settings.setCopyOnImport(before) }

        app.settings.setCopyOnImport(false)
        assertEquals("off: the draft points at the gallery", galleryItem.toString(), runBlocking { app.importer.keep(galleryItem, project.id) })

        app.settings.setCopyOnImport(true)
        val kept = runBlocking { app.importer.keep(galleryItem, project.id) }
        assertTrue("on: the draft has its own file, got $kept", kept.startsWith("file://") && kept.contains("/projects/${project.id}/media/") && kept.endsWith(".mp4"))
        assertEquals(source.length(), File(kept.toUri().path!!).length())

        // Deleting the original no longer hurts the draft.
        resolver.delete(galleryItem, null, null)
        assertFalse(runBlocking { app.importer.isReadable(galleryItem.toString()) })
        assertTrue(runBlocking { app.importer.isReadable(kept) })
        assertNotNull(runBlocking { app.probe.visual(kept.toUri()) })

        // And a duplicated draft gets its own copy of the file, not a pointer into the first one.
        runBlocking { app.store.save(project.addClips(listOf(app.probe.visual(kept.toUri())!!.copy(uri = kept)))) }
        val twin = runBlocking { app.store.duplicate(project.id) }!!
        cleanUp += { runBlocking { app.store.delete(twin.id) } }
        assertTrue(twin.clips.single().uri.contains("/projects/${twin.id}/media/"))
        assertTrue(runBlocking { app.importer.isReadable(twin.clips.single().uri) })
    }

    @Test
    fun a_crash_is_kept_for_the_next_launch() {
        val log = CrashLog(context)
        cleanUp += { CrashLog(context).dismiss() }
        log.record(Thread.currentThread(), IllegalStateException("the encoder fell over"))

        val nextLaunch = CrashLog(context)
        val report = nextLaunch.pending.value
        assertNotNull("nothing was kept", report)
        assertTrue(report!!.contains("the encoder fell over"))
        assertTrue(report.contains("IllegalStateException"))
        assertTrue("report should describe the phone", report.contains("Android:") && report.contains("Video codecs:"))

        nextLaunch.dismiss()
        assertNull(CrashLog(context).pending.value)
    }
}
