package com.cuts.editor.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The whole editing document. Everything here is immutable and serializable, which gives us
 * undo/redo (a stack of snapshots), autosave (encode to JSON) and a single source of truth that
 * both the preview player and the exporter are derived from.
 *
 * All times are microseconds, matching Media3.
 */
@Serializable
data class Project(
    val id: String,
    val name: String,
    val createdAt: Long,
    val updatedAt: Long,
    val ratio: AspectRatio = AspectRatio.R9_16,
    val background: Background = Background(),
    /** The main track. Clips are magnetic: they always sit end to end with no gaps. */
    val clips: List<Clip> = emptyList(),
    /** Text, stickers and picture-in-picture images, positioned freely in time. */
    val overlays: List<Overlay> = emptyList(),
    /** Music, voice-overs and extracted audio, positioned freely in time. */
    val audio: List<AudioClip> = emptyList(),
    /** Timeline moment chosen as the cover picture; null means the first frame. */
    val coverUs: Long? = null,
    /** What was said in each source file, keyed by the file. See Captions.kt. */
    val transcripts: Map<String, Transcript> = emptyMap(),
    /** Captions typed by hand or read from a subtitle file, timed against the timeline. */
    val freeCaptions: List<FreeCaption> = emptyList(),
    val captionStyle: CaptionStyle = CaptionStyle(),
    val schemaVersion: Int = 1,
)

@Serializable
enum class AspectRatio(val w: Int, val h: Int, val label: String, val hint: String) {
    R9_16(9, 16, "9:16", "Reels, Shorts"),
    R4_5(4, 5, "4:5", "Feed post"),
    R1_1(1, 1, "1:1", "Square"),
    R16_9(16, 9, "16:9", "YouTube"),
    R3_4(3, 4, "3:4", "Portrait"),
    R4_3(4, 3, "4:3", "Classic");

    val value: Float get() = w.toFloat() / h

    /** Pixel size whose shorter side is [shortSide]; both sides are even, as encoders require. */
    fun sizeFor(shortSide: Int): PixelSize {
        val short = shortSide.even()
        return if (w <= h) PixelSize(short, (short.toLong() * h / w).toInt().even())
        else PixelSize((short.toLong() * w / h).toInt().even(), short)
    }

    companion object {
        /** Picks the canvas that wastes the least space for media of the given size. */
        fun closestTo(width: Int, height: Int): AspectRatio {
            if (width <= 0 || height <= 0) return R9_16
            val target = width.toFloat() / height
            return listOf(R9_16, R4_5, R1_1, R16_9).minBy { kotlin.math.abs(kotlin.math.ln(it.value / target)) }
        }
    }
}

@Serializable
data class PixelSize(val width: Int, val height: Int) {
    val aspect: Float get() = width.toFloat() / height
}

internal fun Int.even(): Int = if (this % 2 == 0) this else this - 1

@Serializable
data class Background(
    /** ARGB colour shown behind clips that do not fill the canvas. */
    val color: Int = 0xFF000000.toInt(),
    /** Show a blurred copy of the clip behind itself instead of the flat colour. */
    val blur: Boolean = false,
)

@Serializable
enum class MediaKind { VIDEO, IMAGE }

/**
 * The original behind a reversed clip: the file, and the stretch of it that was written out
 * backwards. Kept so that reversing a second time goes back to the original instead of
 * compressing the footage again.
 */
@Serializable
data class ReversedFrom(
    val uri: String,
    val name: String = "",
    val mimeType: String = "",
    val sourceDurationUs: Long,
    val trimStartUs: Long,
    val trimEndUs: Long,
    val hasAudio: Boolean = false,
)

