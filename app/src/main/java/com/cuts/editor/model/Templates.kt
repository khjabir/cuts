package com.cuts.editor.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlin.math.max
import kotlin.math.min

/**
 * Templates: an edit with the footage taken out.
 *
 * A template keeps how long each shot lasts, how it moves, its look, the way into it, and the
 * text over the top. It holds no pictures, no sound and no locations of files, so it is a few
 * kilobytes of text that can be sent anywhere. Filling one asks for as many clips as it has
 * shots.
 *
 * Template files come from strangers. Reading one never trusts a number in it: everything is
 * pulled into the range the editor itself allows, and anything it can't make sense of is a
 * refusal, not a crash.
 */

/** One shot of a template. Times that belong to the shot count from where the shot starts. */
@Serializable
data class TemplateSlot(
    /** How long the shot lasts on the timeline. */
    val durationUs: Long,
    /** How much footage that takes at the shot's speed. */
    val sourceUs: Long = durationUs,
    val speed: Float = 1f,
    /** Speed curve, in the shot's own footage time. */
    val speedCurve: List<SpeedPoint> = emptyList(),
    /** Keyframes, in timeline time since the shot started. */
    val keys: List<Keyframe> = emptyList(),
    val opacity: Float = 1f,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val filter: Filter = Filter.NONE,
    val filterStrength: Float = 1f,
    val adjust: Adjust = Adjust(),
    val transform: Transform = Transform(),
    val motion: Motion = Motion.NONE,
    val transitionIn: Transition = Transition.NONE,
    val transitionUs: Long = Clip.DEFAULT_TRANSITION_US,
)

@Serializable
data class Template(
    val kind: String = KIND,
    val format: Int = FORMAT,
    val name: String = "",
    /** One line saying what it is for. */
    val note: String = "",
    val ratio: AspectRatio = AspectRatio.R9_16,
    val background: Background = Background(),
    val slots: List<TemplateSlot> = emptyList(),
    /** Text and stickers. Pictures laid over the video are footage, and are left out. */
    val layers: List<Overlay> = emptyList(),
    val captionStyle: CaptionStyle = CaptionStyle(),
) {
    val durationUs: Long get() = slots.sumOf { it.durationUs }

    companion object {
        const val KIND = "cuts-template"
        const val FORMAT = 1
        const val MAX_SLOTS = 60
        const val MAX_LAYERS = 60
        const val MAX_NAME = 60
        const val MAX_TEXT = 300
    }
}

/** Why a file can't be used as a template, in words fit to show. */
class TemplateProblem(message: String) : Exception(message)

// ---------------------------------------------------------------------------------------------
// Making a template from a project

/** This project as a template: its shots, moves, looks and text, without its footage. */
fun Project.toTemplate(name: String = this.name, note: String = ""): Template = Template(
    name = name.trim().take(Template.MAX_NAME),
    note = note.trim().take(Template.MAX_TEXT),
    ratio = ratio,
    background = background,
    slots = clips.map { it.toSlot() },
    layers = overlays
        .filter { it.content !is OverlayContent.Image && it.startUs < durationUs }
        .map { it.copy(id = "") },
    captionStyle = captionStyle,
)

