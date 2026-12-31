package com.cuts.editor

import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import com.cuts.editor.data.MediaProbe
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.Clip
import kotlinx.coroutines.runBlocking
import java.io.File

/** Copies the tiny clips bundled with the tests onto the device and probes them like real imports. */
object TestMedia {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()
    val context get() = instrumentation.targetContext

    fun file(name: String): File {
        val dir = File(context.filesDir, "test-media").apply { mkdirs() }
        val out = File(dir, name)
        if (!out.exists()) {
            instrumentation.context.assets.open(name).use { input -> out.outputStream().use { input.copyTo(it) } }
        }
        return out
    }

    fun uri(name: String): Uri = Uri.fromFile(file(name))

    fun clip(name: String): Clip = runBlocking { MediaProbe(context).visual(uri(name)) } ?: error("Could not probe $name")

    fun audio(name: String, startUs: Long = 0) =
        runBlocking { MediaProbe(context).audio(uri(name), AudioKind.MUSIC, startUs) } ?: error("Could not probe $name")
}