@Serializable
data class Clip(
    val id: String,
    val uri: String,
    val kind: MediaKind,
    val name: String = "",
    /** MIME type reported by the system picker; needed to load stills reliably. */
    val mimeType: String = "",
    /** Full length of the source file. For images this is the chosen display length. */
    val sourceDurationUs: Long,
    /** Display size of the source, with any rotation metadata already applied. */
    val width: Int,
    val height: Int,
    val hasAudio: Boolean = false,
    /** Frame rate of the source, used to pick a sensible export rate. */
    val frameRate: Int = 30,
    /** Trim window, in source time. */
    val trimStartUs: Long = 0,
    val trimEndUs: Long,
    val speed: Float = 1f,
    val keepPitch: Boolean = true,
    val volume: Float = 1f,
    val muted: Boolean = false,
    val audioFadeInUs: Long = 0,
    val audioFadeOutUs: Long = 0,
    val filter: Filter = Filter.NONE,
    val filterStrength: Float = 1f,
    val adjust: Adjust = Adjust(),
    val transform: Transform = Transform(),
    val motion: Motion = Motion.NONE,
    /** Transition played over the cut between the previous clip and this one. */
    val transitionIn: Transition = Transition.NONE,
    val transitionUs: Long = DEFAULT_TRANSITION_US,
    /** Set when [uri] is a backwards copy made by the app: where the footage came from. */
    val reversedFrom: ReversedFrom? = null,
    /** How see-through the clip is over the background, when it has no keyframes. */
    val opacity: Float = 1f,
    /** Position, size, turn and opacity over time. See Motion.kt for what their times mean. */
    val keys: List<Keyframe> = emptyList(),
    /** Volume over time, as points in source time. Empty means [volume] throughout. */
    val volumeKeys: List<VolumeKey> = emptyList(),
    /** Speed over time, as points in source time. Empty means [speed] throughout. */
    val speedCurve: List<SpeedPoint> = emptyList(),
) {
    /**
     * How the footage maps onto the timeline. Worked out once per clip value: a clip is never
     * changed in place, so this can't go stale.
     */
    val timing: ClipTiming by lazy(LazyThreadSafetyMode.PUBLICATION) {
        ClipTiming.of(trimStartUs, trimEndUs, speed, if (kind == MediaKind.IMAGE) emptyList() else speedCurve)
    }

    /** Length on the timeline after trimming and speed. */
    val durationUs: Long
        get() = if (speedCurve.isEmpty() || kind == MediaKind.IMAGE) ((trimEndUs - trimStartUs) / speed.toDouble()).toLong() else timing.durationUs

    val isImage: Boolean get() = kind == MediaKind.IMAGE

    /** Audible gain after mute is taken into account. */
    val effectiveVolume: Float get() = if (muted || !hasAudio) 0f else volume

    companion object {
        const val DEFAULT_TRANSITION_US = 500_000L
        const val DEFAULT_IMAGE_US = 3_000_000L
        const val DEFAULT_FREEZE_US = 2_000_000L
        const val MAX_IMAGE_US = 120_000_000L
        const val MIN_DURATION_US = 100_000L
        const val MIN_SPEED = 0.25f
        const val MAX_SPEED = 4f
    }
}

@Serializable
enum class FitMode { FIT, FILL }

@Serializable
data class Transform(
    val mode: FitMode = FitMode.FIT,
    /** Extra zoom on top of the fit/fill scale. */
    val scale: Float = 1f,
    /** Offset of the clip centre in canvas NDC units: -1..1, y pointing up. */
    val x: Float = 0f,
    val y: Float = 0f,
    /** Counter-clockwise rotation in degrees. */
    val rotation: Float = 0f,
    val flipH: Boolean = false,
    val flipV: Boolean = false,
) {
    /** True when the clip is only zoomed, which is what the blurred background supports. */
    val isCentred: Boolean get() = x == 0f && y == 0f && rotation == 0f && !flipH && !flipV
}

/** Colour adjustments; every value is -1..1 with 0 meaning "unchanged". */
@Serializable
data class Adjust(
    val brightness: Float = 0f,
    val contrast: Float = 0f,
    val saturation: Float = 0f,
    val warmth: Float = 0f,
    val tint: Float = 0f,
    val fade: Float = 0f,
) {
    val isNeutral: Boolean
        get() = brightness == 0f && contrast == 0f && saturation == 0f && warmth == 0f && tint == 0f && fade == 0f
}