private fun Clip.toSlot(): TemplateSlot {
    val length = durationUs
    // Keyframes are carried in timeline time, so the slot can be filled by a photo or a video.
    // One that the trim has left outside the clip becomes one at the clip's edge.
    val slotKeys = if (keys.isEmpty()) emptyList() else {
        val inside = keys.mapNotNull { key -> localOfKey(key.atUs)?.let { key.copy(atUs = it) } }
        val firstInside = inside.firstOrNull()?.atUs ?: Long.MAX_VALUE
        val lastInside = inside.lastOrNull()?.atUs ?: Long.MIN_VALUE
        val head = keyTimeAt(0)
        val tail = keyTimeAt(length)
        val before = keys.lastOrNull { it.atUs < head }?.takeIf { firstInside > 0 }
            ?.let { poseAt(head).run { Keyframe(0, x, y, scale, rotation, opacity, it.ease) } }
        val after = keys.firstOrNull { it.atUs > tail }?.takeIf { lastInside < length }
            ?.let { poseAt(tail).run { Keyframe(length, x, y, scale, rotation, opacity, it.ease) } }
        (listOfNotNull(before) + inside + listOfNotNull(after)).distinctBy { it.atUs }.sortedBy { it.atUs }
    }
    return TemplateSlot(
        durationUs = length,
        sourceUs = if (isImage) length else trimEndUs - trimStartUs,
        speed = if (isImage) 1f else speed,
        speedCurve = if (hasSpeedCurve) speedCurve.map { it.copy(atUs = it.atUs - trimStartUs) } else emptyList(),
        keys = slotKeys,
        opacity = opacity,
        volume = volume,
        muted = muted,
        filter = filter,
        filterStrength = filterStrength,
        adjust = adjust,
        transform = transform,
        motion = motion,
        transitionIn = transitionIn,
        transitionUs = transitionUs,
    )
}

// ---------------------------------------------------------------------------------------------
// Filling a template

/**
 * A new project from this template and the [media] picked for it, one per shot, in order. Each
 * item is a freshly probed clip: the whole file, untouched.
 *
 * A photo lasts as long as its shot. A video is used from its start for as long as the shot
 * needs; one that is too short makes the shot shorter. Shots left without media are dropped, and
 * text that would then start after the end goes with them.
 */
fun Template.fill(id: String, name: String, media: List<Clip>, now: Long): Project {
    val clips = slots.zip(media).map { (slot, source) -> slot.filledWith(source) }
    val total = clips.sumOf { it.durationUs }
    val layers = layers
        .filter { it.startUs < total - Overlay.MIN_DURATION_US }
        .map { it.copy(id = newId(), durationUs = min(it.durationUs, total - it.startUs)) }
    return Project(
        id = id, name = name, createdAt = now, updatedAt = now,
        ratio = ratio, background = background, clips = clips, overlays = layers, captionStyle = captionStyle,
    ).normalized()
}

private fun TemplateSlot.filledWith(source: Clip): Clip {
    val look = source.copy(
        id = newId(),
        opacity = opacity,
        volume = volume,
        muted = muted,
        filter = filter,
        filterStrength = filterStrength,
        adjust = adjust,
        transform = transform,
        motion = motion,
        transitionIn = transitionIn,
        transitionUs = transitionUs,
    )
    if (source.isImage) {
        return look.copy(sourceDurationUs = durationUs, trimStartUs = 0, trimEndUs = durationUs, speed = 1f, speedCurve = emptyList(), keys = keys)
    }
    val end = min(sourceUs, source.sourceDurationUs).coerceAtLeast(1)
    val video = look.copy(trimStartUs = 0, trimEndUs = end, speed = speed, speedCurve = speedCurve)
    // The keyframes go back onto the footage: each at whatever moment of the file is on screen
    // at its time in the shot.
    return video.copy(keys = keys.map { it.copy(atUs = video.timing.sourceAt(it.atUs)) }.distinctBy { it.atUs })
}

// ---------------------------------------------------------------------------------------------
// Reading and writing

private fun Float.finiteOr(fallback: Float): Float = if (isNaN() || isInfinite()) fallback else this

private fun String.clean(max: Int): String = filter { it == '\n' || !it.isISOControl() }.trim().take(max)

private fun Keyframe.checked(maxUs: Long, layer: Boolean): Keyframe = Keyframe(
    atUs = atUs.coerceIn(0, maxUs),
    x = x.finiteOr(0f).coerceIn(if (layer) -1.3f else -2f, if (layer) 1.3f else 2f),
    y = y.finiteOr(0f).coerceIn(if (layer) -1.3f else -2f, if (layer) 1.3f else 2f),
    scale = scale.finiteOr(1f).coerceIn(0.1f, 8f),
    rotation = rotation.finiteOr(0f).coerceIn(-3600f, 3600f),
    opacity = opacity.finiteOr(1f).coerceIn(0f, 1f),
    ease = ease,
)

