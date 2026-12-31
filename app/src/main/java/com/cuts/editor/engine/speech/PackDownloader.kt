package com.cuts.editor.engine.speech

import android.content.Context
import android.net.ConnectivityManager
import android.util.Log
import com.cuts.editor.engine.export.formatBytes
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.security.MessageDigest
import kotlin.coroutines.coroutineContext

sealed interface DownloadState {
    data object Idle : DownloadState
    data class Running(val packId: String, val doneBytes: Long, val totalBytes: Long) : DownloadState {
        val fraction: Float get() = if (totalBytes > 0) (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
    }
    data class Failed(val packId: String, val message: String) : DownloadState
}

/**
 * Fetches language packs. This is the only code in the app that opens a network connection, and
 * it only ever asks for the files of a pack the person has just chosen.
 *
 * A download that stops (the connection drops, the app is closed) carries on from where it got
 * to the next time. A file is only accepted once its size and SHA-256 checksum match the ones
 * the catalogue lists, so a file that was cut short, corrupted or swapped at its host is refused.
 */
class PackDownloader(
    private val context: Context,
    private val store: PackStore,
    private val scope: CoroutineScope,
    /**
     * For tests only: another place to fetch the same files from, in place of the real host. The
     * checksums still apply, so a stand-in can only ever supply the genuine files. Release
     * builds always pass nothing.
     */
    private val standIn: () -> String? = { null },
) {

    private val _state = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state: StateFlow<DownloadState> = _state
    private var job: Job? = null

    val isRunning: Boolean get() = _state.value is DownloadState.Running

    /** True if the phone is on a connection that may be charged by the megabyte. */
    fun onMeteredConnection(): Boolean =
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager)?.isActiveNetworkMetered == true

    fun start(pack: SpeechPack) {
        if (isRunning) return
        _state.value = DownloadState.Running(pack.id, 0, pack.bytes)
        SpeechService.start(context)
        job = scope.launch {
            try {
                fetch(pack) { done -> _state.value = DownloadState.Running(pack.id, done, pack.bytes) }
                store.refresh()
                _state.value = DownloadState.Idle
            } catch (e: CancellationException) {
                _state.value = DownloadState.Idle
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Download of ${pack.id} failed", e)
                _state.value = DownloadState.Failed(pack.id, describe(e))
            }
        }
    }

    fun cancel() {
        job?.cancel()
    }

    fun acknowledge() {
        if (_state.value is DownloadState.Failed) _state.value = DownloadState.Idle
    }

    /** Downloads whatever of [pack] is not on the phone yet. [onProgress] gets bytes of the pack present so far. */
    internal suspend fun fetch(pack: SpeechPack, onProgress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        val dir = store.dir(pack).apply { mkdirs() }
        val present = pack.files.associateWith { file ->
            val whole = File(dir, file.name)
            val part = File(dir, file.name + PART)
            when {
                whole.isFile && whole.length() == file.bytes -> file.bytes
                part.isFile && part.length() <= file.bytes -> part.length()
                else -> 0L
            }
        }
        val missing = pack.bytes - present.values.sum()
        if (dir.usableSpace < missing + SPARE_BYTES) {
            throw IOException("Not enough free space: this pack needs ${formatBytes(missing)} more.")
        }
        var done = present.values.sum()
        onProgress(done)
        for (file in pack.files) {
            val whole = File(dir, file.name)
            if (whole.isFile && whole.length() == file.bytes) continue
            whole.delete()
            val part = File(dir, file.name + PART)
            if (part.length() > file.bytes) part.delete()
            done -= part.length()
            done = fetchFile(file, part, done, onProgress)
            if (part.length() != file.bytes || sha256(part) != file.sha256) {
                part.delete()
                throw IOException("${file.name} did not arrive intact. Try again.")
            }
            if (!part.renameTo(whole)) throw IOException("Could not save ${file.name}.")
        }
    }

    /** Appends to [part] until it is complete. Returns the pack's byte count afterwards. */
    private suspend fun fetchFile(file: PackFile, part: File, doneBefore: Long, onProgress: (Long) -> Unit): Long {
        var done = doneBefore
        var have = part.length()
        var attempt = 0
        while (true) {
            coroutineContext.ensureActive()
            val address = standIn()?.let { other -> file.url.replaceFirst(REAL_HOST, other.trimEnd('/')) } ?: file.url
            val connection = (URL(address).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 30_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Cuts (video editor; language pack download)")
                // Models are already compressed; asking for gzip would only hide the real length.
                setRequestProperty("Accept-Encoding", "identity")
                if (have > 0) setRequestProperty("Range", "bytes=$have-")
            }
            try {
                when (val code = connection.responseCode) {
                    HttpURLConnection.HTTP_PARTIAL -> Unit
                    HttpURLConnection.HTTP_OK -> {
                        // The host ignored the request to carry on: start this file again.
                        part.delete()
                        have = 0
                    }
                    416 -> {
                        // "Nothing left in that range": what is on disk is stale. Start again, once.
                        part.delete()
                        have = 0
                        if (attempt++ == 0) continue
                        throw IOException("The host refused the download (416).")
                    }
                    else -> throw IOException("The host answered $code for ${file.name}.")
                }
                done += have
                onProgress(done)
                RandomAccessFile(part, "rw").use { out ->
                    out.seek(have)
                    connection.inputStream.use { input ->
                        val buffer = ByteArray(1 shl 16)
                        var sinceReport = 0
                        while (true) {
                            coroutineContext.ensureActive()
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (have + read > file.bytes) throw IOException("${file.name} is larger than expected.")
                            out.write(buffer, 0, read)
                            have += read
                            done += read
                            sinceReport += read
                            if (sinceReport >= REPORT_EVERY) {
                                sinceReport = 0
                                onProgress(done)
                            }
                        }
                    }
                }
                onProgress(done)
                return done
            } finally {
                connection.disconnect()
            }
        }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(1 shl 16)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun describe(e: Exception): String = when (e) {
        is UnknownHostException -> "No connection. What has arrived is kept; try again when you are online."
        is SocketTimeoutException -> "The connection is too slow or was lost. What has arrived is kept; try again."
        else -> e.message?.takeIf { it.isNotBlank() } ?: "The download stopped. What has arrived is kept; try again."
    }

    private companion object {
        private const val REAL_HOST = "https://huggingface.co"
        const val TAG = "PackDownloader"
        const val PART = ".part"
        const val SPARE_BYTES = 50L shl 20
        const val REPORT_EVERY = 512 * 1024
    }
}
