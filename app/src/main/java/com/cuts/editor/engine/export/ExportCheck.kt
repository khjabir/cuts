package com.cuts.editor.engine.export

import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.roundToInt

/** What a finished file actually contains, read back from the file itself. */
data class Measured(
    val width: Int,
    val height: Int,
    val frames: Int,
    val durationUs: Long,
    val videoMime: String,
    val audioMime: String?,
    val bytes: Long,
) {
    val frameRate: Float get() = if (durationUs > 0) frames * 1_000_000f / durationUs else 0f
}

/** One line of the check: what was looked at, and whether it is as it should be. */
data class CheckLine(val ok: Boolean, val text: String)

/**
 * After an export, the file is opened again and compared with what was asked for. An encoder is
 * allowed to hand back something else (a smaller picture, a different rate) when the phone can't
 * do what was requested, and the only way to know is to look.
 */
object ExportCheck {

    /** Compares [measured] with the plan. [expectedUs] is the length this file should have. */
    fun evaluate(plan: ExportPlan, expectedUs: Long, measured: Measured): List<CheckLine> {
        val lines = ArrayList<CheckLine>(5)

        val sizeOk = measured.width == plan.size.width && measured.height == plan.size.height
        lines += if (sizeOk) CheckLine(true, "${measured.width}×${measured.height}")
        else CheckLine(false, "Saved at ${measured.width}×${measured.height}, not ${plan.size.width}×${plan.size.height}: this phone's encoder couldn't go higher")

        val rate = measured.frameRate
        lines += if (abs(rate - plan.frameRate) <= RATE_TOLERANCE) CheckLine(true, "${plan.frameRate} frames a second")
        else CheckLine(false, "${rate.roundToInt()} frames a second, not ${plan.frameRate}")

        val limit = plan.destination.maxPartUs
        val seconds = "%.1f".format(measured.durationUs / 1_000_000f)
        lines += when {
            limit != null && measured.durationUs > limit + LENGTH_TOLERANCE_US ->
                CheckLine(false, "$seconds s is over ${plan.destination.title}'s ${limit / 1_000_000} s limit")
            abs(measured.durationUs - expectedUs) > LENGTH_TOLERANCE_US ->
                CheckLine(false, "$seconds s long, expected ${"%.1f".format(expectedUs / 1_000_000f)} s")
            limit != null -> CheckLine(true, "$seconds s, inside the ${limit / 1_000_000} s limit")
            else -> CheckLine(true, "$seconds s long")
        }

        val videoOk = measured.videoMime == plan.codec.mimeType
        val audioOk = measured.audioMime == "audio/mp4a-latm"
        lines += when {
            !videoOk -> CheckLine(false, "Video saved as ${measured.videoMime.substringAfter('/')}, not ${plan.codec.label}")
            !audioOk -> CheckLine(false, if (measured.audioMime == null) "No sound track in the file" else "Sound saved as ${measured.audioMime.substringAfter('/')}")
            else -> CheckLine(true, "${plan.codec.label} video, AAC sound")
        }

        val ceiling = plan.destination.maxBytes
        lines += if (ceiling != null && measured.bytes > ceiling) {
            CheckLine(false, "${formatBytes(measured.bytes)} is over ${plan.destination.title}'s ${formatBytes(ceiling)} limit")
        } else {
            CheckLine(true, formatBytes(measured.bytes))
        }
        return lines
    }

    /**
     * Folds the checks of a multi-part export into one list: a line passes only if it passed for
     * every part, and a failing line says which part.
     */
    fun merge(parts: List<List<CheckLine>>): List<CheckLine> {
        if (parts.size <= 1) return parts.firstOrNull().orEmpty()
        val count = parts.minOf { it.size }
        return List(count) { index ->
            val failing = parts.indexOfFirst { !it[index].ok }
            if (failing < 0) parts.first()[index].let { first ->
                // Lengths and sizes differ per part; say so instead of quoting the first one.
                if (parts.any { it[index].text != first.text }) CheckLine(true, summarise(index, parts.size)) else first
            } else CheckLine(false, "Part ${failing + 1}: ${parts[failing][index].text}")
        }
    }

    private fun summarise(index: Int, parts: Int): String = when (index) {
        2 -> "All $parts parts are the right length"
        4 -> "All $parts parts are within the size limit"
        else -> "The same in all $parts parts"
    }

    /** Reads the facts out of a finished file. Returns null if it cannot be opened. */
    suspend fun measure(context: Context, uri: Uri, bytes: Long): Measured? = withContext(Dispatchers.IO) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            var video = -1
            var videoFormat: MediaFormat? = null
            var audioMime: String? = null
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && video < 0) {
                    video = i
                    videoFormat = format
                } else if (mime.startsWith("audio/") && audioMime == null) {
                    audioMime = mime
                }
            }
            val format = videoFormat ?: return@withContext null
            var width = format.getInteger(MediaFormat.KEY_WIDTH)
            var height = format.getInteger(MediaFormat.KEY_HEIGHT)
            // Portrait video is often stored sideways with a flag saying how to turn it.
            val rotation = if (format.containsKey(MediaFormat.KEY_ROTATION)) format.getInteger(MediaFormat.KEY_ROTATION) else 0
            if (rotation == 90 || rotation == 270) width = height.also { height = width }
            val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) format.getLong(MediaFormat.KEY_DURATION) else 0L

            // Counting samples reads only the index, not the pictures, so it is quick.
            extractor.selectTrack(video)
            var frames = 0
            while (extractor.sampleTime >= 0) {
                frames++
                if (!extractor.advance()) break
            }
            Measured(width, height, frames, durationUs, format.getString(MediaFormat.KEY_MIME).orEmpty(), audioMime, bytes)
        } catch (e: Exception) {
            Log.w("Cuts", "Could not read back $uri", e)
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private const val RATE_TOLERANCE = 1.5f
    private const val LENGTH_TOLERANCE_US = 250_000L
}