private fun List<Keyframe>.checked(maxUs: Long, layer: Boolean): List<Keyframe> =
    take(MAX_KEYS).map { it.checked(maxUs, layer) }.distinctBy { it.atUs }.sortedBy { it.atUs }

private fun TemplateSlot.checked(): TemplateSlot {
    val length = durationUs.coerceIn(Clip.MIN_DURATION_US, Clip.MAX_IMAGE_US)
    val footage = sourceUs.coerceIn(Clip.MIN_DURATION_US, 10 * 60_000_000L)
    return TemplateSlot(
        durationUs = length,
        sourceUs = footage,
        speed = speed.finiteOr(1f).coerceIn(Clip.MIN_SPEED, Clip.MAX_SPEED),
        speedCurve = speedCurve.take(MAX_SPEED_POINTS)
            .map { SpeedPoint(it.atUs.coerceIn(0, footage), it.speed.finiteOr(1f).coerceIn(Clip.MIN_SPEED, Clip.MAX_SPEED)) }
            .distinctBy { it.atUs }.sortedBy { it.atUs },
        keys = keys.checked(length, layer = false),
        opacity = opacity.finiteOr(1f).coerceIn(0f, 1f),
        volume = volume.finiteOr(1f).coerceIn(0f, MAX_VOLUME),
        muted = muted,
        filter = filter,
        filterStrength = filterStrength.finiteOr(1f).coerceIn(0f, 1f),
        adjust = Adjust(
            adjust.brightness.finiteOr(0f).coerceIn(-1f, 1f), adjust.contrast.finiteOr(0f).coerceIn(-1f, 1f),
            adjust.saturation.finiteOr(0f).coerceIn(-1f, 1f), adjust.warmth.finiteOr(0f).coerceIn(-1f, 1f),
            adjust.tint.finiteOr(0f).coerceIn(-1f, 1f), adjust.fade.finiteOr(0f).coerceIn(0f, 1f),
        ),
        transform = Transform(
            mode = transform.mode,
            scale = transform.scale.finiteOr(1f).coerceIn(0.1f, 8f),
            x = transform.x.finiteOr(0f).coerceIn(-2f, 2f),
            y = transform.y.finiteOr(0f).coerceIn(-2f, 2f),
            rotation = transform.rotation.finiteOr(0f).coerceIn(-3600f, 3600f),
            flipH = transform.flipH,
            flipV = transform.flipV,
        ),
        motion = motion,
        transitionIn = transitionIn,
        transitionUs = transitionUs.coerceIn(100_000L, 2_000_000L),
    )
}

private fun Overlay.checkedLayer(totalUs: Long): Overlay? {
    val content = when (val c = content) {
        is OverlayContent.Text -> c.copy(text = c.text.clean(Template.MAX_TEXT), size = c.size.finiteOr(0.075f).coerceIn(0.02f, 0.4f))
            .takeIf { it.text.isNotBlank() }
        is OverlayContent.Emoji -> c.copy(emoji = c.emoji.clean(16)).takeIf { it.emoji.isNotBlank() }
        // A picture is a file on somebody else's phone. Never followed.
        is OverlayContent.Image -> null
    } ?: return null
    val start = startUs.coerceIn(0, max(0, totalUs - Overlay.MIN_DURATION_US))
    val length = durationUs.coerceIn(Overlay.MIN_DURATION_US, max(Overlay.MIN_DURATION_US, totalUs - start))
    return Overlay(
        id = "",
        startUs = start,
        durationUs = length,
        lane = 0,
        x = x.finiteOr(0f).coerceIn(-1.3f, 1.3f),
        y = y.finiteOr(0f).coerceIn(-1.3f, 1.3f),
        scale = scale.finiteOr(1f).coerceIn(0.1f, 8f),
        rotation = rotation.finiteOr(0f).coerceIn(-3600f, 3600f),
        opacity = opacity.finiteOr(1f).coerceIn(0f, 1f),
        animIn = animIn,
        animOut = animOut,
        loop = loop,
        content = content,
        keys = keys.checked(length, layer = true),
    )
}

