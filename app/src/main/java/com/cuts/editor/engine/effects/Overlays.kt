@file:OptIn(UnstableApi::class)

package com.cuts.editor.engine.effects

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.fonts.Font
import android.graphics.fonts.FontFamily
import android.text.Layout
import android.text.SpannableString
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.text.style.ForegroundColorSpan
import android.util.LruCache
import android.util.Pair
import androidx.annotation.OptIn
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import androidx.media3.common.OverlaySettings
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BitmapOverlay
import com.cuts.editor.engine.LiveRender
import com.cuts.editor.engine.overlayPoseAt
import com.cuts.editor.engine.revealEnd
import com.cuts.editor.engine.revealUnits
import com.cuts.editor.engine.revealedUnits
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.CaptionHighlight
import com.cuts.editor.model.CaptionStyle
import com.cuts.editor.model.Cue
import com.cuts.editor.model.FontChoice
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.PixelSize
import com.cuts.editor.model.TextAlign
import com.cuts.editor.model.TextLook
import com.cuts.editor.model.TextReveal
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Overlays are drawn once into a bitmap at this reference resolution (the canvas' shorter side)
 * and scaled on the GPU to whatever the preview or export resolution is. That keeps text layout
 * identical between the 720p preview and a 4K export.
 */
const val OVERLAY_REFERENCE_SIDE = 1080

/** Renders and caches overlay bitmaps. Safe to call from any thread. */
class OverlayBitmaps(private val context: Context) {

    private val cache = object : LruCache<Any, Bitmap>(CACHE_BYTES) {
        override fun sizeOf(key: Any, value: Bitmap): Int = value.allocationByteCount
    }

    /** Lets go of rendered text, stickers and pictures; each is drawn again when next needed. */
    fun trim() = cache.evictAll()

    /**
     * [shownUnits] is for text that arrives a piece at a time: how many of its words or letters
     * are showing. The picture keeps its full size whatever the number, so nothing jumps about
     * as the rest arrives.
     */
    fun bitmapFor(content: OverlayContent, ratio: AspectRatio, shownUnits: Int = Int.MAX_VALUE): Bitmap {
        // Text wraps against the canvas width, so its bitmap depends on the ratio too.
        val text = content as? OverlayContent.Text
        val end = if (text == null || text.reveal == TextReveal.ALL) Int.MAX_VALUE else revealEnd(text.shown, text.reveal, shownUnits)
        val key: Any = when {
            text == null -> content
            end >= text.shown.length -> content to ratio
            else -> Triple(content, ratio, end)
        }
        cache.get(key)?.let { return it }
        val bitmap = try {
            when (content) {
                is OverlayContent.Text -> renderText(content, ratio, end)
                is OverlayContent.Emoji -> renderEmoji(content.emoji)
                is OverlayContent.Image -> decodeImage(content)
            }
        } catch (e: Exception) {
            EMPTY
        }
        if (bitmap !== EMPTY) cache.put(key, bitmap)
        return bitmap
    }

    /** Size of the overlay at scale 1, in reference pixels. Used for hit-testing and handles. */
    fun sizeOf(content: OverlayContent, ratio: AspectRatio): PixelSize =
        bitmapFor(content, ratio).let { PixelSize(it.width, it.height) }

    private fun renderText(spec: OverlayContent.Text, ratio: AspectRatio, visibleEnd: Int = Int.MAX_VALUE): Bitmap {
        val reference = ratio.sizeFor(OVERLAY_REFERENCE_SIDE)
        val textPx = (spec.size * OVERLAY_REFERENCE_SIDE).coerceIn(14f, 420f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = textPx
            color = spec.color
            typeface = typefaceFor(spec.font)
            if (spec.font == FontChoice.CONDENSED) letterSpacing = 0.02f
        }
        val plain = spec.shown.ifBlank { " " }
        // Text still to arrive is laid out with the rest and drawn in nothing, so that what has
        // arrived is already exactly where it will end up.
        val raw: CharSequence = if (visibleEnd >= plain.length) plain else SpannableString(plain).apply {
            setSpan(Unseen(), max(0, visibleEnd), plain.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        val maxWidth = (reference.width * 0.88f).toInt()
        val wanted = plain.lines().maxOf { ceil(Layout.getDesiredWidth(it, paint)).toInt() }
        val width = min(max(wanted, 1), maxWidth)
        val layout = StaticLayout.Builder.obtain(raw, 0, raw.length, paint, width)
            .setAlignment(
                when (spec.align) {
                    TextAlign.LEFT -> Layout.Alignment.ALIGN_NORMAL
                    TextAlign.CENTER -> Layout.Alignment.ALIGN_CENTER
                    TextAlign.RIGHT -> Layout.Alignment.ALIGN_OPPOSITE
                },
            )
            .setIncludePad(true)
            .setLineSpacing(0f, 1.04f)
            .build()

        // Margin so strokes, shadows and boxes aren't clipped by the bitmap edge.
        val pad = ceil(textPx * 0.5f).toInt()
        val bitmap = createBitmap(layout.width + pad * 2, layout.height + pad * 2)
        val canvas = Canvas(bitmap)
        canvas.translate(pad.toFloat(), pad.toFloat())

        when (spec.style) {
            TextLook.PLAIN -> Unit
            TextLook.SHADOW -> paint.setShadowLayer(textPx * 0.14f, 0f, textPx * 0.05f, 0xB3000000.toInt())
            TextLook.BOX -> {
                val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.accent }
                val inset = textPx * 0.32f
                canvas.drawRoundRect(
                    RectF(-inset, -inset * 0.5f, layout.width + inset, layout.height + inset * 0.5f),
                    textPx * 0.28f, textPx * 0.28f, box,
                )
            }
            TextLook.HIGHLIGHT -> {
                val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = spec.accent }
                val inset = textPx * 0.22f
                for (line in 0 until layout.lineCount) {
                    if (layout.getLineWidth(line) <= 0f) continue
                    canvas.drawRoundRect(
                        RectF(
                            layout.getLineLeft(line) - inset,
                            layout.getLineTop(line).toFloat(),
                            layout.getLineRight(line) + inset,
                            layout.getLineBottom(line).toFloat(),
                        ),
                        textPx * 0.18f, textPx * 0.18f, box,
                    )
                }
            }
            TextLook.OUTLINE -> {
                paint.style = Paint.Style.STROKE
                paint.strokeJoin = Paint.Join.ROUND
                paint.strokeWidth = textPx * 0.16f
                paint.color = spec.accent
                layout.draw(canvas)
                paint.style = Paint.Style.FILL
                paint.color = spec.color
            }
        }
        layout.draw(canvas)
        return bitmap
    }

    /**
     * A caption as a picture, with one word picked out if [activeWord] is not negative. Each
     * caption has as many pictures as it has words, plus one; they are small and are made the
     * first time they are needed.
     */
    fun captionBitmap(cue: Cue, activeWord: Int, style: CaptionStyle, ratio: AspectRatio): Bitmap {
        val lit = if (style.highlight == CaptionHighlight.NONE) -1 else activeWord
        val second = if (style.secondLine) cue.second else ""
        val key = CaptionKey(cue.text, second, lit, style, ratio)
        cache.get(key)?.let { return it }
        val bitmap = try {
            renderCaption(cue, second, lit, style, ratio)
        } catch (e: Exception) {
            EMPTY
        }
        if (bitmap !== EMPTY) cache.put(key, bitmap)
        return bitmap
    }

    private val ROUNDED_FILES = listOf(
        "Baloo2.ttf", "BalooThambi2.ttf", "BalooTammudu2.ttf", "BalooChettan2.ttf",
        "BalooTamma2.ttf", "BalooDa2.ttf", "BalooBhai2.ttf", "BalooPaaji2.ttf",
    )

    private val SECOND_LINE_SCALE = 0.68f

    private data class CaptionKey(val text: String, val second: String, val word: Int, val style: CaptionStyle, val ratio: AspectRatio)

    private fun renderCaption(cue: Cue, second: String, activeWord: Int, style: CaptionStyle, ratio: AspectRatio): Bitmap {
        val reference = ratio.sizeFor(OVERLAY_REFERENCE_SIDE)
        val textPx = (style.size * OVERLAY_REFERENCE_SIDE).coerceIn(14f, 300f)
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG or Paint.SUBPIXEL_TEXT_FLAG).apply {
            textSize = textPx
            color = style.color
            typeface = typefaceFor(style.font)
        }
        // Built from the words, so the position of each in the string is known exactly.
        val words = cue.words.map { if (style.allCaps) it.text.uppercase() else it.text }
        val text = SpannableStringBuilder()
        var activeStart = -1
        var activeEnd = -1
        words.forEachIndexed { i, word ->
            if (i > 0) text.append(' ')
            if (i == activeWord) activeStart = text.length
            text.append(word)
            if (i == activeWord) activeEnd = text.length
        }
        if (text.isEmpty()) text.append(if (style.allCaps) cue.text.uppercase() else cue.text)
        if (activeStart >= 0 && style.highlight == CaptionHighlight.COLOR) {
            text.setSpan(ForegroundColorSpan(style.highlightColor), activeStart, activeEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        val maxWidth = (reference.width * 0.84f).toInt()
        val wanted = ceil(Layout.getDesiredWidth(text, paint)).toInt()
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, min(max(wanted, 1), maxWidth))
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(true)
            .setLineSpacing(0f, 1.06f)
            .build()

        // The second line: smaller, under the first, in the same look but never highlighted.
        val underPaint = TextPaint(paint).apply { textSize = textPx * SECOND_LINE_SCALE }
        val under = second.trim().takeIf { it.isNotEmpty() }?.let { line ->
            val shown = if (style.allCaps) line.uppercase() else line
            StaticLayout.Builder.obtain(shown, 0, shown.length, underPaint, min(max(ceil(Layout.getDesiredWidth(shown, underPaint)).toInt(), 1), maxWidth))
                .setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(true).setLineSpacing(0f, 1.04f).build()
        }
        val gap = if (under != null) ceil(textPx * 0.16f).toInt() else 0
        val contentWidth = max(layout.width, under?.width ?: 0)
        val mainLeft = (contentWidth - layout.width) / 2f

        val pad = ceil(textPx * 0.6f).toInt()
        val bitmap = createBitmap(contentWidth + pad * 2, layout.height + gap + (under?.height ?: 0) + pad * 2)
        val canvas = Canvas(bitmap)
        canvas.translate(pad + mainLeft, pad.toFloat())

        when (style.look) {
            TextLook.PLAIN, TextLook.OUTLINE -> Unit
            TextLook.SHADOW -> paint.setShadowLayer(textPx * 0.14f, 0f, textPx * 0.05f, 0xB3000000.toInt())
            TextLook.BOX -> {
                val inset = textPx * 0.32f
                canvas.drawRoundRect(
                    RectF(-inset, -inset * 0.5f, layout.width + inset, layout.height + inset * 0.5f),
                    textPx * 0.28f, textPx * 0.28f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.accent },
                )
            }
            TextLook.HIGHLIGHT -> {
                val box = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.accent }
                val inset = textPx * 0.22f
                for (line in 0 until layout.lineCount) {
                    if (layout.getLineWidth(line) <= 0f) continue
                    canvas.drawRoundRect(
                        RectF(layout.getLineLeft(line) - inset, layout.getLineTop(line).toFloat(), layout.getLineRight(line) + inset, layout.getLineBottom(line).toFloat()),
                        textPx * 0.18f, textPx * 0.18f, box,
                    )
                }
            }
        }

        // The word being spoken, in a box of its own, under the lettering.
        if (activeStart >= 0 && style.highlight == CaptionHighlight.BOX) {
            val line = layout.getLineForOffset(activeStart)
            val left = layout.getPrimaryHorizontal(activeStart)
            val right = if (layout.getLineForOffset(activeEnd) == line) layout.getPrimaryHorizontal(activeEnd) else layout.getLineRight(line)
            val inset = textPx * 0.14f
            canvas.drawRoundRect(
                RectF(min(left, right) - inset, layout.getLineTop(line).toFloat(), max(left, right) + inset, layout.getLineBottom(line).toFloat()),
                textPx * 0.2f, textPx * 0.2f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.highlightColor },
            )
        }

        if (style.look == TextLook.OUTLINE) {
            // The outline is drawn first, in one colour, with the highlight span set aside so
            // that it doesn't tint the stroke.
            val plain = StaticLayout.Builder.obtain(text.toString(), 0, text.length, TextPaint(paint).apply {
                this.style = Paint.Style.STROKE
                strokeJoin = Paint.Join.ROUND
                strokeWidth = textPx * 0.16f
                color = style.accent
            }, layout.width).setAlignment(Layout.Alignment.ALIGN_CENTER).setIncludePad(true).setLineSpacing(0f, 1.06f).build()
            plain.draw(canvas)
        }
        layout.draw(canvas)

        if (under != null) {
            val size = underPaint.textSize
            canvas.translate((contentWidth - under.width) / 2f - mainLeft, (layout.height + gap).toFloat())
            when (style.look) {
                TextLook.PLAIN -> Unit
                TextLook.SHADOW -> underPaint.setShadowLayer(size * 0.14f, 0f, size * 0.05f, 0xB3000000.toInt())
                TextLook.BOX, TextLook.HIGHLIGHT -> {
                    val inset = size * 0.3f
                    canvas.drawRoundRect(
                        RectF(-inset, -inset * 0.3f, under.width + inset, under.height + inset * 0.3f),
                        size * 0.26f, size * 0.26f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = style.accent },
                    )
                }
                TextLook.OUTLINE -> {
                    underPaint.style = Paint.Style.STROKE
                    underPaint.strokeJoin = Paint.Join.ROUND
                    underPaint.strokeWidth = size * 0.16f
                    underPaint.color = style.accent
                    under.draw(canvas)
                    underPaint.style = Paint.Style.FILL
                    underPaint.color = style.color
                }
            }
            under.draw(canvas)
        }
        return bitmap
    }

    private fun renderEmoji(emoji: String): Bitmap {
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = EMOJI_PX }
        val width = ceil(paint.measureText(emoji)).toInt().coerceAtLeast(1)
        val metrics = paint.fontMetrics
        val height = ceil(metrics.descent - metrics.ascent).toInt().coerceAtLeast(1)
        val bitmap = createBitmap(width + 16, height + 16)
        Canvas(bitmap).drawText(emoji, 8f, 8f - metrics.ascent, paint)
        return bitmap
    }

    private fun decodeImage(spec: OverlayContent.Image): Bitmap {
        val source = ImageDecoder.createSource(context.contentResolver, spec.uri.toUri())
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            // Software bitmaps only: hardware ones can't be uploaded as a GL texture.
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > IMAGE_MAX_SIDE) {
                val k = IMAGE_MAX_SIDE.toFloat() / longest
                decoder.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
            }
        }
    }

    /** Draws nothing: no fill, no outline, no shadow. */
    private class Unseen : CharacterStyle() {
        override fun updateDrawState(paint: TextPaint) {
            paint.color = Color.TRANSPARENT
            paint.clearShadowLayer()
        }
    }

    private val bundled = HashMap<FontChoice, Typeface>()

    /**
     * A typeface made from the fonts in the app's assets: the first for Latin and Devanagari,
     * then one per script after it, so a line that mixes scripts stays in one family. Anything
     * none of them has (emoji, other scripts) falls through to the phone's own fonts.
     */
    private fun bundledTypeface(font: FontChoice, files: List<String>, weight: Int?): Typeface = synchronized(bundled) {
        bundled.getOrPut(font) {
            try {
                fun family(file: String): FontFamily {
                    val builder = Font.Builder(context.assets, "fonts/$file")
                    if (weight != null) builder.setFontVariationSettings("'wght' $weight").setWeight(weight)
                    return FontFamily.Builder(builder.build()).build()
                }
                val custom = Typeface.CustomFallbackBuilder(family(files.first()))
                files.drop(1).forEach { custom.addCustomFallback(family(it)) }
                custom.setSystemFallback("sans-serif").build()
            } catch (e: Exception) {
                Typeface.create("sans-serif-black", Typeface.NORMAL)
            }
        }
    }

    internal fun typefaceFor(font: FontChoice): Typeface = when (font) {
        FontChoice.ROUNDED -> bundledTypeface(font, ROUNDED_FILES, 600)
        FontChoice.ROUNDED_HEAVY -> bundledTypeface(font, ROUNDED_FILES, 800)
        FontChoice.POSTER -> bundledTypeface(font, listOf("Anton.ttf"), null)
        FontChoice.SANS_BOLD -> Typeface.create("sans-serif-black", Typeface.NORMAL)
        FontChoice.SANS -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
        FontChoice.LIGHT -> Typeface.create("sans-serif-light", Typeface.NORMAL)
        FontChoice.CONDENSED -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
        FontChoice.SERIF -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
        FontChoice.SERIF_ITALIC -> Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)
        FontChoice.MONO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        FontChoice.CASUAL -> Typeface.create("casual", Typeface.NORMAL)
        FontChoice.CURSIVE -> Typeface.create("cursive", Typeface.BOLD)
    }

    companion object {
        private const val CACHE_BYTES = 64 * 1024 * 1024
        private const val EMOJI_PX = 280f
        private const val IMAGE_MAX_SIDE = 900

        /** Shown by a lane while nothing on it is active. */
        val EMPTY: Bitmap by lazy { createBitmap(2, 2) }
    }
}

