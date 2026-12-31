@file:OptIn(UnstableApi::class)

package com.cuts.editor.engine

import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.core.net.toUri
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.cuts.editor.data.DeviceTier
import com.cuts.editor.model.Clip
import com.cuts.editor.model.PixelSize
import com.cuts.editor.model.even
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest
import kotlin.math.min
import kotlin.math.roundToInt

/** Which footage is too heavy to preview directly, and what to turn it into. Pure, so testable. */
object ProxyPolicy {

    /** Shorter side of a stand-in copy. Matches the preview, so nothing sharper is ever needed. */
    fun targetShortSide(tier: DeviceTier): Int = if (tier == DeviceTier.LOW) 540 else 720

    fun needsProxy(clip: Clip, tier: DeviceTier): Boolean {
        if (clip.isImage) return false
        val shortSide = min(clip.width, clip.height)
        // Decoding 4K (or 1080p on a small phone) while running effects is what drops frames.
        val tooBig = shortSide > if (tier == DeviceTier.LOW) 720 else 1080
        // Slow-motion footage asks the decoder for four to eight times the usual work.
        val tooFast = clip.frameRate > MAX_DIRECT_FRAME_RATE
        return tooBig || tooFast
    }

    fun targetSize(clip: Clip, tier: DeviceTier): PixelSize {
        val shortSide = min(clip.width, clip.height)
        val scale = min(1f, targetShortSide(tier).toFloat() / shortSide)
        return PixelSize(
            (clip.width * scale).roundToInt().even().coerceAtLeast(2),
            (clip.height * scale).roundToInt().even().coerceAtLeast(2),
        )
    }

    /** Names the stand-in after everything that would make a different one necessary. */
    fun key(clip: Clip, tier: DeviceTier): String {
        val text = "${clip.uri}|${clip.sourceDurationUs}|${clip.width}x${clip.height}|${targetShortSide(tier)}"
        return MessageDigest.getInstance("SHA-1").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
    }

    const val MAX_DIRECT_FRAME_RATE = 60
}

/** A stand-in copy being made right now. */
data class ProxyProgress(val sourceUri: String, val fraction: Float)

/**
 * Lighter copies of heavy footage, used by the preview only.
 *
 * A phone can decode 4K, but not while also running effects and keeping a timeline responsive.
 * So for each heavy clip a small copy is rendered once in the background, with a keyframe every
 * half second so scrubbing lands quickly. The preview plays the copy; export reads the original.
 * Copies live in the cache folder: Android may delete them when space is short, and they are
 * simply made again.
 */
