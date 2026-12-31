package com.cuts.editor.engine.export

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import com.cuts.editor.model.Project
import com.cuts.editor.model.durationUs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** How one export went. Shown on the finished screen and kept for the diagnostics report. */
@Serializable
data class ExportStats(
    val at: Long,
    val destination: String,
    val width: Int,
    val height: Int,
    val frameRate: Int,
    val codec: String,
    /** Length of the video that was rendered. */
    val mediaMs: Long,
    /** How long rendering it took. */
    val wallMs: Long,
    val bytes: Long,
    val parts: Int,
) {
    /** Seconds of video rendered per second of waiting. Above 1 is faster than real time. */
    val speed: Float get() = if (wallMs > 0) mediaMs.toFloat() / wallMs else 0f
}

sealed interface ExportState {
    data object Idle : ExportState

    data class Running(
        val projectId: String,
        val projectName: String,
        val destination: Destination,
        val part: Int,
        val parts: Int,
        val fraction: Float,
    ) : ExportState

    data class Done(
        val projectId: String,
        val projectName: String,
        val destination: Destination,
        val files: List<ExportedFile>,
        val stats: ExportStats,
        /** The finished files compared with what was asked for. Empty if they couldn't be read. */
        val checks: List<CheckLine> = emptyList(),
        /** Timeline range held by each file, and the moment chosen as the cover. */
        val parts: List<LongRange> = emptyList(),
        val coverUs: Long = 0,
    ) : ExportState

    data class Failed(val projectId: String, val projectName: String, val message: String) : ExportState
}

/** Left on disk while an export runs, so a killed process can say what it was doing. */
@Serializable
data class PendingExport(val projectId: String, val projectName: String, val startedAt: Long)

/**
 * Owns the one export that can run at a time. It lives in the application, not in a screen, so
 * the render carries on when the editor is closed or the app is sent to the background; the
 * [ExportService] it starts keeps Android from freezing the process meanwhile.
 */
class ExportController(
    context: Context,
    private val exporter: Exporter,
    private val scope: CoroutineScope,
) {
    private val app = context.applicationContext
    private val json = Json { ignoreUnknownKeys = true }
    private val pendingFile = File(app.filesDir, "pending_export.json")
    private val statsFile = File(app.filesDir, "exports.log")

    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state

    /** An export that was cut short by the process dying, found at start-up. */
    private val _interrupted = MutableStateFlow<PendingExport?>(null)
    val interrupted: StateFlow<PendingExport?> = _interrupted

    private var job: Job? = null

    init {
        _interrupted.value = runCatching {
            if (pendingFile.exists()) json.decodeFromString<PendingExport>(pendingFile.readText()) else null
        }.getOrNull()
    }

    val isRunning: Boolean get() = _state.value is ExportState.Running

    /** Starts rendering. Returns false if another export is already running. */
    fun start(project: Project, plan: ExportPlan): Boolean {
        if (isRunning) return false
        _interrupted.value = null
        _state.value = ExportState.Running(project.id, project.name, plan.destination, 0, plan.parts.size, 0f)
        runCatching {
            pendingFile.writeText(json.encodeToString(PendingExport(project.id, project.name, System.currentTimeMillis())))
        }
        // Started while the app is on screen, which is the only time Android allows it.
        runCatching { ContextCompat.startForegroundService(app, Intent(app, ExportService::class.java)) }
            .onFailure { Log.w(TAG, "Could not start the export service; exporting in the foreground only", it) }

        job = scope.launch {
            // A foreground service keeps the process alive but not the CPU awake.
            val wakeLock = (app.getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "cuts:export")
                .apply { setReferenceCounted(false) }
            runCatching { wakeLock.acquire(MAX_EXPORT_MS) }
            val startedAt = SystemClock.elapsedRealtime()
            try {
                val files = exporter.export(project, plan) { part, fraction ->
                    _state.value = ExportState.Running(project.id, project.name, plan.destination, part, plan.parts.size, fraction)
                }
                val stats = ExportStats(
                    at = System.currentTimeMillis(),
                    destination = plan.destination.name,
                    width = plan.size.width,
                    height = plan.size.height,
                    frameRate = plan.frameRate,
                    codec = plan.codec.name,
                    mediaMs = project.durationUs / 1000,
                    wallMs = SystemClock.elapsedRealtime() - startedAt,
                    bytes = files.sumOf { it.bytes },
                    parts = files.size,
                )
                record(stats)
                val checks = ExportCheck.merge(
                    files.mapIndexedNotNull { index, file ->
                        val expectedUs = plan.parts.getOrNull(index)?.let { it.last - it.first + 1 } ?: project.durationUs
                        ExportCheck.measure(app, file.uri, file.bytes)?.let { ExportCheck.evaluate(plan, expectedUs, it) }
                    },
                )
                _state.value = ExportState.Done(
                    project.id, project.name, plan.destination, files, stats, checks,
                    parts = plan.parts, coverUs = (project.coverUs ?: 0L).coerceIn(0, maxOf(0, project.durationUs - 1)),
                )
            } catch (e: CancellationException) {
                _state.value = ExportState.Idle
                throw e
            } catch (e: Throwable) {
                Log.w(TAG, "Export failed", e)
                _state.value = ExportState.Failed(project.id, project.name, exporter.describe(e))
            } finally {
                runCatching { if (wakeLock.isHeld) wakeLock.release() }
                pendingFile.delete()
            }
        }
        return true
    }

    fun cancel() {
        job?.cancel()
    }

    /** Called when Android ends the service's allowance; there is no way to carry on. */
    fun stopBySystem() {
        val running = _state.value as? ExportState.Running ?: return
        job?.cancel()
        _state.value = ExportState.Failed(
            running.projectId,
            running.projectName,
            "Android stopped the export because it ran too long in the background. Open Cuts and export again.",
        )
    }

    /** Clears a finished or failed export once the person has seen it. */
    fun acknowledge() {
        if (!isRunning) _state.value = ExportState.Idle
    }

    fun dismissInterrupted() {
        _interrupted.value = null
        pendingFile.delete()
    }

    /** The most recent exports, newest first. */
    suspend fun recentStats(): List<ExportStats> = withContext(Dispatchers.IO) {
        runCatching {
            statsFile.readLines().mapNotNull { line -> runCatching { json.decodeFromString<ExportStats>(line) }.getOrNull() }
        }.getOrDefault(emptyList()).asReversed()
    }

    private suspend fun record(stats: ExportStats) = withContext(Dispatchers.IO) {
        Log.i(TAG, "Exported ${stats.mediaMs} ms of ${stats.width}x${stats.height} in ${stats.wallMs} ms (${"%.2f".format(stats.speed)}x)")
        runCatching {
            val kept = (if (statsFile.exists()) statsFile.readLines() else emptyList()).takeLast(KEPT_STATS - 1)
            statsFile.writeText((kept + json.encodeToString(stats)).joinToString("\n", postfix = "\n"))
        }
    }

    private companion object {
        const val TAG = "Cuts"
        const val KEPT_STATS = 40
        const val MAX_EXPORT_MS = 3 * 60 * 60 * 1000L
    }
}
