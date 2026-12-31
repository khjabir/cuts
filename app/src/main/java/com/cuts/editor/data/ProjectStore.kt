package com.cuts.editor.data

import android.content.Context
import android.graphics.Bitmap
import com.cuts.editor.model.Project
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.newId
import com.cuts.editor.model.remapMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.File

/** What the drafts screen needs to know about a project without loading all of it. */
data class ProjectSummary(
    val id: String,
    val name: String,
    val updatedAt: Long,
    val durationUs: Long,
    val clipCount: Int,
    val ratioLabel: String,
    val cover: File?,
)

/**
 * Drafts on disk. Each project is a folder under files/projects containing `project.json`, a
 * cover image and any media recorded inside the app (voice-overs).
 *
 * Source videos are never copied: the project stores the picker's content URIs, for which the
 * app holds a persistent read grant. A one-minute 4K clip is ~400 MB, so copying on import would
 * make importing slow and double the storage a draft takes.
 */
class ProjectStore(context: Context) {

    private val root = File(context.filesDir, "projects").apply { mkdirs() }

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = false
    }

    // One writer at a time. Saves can be requested from several places at once (autosave, leaving
    // the editor, the view model being cleared) and must never interleave on disk.
    private val writing = Mutex()

    private val _revision = MutableStateFlow(0)

    /** Ticks whenever anything on disk changes, so lists can refresh themselves. */
    val revision: StateFlow<Int> = _revision

    private fun dir(id: String) = File(root, id)
    private fun file(id: String) = File(dir(id), "project.json")
    private fun cover(id: String) = File(dir(id), "cover.jpg")

    /** Folder for files the app itself creates for this project. */
    fun mediaDir(id: String): File = File(dir(id), "media").apply { mkdirs() }

    fun newProject(name: String): Project {
        val now = System.currentTimeMillis()
        return Project(id = newId(), name = name, createdAt = now, updatedAt = now)
    }

    suspend fun list(): List<ProjectSummary> = withContext(Dispatchers.IO) {
        root.listFiles().orEmpty()
            .filter { it.isDirectory }
            .mapNotNull { folder ->
                val project = read(File(folder, "project.json")) ?: return@mapNotNull null
                ProjectSummary(
                    id = project.id,
                    name = project.name,
                    updatedAt = project.updatedAt,
                    durationUs = project.durationUs,
                    clipCount = project.clips.size,
                    ratioLabel = project.ratio.label,
                    cover = cover(project.id).takeIf { it.exists() },
                )
            }
            .sortedByDescending { it.updatedAt }
    }

    suspend fun load(id: String): Project? = withContext(Dispatchers.IO) { read(file(id)) }

    private fun read(file: File): Project? = try {
        if (file.exists()) json.decodeFromString(Project.serializer(), file.readText()) else null
    } catch (e: Exception) {
        null
    }

    /**
     * Writes to a temporary file and renames it over the old one. A rename is atomic, so a crash,
     * a full disk or a reader arriving mid-save sees either the old draft or the new one, never
     * half of each.
     */
    suspend fun save(project: Project) {
        withContext(Dispatchers.IO + NonCancellable) {
            writing.withLock {
                val target = file(project.id)
                target.parentFile?.mkdirs()
                val encoded = json.encodeToString(Project.serializer(), project)
                val temp = File(target.parentFile, "project.${System.nanoTime()}.tmp")
                try {
                    temp.writeText(encoded)
                    if (!temp.renameTo(target)) target.writeText(encoded)
                } finally {
                    temp.delete()
                }
            }
        }
        _revision.update { it + 1 }
    }

    fun hasCover(id: String): Boolean = cover(id).exists()

    /** Storage taken by every draft, including voice-overs and any copied imports. */
    suspend fun sizeBytes(): Long = withContext(Dispatchers.IO) {
        root.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    suspend fun saveCover(id: String, bitmap: Bitmap) {
        withContext(Dispatchers.IO) {
            runCatching {
                dir(id).mkdirs()
                cover(id).outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 82, it) }
            }
        }
        _revision.update { it + 1 }
    }

    suspend fun delete(id: String) {
        withContext(Dispatchers.IO) { writing.withLock { dir(id).deleteRecursively() } }
        _revision.update { it + 1 }
    }

    suspend fun rename(id: String, name: String) {
        val project = load(id) ?: return
        save(project.copy(name = name.trim().ifBlank { project.name }, updatedAt = System.currentTimeMillis()))
    }

    suspend fun duplicate(id: String): Project? = withContext(Dispatchers.IO) {
        val source = read(file(id)) ?: return@withContext null
        val now = System.currentTimeMillis()
        val copy = source.copy(id = newId(), name = "${source.name} copy", createdAt = now, updatedAt = now)
        val from = dir(id)
        val to = dir(copy.id)
        // Voice-overs and copied imports live inside the project folder, so their paths must
        // follow the copy.
        runCatching { from.copyRecursively(to, overwrite = true) }
        val remapped = copy.remapMedia { it.replace("/projects/$id/", "/projects/${copy.id}/") }
        save(remapped)
        remapped
    }
}
