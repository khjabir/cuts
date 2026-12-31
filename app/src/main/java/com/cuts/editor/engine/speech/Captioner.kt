package com.cuts.editor.engine.speech

import android.content.Context
import android.util.Log
import com.cuts.editor.model.SpokenSource
import com.cuts.editor.model.Transcript
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface CaptionResult {
    /** [transcripts] by source file. [silent] lists the files in which no speech was found. */
    data class Done(val transcripts: Map<String, Transcript>, val silent: List<String>) : CaptionResult
    data class Failed(val message: String) : CaptionResult
    data object Cancelled : CaptionResult
}

data class CaptionOutcome(val projectId: String, val result: CaptionResult)

/**
 * Makes captions for a set of source files, one after the other, with a progress figure for the
 * whole job. There is no limit on length: the sound is read and recognised a piece at a time,
 * so an hour costs time and battery but no more memory than a minute.
 */
class Captioner(private val context: Context, private val recognizer: Recognizer, private val scope: CoroutineScope) {

    private val _work = MutableStateFlow<SpeechWork?>(null)
    val work: StateFlow<SpeechWork?> = _work

    /**
     * What the last run produced, and for which project. It waits here until that project's
     * editor takes it, because the person may have left the editor while it ran.
     */
    private val _outcome = MutableStateFlow<CaptionOutcome?>(null)
    val outcome: StateFlow<CaptionOutcome?> = _outcome

    /** The project being captioned, if one is. */
    var projectId: String? = null
        private set
    private var job: Job? = null

    val isRunning: Boolean get() = _work.value != null

    fun take(outcome: CaptionOutcome) {
        if (_outcome.value === outcome) _outcome.value = null
    }

    fun start(projectId: String, pack: SpeechPack, language: String, targets: List<SpokenSource>) {
        if (isRunning || targets.isEmpty()) return
        this.projectId = projectId
        _outcome.value = null
        _work.value = SpeechWork("Making captions", 0f)
        SpeechService.start(context)
        job = scope.launch {
            val result = try {
                val total = targets.sumOf { it.endUs - it.startUs }.coerceAtLeast(1)
                var before = 0L
                val transcripts = HashMap<String, Transcript>()
                val silent = ArrayList<String>()
                for (target in targets) {
                    val span = target.endUs - target.startUs
                    val words = recognizer.transcribe(pack, language, target.uri, target.startUs, target.endUs) { fraction ->
                        _work.value = SpeechWork("Making captions", ((before + span * fraction) / total).toFloat().coerceIn(0f, 1f))
                    }
                    if (words.isNullOrEmpty()) silent += target.label
                    else transcripts[target.uri] = Transcript(language = language, pack = pack.id, words = words)
                    before += span
                }
                CaptionResult.Done(transcripts, silent)
            } catch (e: CancellationException) {
                CaptionResult.Cancelled
            } catch (e: Throwable) {
                Log.w("Captioner", "Captioning failed", e)
                CaptionResult.Failed(
                    if (e is OutOfMemoryError) "This phone ran out of memory with that pack. Try a smaller one."
                    else "That pack couldn't be run on this phone.",
                )
            }
            _work.value = null
            this@Captioner.projectId = null
            _outcome.value = CaptionOutcome(projectId, result)
        }
    }

    fun cancel() {
        job?.cancel()
    }
}