/**
 * This template with every value pulled into the range the editor allows, or a
 * [TemplateProblem] saying why it can't be used at all.
 */
fun Template.checked(): Template {
    if (kind != Template.KIND) throw TemplateProblem("This isn't a Cuts template")
    if (format > Template.FORMAT) throw TemplateProblem("This template was made with a newer version of Cuts")
    if (format < 1) throw TemplateProblem("This isn't a Cuts template")
    if (slots.isEmpty()) throw TemplateProblem("This template has no shots in it")
    if (slots.size > Template.MAX_SLOTS) throw TemplateProblem("This template has more shots than Cuts can open")
    val shots = slots.map { it.checked() }
    val total = shots.sumOf { it.durationUs }
    // Layers are put back on lanes here; the lanes in the file are not believed.
    val placed = ArrayList<Overlay>()
    for (layer in layers.take(Template.MAX_LAYERS).mapNotNull { it.checkedLayer(total) }.sortedBy { it.startUs }) {
        val lane = (0 until MAX_OVERLAY_LANES).firstOrNull { l -> placed.none { it.lane == l && it.startUs < layer.endUs && layer.startUs < it.endUs } }
            ?: continue
        placed += layer.copy(lane = lane)
    }
    val style = captionStyle
    return Template(
        name = name.clean(Template.MAX_NAME).ifBlank { "Template" },
        note = note.clean(Template.MAX_TEXT),
        ratio = ratio,
        background = background,
        slots = shots.mapIndexed { i, slot -> if (i == 0) slot.copy(transitionIn = Transition.NONE) else slot },
        layers = placed,
        captionStyle = style.copy(maxWords = style.maxWords.coerceIn(CaptionStyle.MIN_WORDS, CaptionStyle.MAX_WORDS)),
    )
}

object TemplateFiles {
    const val EXTENSION = "cutstemplate"
    const val MIME = "application/vnd.cuts.template+json"

    /** Far more than any real template needs, and small enough to read whole without a thought. */
    const val MAX_BYTES = 512 * 1024

    private val json = Json {
        ignoreUnknownKeys = true
        // An effect this version doesn't know becomes "none" instead of making the file unreadable.
        coerceInputValues = true
        encodeDefaults = true
    }

    fun encode(template: Template): String = json.encodeToString(Template.serializer(), template)

    /** The template in [text], checked. Throws [TemplateProblem] with a reason fit to show. */
    fun decode(text: String): Template {
        if (text.length > MAX_BYTES) throw TemplateProblem("This file is too big to be a template")
        val parsed = try {
            // The file has to say what it is. Any other JSON that happens to fit is not a template.
            val tree = json.parseToJsonElement(text) as? JsonObject
            val kind = (tree?.get("kind") as? JsonPrimitive)?.takeIf { it.isString }?.content
            if (tree == null || kind != Template.KIND) throw TemplateProblem("This isn't a Cuts template")
            json.decodeFromJsonElement(Template.serializer(), tree)
        } catch (e: TemplateProblem) {
            throw e
        } catch (e: Exception) {
            throw TemplateProblem("This isn't a Cuts template")
        }
        return parsed.checked()
    }

    /** A file name for a template called [name]. */
    fun fileName(name: String): String {
        val safe = name.map { if (it.isLetterOrDigit() || it == ' ' || it == '-' || it == '_') it else ' ' }
            .joinToString("").trim().replace(Regex("\\s+"), " ").take(40).ifBlank { "Template" }
        return "$safe.$EXTENSION"
    }
}
