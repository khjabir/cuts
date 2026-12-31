package com.cuts.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cuts.editor.data.BundleFormat
import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.ExportedFile
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Background
import com.cuts.editor.model.Ease
import com.cuts.editor.model.Keyframe
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.SpeedPoint
import com.cuts.editor.model.SpeedShape
import com.cuts.editor.model.StarterTemplates
import com.cuts.editor.model.TemplateFiles
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.addClips
import com.cuts.editor.model.addOverlay
import com.cuts.editor.model.durationUs
import com.cuts.editor.ui.editor.EditorViewModel
import com.cuts.editor.ui.editor.Selection
import com.cuts.editor.ui.templates.Opened
import com.cuts.editor.ui.templates.TemplatesViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.math.abs

/**
 * The 0.5 features on a device: keyframes and opacity drawn by the real shaders, a speed curve
 * played by the real player and written by the real exporter, and templates and project files
 * going through the phone's own storage.
 */
@RunWith(AndroidJUnit4::class)
class MotionDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = TestMedia.context
    private val app get() = context.applicationContext as CutsApp
    private val cleanUp = ArrayList<() -> Unit>()

    private val red = 0xFFE02020.toInt()
    // A muted brown that appears nowhere in the saturated test pattern.
    private val boxColor = 0xFF804020.toInt()
    private val small = CustomSettings(shortSide = 360, frameRate = 30, codec = Codec.H264, quality = Quality.SMALL)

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

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    private fun export(project: Project): ExportedFile = runBlocking {
        val plan = ExportPlanner.plan(project, Destination.CUSTOM, 30, small)
        app.exporter.export(project, plan) { _, _ -> }.single().also { file -> cleanUp += { context.contentResolver.delete(file.uri, null, null) } }
    }

    private fun frames(file: ExportedFile): Pair<Long, (Long) -> Bitmap> {
        val r = MediaMetadataRetriever()
        r.setDataSource(context, file.uri)
        cleanUp += { r.release() }
        val durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()
        return durationMs to { us -> r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false) }
    }

    private fun near(a: Int, b: Int, tolerance: Int = 45): Boolean =
        abs(Color.red(a) - Color.red(b)) <= tolerance && abs(Color.green(a) - Color.green(b)) <= tolerance && abs(Color.blue(a) - Color.blue(b)) <= tolerance

    /** How much of the row [yFraction] down the frame is the background colour, 0 to 1. */
    private fun backgroundAlong(frame: Bitmap, yFraction: Float): Float {
        val y = (frame.height * yFraction).toInt().coerceIn(0, frame.height - 1)
        val xs = (1..19).map { frame.width * it / 20 }
        return xs.count { near(frame.getPixel(it, y), red) } / xs.size.toFloat()
    }

    private fun boxPixels(frame: Bitmap, fromFraction: Float, toFraction: Float): Int {
        var count = 0
        for (y in (frame.height * fromFraction).toInt() until (frame.height * toFraction).toInt()) for (x in 0 until frame.width) {
            if (near(frame.getPixel(x, y), boxColor, 40)) count++
        }
        return count
    }

    private fun unlikeness(frame: Bitmap, reference: String): Double {
        val ref = instrumentation.context.assets.open(reference).use { BitmapFactory.decodeStream(it) }
        val shrunk = Bitmap.createScaledBitmap(frame, ref.width, ref.height, true)
        var total = 0L
        for (y in 0 until ref.height) for (x in 0 until ref.width) {
            val a = shrunk.getPixel(x, y)
            val b = ref.getPixel(x, y)
            total += abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + abs((a and 0xFF) - (b and 0xFF))
        }
        return total / (ref.width * ref.height * 3.0)
    }

    private val numbered = listOf(29, 30, 31, 36, 37, 38, 43, 44, 45, 73, 74, 75)

    /** Which of the numbered reference frames of landscape.mp4 the picture [frame] is nearest to. */
    private fun whichFrame(frame: Bitmap): Int = numbered.minBy { unlikeness(frame, "ref_landscape_$it.png") }

    private fun newProject(name: String) = Project(id = "motion-${System.nanoTime()}", name = name, createdAt = 0, updatedAt = 0)

    @Test
    fun keyframes_move_a_clip_fade_it_out_and_carry_a_layer_across_the_export() {
        // A wide clip on a tall canvas sits in a band across the middle, with background above
        // and below. Its keyframes lift it towards the top over the first second, then fade it
        // out over the next. A text box travels from the bottom of the frame to the top.
        val clip = TestMedia.clip("landscape.mp4").copy(
            keys = listOf(
                Keyframe(0, y = 0f, ease = Ease.LINEAR),
                Keyframe(1_000_000, y = 0.6f, opacity = 1f, ease = Ease.LINEAR),
                Keyframe(2_000_000, y = 0.6f, opacity = 0f),
            ),
        )
        var project = newProject("Keyframes").addClips(listOf(clip)).copy(ratio = AspectRatio.R9_16, background = Background(color = red))
        val (withText, text) = project.addOverlay(OverlayContent.Text("MOVE", style = TextLook.BOX, accent = boxColor), 0, project.durationUs)!!
        project = withText.copy(
            overlays = withText.overlays.map {
                if (it.id != text.id) it
                else it.copy(keys = listOf(Keyframe(0, y = -0.75f, ease = Ease.LINEAR), Keyframe(2_500_000, y = 0.75f)))
            },
        )
        val (durationMs, frame) = frames(export(project))
        assertTrue("duration $durationMs", abs(durationMs - project.durationUs / 1000) < 400)

        // At the start: picture across the middle, background near the top, the box low down.
        val first = frame(100_000)
        assertTrue("the clip should be in the middle at the start", backgroundAlong(first, 0.5f) < 0.3f)
        assertTrue("the top should be background at the start", backgroundAlong(first, 0.12f) > 0.9f)
        assertTrue("the box should start low", boxPixels(first, 0.75f, 1f) > 150)
        // Looked for above the clip, where there is only background: the picture itself has browns in it.
        assertEquals("the box should not be high yet", 0, boxPixels(first, 0f, 0.3f))

        // After a second: the picture has moved up, and the middle it left is background.
        val moved = frame(1_150_000)
        assertTrue("the clip should have moved up", backgroundAlong(moved, 0.25f) < 0.3f)
        assertTrue("the middle should be background once the clip has left", backgroundAlong(moved, 0.62f) > 0.9f)

        // Near the end: the clip has faded into the background, and the box has reached the top.
        val last = frame(2_600_000)
        assertTrue("the clip should have faded out", backgroundAlong(last, 0.25f) > 0.9f)
        assertTrue("the box should end high", boxPixels(last, 0f, 0.3f) > 150)
        assertEquals("the box should have left the bottom", 0, boxPixels(last, 0.7f, 1f))
    }

    @Test
    fun a_speed_curve_shows_the_right_picture_at_the_right_time_and_keeps_the_sound_in_step() {
        // Twice as fast for the first second and a half of the clip, then half speed for the
        // rest, with the change squeezed into a single step so the arithmetic is exact.
        val source = TestMedia.clip("landscape.mp4")
        val clip = source.copy(speedCurve = listOf(SpeedPoint(0, 2f), SpeedPoint(1_450_000, 2f), SpeedPoint(1_550_000, 0.5f), SpeedPoint(source.sourceDurationUs, 0.5f)))
        val expectedUs = 750_000L + ((source.sourceDurationUs - 1_500_000) / 0.5).toLong()
        assertTrue("the clip should last ${expectedUs / 1000} ms, not ${clip.durationUs / 1000}", abs(clip.durationUs - expectedUs) < 5_000)

        val project = newProject("Curve").addClips(listOf(clip)).copy(ratio = AspectRatio.R16_9)
        val file = export(project)
        val (durationMs, frame) = frames(file)
        assertTrue("the export lasts $durationMs ms, the clip ${clip.durationUs / 1000}", abs(durationMs - clip.durationUs / 1000) < 300)

        // Frame 30 of the clip (1 s in) comes up after half a second at double speed. At one
        // steady speed it would be frame 12 there, which looks nothing like it.
        val early = whichFrame(frame(500_000 + 5_000))
        assertTrue("half a second in should show frame 30 or its neighbour, not $early", early in 29..31)
        // Frame 74 (2.467 s in) is in the slow part: 0.75 s for the fast part, then 0.967 s of footage at half speed.
        val late = whichFrame(frame(750_000 + 1_933_000 + 16_000))
        assertTrue("2.68 s in should show frame 74 or its neighbour, not $late", late in 73..75)

        // Sound and picture are the same length, so they finished together.
        val extractor = MediaExtractor()
        context.contentResolver.openFileDescriptor(file.uri, "r")!!.use { extractor.setDataSource(it.fileDescriptor) }
        var audioUs = -1L
        var videoUs = -1L
        for (i in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(i)
            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            if (mime.startsWith("audio/")) audioUs = format.getLong(MediaFormat.KEY_DURATION)
            if (mime.startsWith("video/")) videoUs = format.getLong(MediaFormat.KEY_DURATION)
        }
        extractor.release()
        assertTrue("no sound in the export", audioUs > 0)
        assertTrue("sound ${audioUs / 1000} ms, picture ${videoUs / 1000} ms", abs(audioUs - videoUs) < 250_000)
    }

    @Test
    fun the_editor_plays_a_clip_on_a_speed_curve() {
        val project = app.store.newProject("Curve preview").addClips(listOf(TestMedia.clip("landscape.mp4"))).copy(ratio = AspectRatio.R16_9)
        runBlocking { app.store.save(project) }
        cleanUp += { runBlocking { app.store.delete(project.id) } }
        lateinit var vm: EditorViewModel
        onMain { vm = EditorViewModel(context.applicationContext as Application, project.id) }
        cleanUp += { onMain { vm.engine.release() } }
        waitFor("the draft to load", 20_000) { vm.loaded.value }
        val flat = vm.project.value!!.durationUs

        onMain {
            vm.select(Selection.OfClip(vm.project.value!!.clips.first().id))
            vm.setSpeedShape(SpeedShape.FLASH_IN)
        }
        val curved = vm.project.value!!
        assertEquals(SpeedShape.FLASH_IN.points.size, curved.clips.first().speedCurve.size)
        // The first fifth at four times the speed: the clip comes out clearly shorter.
        assertTrue("the curve should shorten the clip: $flat to ${curved.durationUs}", curved.durationUs < flat - 300_000)
        // The player is rebuilt a moment after an edit like this one; give it that moment.
        SystemClock.sleep(1500)
        waitFor("the player to take the curve", 60_000) { vm.engine.isLoaded }

        onMain { vm.togglePlay() }
        // The player's own clock has to run past the first changes of speed without stopping.
        waitFor("playback to get a second in", 120_000) { onMain { vm.tick(); vm.playheadUs.value } > 1_000_000 }
        onMain { vm.pause() }
        assertTrue("the playhead ran past the end", vm.playheadUs.value <= curved.durationUs)
    }

    @Test
    fun a_template_is_filled_with_picked_clips_and_the_result_exports() {
        val template = StarterTemplates.all.first { it.name == "Before and after" }
        lateinit var vm: TemplatesViewModel
        onMain { vm = TemplatesViewModel(context.applicationContext as Application) }
        waitFor("the templates to load", 20_000) { vm.entries.value.isNotEmpty() }
        val entry = vm.entries.value.first { it.starter && it.template.name == template.name }

        var madeId: String? = null
        onMain { vm.use(entry, listOf(TestMedia.uri("landscape.mp4"), TestMedia.uri("still.jpg"))) { madeId = it } }
        waitFor("the project to be made", 60_000) { madeId != null }
        cleanUp += { runBlocking { app.store.delete(madeId!!) } }

        val made = runBlocking { app.store.load(madeId!!) }!!
        assertEquals(2, made.clips.size)
        assertEquals(template.ratio, made.ratio)
        // A video in the first shot, a photo in the second, each as long as its shot.
        assertTrue(!made.clips[0].isImage && made.clips[1].isImage)
        assertTrue("first shot ${made.clips[0].durationUs}", abs(made.clips[0].durationUs - template.slots[0].durationUs) < 150_000)
        assertEquals(template.slots[1].durationUs, made.clips[1].durationUs)
        assertEquals(template.slots[1].transitionIn, made.clips[1].transitionIn)
        assertEquals(listOf("BEFORE", "AFTER"), made.overlays.sortedBy { it.startUs }.map { (it.content as OverlayContent.Text).text })
        assertTrue("the draft should have a cover", app.store.hasCover(made.id))

        val (durationMs, frame) = frames(export(made))
        assertTrue("duration $durationMs vs ${made.durationUs / 1000}", abs(durationMs - made.durationUs / 1000) < 400)
        assertNotNull(frame(made.durationUs - 500_000))
    }

    @Test
    fun a_template_file_is_read_from_storage_and_a_file_that_is_not_one_is_refused() {
        val folder = File(context.cacheDir, "motion-test").apply { mkdirs() }
        cleanUp += { folder.deleteRecursively() }
        val good = File(folder, "Quick cuts.cutstemplate").apply { writeText(TemplateFiles.encode(StarterTemplates.all.first())) }
        val bad = File(folder, "notes.cutstemplate").apply { writeText("{\"hello\":\"world\"}") }

        lateinit var vm: TemplatesViewModel
        onMain { vm = TemplatesViewModel(context.applicationContext as Application) }
        onMain { vm.openFile(Uri.fromFile(bad)) }
        waitFor("the refusal", 20_000) { vm.notice.value != null }
        assertEquals("This isn't a Cuts template", vm.notice.value)
        assertTrue(runBlocking { app.templates.list() }.none { !it.starter && it.template.name == "notes" })

        onMain { vm.clearNotice(); vm.openFile(Uri.fromFile(good)) }
        waitFor("the template to be added", 20_000) { vm.opened.value is Opened.OfTemplate }
        val added = (vm.opened.value as Opened.OfTemplate).entry
        cleanUp += { runBlocking { app.templates.delete(added.id) } }
        assertEquals(StarterTemplates.all.first(), added.template)
        assertTrue(runBlocking { app.templates.list() }.any { it.id == added.id && !it.starter })
        // And it can be handed on as a file again.
        val shared = runBlocking { app.templates.shareable(added) }
        assertEquals(added.template, TemplateFiles.decode(shared.readText()))
    }

    @Test
    fun a_project_file_takes_a_draft_and_its_media_to_a_new_draft() {
        val folder = File(context.cacheDir, "motion-test-bundle").apply { mkdirs() }
        cleanUp += { folder.deleteRecursively() }
        val project = app.store.newProject("Travels")
            .addClips(listOf(TestMedia.clip("landscape.mp4").copy(trimEndUs = 2_000_000), TestMedia.clip("still.jpg"), TestMedia.clip("landscape.mp4").copy(trimStartUs = 1_000_000)))
            .let { it.copy(audio = listOf(TestMedia.audio("music.m4a").copy(volume = 0.5f))) }
        val target = File(folder, BundleFormat.fileName(project.name))
        val saved = runBlocking { app.bundles.save(project, Uri.fromFile(target)) { } }
        assertEquals(0, saved.missing)
        val sources = listOf("landscape.mp4", "still.jpg", "music.m4a").sumOf { TestMedia.file(it).length() }
        // One copy of each file, however often it is used, plus a little for the project itself.
        assertTrue("the file is ${target.length()} bytes for $sources of media", target.length() in sources..(sources + 200_000))

        val opened = runBlocking { app.bundles.open(Uri.fromFile(target)) { } }
        cleanUp += { runBlocking { app.store.delete(opened.id) } }
        assertTrue(opened.id != project.id)
        assertEquals("Travels", opened.name)
        assertEquals(project.durationUs, opened.durationUs)
        val reloaded = runBlocking { app.store.load(opened.id) }!!
        assertEquals(3, reloaded.clips.size)
        assertEquals(reloaded.clips[0].uri, reloaded.clips[2].uri)
        // Every file is now a copy inside the new draft's own folder, and is the same file.
        for ((uri, original) in listOf(reloaded.clips[0].uri to "landscape.mp4", reloaded.clips[1].uri to "still.jpg", reloaded.audio[0].uri to "music.m4a")) {
            val copy = File(Uri.parse(uri).path!!)
            assertTrue("$uri is not in the draft's folder", copy.path.contains("/projects/${opened.id}/"))
            assertEquals(TestMedia.file(original).length(), copy.length())
            assertTrue(runBlocking { app.importer.isReadable(uri) })
        }
        // And it still plays: the copied video opens like any other.
        val probed = runBlocking { app.probe.visual(Uri.parse(reloaded.clips[0].uri)) }
        assertNotNull("the copied video could not be opened", probed)
    }
}
