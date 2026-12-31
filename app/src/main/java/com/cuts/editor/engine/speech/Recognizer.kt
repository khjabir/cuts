package com.cuts.editor.engine.speech

import android.content.Context
import com.cuts.editor.model.Word
import com.cuts.editor.model.spread
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineMoonshineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizerResult
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext
import kotlin.math.max
import kotlin.math.min

/** A stretch of sound in which someone is speaking, in microseconds from the start of what was read. */
data class SpeechSpan(val startUs: Long, val endUs: Long)

/**
 * Speech on the phone, in two steps.
 *
 * First a small voice detector (Silero VAD, shipped inside the app) finds where someone is
 * actually talking. That alone is what "remove silences" needs. For captions, each stretch of
 * talk is then handed to the speech model of a downloaded language pack, which returns its
 * words. Cutting at pauses first keeps every piece short, which is how these models work best,
 * and gives each piece a start and an end to hang the words on.
 *
 * Both run through sherpa-onnx. Nothing here touches the network.
 */
class Recognizer(private val context: Context, private val packs: PackStore) {

    /**
     * Finds the speech in [uri] between [startUs] and [endUs]. Times in the result count from
     * [startUs]. [maxSpanSeconds] caps how long one stretch may be before it is cut regardless.
     */
    suspend fun findSpeech(
        uri: String,
        startUs: Long,
        endUs: Long,
        minSilenceSeconds: Float = 0.3f,
        maxSpanSeconds: Float = 30f,
        onProgress: (Float) -> Unit = {},
    ): List<SpeechSpan>? = withContext(Dispatchers.Default) {
        val spans = ArrayList<SpeechSpan>()
        val heard = listen(uri, startUs, endUs, minSilenceSeconds, maxSpanSeconds, onProgress) { start, samples ->
            spans += SpeechSpan(start * 1_000_000L / SpeechAudio.RATE, (start + samples.size) * 1_000_000L / SpeechAudio.RATE)
        }
        if (heard) spans else null
    }

    /**
     * Writes down what is said in [uri] between [startUs] and [endUs], using [pack]. Word times
     * are in the file's own time. Returns null if the file has no sound.
     */
    suspend fun transcribe(
        pack: SpeechPack,
        language: String,
        uri: String,
        startUs: Long,
        endUs: Long,
        onProgress: (Float) -> Unit = {},
    ): List<Word>? = withContext(Dispatchers.Default) {
        val recognizer = open(pack, language)
        try {
            val words = ArrayList<Word>()
            val heard = listen(uri, startUs, endUs, minSilenceSeconds = 0.3f, maxSpanSeconds = MAX_PIECE_SECONDS, onProgress) { start, samples ->
                val stream = recognizer.createStream()
                val result = try {
                    if (pack.tokensPerSecond > 0) stream.setOption("max_tokens_per_second", pack.tokensPerSecond.toString())
                    stream.acceptWaveform(samples, SpeechAudio.RATE)
                    recognizer.decode(stream)
                    recognizer.getResult(stream)
                } finally {
                    stream.release()
                }
                val from = startUs + start * 1_000_000L / SpeechAudio.RATE
                val to = from + samples.size * 1_000_000L / SpeechAudio.RATE
                val piece = wordsOf(result, from, to)
                piece.forEachIndexed { i, word -> words += if (i == 0) word.copy(afterPause = true) else word }
            }
            if (heard) words else null
        } finally {
            recognizer.release()
        }
    }

    /** Runs the voice detector over the sound and calls [onSpeech] for each stretch of talk. */
    private suspend fun listen(
        uri: String,
        startUs: Long,
        endUs: Long,
        minSilenceSeconds: Float,
        maxSpanSeconds: Float,
        onProgress: (Float) -> Unit,
        onSpeech: suspend (startSample: Long, samples: FloatArray) -> Unit,
    ): Boolean {
        val vad = Vad(
            assetManager = context.assets,
            config = VadModelConfig(
                sileroVadModelConfig = SileroVadModelConfig(
                    model = VAD_ASSET,
                    threshold = 0.5f,
                    minSilenceDuration = minSilenceSeconds,
                    minSpeechDuration = 0.2f,
                    windowSize = WINDOW,
                    maxSpeechDuration = maxSpanSeconds,
                ),
                sampleRate = SpeechAudio.RATE,
                numThreads = 1,
            ),
        )
        try {
            val window = FloatArray(WINDOW)
            var inWindow = 0
            var read = 0L
            val total = max(1L, (endUs - startUs) * SpeechAudio.RATE / 1_000_000L)

            suspend fun drain() {
                while (!vad.empty()) {
                    coroutineContext.ensureActive()
                    val segment = vad.front()
                    vad.pop()
                    if (segment.samples.isNotEmpty()) onSpeech(segment.start.toLong(), segment.samples)
                }
            }

            val heard = SpeechAudio(context).read(uri, startUs, endUs) { samples, count ->
                var i = 0
                while (i < count) {
                    val take = min(WINDOW - inWindow, count - i)
                    System.arraycopy(samples, i, window, inWindow, take)
                    inWindow += take
                    i += take
                    if (inWindow == WINDOW) {
                        vad.acceptWaveform(window.copyOf())
                        inWindow = 0
                        drain()
                    }
                }
                read += count
                onProgress((read.toFloat() / total).coerceIn(0f, 1f))
            }
            if (!heard) return false
            vad.flush()
            drain()
            onProgress(1f)
            return true
        } finally {
            vad.release()
        }
    }

