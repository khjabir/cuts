package com.cuts.editor.engine.export

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Saves one frame of a finished video as a picture, for use as its cover when posting. The frame
 * is taken from the exported file, not from the source clips, so it has the filters, text and
 * framing the viewer will see.
 */
object CoverSaver {

    /**
     * Picks the file and the moment inside it that hold timeline time [coverUs]. With an export
     * split into parts, the cover may be in any of them; [parts] are the timeline ranges of each.
     */
    fun locate(coverUs: Long, parts: List<LongRange>): Pair<Int, Long> {
        if (parts.isEmpty()) return 0 to coverUs.coerceAtLeast(0)
        val index = parts.indexOfFirst { coverUs in it }.takeIf { it >= 0 } ?: if (coverUs < parts.first().first) 0 else parts.lastIndex
        val range = parts[index]
        return index to (coverUs - range.first).coerceIn(0, range.last - range.first)
    }

    /** Returns the saved picture, or null if the frame could not be read or written. */
    suspend fun save(context: Context, video: Uri, timeUs: Long, displayName: String): Uri? = withContext(Dispatchers.IO) {
        val retriever = MediaMetadataRetriever()
        val frame: Bitmap = try {
            retriever.setDataSource(context, video)
            retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: retriever.getFrameAtTime(timeUs, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            Log.w("Cuts", "Could not read the cover frame", e)
            null
        } finally {
            runCatching { retriever.release() }
        } ?: return@withContext null

        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/Cuts")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Images.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY), values)
            ?: return@withContext null
        try {
            val written = resolver.openOutputStream(uri)?.use { frame.compress(Bitmap.CompressFormat.JPEG, 95, it) } ?: false
            if (!written) error("Could not write the picture")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            uri
        } catch (e: Exception) {
            Log.w("Cuts", "Could not save the cover", e)
            runCatching { resolver.delete(uri, null, null) }
            null
        } finally {
            frame.recycle()
        }
    }
}
