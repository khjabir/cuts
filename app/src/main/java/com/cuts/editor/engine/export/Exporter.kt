@file:OptIn(UnstableApi::class)

package com.cuts.editor.engine.export

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.transformer.AudioEncoderSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.cuts.editor.engine.CompositionFactory
import com.cuts.editor.engine.LiveRender
import com.cuts.editor.engine.RenderConfig
import com.cuts.editor.engine.RenderSnapshot
import com.cuts.editor.model.Clip
import com.cuts.editor.model.Project
import com.cuts.editor.model.slice
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** One finished file in the device's gallery. */
data class ExportedFile(val uri: Uri, val displayName: String, val bytes: Long)

/**
 * Renders a project to MP4 with Media3 Transformer (hardware decode → OpenGL effects → hardware
 * encode, no CPU copies of frames) and publishes the result to Movies/Cuts.
 */
class Exporter(context: Context, private val factory: CompositionFactory) {

    private val appContext = context.applicationContext

    /**
     * Exports every part of [plan] in turn. [onProgress] receives the part being rendered
     * (zero-based) and overall progress from 0 to 1. Cancelling the calling coroutine stops the
     * encoder and removes any half-written file.
     */
    suspend fun export(
        project: Project,
        plan: ExportPlan,
        onProgress: (part: Int, fraction: Float) -> Unit,
    ): List<ExportedFile> {
        require(plan.parts.isNotEmpty()) { "Nothing to export" }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val safeName = project.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "Cuts" }.take(40)
        val results = ArrayList<ExportedFile>()
        val workDir = File(appContext.cacheDir, "export").apply { mkdirs() }
        // Only one export runs at a time, so anything already here was left by one that was
        // killed part-way.
        withContext(Dispatchers.IO) { workDir.listFiles().orEmpty().forEach { it.delete() } }

        plan.parts.forEachIndexed { index, range ->
            val partProject = if (plan.parts.size == 1) project else project.slice(range.first, range.last + 1)
            val suffix = if (plan.parts.size == 1) "" else "_part${index + 1}"
            val displayName = "${safeName}_$stamp$suffix.mp4"
            val temp = File(workDir, displayName)
            try {
                renderPart(partProject, plan, temp) { fraction ->
                    onProgress(index, (index + fraction) / plan.parts.size)
                }
                results += withContext(Dispatchers.IO) { publish(temp, displayName) }
            } finally {
                withContext(NonCancellable + Dispatchers.IO) { temp.delete() }
            }
        }
        onProgress(plan.parts.lastIndex, 1f)
        return results
    }

    /**
     * Renders one file. [sourceOf] exists for tests that check a stand-in copy can take a clip's
     * place; real exports never pass it, so they always read the original footage.
     */
    internal suspend fun renderPart(
        project: Project,
        plan: ExportPlan,
        output: File,
        sourceOf: (Clip) -> String = Clip::uri,
        onProgress: (Float) -> Unit,
    ) = withContext(Dispatchers.Main.immediate) {
        // Export gets its own frozen snapshot; nothing the user does meanwhile can leak into it.
        val live = LiveRender(RenderSnapshot.of(project))
        val config = RenderConfig(canvas = plan.size, maxFrameRate = plan.frameRate, highQuality = true)
        val composition = factory.build(project, live, config, sourceOf) ?: error("Nothing to export")

        val done = CompletableDeferred<ExportResult>()
        val encoderFactory = DefaultEncoderFactory.Builder(appContext)
            .setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(plan.videoBitrate).build())
            .setRequestedAudioEncoderSettings(AudioEncoderSettings.Builder().setBitrate(plan.audioBitrate).build())
            // If the device's encoder can't do the exact size or codec, take the nearest it can.
            .setEnableFallback(true)
            .build()
        val transformer = Transformer.Builder(appContext)
            .setVideoMimeType(plan.codec.mimeType)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoderFactory)
            .addListener(object : Transformer.Listener {
                override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                    done.complete(exportResult)
                }

                override fun onError(composition: Composition, exportResult: ExportResult, exportException: ExportException) {
                    done.completeExceptionally(exportException)
                }
            })
            .build()

        try {
            transformer.start(composition, output.absolutePath)
            coroutineScope {
                val ticker = launch {
                    val holder = ProgressHolder()
                    while (isActive) {
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) {
                            onProgress(holder.progress / 100f)
                        }
                        delay(150)
                    }
                }
                try {
                    done.await()
                } finally {
                    ticker.cancel()
                }
            }
            onProgress(1f)
        } catch (e: Throwable) {
            // Covers both user cancellation and encoder failure. cancel() is a no-op once finished.
            withContext(NonCancellable) { runCatching { transformer.cancel() } }
            throw e
        }
    }

    private fun publish(file: File, displayName: String): ExportedFile {
        val resolver = appContext.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Cuts")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: error("Could not create the gallery entry")
        try {
            resolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out, 1 shl 16) } }
                ?: error("Could not write to the gallery")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        return ExportedFile(uri, displayName, file.length())
    }

    /** Human-readable reason for a failed export. */
    fun describe(error: Throwable): String = when (error) {
        is ExportException -> when (error.errorCode) {
            ExportException.ERROR_CODE_ENCODER_INIT_FAILED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED ->
                "This phone's encoder can't produce that format. Try a lower resolution or H.264."
            ExportException.ERROR_CODE_DECODER_INIT_FAILED,
            ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ->
                "One of the clips uses a format this phone can't decode."
            ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ExportException.ERROR_CODE_IO_NO_PERMISSION ->
                "A clip is no longer available. It may have been moved or deleted."
            else -> "Export failed (${error.errorCodeName})."
        }
        else -> error.message ?: "Export failed."
    }
}