/**
 * One row of the overlay track as a single GPU overlay.
 *
 * Overlays on a lane never overlap in time, so a lane only ever shows one bitmap. A project with
 * forty captions on one lane therefore costs one texture read per pixel, not forty, and stays
 * inside Media3's limit of 15 overlays per pass.
 */
class OverlayLane(
    private val lane: Int,
    private val live: LiveRender,
    private val bitmaps: OverlayBitmaps,
    private val ratio: AspectRatio,
) : BitmapOverlay() {

    private var frameShortSide = OVERLAY_REFERENCE_SIDE
    private val settings = LaneSettings()

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        frameShortSide = min(videoSize.width, videoSize.height)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val overlay = live.snapshot.overlayAt(lane, presentationTimeUs) ?: return OverlayBitmaps.EMPTY
        val text = overlay.content as? OverlayContent.Text
        if (text == null || text.reveal == TextReveal.ALL) return bitmaps.bitmapFor(overlay.content, ratio)
        val shown = revealedUnits(revealUnits(text.shown, text.reveal), text.reveal, presentationTimeUs - overlay.startUs, overlay.durationUs)
        return bitmaps.bitmapFor(text, ratio, shown)
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val overlay = live.snapshot.overlayAt(lane, presentationTimeUs)
        if (overlay == null) {
            settings.alpha = 0f
            return settings
        }
        val pose = overlayPoseAt(overlay, presentationTimeUs)
        val k = frameShortSide.toFloat() / OVERLAY_REFERENCE_SIDE
        settings.alpha = pose.alpha
        settings.anchorAt = Pair.create(pose.x, pose.y)
        settings.scaleBy = Pair.create(pose.scale * k, pose.scale * k)
        settings.turn = pose.rotation
        return settings
    }

    private class LaneSettings : OverlaySettings {
        var alpha = 0f
        var anchorAt: Pair<Float, Float> = Pair.create(0f, 0f)
        var scaleBy: Pair<Float, Float> = Pair.create(1f, 1f)
        var turn = 0f
        override fun getAlphaScale(): Float = alpha
        override fun getBackgroundFrameAnchor(): Pair<Float, Float> = anchorAt
        override fun getScale(): Pair<Float, Float> = scaleBy
        override fun getRotationDegrees(): Float = turn
    }
}


