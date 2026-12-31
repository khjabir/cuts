package com.cuts.editor.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.net.toUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Decides where a project keeps its media. Normally that is the gallery itself, through a read
 * grant that survives restarts. With "keep copies" switched on, each file is copied into the
 * project's folder instead, which costs storage but means deleting the original changes nothing.
 */
class MediaImporter(
    private val context: Context,
    private val store: ProjectStore,
    private val settings: Settings,
    private val probe: MediaProbe,
) {
    /** Returns the location to store in the project for a file the person just picked. */
    suspend fun keep(uri: Uri, projectId: String): String {
        probe.keepAccess(uri)
        if (!settings.copyOnImport.value || uri.scheme == "file") return uri.toString()
        return withContext(Dispatchers.IO) {
            val target = File(store.mediaDir(projectId), "import_${System.nanoTime()}.${extension(uri)}")
            try {
                val input = context.contentResolver.openInputStream(uri) ?: error("No stream for $uri")
                input.use { source -> target.outputStream().use { source.copyTo(it, 1 shl 16) } }
                target.toUri().toString()
            } catch (e: Exception) {
                // Out of space, most likely. The original still works, so use it.
                Log.w(TAG, "Could not copy $uri into the project; linking to it instead", e)
                target.delete()
                uri.toString()
            }
        }
    }

    /** Whether the file behind [uri] can still be opened. */
    suspend fun isReadable(uri: String): Boolean = withContext(Dispatchers.IO) {
        val parsed = uri.toUri()
        if (parsed.scheme == "file") return@withContext parsed.path?.let { File(it).canRead() } == true
        runCatching { context.contentResolver.openAssetFileDescriptor(parsed, "r")?.use { true } ?: false }.getOrDefault(false)
    }

    private fun extension(uri: Uri): String {
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull().orEmpty()
        return name.substringAfterLast('.', "").lowercase().filter { it.isLetterOrDigit() }.take(5).ifBlank { "bin" }
    }

    private companion object {
        const val TAG = "Cuts"
    }
}