@Serializable
enum class Filter(val label: String) {
    NONE("Original"),
    VIVID("Vivid"),
    WARM("Golden"),
    COOL("Arctic"),
    FILM("Film"),
    FADED("Faded"),
    MONO("Mono"),
    NOIR("Noir"),
    SEPIA("Sepia"),
    TEAL_ORANGE("Blockbuster"),
    ROSE("Rosé"),
    MATTE("Matte"),
}

/** Slow built-in movement on a clip. Mostly used to bring still photos to life. */
@Serializable
enum class Motion(val label: String) {
    NONE("None"),
    ZOOM_IN("Zoom in"),
    ZOOM_OUT("Zoom out"),
    PAN_LEFT("Pan left"),
    PAN_RIGHT("Pan right"),
    PAN_UP("Pan up"),
}

@Serializable
enum class Transition(val label: String) {
    NONE("None"),
    DIP_BLACK("Fade"),
    DIP_WHITE("Flash"),
    ZOOM("Zoom"),
    SLIDE("Slide"),
    SPIN("Spin"),
}

// ---------------------------------------------------------------------------------------------
// Overlays

@Serializable
data class Overlay(
    val id: String,
    val startUs: Long,
    val durationUs: Long,
    /** Row in the timeline. Overlays on the same lane never overlap in time. */
    val lane: Int = 0,
    /** Centre position in canvas NDC units: -1..1, y pointing up. */
    val x: Float = 0f,
    val y: Float = 0f,
    val scale: Float = 1f,
    /** Counter-clockwise rotation in degrees. */
    val rotation: Float = 0f,
    val opacity: Float = 1f,
    val animIn: OverlayAnim = OverlayAnim.NONE,
    val animOut: OverlayAnim = OverlayAnim.NONE,
    /** Movement that repeats for as long as the layer is showing. */
    val loop: OverlayLoop = OverlayLoop.NONE,
    val content: OverlayContent,
    /** Position, size, turn and opacity over time, counted from when the layer appears. */
    val keys: List<Keyframe> = emptyList(),
) {
    val endUs: Long get() = startUs + durationUs

    companion object {
        const val DEFAULT_DURATION_US = 3_000_000L
        const val MIN_DURATION_US = 200_000L
        const val ANIM_US = 350_000L
    }
}

@Serializable
sealed class OverlayContent {
    @Serializable
    @SerialName("text")
    data class Text(
        val text: String,
        val font: FontChoice = FontChoice.SANS_BOLD,
        val color: Int = 0xFFFFFFFF.toInt(),
        val style: TextLook = TextLook.SHADOW,
        /** Colour of the outline or the box, depending on [style]. */
        val accent: Int = 0xFF000000.toInt(),
        val align: TextAlign = TextAlign.CENTER,
        /** Text height as a fraction of the canvas' shorter side. */
        val size: Float = 0.075f,
        val allCaps: Boolean = false,
        /** Whether the text arrives whole, a word at a time, or as if typed. */
        val reveal: TextReveal = TextReveal.ALL,
    ) : OverlayContent() {
        /** The text as drawn. */
        val shown: String get() = if (allCaps) text.uppercase() else text
    }

    @Serializable
    @SerialName("emoji")
    data class Emoji(val emoji: String) : OverlayContent()

    @Serializable
    @SerialName("image")
    data class Image(val uri: String, val width: Int, val height: Int) : OverlayContent()
}

@Serializable
enum class FontChoice(val label: String) {
    SANS_BOLD("Bold"),
    SANS("Clean"),
    CONDENSED("Tall"),
    SERIF("Serif"),
    SERIF_ITALIC("Editorial"),
    MONO("Mono"),
    LIGHT("Light"),
    CASUAL("Marker"),
    CURSIVE("Script"),

    // Fonts that ship with the app, so they look the same on every phone. The two rounded ones
    // also cover Devanagari, Tamil, Telugu, Malayalam, Kannada, Bengali, Gujarati and Gurmukhi.
    ROUNDED("Rounded"),
    ROUNDED_HEAVY("Chunky"),
    POSTER("Poster"),
}

