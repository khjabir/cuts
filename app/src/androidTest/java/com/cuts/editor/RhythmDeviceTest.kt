package com.cuts.editor

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import androidx.core.net.toUri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.cuts.editor.data.Waveforms
import com.cuts.editor.data.DeviceTier
import com.cuts.editor.engine.ReverseException
import com.cuts.editor.engine.Reverser
import com.cuts.editor.engine.audio.BeatFinder
import com.cuts.editor.engine.audio.LoudnessMeter
import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CoverSaver
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.ExportState
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Project
import com.cuts.editor.model.addAudio
import com.cuts.editor.model.addClips
import com.cuts.editor.model.beatTimes
import com.cuts.editor.model.clipStartUs
import com.cuts.editor.model.durationUs
import com.cuts.editor.ui.editor.EditorViewModel
import com.cuts.editor.ui.editor.Selection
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
 * The 0.3 features on a device: reading a real audio file's beat, snapping a cut to it, holding
 * a frame, and reading a finished export back to check it.
 */
@RunWith(AndroidJUnit4::class)
class RhythmDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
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

    private fun save(project: Project): Project {
        runBlocking { app.store.save(project) }
        cleanUp += { runBlocking { app.store.delete(project.id) } }
        return project
    }

    private fun editor(project: Project): EditorViewModel {
        lateinit var vm: EditorViewModel
        instrumentation.runOnMainSync { vm = EditorViewModel(context.applicationContext as Application, project.id) }
        cleanUp += { instrumentation.runOnMainSync { vm.engine.release() } }
        waitFor("the draft to load", 20_000) { vm.loaded.value }
        return vm
    }

    private fun <T> onMain(block: () -> T): T {
        var result: Result<T>? = null
        instrumentation.runOnMainSync { result = runCatching(block) }
        return result!!.getOrThrow()
    }

    /**
     * How unlike two pictures are: the average difference per colour channel, 0 to 255, after
     * shrinking [frame] to the size of the small reference picture bundled with the tests.
     */
    private fun unlikeness(frame: Bitmap, reference: String): Double {
        val ref = instrumentation.context.assets.open(reference).use { BitmapFactory.decodeStream(it) }
        val small = Bitmap.createScaledBitmap(frame, ref.width, ref.height, true)
        var total = 0L
        for (y in 0 until ref.height) for (x in 0 until ref.width) {
            val a = small.getPixel(x, y)
            val b = ref.getPixel(x, y)
            total += abs((a shr 16 and 0xFF) - (b shr 16 and 0xFF)) + abs((a shr 8 and 0xFF) - (b shr 8 and 0xFF)) + abs((a and 0xFF) - (b and 0xFF))
        }
        return total / (ref.width * ref.height * 3.0)
    }

    /** Which of the numbered reference frames of [video] the picture [frame] is. */
    private fun whichFrame(frame: Bitmap, video: String, candidates: List<Int>): Int =
        candidates.minBy { unlikeness(frame, "ref_${video}_$it.png") }

    @Test
    fun a_frame_asked_for_at_an_exact_time_is_that_very_frame() {
        // The test clips run at 30 frames a second, so frame n is shown at n/30 s.
        val landscape = TestMedia.uri("landscape.mp4").toString()
        val around30 = listOf(29, 30, 31)
        val around37 = listOf(36, 37, 38)
        assertEquals(30, whichFrame(runBlocking { app.thumbnails.exactFrame(landscape, 1_000_000, 640) }!!, "landscape", around30))
        assertEquals(37, whichFrame(runBlocking { app.thumbnails.exactFrame(landscape, 1_233_334, 640) }!!, "landscape", around37))
        // A clip whose frames are stored out of order (it has B-frames) is the harder case.
        val fullHd = TestMedia.uri("full_hd.mp4").toString()
        assertEquals(29, whichFrame(runBlocking { app.thumbnails.exactFrame(fullHd, 966_667, 640) }!!, "full_hd", listOf(28, 29, 30, 31)))
        assertEquals(58, whichFrame(runBlocking { app.thumbnails.exactFrame(fullHd, 1_933_334, 640) }!!, "full_hd", listOf(58, 59)))
    }

    private fun frameOf(file: File, timeUs: Long): Bitmap {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)!!
        } finally {
            retriever.release()
        }
    }

    private fun describe(file: File): Triple<Long, Int, Boolean> {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            var durationUs = 0L
            var frames = 0
            var sound = false
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) sound = true
                if (mime.startsWith("video/")) {
                    durationUs = format.getLong(MediaFormat.KEY_DURATION)
                    extractor.selectTrack(i)
                    while (extractor.sampleTime >= 0) {
                        frames++
                        if (!extractor.advance()) break
                    }
                }
            }
            return Triple(durationUs, frames, sound)
        } finally {
            extractor.release()
        }
    }

    @Test
    fun a_stretch_of_video_comes_out_backwards_frame_for_frame_with_its_sound() {
        // Two seconds from the middle of a clip with a keyframe every half second or so: several
        // groups of frames, taken last group first.
        val out = File(context.cacheDir, "reverse-test/landscape.mp4").also { it.delete() }
        cleanUp += { out.delete() }
        var lastProgress = 0f
        val result = runBlocking {
            app.reverser.reverse(TestMedia.uri("landscape.mp4").toString(), 500_000, 2_500_000, out) { lastProgress = it }
        }
        assertEquals(60, result.frames)
        assertTrue("sound should be carried over", result.hasAudio)
        assertEquals(1f, lastProgress, 0.001f)
        val (durationUs, frames, sound) = describe(out)
        assertEquals(60, frames)
        assertTrue(sound)
        assertTrue("2 s in, about 2 s out: ${durationUs / 1000} ms", abs(durationUs - 2_000_000) < 80_000)
        assertEquals(2_000_000L, result.durationUs)

        // The stretch held frames 15 to 74. Backwards, it must open on 74 and reach 44 a second in.
        assertEquals(74, whichFrame(frameOf(out, 0), "landscape", listOf(73, 74, 75)))
        assertEquals(44, whichFrame(frameOf(out, 1_000_000), "landscape", listOf(43, 44, 45)))
        assertEquals(37, whichFrame(frameOf(out, 1_233_334), "landscape", listOf(36, 37, 38)))
    }

    @Test
    fun a_long_group_of_frames_is_reversed_in_slices_that_fit_in_memory() {
        // Sixty frames stored out of order (B-frames) behind a single keyframe, and room for only
        // about twenty at a time: the group has to be decoded three times over, a slice each time.
        val out = File(context.cacheDir, "reverse-test/long_gop.mp4").also { it.delete() }
        cleanUp += { out.delete() }
        val tight = Reverser(context, DeviceTier.LOW, budgetBytes = 8L shl 20)
        val result = runBlocking { tight.reverse(TestMedia.uri("long_gop.mp4").toString(), 0, 2_000_000, out) { } }
        assertEquals(60, result.frames)
        assertTrue(!result.hasAudio)
        val (durationUs, frames, sound) = describe(out)
        assertEquals("every frame once, none twice", 60, frames)
        assertTrue(!sound)
        assertTrue(abs(durationUs - 2_000_000) < 80_000)
        assertEquals(59, whichFrame(frameOf(out, 0), "long_gop", listOf(57, 58, 59)))
        // One second in is thirty frames back from the last; this one sits on a slice boundary.
        assertEquals(29, whichFrame(frameOf(out, 1_000_000), "long_gop", listOf(28, 29, 30, 31)))
        assertEquals(31, whichFrame(frameOf(out, 933_334), "long_gop", listOf(28, 29, 30, 31)))
    }

    @Test
    fun reverse_in_the_editor_swaps_the_clip_and_a_second_tap_restores_it() {
        val clip = TestMedia.clip("landscape.mp4")
        val project = save(app.store.newProject("Backwards").addClips(listOf(clip)))
        val vm = editor(project)
        val id = vm.project.value!!.clips.single().id
        onMain {
            vm.trimClip(id, trimStartUs = 1_000_000, trimEndUs = 2_000_000)
            vm.select(Selection.OfClip(id))
            vm.reverseSelected()
        }
        waitFor("the reverse to start", 10_000) { vm.reversing.value != null || vm.project.value!!.clips.single().reversedFrom != null }
        waitFor("the reverse to finish", 180_000) { vm.reversing.value == null }
        val reversed = vm.project.value!!.clips.single()
        assertNotNull("the clip was not swapped for its backwards copy", reversed.reversedFrom)
        assertEquals(id, reversed.id)
        assertTrue(reversed.uri.contains(project.id) && reversed.uri.endsWith(".mp4"))
        assertTrue(File(Uri.parse(reversed.uri).path!!).length() > 10_000)
        assertEquals("reversing must not change the clip's length", 1_000_000L, reversed.durationUs)
        waitFor("the preview to come back", 30_000) { vm.engine.isLoaded }

        onMain { vm.reverseSelected() }
        waitFor("the original to come back", 10_000) { vm.project.value!!.clips.single().reversedFrom == null }
        val back = vm.project.value!!.clips.single()
        assertEquals(clip.uri, back.uri)
        assertEquals(1_000_000L to 2_000_000L, back.trimStartUs to back.trimEndUs)

        // A clip over the limit is refused with a reason, and nothing changes.
        assertTrue(runCatching { runBlocking { app.reverser.reverse(clip.uri, 0, 61_000_000, File(context.cacheDir, "never.mp4")) { } } }.exceptionOrNull() is ReverseException)
    }

    @Test
    fun a_reverse_can_be_cancelled_and_leaves_the_draft_as_it_was() {
        val clip = TestMedia.clip("landscape.mp4")
        val project = save(app.store.newProject("Cancelled").addClips(listOf(clip)))
        val vm = editor(project)
        val id = vm.project.value!!.clips.single().id
        val folder = app.store.mediaDir(project.id)
        onMain { vm.select(Selection.OfClip(id)); vm.reverseSelected() }
        waitFor("the reverse to get going", 60_000) { (vm.reversing.value ?: 0f) > 0.05f }
        onMain { vm.cancelReverse() }
        waitFor("the reverse to stop", 30_000) { vm.reversing.value == null }

        val after = vm.project.value!!.clips.single()
        assertEquals("the clip must be untouched", clip.uri, after.uri)
        assertEquals(null, after.reversedFrom)
        waitFor("the half-written file to be removed", 10_000) { folder.listFiles().orEmpty().none { it.name.startsWith("reversed_") } }
        waitFor("the preview to come back", 30_000) { vm.engine.isLoaded }
    }

    /** The test song: a kick every half second from 0.25 s on, under a held chord, for 16 s. */
    private val songBeatUs = 500_000L
    private val songFirstBeatUs = 250_000L

    @Test
    fun the_beat_of_an_audio_file_is_found_from_its_decoded_sound() {
        val uri = TestMedia.uri("beat_120.m4a").toString()
        // A fresh cache folder, so this decodes the file for real rather than reading a saved shape.
        File(context.cacheDir, "waves").deleteRecursively()
        val waveforms = Waveforms(context)
        val started = SystemClock.uptimeMillis()
        val wave = runBlocking { waveforms.of(uri, 16_000_000) }
        val tookMs = SystemClock.uptimeMillis() - started
        assertNotNull("the file could not be decoded", wave)
        wave!!
        assertTrue("16 s of sound should give about 1600 slots, got ${wave.size}", wave.size in 1560..1640)
        assertEquals(3, wave.bands.size)
        assertTrue("the waveform is flat", wave.peaks.maxOf { it.toInt() and 0xFF } > 80)

        val beats = BeatFinder.find(wave.bands).map { it - LoudnessMeter.DELAY_US }
        assertTrue("found ${beats.size} beats", beats.size in 29..34)
        assertEquals(120, BeatFinder.tempo(beats))
        val errors = beats.map { beat ->
            val phase = (beat - songFirstBeatUs).toDouble() / songBeatUs
            (phase - Math.round(phase)) * songBeatUs
        }
        Log.i("CutsTest", "beat decode took $tookMs ms; average offset ${(errors.average() / 1000).toInt()} ms, worst ${(errors.maxOf { abs(it) } / 1000).toInt()} ms")
        assertTrue("beats are ${(errors.average() / 1000).toInt()} ms from the drum on average", abs(errors.average()) < 30_000)
        assertTrue("a beat is ${(errors.maxOf { abs(it) } / 1000).toInt()} ms out", errors.all { abs(it) < 45_000 })

        // The second time comes from the saved shape and must say the same.
        val again = runBlocking { Waveforms(context).of(uri, 16_000_000) }!!
        assertEquals(wave.size, again.size)
        assertEquals(BeatFinder.find(wave.bands).size, BeatFinder.find(again.bands).size)
    }

    @Test
    fun beats_are_marked_in_the_editor_and_a_trimmed_cut_snaps_onto_one() {
        val project = save(
            app.store.newProject("Beat cut")
                .addClips(listOf(TestMedia.clip("landscape.mp4"), TestMedia.clip("portrait_silent.mp4")))
                .addAudio(TestMedia.audio("beat_120.m4a"))!!,
        )
        val vm = editor(project)
        val song = vm.project.value!!.audio.single()
        onMain { vm.select(Selection.OfAudio(song.id)); vm.findBeats() }
        waitFor("the beats", 60_000) { vm.project.value!!.audio.single().beats.size > 20 }
        waitFor("the search to finish", 10_000) { !vm.findingBeats.value }
        val beats = vm.project.value!!.beatTimes()
        assertTrue("beats should be half a second apart", abs((beats[5] - beats[4]) - songBeatUs) < 30_000)

        // Drag the first clip's end to within reach of a beat: the cut must land exactly on it.
        val first = vm.project.value!!.clips.first()
        val target = beats.first { it > 600_000 && it < first.durationUs - 200_000 }
        val nearMiss = target + 60_000
        val snapped = onMain { vm.trimClipEnd(first, sourceDeltaUs = nearMiss - first.durationUs, toleranceUs = 100_000) }
        assertTrue("the trim should report that it snapped", snapped)
        assertEquals("the cut is not on the beat", target, vm.project.value!!.clipStartUs(1))
        assertNotNull("the frame under the handle should be on show", vm.trimPreview.value)
        onMain { vm.endTrim() }
        assertEquals(null, vm.trimPreview.value)

        // Out of reach, the cut goes where the finger is.
        val free = target + 180_000
        assertTrue(!onMain { vm.trimClipEnd(first, sourceDeltaUs = free - first.durationUs, toleranceUs = 100_000) })
        assertEquals(free, vm.project.value!!.clipStartUs(1))
        onMain { vm.endTrim() }

        // Fewer, more, mark, clear.
        val before = vm.project.value!!.audio.single().beats.size
        onMain { vm.fewerBeats() }
        assertEquals((before + 1) / 2, vm.project.value!!.audio.single().beats.size)
        onMain { vm.moreBeats() }
        assertTrue(vm.project.value!!.audio.single().beats.size in before - 1..before)
        onMain { vm.clearBeats() }
        assertTrue(vm.project.value!!.audio.single().beats.isEmpty())
        onMain { vm.seekTo(1_234_000); vm.markBeat() }
        assertEquals(listOf(1_234_000L), vm.project.value!!.beatTimes())
        onMain { vm.undo() }
        assertTrue(vm.project.value!!.beatTimes().isEmpty())
    }

    @Test
    fun clips_take_a_new_order_in_one_undoable_step() {
        val project = save(
            app.store.newProject("Order").addClips(
                listOf(TestMedia.clip("landscape.mp4"), TestMedia.clip("still.jpg"), TestMedia.clip("portrait_silent.mp4")),
            ),
        )
        val vm = editor(project)
        val ids = vm.project.value!!.clips.map { it.id }
        onMain { vm.reorderClips(listOf(ids[2], ids[0], ids[1]), movedId = ids[2]) }
        assertEquals(listOf(ids[2], ids[0], ids[1]), vm.project.value!!.clips.map { it.id })
        assertEquals("the playhead should follow the moved clip", 0L, vm.playheadUs.value)
        onMain { vm.undo() }
        assertEquals(ids, vm.project.value!!.clips.map { it.id })
    }

    @Test
    fun a_frozen_frame_is_exported_and_the_file_passes_its_check_and_gives_a_cover() {
        val clip = TestMedia.clip("landscape.mp4")
        val project = save(app.store.newProject("Freeze").addClips(listOf(clip)).copy(ratio = AspectRatio.R9_16))
        val vm = editor(project)
        val before = vm.project.value!!.durationUs
        onMain { vm.seekTo(1_000_000); vm.freezeFrame() }
        waitFor("the frozen frame", 30_000) { vm.project.value!!.clips.size == 3 && !vm.busy.value }

        val clips = vm.project.value!!.clips
        val still = clips[1]
        assertEquals(MediaKind.IMAGE, still.kind)
        assertEquals(1_000_000L, clips[0].durationUs)
        assertEquals(before + still.durationUs, vm.project.value!!.durationUs)
        assertEquals("the playhead should sit on the still", 1_000_000L, vm.playheadUs.value)
        val file = File(Uri.parse(still.uri).path!!)
        assertTrue("the frame was not saved", file.length() > 2_000)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }.also { BitmapFactory.decodeFile(file.path, it) }
        assertEquals("the still should have the clip's shape", clip.width.toFloat() / clip.height, bounds.outWidth.toFloat() / bounds.outHeight, 0.02f)
        assertTrue("the still belongs in the draft's own folder", file.path.contains(project.id))

        // Make the still's first frame the cover, then export the lot.
        onMain { vm.toggleCover() }
        assertEquals(1_000_000L, vm.project.value!!.coverUs)
        onMain { vm.engine.release() }
        val toExport = vm.project.value!!
        val plan = ExportPlanner.plan(toExport, Destination.CUSTOM, 30, CustomSettings(shortSide = 360, frameRate = 30, codec = Codec.H264, quality = Quality.SMALL))
        app.exports.start(toExport, plan)
        waitFor("the export", 300_000) { app.exports.state.value.let { it is ExportState.Done || it is ExportState.Failed } }
        val done = app.exports.state.value
        assertTrue("export failed: $done", done is ExportState.Done)
        done as ExportState.Done
        cleanUp += { done.files.forEach { context.contentResolver.delete(it.uri, null, null) } }
        app.exports.acknowledge()

        // The file is read back and compared with the plan.
        assertEquals("every check should be reported", 5, done.checks.size)
        assertTrue("a check failed: ${done.checks.filter { !it.ok }.map { it.text }}", done.checks.all { it.ok })
        assertTrue(done.checks[0].text, done.checks[0].text.startsWith("${plan.size.width}×${plan.size.height}"))
        assertEquals(1_000_000L, done.coverUs)

        // And the cover comes out of that file, at the size of the video.
        val (part, at) = CoverSaver.locate(done.coverUs, done.parts)
        val cover = runBlocking { CoverSaver.save(context, done.files[part].uri, at, "cover_test.jpg") }
        assertNotNull("the cover was not saved", cover)
        cleanUp += { context.contentResolver.delete(cover!!, null, null) }
        val coverBounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        context.contentResolver.openInputStream(cover!!)!!.use { BitmapFactory.decodeStream(it, null, coverBounds) }
        assertEquals(plan.size.width, coverBounds.outWidth)
        assertEquals(plan.size.height, coverBounds.outHeight)
    }
}
