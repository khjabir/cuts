package com.cuts.editor.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.net.toUri
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.Clip
import com.cuts.editor.model.MAX_AUDIO_LANES
import com.cuts.editor.model.MAX_OVERLAY_LANES
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Project
import com.cuts.editor.model.TemplateProblem
import com.cuts.editor.model.newId
import com.cuts.editor.model.remapMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.coroutines.coroutineContext

/**
 * A project and its media in one file, for backup or for moving to another phone.
 *
 * The file is an ordinary zip: a description of the project, then each piece of media once. The
 * project inside refers to its media by the names in the zip and by nothing else, and reading
 * one never follows any other location, so a file from a stranger can't point the editor at
 * anything on the phone.
 */
object BundleFormat {
    const val EXTENSION = "cutsproject"
    const val MIME = "application/vnd.cuts.project+zip"
    const val KIND = "cuts-project"
    const val FORMAT = 1

    private const val MANIFEST = "cuts-project.json"
    private const val SCHEME = "bundle:"
    private const val MAX_MANIFEST_BYTES = 8 * 1024 * 1024
    private const val MAX_MEDIA = 2000
    private val MEDIA_NAME = Regex("media/([0-9]{1,4}\\.[a-z0-9]{1,5})")

    @Serializable
    data class Manifest(val kind: String = KIND, val format: Int = FORMAT, val project: Project)

