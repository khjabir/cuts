package com.cuts.editor.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.util.LruCache
import androidx.core.net.toUri
import com.cuts.editor.model.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min

/**
 * Small frames for the timeline filmstrip and draft covers.
 *
 * Opening a video is the slow part of grabbing a frame, so a few retrievers are kept open and
 * reused. Frames are snapped to the nearest keyframe: on a filmstrip that is indistinguishable
 * from the exact frame and several times faster to decode.
 */
class Thumbnails(private val context: Context, tier: DeviceTier = DeviceTier.STANDARD) {

    // Phones short of memory get a smaller filmstrip cache and fewer files held open.
    private val frames = object : LruCache<String, Bitmap>((if (tier == DeviceTier.LOW) 10 else 24) * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.allocationByteCount
    }

    private val retrievers = object : LruCache<String, MediaMetadataRetriever>(if (tier == DeviceTier.LOW) 2 else 3) {
        override fun entryRemoved(evicted: Boolean, key: String, oldValue: MediaMetadataRetriever, newValue: MediaMetadataRetriever?) {
            runCatching { oldValue.release() }
        }
    }

    // One decode at a time: retrievers are not thread-safe and phones have few decoders to spare.
    private val worker = Dispatchers.IO.limitedParallelism(1)

    fun cached(uri: String, timeUs: Long): Bitmap? = frames.get(key(uri, timeUs))

    /**
     * Lets go of everything that can be made again. Run on the decode thread, so that a file is
     * never closed while a frame is being read from it.
     */
    suspend fun trim() = withContext(worker) {
        frames.evictAll()
        retrievers.evictAll()
    }

    suspend fun frame(uri: String, kind: MediaKind, timeUs: Long, heightPx: Int = 160): Bitmap? {
        val key = key(uri, timeUs)
        frames.get(key)?.let { return it }
        return withContext(worker) {
            frames.get(key) ?: runCatching {
                if (kind == MediaKind.IMAGE) decodeImage(uri, heightPx) else decodeVideo(uri, timeUs, heightPx)
            }.getOrNull()?.also { frames.put(key, it) }
        }
    }

    private fun decodeVideo(uri: String, timeUs: Long, heightPx: Int): Bitmap? {
        val retriever = retrievers.get(uri) ?: MediaMetadataRetriever().also {
            it.setDataSource(context, uri.toUri())
            retrievers.put(uri, it)
        }
        val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 16
        val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 9
        val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
        val aspect = if (rotation == 90 || rotation == 270) h.toFloat() / w else w.toFloat() / h
        val outW = max(2, (heightPx * aspect).toInt())
        return retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, outW, heightPx)
    }

    private fun decodeImage(uri: String, heightPx: Int): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, uri.toUri())
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val k = heightPx.toFloat() / max(1, info.size.height)
            if (k < 1f) decoder.setTargetSize(max(1, (info.size.width * k).toInt()), heightPx)
        }
    }

    /**
     * The frame at exactly [timeUs], not the nearest keyframe, with its longer side at most
     * [maxSide]. Slower than [frame] because the decoder has to run forward from the keyframe
     * before it, so this is for single pictures (a freeze frame, the frame under a trim handle),
     * not for filmstrips. Nothing is cached.
     */
    suspend fun exactFrame(uri: String, timeUs: Long, maxSide: Int): Bitmap? = withContext(worker) {
        runCatching {
            val retriever = retrievers.get(uri) ?: MediaMetadataRetriever().also {
                it.setDataSource(context, uri.toUri())
                retrievers.put(uri, it)
            }
            val w = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: return@runCatching null
            val h = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: return@runCatching null
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            val (shownW, shownH) = if (rotation == 90 || rotation == 270) h to w else w to h
            val k = min(1f, maxSide.toFloat() / max(shownW, shownH))
            // Even sizes: some decoders round odd ones and the picture comes back a pixel off.
            val outW = max(2, (shownW * k).toInt() / 2 * 2)
            val outH = max(2, (shownH * k).toInt() / 2 * 2)
            retriever.getScaledFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST, outW, outH)
        }.getOrNull()
    }

    // Half-second buckets: enough for a filmstrip, and scrolling doesn't thrash the cache.
    private fun key(uri: String, timeUs: Long) = "$uri@${timeUs / 500_000L}"
}
