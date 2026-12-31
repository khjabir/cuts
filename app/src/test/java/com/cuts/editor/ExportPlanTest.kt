package com.cuts.editor

import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.engine.export.formatBitrate
import com.cuts.editor.engine.export.formatBytes
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.PixelSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExportPlanTest {

    private val vertical = project(video("a", 30))

    @Test
    fun `canvas sizes are even and keep their shape`() {
        assertEquals(PixelSize(1080, 1920), AspectRatio.R9_16.sizeFor(1080))
        assertEquals(PixelSize(1920, 1080), AspectRatio.R16_9.sizeFor(1080))
        assertEquals(PixelSize(1080, 1350), AspectRatio.R4_5.sizeFor(1080))
        assertEquals(PixelSize(720, 720), AspectRatio.R1_1.sizeFor(720))
        AspectRatio.entries.forEach { ratio ->
            listOf(480, 720, 1080, 1440, 2160, 721).forEach { side ->
                val s = ratio.sizeFor(side)
                assertEquals(0, s.width % 2)
                assertEquals(0, s.height % 2)
            }
        }
    }

    @Test
    fun `reels export is 1080p at 30 fps with a bitrate that survives re-encoding`() {
        val plan = ExportPlanner.plan(vertical, Destination.INSTAGRAM_REELS, sourceFrameRate = 60)
        assertEquals(PixelSize(1080, 1920), plan.size)
        assertEquals(30, plan.frameRate)
        assertEquals(Codec.H264, plan.codec)
        assertTrue("was ${plan.videoBitrate}", plan.videoBitrate in 10_000_000..14_000_000)
        assertEquals(1, plan.parts.size)
        assertTrue(plan.warnings.isEmpty())
    }

    @Test
    fun `shorts keep 60 fps footage at 60 and never upscale the frame rate`() {
        assertEquals(60, ExportPlanner.plan(vertical, Destination.YOUTUBE_SHORTS, sourceFrameRate = 60).frameRate)
        assertEquals(30, ExportPlanner.plan(vertical, Destination.YOUTUBE_SHORTS, sourceFrameRate = 30).frameRate)
        assertEquals(24, ExportPlanner.plan(vertical, Destination.YOUTUBE_SHORTS, sourceFrameRate = 24).frameRate)
        // Camera rates like 29 or 59 snap to the standard they were meant to be.
        assertEquals(30, ExportPlanner.snapFrameRate(29))
        assertEquals(60, ExportPlanner.snapFrameRate(59))
        val at60 = ExportPlanner.plan(vertical, Destination.YOUTUBE_SHORTS, 60).videoBitrate
        val at30 = ExportPlanner.plan(vertical, Destination.YOUTUBE_SHORTS, 30).videoBitrate
        assertTrue(at60 > at30 && at60 < at30 * 2)
    }

    @Test
    fun `shorts warn about landscape and over-length projects`() {
        val landscape = vertical.copy(ratio = AspectRatio.R16_9)
        assertTrue(ExportPlanner.plan(landscape, Destination.YOUTUBE_SHORTS, 30).warnings.any { "Landscape" in it })
        val long = project(video("a", 200))
        assertTrue(ExportPlanner.plan(long, Destination.YOUTUBE_SHORTS, 30).warnings.any { "3 minutes" in it })
    }

    @Test
    fun `whatsapp status is 720p and splits at ninety seconds`() {
        val short = ExportPlanner.plan(vertical, Destination.WHATSAPP_STATUS, 30)
        assertEquals(PixelSize(720, 1280), short.size)
        assertEquals(1, short.parts.size)
        assertTrue(short.warnings.isEmpty())

        val long = ExportPlanner.plan(project(video("a", 200)), Destination.WHATSAPP_STATUS, 30)
        assertEquals(3, long.parts.size)
        long.parts.forEach { assertTrue(it.last - it.first + 1 <= 90 * SECOND) }
        assertTrue(long.warnings.any { "3 parts" in it })
    }

    @Test
    fun `whatsapp chat export always fits under the size limit`() {
        listOf(20, 120, 600, 1500).forEach { seconds ->
            val plan = ExportPlanner.plan(project(video("a", seconds)), Destination.WHATSAPP_CHAT, 30)
            assertTrue("$seconds s -> ${plan.estimatedBytes}", plan.estimatedBytes <= 64_000_000L || plan.videoBitrate == 600_000)
        }
        // Short clips are not starved; long ones are told why they look softer.
        val short = ExportPlanner.plan(project(video("a", 20)), Destination.WHATSAPP_CHAT, 30)
        assertTrue(short.videoBitrate > 3_000_000)
        val long = ExportPlanner.plan(project(video("a", 600)), Destination.WHATSAPP_CHAT, 30)
        assertTrue(long.warnings.any { "64 MB" in it })
    }

    @Test
    fun `custom export honours every setting`() {
        val custom = CustomSettings(shortSide = 2160, frameRate = 60, codec = Codec.HEVC, quality = Quality.MAX)
        val plan = ExportPlanner.plan(vertical, Destination.CUSTOM, 30, custom)
        assertEquals(PixelSize(2160, 3840), plan.size)
        assertEquals(60, plan.frameRate)
        assertEquals(Codec.HEVC, plan.codec)
        val h264 = ExportPlanner.plan(vertical, Destination.CUSTOM, 30, custom.copy(codec = Codec.H264))
        assertTrue(plan.videoBitrate < h264.videoBitrate)
        val small = ExportPlanner.plan(vertical, Destination.CUSTOM, 30, custom.copy(quality = Quality.SMALL))
        assertTrue(small.videoBitrate < plan.videoBitrate)
    }

    @Test
    fun `reels warn when the canvas is not a shape instagram shows full-screen`() {
        assertTrue(ExportPlanner.plan(vertical.copy(ratio = AspectRatio.R1_1), Destination.INSTAGRAM_REELS, 30).warnings.isNotEmpty())
        assertTrue(ExportPlanner.plan(vertical.copy(ratio = AspectRatio.R9_16), Destination.INSTAGRAM_REELS, 30).warnings.isEmpty())
    }

    @Test
    fun `human-readable sizes`() {
        assertEquals("12 Mbps", formatBitrate(12_000_000))
        assertEquals("3.5 Mbps", formatBitrate(3_510_000))
        assertEquals("800 kbps", formatBitrate(800_000))
        assertEquals("24 MB", formatBytes(24_400_000))
        assertEquals("1.2 GB", formatBytes(1_200_000_000))
    }
}
