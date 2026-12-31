package com.cuts.editor.engine.export

import com.cuts.editor.model.PixelSize
import com.cuts.editor.model.Project
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.partRanges
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Export presets. Each one encodes what the destination actually does with an upload, so the file
 * that leaves the phone is the one that survives the platform's own re-encode best.
 *
 * Sources for the numbers are listed in docs/RESEARCH.md. This file has no Android dependencies
 * so the planning logic can be unit-tested.
 */
enum class Destination(
    val title: String,
    val tagline: String,
    /** Shorter side of the output, in pixels. */
    val shortSide: Int,
    val maxFrameRate: Int,
    /** Encoder budget in bits per pixel per frame at 30 fps, for H.264. */
    val bitsPerPixel: Float,
    val audioBitrate: Int,
    /** Longest single upload the platform accepts; longer projects are split into parts. */
    val maxPartUs: Long?,
    /** Hard ceiling on file size, if the platform has one. */
    val maxBytes: Long?,
    val packageName: String?,
    val tip: String,
) {
    INSTAGRAM_REELS(
        title = "Instagram Reels",
        tagline = "1080p · 30 fps · tuned to survive Instagram's re-encode",
        shortSide = 1080,
        maxFrameRate = 30,
        bitsPerPixel = 0.19f,
        audioBitrate = 192_000,
        maxPartUs = null,
        maxBytes = 4_000_000_000L,
        packageName = "com.instagram.android",
        tip = "In Instagram, turn on Settings → Media quality → Upload at highest quality, or it uploads a reduced copy.",
    ),
    YOUTUBE_SHORTS(
        title = "YouTube Shorts",
        tagline = "1080p · up to 60 fps · above YouTube's recommended bitrate",
        shortSide = 1080,
        maxFrameRate = 60,
        bitsPerPixel = 0.19f,
        audioBitrate = 192_000,
        maxPartUs = null,
        maxBytes = null,
        packageName = "com.google.android.youtube",
        tip = "Vertical or square videos of up to 3 minutes are published as Shorts. Shorts are capped at 1080p.",
    ),
    WHATSAPP_STATUS(
        title = "WhatsApp Status",
        tagline = "720p · split into 90-second parts",
        shortSide = 720,
        maxFrameRate = 30,
        bitsPerPixel = 0.127f,
        audioBitrate = 128_000,
        maxPartUs = 90_000_000L,
        maxBytes = null,
        packageName = "com.whatsapp",
        tip = "Status has no HD option and stops at 90 seconds, so a clean 720p file in ready-made parts looks best.",
    ),
    WHATSAPP_CHAT(
        title = "WhatsApp chat",
        tagline = "720p · kept under WhatsApp's 64 MB limit",
        shortSide = 720,
        maxFrameRate = 30,
        bitsPerPixel = 0.127f,
        audioBitrate = 128_000,
        maxPartUs = null,
        maxBytes = 60_000_000L,
        packageName = "com.whatsapp",
        tip = "Videos up to 64 MB send on every connection. Tap HD before sending to keep the 720p.",
    ),
    TIKTOK(
        title = "TikTok",
        tagline = "1080p · up to 60 fps",
        shortSide = 1080,
        maxFrameRate = 60,
        bitsPerPixel = 0.19f,
        audioBitrate = 192_000,
        maxPartUs = null,
        maxBytes = null,
        packageName = "com.zhiliaoapp.musically",
        tip = "TikTok re-encodes every upload. If the post screen offers high-quality uploads, switch it on.",
    ),
    CUSTOM(
        title = "Custom",
        tagline = "Choose resolution, frame rate, codec and quality",
        shortSide = 1080,
        maxFrameRate = 60,
        bitsPerPixel = 0.12f,
        audioBitrate = 192_000,
        maxPartUs = null,
        maxBytes = null,
        packageName = null,
        tip = "Saved to Movies/Cuts with no watermark.",
    ),
}

enum class Codec(val label: String, val mimeType: String, val efficiency: Float) {
    H264("H.264", "video/avc", 1f),
    /** HEVC needs roughly 40% fewer bits for the same picture, but not every app accepts it. */
    HEVC("HEVC", "video/hevc", 0.62f),
}

enum class Quality(val label: String, val bitsPerPixel: Float) {
    SMALL("Smaller file", 0.07f),
    BALANCED("Balanced", 0.12f),
    HIGH("High", 0.19f),
    MAX("Maximum", 0.28f),
}

data class CustomSettings(
    val shortSide: Int = 1080,
    val frameRate: Int = 30,
    val codec: Codec = Codec.H264,
    val quality: Quality = Quality.HIGH,
) {
    companion object {
        val RESOLUTIONS = listOf(480, 720, 1080, 1440, 2160)
        val FRAME_RATES = listOf(24, 25, 30, 50, 60)
    }
}

/** Everything the exporter needs, fully resolved. */
data class ExportPlan(
    val destination: Destination,
    val size: PixelSize,
    val frameRate: Int,
    val codec: Codec,
    val videoBitrate: Int,
    val audioBitrate: Int,
    /** Timeline ranges to render, in microseconds. More than one means a multi-part export. */
    val parts: List<LongRange>,
    val estimatedBytes: Long,
    /** Things about this project the destination will not like. */
    val warnings: List<String>,
) {
    val summary: String
        get() = "${size.width}×${size.height} · $frameRate fps · ${codec.label} · ${formatBitrate(videoBitrate)}"
}

