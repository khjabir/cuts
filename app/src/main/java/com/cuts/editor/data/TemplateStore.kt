package com.cuts.editor.data

import android.content.Context
import android.net.Uri
import com.cuts.editor.model.StarterTemplates
import com.cuts.editor.model.Template
import com.cuts.editor.model.TemplateFiles
import com.cuts.editor.model.TemplateProblem
import com.cuts.editor.model.checked
import com.cuts.editor.model.newId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** A template the app can offer: one of its own, or one the person saved or opened. */
data class TemplateEntry(val id: String, val template: Template, val starter: Boolean)

/**
 * Templates on this phone. The person's own are files under files/templates, in exactly the form
 * they are shared in, so "share" is "send this file". The ones that come with the app are built
 * in code and listed after them.
 */
class TemplateStore(private val context: Context) {

    private val dir = File(context.filesDir, "templates").apply { mkdirs() }

    private val _revision = MutableStateFlow(0)

    /** Ticks whenever a template is saved or deleted. */
    val revision: StateFlow<Int> = _revision

    private fun file(id: String) = File(dir, "$id.${TemplateFiles.EXTENSION}")

    private val starters: List<TemplateEntry> by lazy {
        StarterTemplates.all.mapIndexed { i, template -> TemplateEntry("$STARTER$i", template, starter = true) }
    }

    suspend fun list(): List<TemplateEntry> = withContext(Dispatchers.IO) {
        val own = dir.listFiles().orEmpty()
            .filter { it.isFile && it.extension == TemplateFiles.EXTENSION }
            .sortedByDescending { it.lastModified() }
            .mapNotNull { f -> runCatching { TemplateEntry(f.nameWithoutExtension, TemplateFiles.decode(f.readText()), starter = false) }.getOrNull() }
        own + starters
    }

    suspend fun find(id: String): TemplateEntry? = withContext(Dispatchers.IO) {
        if (id.startsWith(STARTER)) return@withContext starters.firstOrNull { it.id == id }
        // Ids come back from navigation; only ever the plain ids this store hands out.
        if (!id.all { it.isLetterOrDigit() || it == '-' }) return@withContext null
        runCatching { TemplateEntry(id, TemplateFiles.decode(file(id).readText()), starter = false) }.getOrNull()
    }

    /** Keeps [template] on this phone. It is checked first, wherever it came from. */
    suspend fun save(template: Template): TemplateEntry = withContext(Dispatchers.IO) {
        val checked = template.checked()
        val id = newId()
        file(id).writeText(TemplateFiles.encode(checked))
        _revision.update { it + 1 }
        TemplateEntry(id, checked, starter = false)
    }

    suspend fun delete(id: String) {
        withContext(Dispatchers.IO) { if (!id.startsWith(STARTER)) file(id).delete() }
        _revision.update { it + 1 }
    }

    /** Reads a template file from anywhere. Throws [TemplateProblem] if it isn't one. */
    suspend fun read(uri: Uri): Template = withContext(Dispatchers.IO) {
        val text = try {
            context.contentResolver.openInputStream(uri)?.use { readCapped(it) }
        } catch (e: TemplateProblem) {
            throw e
        } catch (e: Exception) {
            null
        } ?: throw TemplateProblem("That file couldn't be opened")
        TemplateFiles.decode(text)
    }

    /** A copy of the template as a file other apps can be handed, and the name to show for it. */
    suspend fun shareable(entry: TemplateEntry): File = withContext(Dispatchers.IO) {
        val folder = File(context.cacheDir, "shared").apply { mkdirs() }
        // One at a time is enough; old copies only take space.
        folder.listFiles().orEmpty().filter { it.extension == TemplateFiles.EXTENSION }.forEach { it.delete() }
        File(folder, TemplateFiles.fileName(entry.template.name)).apply { writeText(TemplateFiles.encode(entry.template)) }
    }

    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) { dir.listFiles().orEmpty().sumOf { it.length() } }

    companion object {
        const val STARTER = "starter-"

        /** The whole stream as text, refusing anything longer than a template could be. */
        fun readCapped(input: InputStream): String {
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > TemplateFiles.MAX_BYTES) throw TemplateProblem("This file is too big to be a template")
            }
            return out.toString(Charsets.UTF_8.name())
        }
    }
}
