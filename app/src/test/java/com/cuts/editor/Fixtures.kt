package com.cuts.editor

import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.Clip
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Project

const val SECOND = 1_000_000L

fun video(id: String, seconds: Int, width: Int = 1080, height: Int = 1920, audio: Boolean = true) = Clip(
    id = id,
    uri = "content://media/$id",
    kind = MediaKind.VIDEO,
    sourceDurationUs = seconds * SECOND,
    width = width,
    height = height,
    hasAudio = audio,
    trimEndUs = seconds * SECOND,
)

fun photo(id: String, seconds: Int = 3) = Clip(
    id = id,
    uri = "content://media/$id",
    kind = MediaKind.IMAGE,
    mimeType = "image/jpeg",
    sourceDurationUs = seconds * SECOND,
    width = 4000,
    height = 3000,
    trimEndUs = seconds * SECOND,
)

fun music(id: String, seconds: Int, startSeconds: Int = 0) = AudioClip(
    id = id,
    uri = "content://audio/$id",
    name = id,
    sourceDurationUs = seconds * SECOND,
    trimEndUs = seconds * SECOND,
    startUs = startSeconds * SECOND,
)

fun project(vararg clips: Clip) = Project(id = "p", name = "Test", createdAt = 0, updatedAt = 0, clips = clips.toList())
