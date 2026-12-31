package com.cuts.editor.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.media.ExifInterface
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import android.webkit.MimeTypeMap
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.Clip
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/** Reads what the editor needs to know about a picked file: kind, size, length, frame rate. */
class MediaProbe(private val context: Context) {

    private val resolver get() = context.contentResolver

    /**
     * Asks the system to keep our read access after a restart. The photo picker and the document
     * picker both support this; if a provider doesn't, the grant simply lasts until reboot.
     */
    fun keepAccess(uri: Uri) {
        runCatching { resolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
    }

    suspend fun visual(uri: Uri): Clip? = withContext(Dispatchers.IO) {
        val mime = runCatching { resolver.getType(uri) }.getOrNull()
            // Plain files (voice-overs, copied imports) have no provider to ask; go by the name.
            ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase())
            ?: ""
        val name = displayName(uri)
        val clip = when {
            mime.startsWith("image/") -> image(uri, mime, name)
            mime.startsWith("video/") -> video(uri, name)
            else -> video(uri, name) ?: image(uri, mime, name)
        }
        if (clip == null) Log.w(TAG, "Could not open $uri (type \"$mime\")")
        clip
    }

    private fun video(uri: Uri, name: String): Clip? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_VIDEO) == null) return null
            val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: return null
            if (durationMs <= 0) return null
            var width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
            var height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
            val rotation = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_ROTATION)?.toIntOrNull() ?: 0
            if (rotation == 90 || rotation == 270) width = height.also { height = width }
            if (width <= 0 || height <= 0) return null
            val hasAudio = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != null
            val durationUs = durationMs * 1000
            Clip(
                id = newId(),
                uri = uri.toString(),
                kind = MediaKind.VIDEO,
                name = name,
                sourceDurationUs = durationUs,
                width = width,
                height = height,
                hasAudio = hasAudio,
                frameRate = frameRate(uri),
                trimEndUs = durationUs,
            )
        } catch (e: Exception) {
            Log.w(TAG, "Video probe failed for $uri", e)
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    private fun frameRate(uri: Uri): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val format = extractor.getTrackFormat(i)
                if (format.getString(MediaFormat.KEY_MIME)?.startsWith("video/") != true) continue
                if (!format.containsKey(MediaFormat.KEY_FRAME_RATE)) continue
                // Some muxers store the rate as an int, others as a float.
                val rate = runCatching { format.getInteger(MediaFormat.KEY_FRAME_RATE).toFloat() }
                    .getOrElse { runCatching { format.getFloat(MediaFormat.KEY_FRAME_RATE) }.getOrDefault(30f) }
                return rate.roundToInt().coerceIn(1, 240)
            }
            30
        } catch (e: Exception) {
            30
        } finally {
            runCatching { extractor.release() }
        }
    }

    // The platform ExifInterface had parsing bugs before Android 10; this app's minimum is 10.
    @SuppressLint("ExifInterface")
    private fun image(uri: Uri, mime: String, name: String): Clip? = try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var width = bounds.outWidth
        var height = bounds.outHeight
        val orientation = resolver.openInputStream(uri)?.use {
            ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        } ?: ExifInterface.ORIENTATION_NORMAL
        val sideways = orientation == ExifInterface.ORIENTATION_ROTATE_90 ||
            orientation == ExifInterface.ORIENTATION_ROTATE_270 ||
            orientation == ExifInterface.ORIENTATION_TRANSPOSE ||
            orientation == ExifInterface.ORIENTATION_TRANSVERSE
        if (sideways) width = height.also { height = width }
        if (width <= 0 || height <= 0) null
        else Clip(
            id = newId(),
            uri = uri.toString(),
            kind = MediaKind.IMAGE,
            name = name,
            mimeType = mime.ifBlank { bounds.outMimeType.orEmpty() },
            sourceDurationUs = Clip.DEFAULT_IMAGE_US,
            width = width,
            height = height,
            hasAudio = false,
            trimEndUs = Clip.DEFAULT_IMAGE_US,
        )
    } catch (e: Exception) {
        Log.w(TAG, "Image probe failed for $uri", e)
        null
    }

    /** Describes an audio file (or the sound of a video file) ready to drop on an audio lane. */
    suspend fun audio(uri: Uri, kind: AudioKind, startUs: Long, fallbackName: String = "Audio"): AudioClip? =
        withContext(Dispatchers.IO) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, uri)
                if (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) == null) return@withContext null
                val durationUs = (retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L) * 1000
                if (durationUs <= 0) return@withContext null
                val title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                AudioClip(
                    id = newId(),
                    uri = uri.toString(),
                    name = title?.takeIf { it.isNotBlank() } ?: displayName(uri).ifBlank { fallbackName },
                    kind = kind,
                    sourceDurationUs = durationUs,
                    trimEndUs = durationUs,
                    startUs = startUs,
                )
            } catch (e: Exception) {
                Log.w(TAG, "Audio probe failed for $uri", e)
                null
            } finally {
                runCatching { retriever.release() }
            }
        }

    fun displayName(uri: Uri): String = try {
        if (uri.scheme == "file") uri.lastPathSegment.orEmpty()
        else resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0).orEmpty() else ""
        }.orEmpty()
    } catch (e: Exception) {
        ""
    }.substringBeforeLast('.')

    private companion object {
        const val TAG = "Cuts"
    }
}