    /** One piece of media to pack: where the project says it is, what kind of file, and how to read it. */
    class Source(val uri: String, val extension: String, val open: () -> InputStream?)

    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        encodeDefaults = true
    }

    /** Every location a project reads, each once, originals of reversed clips included. */
    fun locations(project: Project): List<String> = LinkedHashSet<String>().apply {
        project.clips.forEach { add(it.uri); it.reversedFrom?.let { from -> add(from.uri) } }
        project.overlays.forEach { (it.content as? OverlayContent.Image)?.let { image -> add(image.uri) } }
        project.audio.forEach { add(it.uri) }
    }.toList()

    /**
     * Writes [project] and its [sources] to [out]. Returns the locations that couldn't be read;
     * the bundle is still written, and those clips show as missing when it is opened.
     */
    fun write(project: Project, sources: List<Source>, out: OutputStream, onBytes: (Long) -> Unit = {}, keepGoing: () -> Unit = {}): List<String> {
        val names = HashMap<String, String>()
        sources.forEachIndexed { i, source ->
            val ext = source.extension.lowercase().filter { it in 'a'..'z' || it in '0'..'9' }.take(5).ifBlank { "bin" }
            names[source.uri] = "media/$i.$ext"
        }
        val missing = ArrayList<String>()
        ZipOutputStream(out.buffered(1 shl 16)).use { zip ->
            // Video and photos are compressed already; squeezing them again only costs time.
            zip.setLevel(Deflater.NO_COMPRESSION)
            val inside = project.remapMedia { names[it]?.let { name -> SCHEME + name } ?: (SCHEME + "missing") }
            zip.putNextEntry(ZipEntry(MANIFEST))
            zip.write(json.encodeToString(Manifest.serializer(), Manifest(project = inside)).toByteArray())
            zip.closeEntry()
            val buffer = ByteArray(1 shl 16)
            var written = 0L
            for (source in sources) {
                keepGoing()
                val input = runCatching { source.open() }.getOrNull()
                if (input == null) {
                    missing += source.uri
                    continue
                }
                zip.putNextEntry(ZipEntry(names.getValue(source.uri)))
                input.use {
                    while (true) {
                        val n = it.read(buffer)
                        if (n < 0) break
                        zip.write(buffer, 0, n)
                        written += n
                        onBytes(written)
                        keepGoing()
                    }
                }
                zip.closeEntry()
            }
        }
        return missing
    }

    /**
     * Reads a bundle. Its media is written into [mediaDir] and the project comes back as a new
     * draft called [id] that points at those copies. Throws [TemplateProblem] if the file isn't
     * a bundle, is damaged, or wouldn't fit in [roomBytes].
     */
    fun read(input: InputStream, mediaDir: File, id: String, now: Long, roomBytes: Long, onBytes: (Long) -> Unit = {}, keepGoing: () -> Unit = {}): Project {
        val extracted = HashMap<String, File>()
        try {
            return readInto(input, mediaDir, extracted, id, now, roomBytes, onBytes, keepGoing)
        } catch (e: Throwable) {
            // Whatever went wrong, nothing half-copied is left lying about.
            extracted.values.forEach { it.delete() }
            throw if (e is java.io.IOException) TemplateProblem("This project file is damaged") else e
        }
    }

    private fun readInto(
        input: InputStream, mediaDir: File, extracted: HashMap<String, File>, id: String, now: Long, roomBytes: Long,
        onBytes: (Long) -> Unit, keepGoing: () -> Unit,
    ): Project {
        var manifest: Manifest? = null
        var total = 0L
        val buffer = ByteArray(1 shl 16)
        ZipInputStream(input.buffered(1 shl 16)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name
                if (name == MANIFEST && manifest == null) {
                    val bytes = ByteArrayOutputStream()
                    while (true) {
                        val n = zip.read(buffer)
                        if (n < 0) break
                        bytes.write(buffer, 0, n)
                        if (bytes.size() > MAX_MANIFEST_BYTES) throw TemplateProblem("This project file is damaged")
                    }
                    manifest = try {
                        json.decodeFromString(Manifest.serializer(), bytes.toString(Charsets.UTF_8.name()))
                    } catch (e: Exception) {
                        throw TemplateProblem("This isn't a Cuts project file")
                    }
                    continue
                }
                // Only names this format writes are taken, and the file on disk is named
                // from the pattern, never from the entry: there is no path to climb out of.
                val match = MEDIA_NAME.matchEntire(name) ?: continue
                if (extracted.size >= MAX_MEDIA || extracted.containsKey(name)) continue
                mediaDir.mkdirs()
                val target = File(mediaDir, "bundle_" + match.groupValues[1])
                extracted[name] = target
                target.outputStream().use { out ->
                    while (true) {
                        keepGoing()
                        val n = zip.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > roomBytes) throw TemplateProblem("There isn't enough free space to open this project")
                        out.write(buffer, 0, n)
                        onBytes(total)
                    }
                }
            }
        }
        val found = manifest ?: throw TemplateProblem("This isn't a Cuts project file")
        if (found.kind != KIND || found.format < 1) throw TemplateProblem("This isn't a Cuts project file")
        if (found.format > FORMAT) throw TemplateProblem("This project was saved with a newer version of Cuts")
        val project = found.project.checkedForOpening()
        var gone = 0
        return project.remapMedia { location ->
            val file = if (location.startsWith(SCHEME)) extracted[location.removePrefix(SCHEME)] else null
            // Anything that isn't one of the bundle's own files stays unreadable on purpose.
            if (file != null) "file://" + file.absolutePath else SCHEME + "missing/" + (gone++)
        }.copy(id = id, createdAt = now, updatedAt = now)
    }

    private fun Float.bad(): Boolean = isNaN() || isInfinite()

    /** Refuses a project whose numbers the editor could not have written. */
    internal fun Project.checkedForOpening(): Project {
        fun damaged(): Nothing = throw TemplateProblem("This project file is damaged")
        if (clips.size > 2000 || overlays.size > 2000 || audio.size > 500 || freeCaptions.size > 5000) damaged()
        for (c in clips) {
            if (c.sourceDurationUs <= 0 || c.trimStartUs < 0 || c.trimEndUs <= c.trimStartUs || c.trimEndUs > c.sourceDurationUs) damaged()
            if (c.sourceDurationUs > 24 * 3600_000_000L) damaged()
            if (c.speed.bad() || c.speed < Clip.MIN_SPEED || c.speed > Clip.MAX_SPEED) damaged()
            if (c.width <= 0 || c.height <= 0 || c.width > 16384 || c.height > 16384) damaged()
            if (c.volume.bad() || c.opacity.bad() || c.filterStrength.bad()) damaged()
            if (c.transform.scale.bad() || c.transform.scale <= 0f || c.transform.x.bad() || c.transform.y.bad() || c.transform.rotation.bad()) damaged()
            if (c.keys.size > 256 || c.volumeKeys.size > 256 || c.speedCurve.size > 256) damaged()
            if (c.keys.any { it.x.bad() || it.y.bad() || it.scale.bad() || it.scale <= 0f || it.rotation.bad() || it.opacity.bad() }) damaged()
            if (c.speedCurve.any { it.speed.bad() || it.speed < Clip.MIN_SPEED || it.speed > Clip.MAX_SPEED }) damaged()
            if (c.volumeKeys.any { it.volume.bad() || it.volume < 0f }) damaged()
            if (c.transitionUs !in 0..10_000_000L || c.audioFadeInUs < 0 || c.audioFadeOutUs < 0) damaged()
        }
        for (o in overlays) {
            if (o.startUs < 0 || o.durationUs <= 0 || o.lane !in 0 until MAX_OVERLAY_LANES) damaged()
            if (o.x.bad() || o.y.bad() || o.scale.bad() || o.scale <= 0f || o.rotation.bad() || o.opacity.bad()) damaged()
            if (o.keys.size > 256 || o.keys.any { it.x.bad() || it.y.bad() || it.scale.bad() || it.scale <= 0f || it.rotation.bad() || it.opacity.bad() }) damaged()
            (o.content as? OverlayContent.Text)?.let { if (it.text.length > 5000 || it.size.bad() || it.size <= 0f) damaged() }
            (o.content as? OverlayContent.Image)?.let { if (it.width <= 0 || it.height <= 0) damaged() }
        }
        for (a in audio) {
            if (a.sourceDurationUs <= 0 || a.trimStartUs < 0 || a.trimEndUs <= a.trimStartUs || a.trimEndUs > a.sourceDurationUs) damaged()
            if (a.startUs < 0 || a.lane !in 0 until MAX_AUDIO_LANES || a.volume.bad() || a.fadeInUs < 0 || a.fadeOutUs < 0) damaged()
            if (a.volumeKeys.size > 256 || a.beats.size > 20_000 || a.volumeKeys.any { it.volume.bad() || it.volume < 0f }) damaged()
        }
        if (freeCaptions.any { it.startUs < 0 || it.endUs <= it.startUs || it.text.length > 5000 }) damaged()
        if (transcripts.size > 2000 || transcripts.values.any { t -> t.words.size > 200_000 || t.words.any { it.endUs < it.startUs } }) damaged()
        return copy(name = name.filter { !it.isISOControl() }.trim().take(80).ifBlank { "Project" }, coverUs = coverUs?.coerceAtLeast(0))
    }

    fun fileName(name: String): String {
        val safe = name.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else ' ' }
            .joinToString("").trim().replace(Regex("\\s+"), " ").take(40).ifBlank { "Project" }
        return "$safe.$EXTENSION"
    }
}