class Proxies(
    context: Context,
    private val scope: CoroutineScope,
    private val tier: DeviceTier,
) {
    private val app = context.applicationContext
    private val dir = File(app.cacheDir, "proxies")

    private val _ready = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Source location → stand-in location, for every copy known to exist. */
    val ready: StateFlow<Map<String, String>> = _ready

    private val _working = MutableStateFlow<ProxyProgress?>(null)
    val working: StateFlow<ProxyProgress?> = _working

    private val queue = ArrayDeque<Clip>()
    private val failed = HashSet<String>()
    private var worker: Job? = null

    /** Paused while an export runs: both want the phone's few hardware codecs. */
    var paused: Boolean = false
        set(value) {
            field = value
            if (value) worker?.cancel() else pump()
        }

    /** The file the preview should read for [clip]. */
    fun sourceOf(clip: Clip): String = _ready.value[clip.uri] ?: clip.uri

    /** Makes sure every heavy clip in [clips] has, or is getting, a stand-in. */
    fun request(clips: List<Clip>) {
        for (clip in clips) {
            if (!ProxyPolicy.needsProxy(clip, tier) || clip.uri in failed) continue
            val file = fileFor(clip)
            if (file.exists()) {
                if (_ready.value[clip.uri] == null) _ready.update { it + (clip.uri to file.toUri().toString()) }
            } else {
                // The cache may have been cleared since this copy was recorded as ready.
                if (_ready.value[clip.uri] != null) _ready.update { it - clip.uri }
                if (queue.none { it.uri == clip.uri } && _working.value?.sourceUri != clip.uri) queue.addLast(clip)
            }
        }
        pump()
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) { dir.listFiles().orEmpty().sumOf { it.length() } }

    suspend fun clear() {
        worker?.cancel()
        queue.clear()
        _ready.value = emptyMap()
        withContext(Dispatchers.IO) { dir.listFiles().orEmpty().forEach { it.delete() } }
    }

    private fun fileFor(clip: Clip) = File(dir, "${ProxyPolicy.key(clip, tier)}.mp4")

    private fun pump() {
        if (paused || worker?.isActive == true || queue.isEmpty()) return
        worker = scope.launch {
            while (isActive && !paused) {
                val clip = queue.removeFirstOrNull() ?: break
                val target = fileFor(clip)
                val temp = File(dir, target.name + ".part")
                try {
                    withContext(Dispatchers.IO) { dir.mkdirs() }
                    _working.value = ProxyProgress(clip.uri, 0f)
                    render(clip, temp) { _working.value = ProxyProgress(clip.uri, it) }
                    val renamed = withContext(Dispatchers.IO) { temp.renameTo(target) }
                    if (renamed) _ready.update { it + (clip.uri to target.toUri().toString()) }
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) {
                        // Interrupted by an export or a cache clear; try again next time it is asked for.
                        throw e
                    }
                    // The original still plays, only less smoothly. Don't retry in a loop.
                    Log.w(TAG, "Could not make a preview copy of ${clip.uri}", e)
                    failed += clip.uri
                } finally {
                    withContext(NonCancellable + Dispatchers.IO) { temp.delete() }
                    _working.value = null
                }
            }
        }
    }

    private suspend fun render(clip: Clip, output: File, onProgress: (Float) -> Unit) = withContext(Dispatchers.Main.immediate) {
        val size = ProxyPolicy.targetSize(clip, tier)
        val effects = ArrayList<Effect>(2)
        if (clip.frameRate > ProxyPolicy.MAX_DIRECT_FRAME_RATE) {
            effects += FrameDropEffect.createDefaultFrameDropEffect(ProxyPolicy.MAX_DIRECT_FRAME_RATE.toFloat())
        }
        effects += Presentation.createForWidthAndHeight(size.width, size.height, Presentation.LAYOUT_SCALE_TO_FIT)
        // The whole file is copied, untrimmed, so times on the timeline mean the same in both.
        val item = EditedMediaItem.Builder(MediaItem.fromUri(clip.uri.toUri()))
            .setEffects(Effects(emptyList<AudioProcessor>(), effects))
            .build()
        val sequence = EditedMediaItemSequence.Builder(setOf(C.TRACK_TYPE_AUDIO, C.TRACK_TYPE_VIDEO)).addItem(item).build()
        val composition = Composition.Builder(sequence)
            .setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL)
            .build()

        val done = CompletableDeferred<ExportResult>()
        val encoders = DefaultEncoderFactory.Builder(app)
            .setRequestedVideoEncoderSettings(
                VideoEncoderSettings.Builder()
                    .setBitrate(bitrateFor(size))
                    // Frequent keyframes: every scrub lands within half a second of one.
                    .setiFrameIntervalSeconds(0.5f)
                    .build(),
            )
            .setEnableFallback(true)
            .build()
        val transformer = Transformer.Builder(app)
            .setVideoMimeType(MimeTypes.VIDEO_H264)
            .setAudioMimeType(MimeTypes.AUDIO_AAC)
            .setEncoderFactory(encoders)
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
                        if (transformer.getProgress(holder) == Transformer.PROGRESS_STATE_AVAILABLE) onProgress(holder.progress / 100f)
                        delay(250)
                    }
                }
                try {
                    done.await()
                } finally {
                    ticker.cancel()
                }
            }
        } catch (e: Throwable) {
            withContext(NonCancellable) { runCatching { transformer.cancel() } }
            throw e
        }
    }

    private fun bitrateFor(size: PixelSize): Int =
        (size.width.toLong() * size.height * 30 * BITS_PER_PIXEL).toInt().coerceIn(1_200_000, 6_000_000)

    private companion object {
        const val TAG = "Cuts"
        const val BITS_PER_PIXEL = 0.12
    }
}
