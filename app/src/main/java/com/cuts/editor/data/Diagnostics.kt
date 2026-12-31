package com.cuts.editor.data

import com.cuts.editor.CutsApp
import com.cuts.editor.engine.export.formatBytes
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * A plain-text account of the phone and how Cuts has been running on it, for attaching to a bug
 * report. It contains nothing about the videos themselves: no file names, no project names.
 */
object Diagnostics {

    suspend fun report(cuts: CutsApp): String = buildString {
        appendLine("Cuts diagnostics")
        appendLine(SimpleDateFormat("yyyy-MM-dd HH:mm Z", Locale.US).format(Date()))
        appendLine()
        appendLine(DeviceInfo.summary(cuts))
        appendLine()
        appendLine("Storage: drafts ${formatBytes(cuts.store.sizeBytes())}, preview copies ${formatBytes(cuts.proxies.sizeBytes())}, free ${formatBytes(cuts.filesDir.usableSpace)}")
        appendLine("Keep copies of imports: ${if (cuts.settings.copyOnImport.value) "on" else "off"}")
        appendLine()
        val exports = cuts.exports.recentStats()
        if (exports.isEmpty()) {
            appendLine("Exports: none yet")
        } else {
            appendLine("Recent exports (video length / time taken / speed):")
            exports.take(15).forEach { e ->
                appendLine(
                    "  ${e.destination} ${e.width}x${e.height}@${e.frameRate} ${e.codec}: " +
                        "${e.mediaMs / 1000f}s / ${e.wallMs / 1000f}s / ${"%.2f".format(e.speed)}x, ${formatBytes(e.bytes)}",
                )
            }
        }
        cuts.crashLog.pending.value?.let { crash ->
            appendLine()
            appendLine("Last crash:")
            append(crash)
        }
    }
}