/** Saving and opening bundles on the phone: [BundleFormat] plus the files and pickers around it. */
class ProjectBundles(private val context: Context, private val store: ProjectStore) {

    class Saved(val missing: Int)

    /** How big the bundle of [project] will be, near enough; -1 for a file whose size isn't known. */
    suspend fun sizeOf(project: Project): Long = withContext(Dispatchers.IO) {
        BundleFormat.locations(project).sumOf { location -> lengthOf(location.toUri()).coerceAtLeast(0) }
    }

    /** Writes [project] and its media to [target], a place the person picked. */
    suspend fun save(project: Project, target: Uri, onBytes: (Long) -> Unit): Saved = withContext(Dispatchers.IO) {
        val job = coroutineContext
        val sources = BundleFormat.locations(project).map { location ->
            val uri = location.toUri()
            BundleFormat.Source(location, extensionOf(uri)) {
                if (uri.scheme == "file") uri.path?.let { File(it) }?.takeIf { it.canRead() }?.inputStream()
                else context.contentResolver.openInputStream(uri)
            }
        }
        val out = context.contentResolver.openOutputStream(target, "w") ?: throw TemplateProblem("Couldn't write to that place")
        val missing = out.use { BundleFormat.write(project, sources, it, onBytes) { job.ensureActive() } }
        Saved(missing.size)
    }

    /** Opens the bundle at [source] as a new draft and returns it, saved. */
    suspend fun open(source: Uri, onBytes: (Long) -> Unit): Project = withContext(Dispatchers.IO) {
        val job = coroutineContext
        val id = newId()
        val mediaDir = store.mediaDir(id)
        // Leave the phone some room to breathe after the copy.
        val room = (mediaDir.usableSpace - RESERVE_BYTES).coerceAtLeast(0)
        val project = try {
            val input = context.contentResolver.openInputStream(source) ?: throw TemplateProblem("That file couldn't be opened")
            input.use { BundleFormat.read(it, mediaDir, id, System.currentTimeMillis(), room, onBytes) { job.ensureActive() } }
        } catch (e: Throwable) {
            store.delete(id)
            throw if (e is TemplateProblem || e is kotlinx.coroutines.CancellationException) e else TemplateProblem("That file couldn't be opened")
        }
        store.save(project)
        project
    }

    private fun lengthOf(uri: Uri): Long = runCatching {
        if (uri.scheme == "file") uri.path?.let { File(it).length() } ?: -1
        else context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1
    }.getOrDefault(-1)

    private fun extensionOf(uri: Uri): String {
        if (uri.scheme == "file") return uri.path.orEmpty().substringAfterLast('.', "")
        val name = runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
        }.getOrNull().orEmpty()
        val fromName = name.substringAfterLast('.', "")
        if (fromName.isNotBlank()) return fromName
        return runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(context.contentResolver.getType(uri)) }.getOrNull().orEmpty()
    }

    companion object {
        private const val RESERVE_BYTES = 300L * 1024 * 1024

        /** What kind of Cuts file a stream holds, from its first bytes: a zip is a project, text a template. */
        fun looksLikeBundle(context: Context, uri: Uri): Boolean = runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
                val head = ByteArray(2)
                input.read(head) == 2 && head[0] == 'P'.code.toByte() && head[1] == 'K'.code.toByte()
            } ?: false
        }.getOrDefault(false)
    }
}
