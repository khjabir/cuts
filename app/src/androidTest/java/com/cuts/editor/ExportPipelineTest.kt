package com.cuts.editor

import android.graphics.Bitmap
import android.graphics.Color
import android.media.MediaMetadataRetriever
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.ExportedFile
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.model.Adjust
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Background
import com.cuts.editor.model.Filter
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Motion
import com.cuts.editor.model.OverlayAnim
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.Transition
import com.cuts.editor.model.addAudio
import com.cuts.editor.model.addClips
import com.cuts.editor.model.addOverlay
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.partRanges
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * End-to-end checks of the render pipeline on a real device: decode, every custom GL effect,
 * overlays, audio mixing, encode, mux and publish. These are the tests that prove a shader
 * compiles on an actual GPU driver, which nothing on the JVM can.
 */
@RunWith(AndroidJUnit4::class)
class ExportPipelineTest {

    private val context = TestMedia.context
    private val app get() = context.applicationContext as CutsApp
    private val exported = ArrayList<ExportedFile>()

    // A muted brown that appears nowhere in the saturated test pattern.
    private val BOX_COLOR = 0xFF804020.toInt()

    private val smallAndFast = CustomSettings(shortSide = 480, frameRate = 30, codec = Codec.H264, quality = Quality.BALANCED)

    @After
    fun cleanUp() {
        exported.forEach { runCatching { context.contentResolver.delete(it.uri, null, null) } }
    }

    private fun export(project: Project, split: Long? = null): List<ExportedFile> = runBlocking {
        var plan = ExportPlanner.plan(project, Destination.CUSTOM, 30, smallAndFast)
        if (split != null) plan = plan.copy(parts = partRanges(project.durationUs, split))
        app.exporter.export(project, plan) { _, _ -> }.also { exported += it }
    }

    private class Probe(val durationMs: Long, val width: Int, val height: Int, val hasAudio: Boolean, val frame: (Long) -> Bitmap)