/**
 * The caption track as one GPU overlay. Like a lane of layers, it only ever shows one picture
 * at a time: the caption being spoken, with the current word picked out.
 */
class CaptionLane(
    private val live: LiveRender,
    private val bitmaps: OverlayBitmaps,
    private val ratio: AspectRatio,
) : BitmapOverlay() {

    private var frameShortSide = OVERLAY_REFERENCE_SIDE
    private val settings = Placement()

    override fun configure(videoSize: Size) {
        super.configure(videoSize)
        frameShortSide = min(videoSize.width, videoSize.height)
    }

    override fun getBitmap(presentationTimeUs: Long): Bitmap {
        val snapshot = live.snapshot
        val cue = snapshot.cueAt(presentationTimeUs) ?: return OverlayBitmaps.EMPTY
        return bitmaps.captionBitmap(cue, cue.wordAt(presentationTimeUs), snapshot.captionStyle, ratio)
    }

    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
        val snapshot = live.snapshot
        val showing = snapshot.cueAt(presentationTimeUs) != null
        val k = frameShortSide.toFloat() / OVERLAY_REFERENCE_SIDE
        settings.alpha = if (showing) 1f else 0f
        settings.anchorAt = Pair.create(0f, snapshot.captionStyle.y.coerceIn(-0.95f, 0.95f))
        settings.scaleBy = Pair.create(k, k)
        return settings
    }

    private class Placement : OverlaySettings {
        var alpha = 0f
        var anchorAt: Pair<Float, Float> = Pair.create(0f, 0f)
        var scaleBy: Pair<Float, Float> = Pair.create(1f, 1f)
        override fun getAlphaScale(): Float = alpha
        override fun getBackgroundFrameAnchor(): Pair<Float, Float> = anchorAt
        override fun getScale(): Pair<Float, Float> = scaleBy
    }
}
