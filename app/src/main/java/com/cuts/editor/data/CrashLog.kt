package com.cuts.editor.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Crash reports without a network. If the app dies, the reason is written to a private file; the
 * next launch offers to send it through the Android share sheet. Nothing leaves the phone unless
 * the person chooses an app to send it with.
 */
class CrashLog(context: Context) {

    private val app = context.applicationContext
    private val file = File(app.filesDir, "last_crash.txt")

    private val _pending = MutableStateFlow(runCatching { if (file.exists()) file.readText() else null }.getOrNull())

    /** The report from the previous run, if it ended in a crash and has not been dealt with. */
    val pending: StateFlow<String?> = _pending

    fun install() {
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            record(thread, error)
            previous?.uncaughtException(thread, error)
        }
    }

    internal fun record(thread: Thread, error: Throwable) {
        // Never let the reporter become the crash.
        runCatching { file.writeText(describe(thread, error)) }
    }

    fun dismiss() {
        _pending.value = null
        file.delete()
    }

    private fun describe(thread: Thread, error: Throwable): String {
        val trace = StringWriter().also { error.printStackTrace(PrintWriter(it)) }.toString()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())
        return buildString {
            appendLine("Cuts crash report")
            appendLine("Time: $time")
            appendLine("Thread: ${thread.name}")
            appendLine()
            appendLine(DeviceInfo.summary(app))
            appendLine()
            append(trace.take(MAX_TRACE_CHARS))
        }
    }

    private companion object {
        // Comfortably inside what a share intent can carry.
        const val MAX_TRACE_CHARS = 40_000
    }
}