    private fun probe(file: ExportedFile): Probe {
        val r = MediaMetadataRetriever()
        r.setDataSource(context, file.uri)
        var w = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)!!.toInt()
        var h = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)!!.toInt()
        val rotation = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        // Encoders may store portrait video sideways with a rotation flag; either is correct.
        if (rotation == 90 || rotation == 270) w = h.also { h = w }
        return Probe(
            durationMs = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong(),
            width = w,
            height = h,
            hasAudio = r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null,
            frame = { us -> r.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)!!.copy(Bitmap.Config.ARGB_8888, false) },
        )
    }

    private fun assertColorNear(expected: Int, actual: Int, tolerance: Int = 40, what: String = "") {
        val dr = abs(Color.red(expected) - Color.red(actual))
        val dg = abs(Color.green(expected) - Color.green(actual))
        val db = abs(Color.blue(expected) - Color.blue(actual))
        assertTrue("$what expected #${Integer.toHexString(expected)} got #${Integer.toHexString(actual)}", dr <= tolerance && dg <= tolerance && db <= tolerance)
    }

    private fun countNear(bitmap: Bitmap, color: Int, yFrom: Int, yTo: Int, tolerance: Int = 40): Int {
        var count = 0
        for (y in yFrom until yTo) for (x in 0 until bitmap.width) {
            val c = bitmap.getPixel(x, y)
            if (abs(Color.red(c) - Color.red(color)) <= tolerance &&
                abs(Color.green(c) - Color.green(color)) <= tolerance &&
                abs(Color.blue(c) - Color.blue(color)) <= tolerance
            ) count++
        }
        return count
    }

    private fun newProject() = Project(id = "test", name = "Pipeline test", createdAt = 0, updatedAt = 0)

    @Test
    fun probes_media_like_a_real_import() {
        val landscape = TestMedia.clip("landscape.mp4")
        assertEquals(MediaKind.VIDEO, landscape.kind)
        assertEquals(640, landscape.width)
        assertEquals(360, landscape.height)
        assertTrue(landscape.hasAudio)
        assertTrue(abs(landscape.sourceDurationUs - 3_000_000L) < 150_000)

        val silent = TestMedia.clip("portrait_silent.mp4")
        assertTrue(!silent.hasAudio)
        assertTrue(silent.height > silent.width)

        val still = TestMedia.clip("still.jpg")
        assertEquals(MediaKind.IMAGE, still.kind)
        assertEquals(800, still.width)
        assertEquals(600, still.height)
    }

    @Test
    fun exports_video_photo_text_stickers_and_music_together() {
        val red = 0xFFE02020.toInt()
        var project = newProject().addClips(
            listOf(
                // Landscape clip on a portrait canvas: leaves bars that must show the background.
                TestMedia.clip("landscape.mp4").copy(filter = Filter.VIVID, adjust = Adjust(contrast = 0.2f), audioFadeInUs = 300_000),
                TestMedia.clip("still.jpg").copy(trimEndUs = 1_500_000, sourceDurationUs = 1_500_000, motion = Motion.ZOOM_IN, transitionIn = Transition.DIP_BLACK),
                TestMedia.clip("portrait_silent.mp4").copy(speed = 2f, transitionIn = Transition.SLIDE),
            ),
        ).copy(ratio = AspectRatio.R9_16, background = Background(color = red))
        project = project.addOverlay(OverlayContent.Text("CUTS", style = TextLook.BOX, accent = BOX_COLOR), 0, 2_000_000)!!.first
        project = project.copy(overlays = project.overlays.map { it.copy(y = 0f, animIn = OverlayAnim.POP) })
        // The sticker goes top-right, clear of the caption, so both can be checked.
        val (withSticker, sticker) = project.addOverlay(OverlayContent.Emoji("🔥"), 500_000, 2_000_000)!!
        project = withSticker.copy(overlays = withSticker.overlays.map { if (it.id == sticker.id) it.copy(x = 0.55f, y = 0.5f, scale = 0.6f) else it })
        project = project.addAudio(TestMedia.audio("music.m4a", startUs = 500_000).copy(volume = 0.5f, fadeOutUs = 500_000))!!

        // Roughly 3 s of video, 1.5 s of photo and a 2 s clip at double speed.
        val expectedMs = project.durationUs / 1000
        assertTrue("project is $expectedMs ms", abs(expectedMs - 5_500L) < 200)

        val out = probe(export(project).single())
        assertEquals(480, out.width)
        assertEquals(852, out.height)
        assertTrue("audio track missing", out.hasAudio)
        assertTrue("duration ${out.durationMs} vs $expectedMs", abs(out.durationMs - expectedMs) < 400)

        // One second in, the first clip is showing.
        val frame = out.frame(1_000_000)
        // Top bar: nothing but background colour, which proves the finishing shader ran.
        assertColorNear(red, frame.getPixel(frame.width / 2, frame.height / 12), what = "background bar")
        // Around the centre: the caption's box, which proves the overlay lane drew on top.
        val boxPixels = countNear(frame, BOX_COLOR, yFrom = frame.height * 2 / 5, yTo = frame.height * 3 / 5)
        assertTrue("caption box not found ($boxPixels matching pixels)", boxPixels > 200)
        // Inside the clip's band but away from the caption: picture, not background.
        val y = frame.height / 2 + frame.height / 8
        val pictureSeen = (1..9).any { i ->
            val c = frame.getPixel(frame.width * i / 10, y)
            abs(Color.red(c) - Color.red(red)) > 50 || abs(Color.green(c) - Color.green(red)) > 50 || abs(Color.blue(c) - Color.blue(red)) > 50
        }
        assertTrue("clip not visible", pictureSeen)

        // During the photo (a flat blue card), the middle of the frame is blue.
        val photo = out.frame(3_900_000)
        val centre = photo.getPixel(photo.width / 2, photo.height / 2)
        assertTrue("photo not visible: #${Integer.toHexString(centre)}", Color.blue(centre) > 150 && Color.red(centre) < 120)
    }

    @Test
    fun blurred_backdrop_fills_the_bars_with_picture() {
        val project = newProject()
            .addClips(
                listOf(
                    TestMedia.clip("landscape.mp4").copy(trimEndUs = 1_500_000),
                    TestMedia.clip("landscape.mp4").copy(trimStartUs = 1_000_000, trimEndUs = 2_000_000),
                ),
            )
            .copy(ratio = AspectRatio.R9_16, background = Background(color = 0xFF000000.toInt(), blur = true))
        val out = probe(export(project).single())

        fun brightness(pixel: Int) = Color.red(pixel) + Color.green(pixel) + Color.blue(pixel)
        // The very first frame of the video and the frames either side of the cut are checked on
        // purpose: every clip gets its own copy of the effect, and a mistake in its set-up shows
        // up as a single black frame at the start of each clip.
        for (timeUs in listOf(0L, 700_000L, 1_466_000L, 1_500_000L, 1_534_000L, 2_200_000L)) {
            val frame = out.frame(timeUs)
            // With a flat background this pixel would be pure black; with the blur it carries colour.
            val bar = frame.getPixel(frame.width / 2, frame.height / 12)
            assertTrue("backdrop is black at $timeUs: #${Integer.toHexString(bar)}", brightness(bar) > 60)
            // And the sharp clip is in the middle: the test pattern is saturated there.
            val middle = frame.getPixel(frame.width / 4, frame.height / 2)
            assertTrue("picture is black at $timeUs: #${Integer.toHexString(middle)}", brightness(middle) > 120)
        }
    }

    @Test
    fun long_projects_export_as_separate_parts() {
        val project = newProject().addClips(listOf(TestMedia.clip("landscape.mp4"))).copy(ratio = AspectRatio.R16_9)
        val parts = export(project, split = 1_500_000L)
        assertEquals(2, parts.size)
        parts.forEach { part ->
            val p = probe(part)
            assertTrue("part is ${p.durationMs} ms", abs(p.durationMs - 1_500L) < 350)
            assertEquals(852, p.width)
            assertEquals(480, p.height)
            assertTrue(p.hasAudio)
        }
    }
}