@Serializable
enum class TextReveal(val label: String) {
    ALL("All at once"),
    WORDS("Word by word"),
    LETTERS("Typed"),
}

/** A text look the person has kept to use again. Everything about a text but its words and place. */
@Serializable
data class SavedTextStyle(
    val font: FontChoice = FontChoice.SANS_BOLD,
    val color: Int = 0xFFFFFFFF.toInt(),
    val style: TextLook = TextLook.SHADOW,
    val accent: Int = 0xFF000000.toInt(),
    val align: TextAlign = TextAlign.CENTER,
    val size: Float = 0.075f,
    val allCaps: Boolean = false,
    val reveal: TextReveal = TextReveal.ALL,
    val animIn: OverlayAnim = OverlayAnim.NONE,
    val animOut: OverlayAnim = OverlayAnim.NONE,
    val loop: OverlayLoop = OverlayLoop.NONE,
) {
    companion object {
        const val MAX_SAVED = 12
    }
}

/** The look of a text layer, without its words. Null for layers that aren't text. */
fun Overlay.textStyle(): SavedTextStyle? = (content as? OverlayContent.Text)?.let {
    SavedTextStyle(it.font, it.color, it.style, it.accent, it.align, it.size, it.allCaps, it.reveal, animIn, animOut, loop)
}

fun Overlay.withTextStyle(saved: SavedTextStyle): Overlay {
    val text = content as? OverlayContent.Text ?: return this
    return copy(
        animIn = saved.animIn, animOut = saved.animOut, loop = saved.loop,
        content = text.copy(
            font = saved.font, color = saved.color, style = saved.style, accent = saved.accent, align = saved.align,
            size = saved.size, allCaps = saved.allCaps, reveal = saved.reveal,
        ),
    )
}

@Serializable
enum class TextLook(val label: String) {
    PLAIN("Plain"),
    SHADOW("Shadow"),
    OUTLINE("Outline"),
    BOX("Box"),
    HIGHLIGHT("Label"),
}

@Serializable
enum class TextAlign { LEFT, CENTER, RIGHT }

@Serializable
enum class OverlayAnim(val label: String) {
    NONE("None"),
    FADE("Fade"),
    POP("Pop"),
    SLIDE_UP("Rise"),
    SLIDE_DOWN("Drop"),
    ZOOM("Zoom"),
    SLIDE_LEFT("From left"),
    SLIDE_RIGHT("From right"),
    SPIN("Spin"),
    BOUNCE("Bounce"),
}

@Serializable
enum class OverlayLoop(val label: String) {
    NONE("Still"),
    PULSE("Pulse"),
    FLOAT("Float"),
    WIGGLE("Wiggle"),
    BLINK("Blink"),
}

// ---------------------------------------------------------------------------------------------
// Audio

@Serializable
enum class AudioKind { MUSIC, VOICE, EXTRACTED }

@Serializable
data class AudioClip(
    val id: String,
    val uri: String,
    val name: String,
    val kind: AudioKind = AudioKind.MUSIC,
    val sourceDurationUs: Long,
    val trimStartUs: Long = 0,
    val trimEndUs: Long,
    /** Position on the timeline. */
    val startUs: Long,
    val lane: Int = 0,
    val volume: Float = 1f,
    val fadeInUs: Long = 0,
    val fadeOutUs: Long = 0,
    /** Beat markers, as times in the source file, so they stay put when the clip is moved or trimmed. */
    val beats: List<Long> = emptyList(),
    /** Volume over time, as points in source time. Empty means [volume] throughout. */
    val volumeKeys: List<VolumeKey> = emptyList(),
) {
    val durationUs: Long get() = trimEndUs - trimStartUs
    val endUs: Long get() = startUs + durationUs

    /** Where the beats inside the trimmed part fall on the timeline. */
    fun beatsOnTimeline(): List<Long> = beats.filter { it in trimStartUs..trimEndUs }.map { startUs + (it - trimStartUs) }

    companion object {
        const val MIN_DURATION_US = 200_000L
    }
}