    private fun open(pack: SpeechPack, language: String): OfflineRecognizer {
        val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 4)
        val model = when (pack.kind) {
            PackKind.WHISPER -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = packs.path(pack, "encoder.int8.onnx"),
                    decoder = packs.path(pack, "decoder.int8.onnx"),
                    // An empty language asks the model to work it out from the first seconds.
                    language = language,
                    task = "transcribe",
                ),
                tokens = packs.path(pack, "tokens.txt"),
                numThreads = threads,
            )
            PackKind.MOONSHINE -> OfflineModelConfig(
                // By exact name: one of these names is the tail of another.
                moonshine = OfflineMoonshineModelConfig(
                    preprocessor = packs.named(pack, "preprocess.onnx"),
                    encoder = packs.named(pack, "encode.onnx"),
                    uncachedDecoder = packs.named(pack, "uncached_decode.onnx"),
                    cachedDecoder = packs.named(pack, "cached_decode.onnx"),
                ),
                tokens = packs.named(pack, "tokens.txt"),
                numThreads = threads,
            )
        }
        return OfflineRecognizer(assetManager = null, config = OfflineRecognizerConfig(modelConfig = model))
    }

    companion object {
        private const val VAD_ASSET = "speech/silero_vad.onnx"
        private const val WINDOW = 512

        // Short pieces: these models were trained on utterances, and a caption needs a nearby
        // start and end to share out among its words.
        private const val MAX_PIECE_SECONDS = 8f

        /**
         * Turns one recognised piece into timed words. Models that say when each token was
         * spoken get real word times; for the others the words share the piece's time by length.
         */
        internal fun wordsOf(result: OfflineRecognizerResult, fromUs: Long, toUs: Long): List<Word> =
            wordsOf(collapseRepeats(result.text), result.tokens.toList(), result.timestamps.toList(), fromUs, toUs)

        /**
         * A model that gets stuck says the same word or phrase over and over until it runs out
         * of room: "to the capital every every every every every". Nobody says a thing five
         * times in a row, so runs of the same one, two or three words are cut to two.
         */
        internal fun collapseRepeats(text: String): String {
            val out = ArrayList<String>()
            for (word in text.trim().split(Regex("\\s+"))) {
                if (word.isEmpty()) continue
                out += word
                // If the last words are now the same one, two or three words three times over,
                // the third time goes.
                for (size in 1..3) {
                    val n = out.size
                    if (n < size * 3) continue
                    val last = out.subList(n - size, n)
                    if (last == out.subList(n - size * 2, n - size) && last == out.subList(n - size * 3, n - size * 2)) {
                        repeat(size) { out.removeAt(out.size - 1) }
                        break
                    }
                }
            }
            return out.joinToString(" ")
        }

        internal fun wordsOf(text: String, tokens: List<String>, tokenTimes: List<Float>, fromUs: Long, toUs: Long): List<Word> {
            val clean = text.trim()
            if (clean.isEmpty()) return emptyList()
            val shared = spread(clean, fromUs, toUs).map { Word(it.text, it.startUs, it.endUs) }
            if (tokenTimes.size != tokens.size || tokens.isEmpty()) return shared

            // Rebuild words from tokens: a token that opens with a space (or the "▁" some
            // vocabularies use for one) starts a word. If that doesn't reproduce the text, the
            // tokens can't be trusted to carry the timing and the shared times stand.
            val built = ArrayList<Pair<StringBuilder, Float>>()
            // Some vocabularies give the space a token of its own: the word starts with the next one.
            var spaced = false
            for ((i, token) in tokens.withIndex()) {
                val opens = spaced || token.startsWith(" ") || token.startsWith("\u2581")
                val body = token.trimStart(' ', '\u2581')
                if (body.isEmpty()) {
                    spaced = true
                    continue
                }
                spaced = false
                if (built.isEmpty() || opens) built += StringBuilder(body) to tokenTimes[i]
                else built.last().first.append(body)
            }
            val rebuilt = built.filter { it.first.isNotEmpty() }
            if (rebuilt.map { it.first.toString() } != shared.map { it.text }) return shared
            return rebuilt.mapIndexed { i, (word, seconds) ->
                val start = (fromUs + (seconds * 1_000_000).toLong()).coerceIn(fromUs, toUs)
                val next = rebuilt.getOrNull(i + 1)?.second?.let { fromUs + (it * 1_000_000).toLong() } ?: toUs
                Word(word.toString(), start, next.coerceIn(start, toUs))
            }
        }
    }
}
