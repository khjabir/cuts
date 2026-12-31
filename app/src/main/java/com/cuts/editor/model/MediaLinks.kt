package com.cuts.editor.model

/** What a piece of source media is used as, which decides what may replace it. */
enum class MediaUse { VIDEO, PHOTO, AUDIO, IMAGE_LAYER }

/** One source file a project depends on, however many times it appears on the timeline. */
data class MediaRef(val uri: String, val use: MediaUse, val label: String, val uses: Int)

/** Every source file the project reads, in timeline order, each listed once. */
fun Project.mediaRefs(): List<MediaRef> {
    val refs = LinkedHashMap<String, MediaRef>()
    fun note(uri: String, use: MediaUse, label: String) {
        val seen = refs[uri]
        refs[uri] = seen?.copy(uses = seen.uses + 1) ?: MediaRef(uri, use, label, 1)
    }
    clips.forEachIndexed { index, clip ->
        val fallback = if (clip.isImage) "Photo ${index + 1}" else "Clip ${index + 1}"
        note(clip.uri, if (clip.isImage) MediaUse.PHOTO else MediaUse.VIDEO, clip.name.ifBlank { fallback })
    }
    overlays.forEach { overlay ->
        (overlay.content as? OverlayContent.Image)?.let { note(it.uri, MediaUse.IMAGE_LAYER, "Picture layer") }
    }
    // Sound taken from a video shares that video's file; it is found again with the video.
    audio.forEach { clip -> note(clip.uri, MediaUse.AUDIO, clip.name.ifBlank { "Audio" }) }
    return refs.values.toList()
}

/**
 * Points every clip that used [oldUri] at [replacement], a freshly probed file of the same kind.
 * Trims are kept where the new file is long enough and pulled in where it is not.
 */
fun Project.relinkVisual(oldUri: String, replacement: Clip): Project = copy(
    clips = clips.map { clip ->
        if (clip.uri != oldUri || clip.kind != replacement.kind) return@map clip
        // A photo's "length" is how long it is shown, which is the project's choice, not the file's.
        val sourceUs = if (clip.isImage) clip.sourceDurationUs else replacement.sourceDurationUs
        val end = clip.trimEndUs.coerceAtMost(sourceUs).coerceAtLeast(minOf(sourceUs, Clip.MIN_DURATION_US))
        val start = clip.trimStartUs.coerceIn(0, (end - Clip.MIN_DURATION_US).coerceAtLeast(0))
        clip.copy(
            uri = replacement.uri,
            name = replacement.name,
            mimeType = replacement.mimeType,
            sourceDurationUs = sourceUs,
            width = replacement.width,
            height = replacement.height,
            hasAudio = replacement.hasAudio,
            frameRate = replacement.frameRate,
            trimStartUs = start,
            trimEndUs = end,
            // The replacement is ordinary footage, whatever the lost file was.
            reversedFrom = null,
        )
    },
    // What was said in the lost file says nothing about its replacement.
    transcripts = transcripts - oldUri,
).normalized()

/** Points audio that used [oldUri] at a new file of length [sourceDurationUs]. */
fun Project.relinkAudio(oldUri: String, newUri: String, sourceDurationUs: Long, name: String? = null): Project = copy(
    transcripts = transcripts - oldUri,
    audio = audio.map { clip ->
        if (clip.uri != oldUri) return@map clip
        val end = clip.trimEndUs.coerceAtMost(sourceDurationUs).coerceAtLeast(minOf(sourceDurationUs, AudioClip.MIN_DURATION_US))
        val start = clip.trimStartUs.coerceIn(0, (end - AudioClip.MIN_DURATION_US).coerceAtLeast(0))
        clip.copy(
            uri = newUri,
            name = if (clip.kind == AudioKind.MUSIC && name != null) name else clip.name,
            sourceDurationUs = sourceDurationUs,
            trimStartUs = start,
            trimEndUs = end,
        )
    },
)

/** Points picture layers that used [oldUri] at a new image. */
fun Project.relinkImageLayer(oldUri: String, newUri: String, width: Int, height: Int): Project = copy(
    overlays = overlays.map { overlay ->
        val image = overlay.content as? OverlayContent.Image
        if (image?.uri == oldUri) overlay.copy(content = image.copy(uri = newUri, width = width, height = height)) else overlay
    },
)

/** Drops everything that reads one of [uris]. */
fun Project.withoutMedia(uris: Set<String>): Project = copy(
    clips = clips.filterNot { it.uri in uris },
    overlays = overlays.filterNot { (it.content as? OverlayContent.Image)?.uri in uris },
    audio = audio.filterNot { it.uri in uris },
    transcripts = transcripts.filterKeys { it !in uris },
).normalized()

/** Rewrites every media location, for when a project's own folder is copied or moved. */
fun Project.remapMedia(transform: (String) -> String): Project = copy(
    clips = clips.map { it.copy(uri = transform(it.uri), reversedFrom = it.reversedFrom?.let { from -> from.copy(uri = transform(from.uri)) }) },
    overlays = overlays.map { overlay ->
        val image = overlay.content as? OverlayContent.Image
        if (image != null) overlay.copy(content = image.copy(uri = transform(image.uri))) else overlay
    },
    audio = audio.map { it.copy(uri = transform(it.uri)) },
    transcripts = transcripts.mapKeys { transform(it.key) },
)
