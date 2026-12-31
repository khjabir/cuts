package com.cuts.editor

import androidx.test.ext.junit.runners.AndroidJUnit4
import com.cuts.editor.engine.speech.DownloadState
import com.cuts.editor.engine.speech.PackDownloader
import com.cuts.editor.engine.speech.PackFile
import com.cuts.editor.engine.speech.PackKind
import com.cuts.editor.engine.speech.PackStore
import com.cuts.editor.engine.speech.SpeechPack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * Downloading language packs, against a stand-in host on the computer the emulator runs on
 * (tools/pack_test_server.py). Skipped when that isn't running. Every byte the stand-in serves
 * is given by a formula, which is repeated here, so the test knows what should arrive.
 */
@RunWith(AndroidJUnit4::class)
class PackDownloadTest {

    private val context = TestMedia.context
    private val store = PackStore(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val downloader = PackDownloader(context, store, scope)
    private val made = ArrayList<SpeechPack>()

    private fun content(size: Int): ByteArray = ByteArray(size) { i -> ((i * 131 + (i shr 7) * 17 + 89) and 0xFF).toByte() }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun get(path: String): String = (URL("$HOST$path").openConnection() as HttpURLConnection).run {
        connectTimeout = 3000
        readTimeout = 5000
        try { inputStream.bufferedReader().readText() } finally { disconnect() }
    }

    /** A pack of two made-up files, served the way [mode] says. */
    private fun pack(id: String, mode: String = "good", first: Int = 700_000, second: Int = 150_000): SpeechPack {
        fun file(name: String, size: Int) = PackFile(name, "$HOST/$mode/$name?size=$size", size.toLong(), sha256(content(size)))
        return SpeechPack(
            id = "test-$id", title = "Test", detail = "", kind = PackKind.WHISPER, languages = listOf("en"), detectsLanguage = false,
            files = listOf(file("one.bin", first), file("two.bin", second)), licence = "none", credit = "nobody",
        ).also { made += it; store.dir(it).deleteRecursively() }
    }

    @Before
    fun needsTheStandInHost() {
        val up = runCatching { get("/reset") }.getOrNull() == "ok"
        assumeTrue("tools/pack_test_server.py is not running on the host, so downloads can't be tested", up)
    }

    @After
    fun cleanUp() {
        scope.cancel()
        made.forEach { store.dir(it).deleteRecursively() }
    }

    @Test
    fun a_pack_arrives_whole_and_is_checked() = runBlocking {
        val pack = pack("whole")
        val progress = ArrayList<Long>()
        downloader.fetch(pack) { progress += it }
        assertTrue("the pack should count as installed", store.isInstalled(pack))
        assertArrayEquals(content(700_000), File(store.dir(pack), "one.bin").readBytes())
        assertArrayEquals(content(150_000), File(store.dir(pack), "two.bin").readBytes())
        assertTrue("nothing half-finished should be left behind", store.dir(pack).list()!!.none { it.endsWith(".part") })
        assertEquals("progress should end at the pack's size", 850_000L, progress.last())
        assertTrue("progress should never go backwards: $progress", progress.zipWithNext().all { (a, b) -> b >= a })
        assertTrue("progress should be reported along the way", progress.size > 3)
        // Asking again downloads nothing.
        get("/reset")
        downloader.fetch(pack) { }
        assertEquals("", get("/log"))
    }

    @Test
    fun a_download_that_stopped_carries_on_from_where_it_got_to() = runBlocking {
        val pack = pack("resume")
        // 300,000 bytes of the first file arrived before the connection dropped.
        store.dir(pack).mkdirs()
        File(store.dir(pack), "one.bin.part").writeBytes(content(700_000).copyOf(300_000))
        val progress = ArrayList<Long>()
        downloader.fetch(pack) { progress += it }
        assertTrue(get("/log").lines().first().endsWith("one.bin bytes=300000-"))
        assertEquals("what was already there counts from the start", 300_000L, progress.first())
        assertArrayEquals(content(700_000), File(store.dir(pack), "one.bin").readBytes())
        assertTrue(store.isInstalled(pack))
    }

    @Test
    fun a_host_that_cannot_carry_on_sends_the_file_again_and_that_works_too() = runBlocking {
        val pack = pack("norange", mode = "norange")
        store.dir(pack).mkdirs()
        File(store.dir(pack), "one.bin.part").writeBytes(content(700_000).copyOf(300_000))
        downloader.fetch(pack) { }
        assertArrayEquals(content(700_000), File(store.dir(pack), "one.bin").readBytes())
        assertTrue(store.isInstalled(pack))
    }

    @Test
    fun a_file_that_is_not_what_the_catalogue_lists_is_refused() = runBlocking {
        // The right size, the wrong bytes: what a tampered or swapped file would look like.
        val pack = pack("corrupt", mode = "corrupt")
        try {
            downloader.fetch(pack) { }
            fail("a file with the wrong checksum was accepted")
        } catch (e: IOException) {
            assertTrue(e.message, e.message!!.contains("did not arrive intact"))
        }
        assertFalse(store.isInstalled(pack))
        assertTrue("the bad file must not be kept in any form", store.dir(pack).list().orEmpty().isEmpty())
    }

    @Test
    fun what_is_left_from_another_file_is_thrown_away_not_built_on() = runBlocking {
        val pack = pack("stale")
        store.dir(pack).mkdirs()
        // More bytes on disk than the file has: it can't be a part of this file.
        File(store.dir(pack), "two.bin.part").writeBytes(ByteArray(200_000) { 7 })
        downloader.fetch(pack) { }
        assertArrayEquals(content(150_000), File(store.dir(pack), "two.bin").readBytes())
        assertTrue(store.isInstalled(pack))
    }

    @Test
    fun cancelling_keeps_what_arrived_and_the_next_try_finishes_it() = runBlocking {
        val slow = pack("cancel", mode = "slow", first = 1_600_000, second = 20_000)
        downloader.start(slow)
        // Wait until a good part of the first file is in.
        withTimeout(60_000) {
            while (((downloader.state.value as? DownloadState.Running)?.doneBytes ?: 0) < 200_000) delay(50)
        }
        downloader.cancel()
        withTimeout(10_000) { while (downloader.isRunning) delay(50) }
        assertEquals(DownloadState.Idle, downloader.state.value)
        val part = File(store.dir(slow), "one.bin.part")
        val kept = part.length()
        assertTrue("part of the file should be kept, found $kept bytes", kept in 200_000..1_599_999)
        assertFalse(store.isInstalled(slow))

        // The same pack from a quick host: only the rest is asked for.
        get("/reset")
        val rest = slow.copy(files = slow.files.map { it.copy(url = it.url.replace("/slow/", "/good/")) })
        downloader.fetch(rest) { }
        assertTrue(get("/log").lines().first().endsWith("one.bin bytes=$kept-"))
        assertArrayEquals(content(1_600_000), File(store.dir(slow), "one.bin").readBytes())
        assertTrue(store.isInstalled(rest))
    }

    private companion object {
        // The computer running the emulator, as the emulator sees it.
        const val HOST = "http://10.0.2.2:8765"
    }
}