object ExportPlanner {

    private const val MIN_VIDEO_BITRATE = 600_000
    private const val MAX_VIDEO_BITRATE = 80_000_000

    fun plan(
        project: Project,
        destination: Destination,
        sourceFrameRate: Int,
        custom: CustomSettings = CustomSettings(),
    ): ExportPlan {
        val isCustom = destination == Destination.CUSTOM
        val shortSide = if (isCustom) custom.shortSide else destination.shortSide
        val size = project.ratio.sizeFor(shortSide)
        val frameRate = if (isCustom) custom.frameRate else min(destination.maxFrameRate, snapFrameRate(sourceFrameRate))
        val codec = if (isCustom) custom.codec else Codec.H264
        val bpp = if (isCustom) custom.quality.bitsPerPixel else destination.bitsPerPixel

        val totalUs = project.durationUs
        val parts = partRanges(totalUs, destination.maxPartUs)
        val longestPartUs = parts.maxOfOrNull { it.last - it.first + 1 } ?: 0L

        var videoBitrate = bitrateFor(size, frameRate, bpp, codec)
        destination.maxBytes?.let { limit ->
            if (longestPartUs > 0) {
                val seconds = longestPartUs / 1_000_000.0
                val budget = (limit * 8 / seconds).toLong() - destination.audioBitrate
                // Leave a little headroom: encoders overshoot their target on busy footage.
                videoBitrate = min(videoBitrate.toLong(), (budget * 0.94).toLong()).toInt()
            }
        }
        videoBitrate = videoBitrate.coerceIn(MIN_VIDEO_BITRATE, MAX_VIDEO_BITRATE)

        val estimated = (videoBitrate.toLong() + destination.audioBitrate) * totalUs / 8_000_000L
        return ExportPlan(
            destination = destination,
            size = size,
            frameRate = frameRate,
            codec = codec,
            videoBitrate = videoBitrate,
            audioBitrate = destination.audioBitrate,
            parts = parts,
            estimatedBytes = estimated,
            warnings = warningsFor(project, destination, parts.size, videoBitrate, size, frameRate, bpp, codec),
        )
    }

    /** Target bitrate. Doubling the frame rate does not need double the bits, hence the 0.6 power. */
    fun bitrateFor(size: PixelSize, frameRate: Int, bitsPerPixel: Float, codec: Codec): Int {
        val perFrame = size.width.toDouble() * size.height * bitsPerPixel * codec.efficiency
        val temporal = 30.0 * (frameRate / 30.0).pow(0.6)
        return (perFrame * temporal).roundToInt()
    }

    /** Rounds a measured frame rate to the standard rate it was meant to be. */
    fun snapFrameRate(measured: Int): Int = when {
        measured <= 0 -> 30
        measured <= 24 -> 24
        measured <= 25 -> 25
        measured <= 40 -> 30
        measured <= 55 -> 50
        else -> 60
    }

    private fun warningsFor(
        project: Project,
        destination: Destination,
        partCount: Int,
        videoBitrate: Int,
        size: PixelSize,
        frameRate: Int,
        bpp: Float,
        codec: Codec,
    ): List<String> {
        val out = ArrayList<String>()
        val totalUs = project.durationUs
        val ratio = project.ratio.value
        when (destination) {
            Destination.INSTAGRAM_REELS -> {
                if (ratio > 1.91f + 0.01f || ratio < 9f / 16f - 0.01f) out += "Reels accept shapes between 1.91:1 and 9:16. Instagram will crop this canvas."
                else if (ratio > 9f / 16f + 0.01f) out += "Reels play full-screen at 9:16. This canvas will show with bars."
            }
            Destination.YOUTUBE_SHORTS -> {
                if (ratio > 1.01f) out += "Landscape uploads become regular YouTube videos, not Shorts. Use 9:16 or 1:1."
                if (totalUs > 180_000_000L) out += "Longer than 3 minutes, so YouTube will not treat it as a Short."
            }
            Destination.WHATSAPP_STATUS -> {
                if (partCount > 1) out += "Longer than 90 seconds: exporting $partCount parts to post one after another."
            }
            Destination.WHATSAPP_CHAT -> {
                val wanted = bitrateFor(size, frameRate, bpp, codec)
                if (videoBitrate < wanted * 0.6f) out += "Long video: quality is reduced to stay under 64 MB. Trim it or send it as a document for full quality."
            }
            Destination.TIKTOK, Destination.CUSTOM -> Unit
        }
        return out
    }
}

fun formatBitrate(bitsPerSecond: Int): String =
    if (bitsPerSecond >= 1_000_000) "${((bitsPerSecond / 100_000.0).roundToInt() / 10.0).trimZero()} Mbps"
    else "${max(1, bitsPerSecond / 1000)} kbps"

fun formatBytes(bytes: Long): String = when {
    bytes >= 1_000_000_000L -> "${((bytes / 100_000_000.0).roundToInt() / 10.0).trimZero()} GB"
    bytes >= 1_000_000L -> "${max(1, (bytes / 1_000_000.0).roundToInt())} MB"
    else -> "${max(1, bytes / 1000)} KB"
}

private fun Double.trimZero(): String = if (this % 1.0 == 0.0) toLong().toString() else toString()
