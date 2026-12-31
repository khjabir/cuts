package com.cuts.editor.model

/**
 * The templates that come with the app.
 *
 * They are written here, in code, with the same pieces a project is made of, and pass through
 * the same check as a template file from anywhere else. None has music: music is somebody's
 * recording, and a template carries no media. The rhythm is in the lengths of the shots.
 */
object StarterTemplates {

    private const val S = 1_000_000L

    private fun us(seconds: Double): Long = (seconds * S).toLong()

    private fun shot(
        seconds: Double,
        motion: Motion = Motion.NONE,
        filter: Filter = Filter.NONE,
        way: Transition = Transition.NONE,
        fill: Boolean = true,
        speed: Float = 1f,
        curve: SpeedShape? = null,
        keys: List<Keyframe> = emptyList(),
        strength: Float = 1f,
    ): TemplateSlot {
        val length = us(seconds)
        // With a curve the footage a shot needs depends on the curve; a clip built from the
        // same numbers is asked how long it comes out.
        val footage = (length * speed.toDouble()).toLong()
        val points = curve?.over(0, footage).orEmpty()
        val real = if (points.isEmpty()) length else ClipTiming.of(0, footage, speed, points).durationUs
        return TemplateSlot(
            durationUs = real,
            sourceUs = footage,
            speed = speed,
            speedCurve = points,
            keys = keys,
            filter = filter,
            filterStrength = strength,
            transform = Transform(mode = if (fill) FitMode.FILL else FitMode.FIT),
            motion = motion,
            transitionIn = way,
            transitionUs = 400_000L,
        )
    }

    /** A slow push in (or pull out) across the shot, done with two keyframes. */
    private fun push(seconds: Double, from: Float, to: Float): List<Keyframe> =
        listOf(Keyframe(0, scale = from, ease = Ease.SMOOTH), Keyframe(us(seconds), scale = to))

    private fun text(
        words: String,
        at: Double,
        lasting: Double,
        y: Float = 0f,
        size: Float = 0.075f,
        font: FontChoice = FontChoice.SANS_BOLD,
        look: TextLook = TextLook.SHADOW,
        color: Int = 0xFFFFFFFF.toInt(),
        accent: Int = 0xFF000000.toInt(),
        animIn: OverlayAnim = OverlayAnim.FADE,
        animOut: OverlayAnim = OverlayAnim.FADE,
        reveal: TextReveal = TextReveal.ALL,
        caps: Boolean = false,
        loop: OverlayLoop = OverlayLoop.NONE,
    ) = Overlay(
        id = "", startUs = us(at), durationUs = us(lasting), y = y, animIn = animIn, animOut = animOut, loop = loop,
        content = OverlayContent.Text(words, font, color, look, accent, TextAlign.CENTER, size, caps, reveal),
    )

    private fun sticker(emoji: String, at: Double, lasting: Double, x: Float, y: Float, scale: Float = 1f, loop: OverlayLoop = OverlayLoop.FLOAT) =
        Overlay(id = "", startUs = us(at), durationUs = us(lasting), x = x, y = y, scale = scale, animIn = OverlayAnim.POP, loop = loop, content = OverlayContent.Emoji(emoji))

    private fun template(name: String, note: String, ratio: AspectRatio, slots: List<TemplateSlot>, layers: List<Overlay> = emptyList(), blur: Boolean = false) =
        Template(name = name, note = note, ratio = ratio, background = Background(blur = blur), slots = slots, layers = layers).checked()

    private const val YELLOW = 0xFFFFD60A.toInt()

    val all: List<Template> by lazy {
        listOf(
            template(
                "Quick cuts", "Eight fast shots on a beat. Good for a montage of anything.", AspectRatio.R9_16,
                List(8) { shot(0.7, filter = Filter.VIVID, strength = 0.6f) },
                listOf(text("YOUR TITLE", 0.0, 2.1, size = 0.11f, font = FontChoice.POSTER, look = TextLook.OUTLINE, animIn = OverlayAnim.POP, caps = true)),
            ),
            template(
                "Photo dump", "Ten photos, each with a little life in it.", AspectRatio.R4_5,
                List(10) { i -> shot(1.2, motion = if (i % 2 == 0) Motion.ZOOM_IN else Motion.ZOOM_OUT, way = if (i % 3 == 0 && i > 0) Transition.DIP_WHITE else Transition.NONE) },
                listOf(text("photo dump", 0.0, 2.4, y = -0.7f, font = FontChoice.CASUAL, size = 0.08f)),
            ),
            template(
                "Slow reveal", "Four unhurried shots that drift closer. For places and moods.", AspectRatio.R9_16,
                List(4) { i -> shot(3.5, filter = Filter.FILM, way = if (i > 0) Transition.DIP_BLACK else Transition.NONE, keys = push(3.5, 1f, 1.14f)) },
                listOf(text("A place worth the walk", 0.6, 3.2, font = FontChoice.SERIF_ITALIC, size = 0.07f, reveal = TextReveal.WORDS)),
            ),
            template(
                "Travel day", "Six shots of a day out, with the place and the day on top.", AspectRatio.R9_16,
                listOf(2.5, 1.5, 1.5, 2.5, 1.5, 3.0).mapIndexed { i, s -> shot(s, filter = Filter.WARM, strength = 0.7f, way = if (i > 0 && i % 2 == 0) Transition.SLIDE else Transition.NONE) },
                listOf(
                    text("DAY 1", 0.0, 2.5, y = 0.62f, size = 0.06f, font = FontChoice.CONDENSED, look = TextLook.HIGHLIGHT, color = 0xFF000000.toInt(), accent = YELLOW, animIn = OverlayAnim.SLIDE_LEFT),
                    text("Where you went", 0.2, 2.3, y = 0.46f, size = 0.085f, font = FontChoice.ROUNDED_HEAVY, animIn = OverlayAnim.SLIDE_UP),
                ),
            ),
            template(
                "Before and after", "Two shots and a flash between them.", AspectRatio.R9_16,
                listOf(shot(3.0, filter = Filter.FADED), shot(3.0, filter = Filter.VIVID, way = Transition.DIP_WHITE)),
                listOf(
                    text("BEFORE", 0.0, 3.0, y = 0.6f, size = 0.09f, font = FontChoice.POSTER, look = TextLook.BOX, animIn = OverlayAnim.SLIDE_DOWN),
                    text("AFTER", 3.0, 3.0, y = 0.6f, size = 0.09f, font = FontChoice.POSTER, look = TextLook.BOX, accent = 0xFFFF375F.toInt(), animIn = OverlayAnim.POP),
                ),
            ),
            template(
                "Three things", "An opener, then three points with a number each.", AspectRatio.R9_16,
                listOf(shot(2.0)) + List(3) { shot(3.0, way = Transition.ZOOM) },
                listOf(text("3 things I wish I knew", 0.0, 2.0, size = 0.085f, font = FontChoice.ROUNDED_HEAVY, look = TextLook.OUTLINE, reveal = TextReveal.WORDS)) +
                    List(3) { i -> text("${i + 1}", 2.0 + i * 3.0, 3.0, y = 0.62f, size = 0.16f, font = FontChoice.POSTER, color = YELLOW, look = TextLook.OUTLINE, animIn = OverlayAnim.POP) } +
                    List(3) { i -> text("Point ${i + 1}", 2.3 + i * 3.0, 2.7, y = -0.55f, size = 0.07f, look = TextLook.BOX, animIn = OverlayAnim.SLIDE_UP) },
            ),
            template(
                "Recipe", "Five steps, each labelled, then the plate.", AspectRatio.R9_16,
                List(5) { shot(2.5, filter = Filter.WARM, strength = 0.5f) } + shot(3.5, filter = Filter.VIVID, strength = 0.5f, way = Transition.DIP_WHITE, keys = push(3.5, 1.12f, 1f)),
                List(5) { i -> text("Step ${i + 1}", i * 2.5, 2.5, y = 0.64f, size = 0.065f, font = FontChoice.ROUNDED_HEAVY, look = TextLook.HIGHLIGHT, color = 0xFF000000.toInt(), accent = 0xFFFFFFFF.toInt(), animIn = OverlayAnim.SLIDE_LEFT) } +
                    text("Done!", 12.5, 3.5, size = 0.12f, font = FontChoice.CASUAL, animIn = OverlayAnim.BOUNCE),
            ),
            template(
                "Product spotlight", "A fast-slow-fast hero shot, then three details.", AspectRatio.R4_5,
                listOf(shot(4.0, speed = 1.6f, curve = SpeedShape.HERO)) + List(3) { shot(1.6, way = Transition.ZOOM, keys = push(1.6, 1f, 1.1f)) },
                listOf(
                    text("NEW", 0.0, 2.0, y = 0.66f, size = 0.07f, font = FontChoice.POSTER, look = TextLook.HIGHLIGHT, color = 0xFF000000.toInt(), accent = YELLOW, animIn = OverlayAnim.POP),
                    text("What it is", 0.3, 3.0, y = -0.6f, size = 0.08f, font = FontChoice.SANS_BOLD, animIn = OverlayAnim.SLIDE_UP),
                ),
            ),
            template(
                "Countdown", "Three, two, one, then the reveal.", AspectRatio.R9_16,
                List(3) { shot(1.0, filter = Filter.MONO) } + shot(4.0, filter = Filter.VIVID, way = Transition.DIP_WHITE, keys = push(4.0, 1.2f, 1f)),
                List(3) { i -> text("${3 - i}", i * 1.0, 1.0, size = 0.3f, font = FontChoice.POSTER, look = TextLook.OUTLINE, animIn = OverlayAnim.ZOOM, animOut = OverlayAnim.NONE) },
            ),
            template(
                "Quote", "One long shot and a line that types itself.", AspectRatio.R4_5,
                listOf(shot(7.0, filter = Filter.MATTE, keys = push(7.0, 1f, 1.1f))),
                listOf(
                    text("Write the line that stays with people here.", 0.5, 6.0, size = 0.062f, font = FontChoice.SERIF, reveal = TextReveal.LETTERS),
                    text("Who said it", 3.5, 3.5, y = -0.5f, size = 0.04f, font = FontChoice.SERIF_ITALIC),
                ),
            ),
            template(
                "Day in my life", "Seven moments with the time on each.", AspectRatio.R9_16,
                List(7) { i -> shot(if (i == 0 || i == 6) 2.4 else 1.8, way = if (i > 0) Transition.SLIDE else Transition.NONE) },
                listOf("7:00", "9:30", "12:00", "14:00", "17:30", "20:00", "23:00").mapIndexed { i, clock ->
                    val start = if (i == 0) 0.0 else 2.4 + (i - 1) * 1.8
                    text(clock, start, if (i == 0 || i == 6) 2.4 else 1.8, y = 0.66f, size = 0.07f, font = FontChoice.MONO, look = TextLook.BOX, animIn = OverlayAnim.FADE)
                },
            ),
            template(
                "Outfit check", "Four looks, punched in on the beat.", AspectRatio.R9_16,
                List(4) { i -> shot(1.5, way = if (i > 0) Transition.ZOOM else Transition.NONE, keys = listOf(Keyframe(0, scale = 1f, ease = Ease.HOLD), Keyframe(us(0.75), scale = 1.15f))) },
                listOf(text("FIT CHECK", 0.0, 6.0, y = 0.66f, size = 0.09f, font = FontChoice.POSTER, look = TextLook.OUTLINE, color = YELLOW, loop = OverlayLoop.PULSE)),
            ),
            template(
                "Workout", "Six sped-up sets with the name of each.", AspectRatio.R9_16,
                List(6) { shot(1.2, speed = 1.5f, filter = Filter.TEAL_ORANGE, strength = 0.6f) },
                List(6) { i -> text("SET ${i + 1}", i * 1.2, 1.2, y = -0.6f, size = 0.1f, font = FontChoice.CONDENSED, look = TextLook.OUTLINE, animIn = OverlayAnim.SLIDE_LEFT, animOut = OverlayAnim.NONE) },
            ),
            template(
                "Festival wishes", "Five photos and a greeting. The greeting's font also writes Indian scripts.", AspectRatio.R9_16,
                List(5) { i -> shot(2.0, filter = Filter.WARM, motion = listOf(Motion.PAN_UP, Motion.ZOOM_IN, Motion.PAN_LEFT, Motion.ZOOM_OUT, Motion.PAN_RIGHT)[i], way = if (i > 0) Transition.DIP_WHITE else Transition.NONE) },
                listOf(
                    text("Happy festival!", 0.3, 4.5, y = 0.2f, size = 0.1f, font = FontChoice.ROUNDED_HEAVY, color = YELLOW, look = TextLook.OUTLINE, animIn = OverlayAnim.BOUNCE),
                    text("From our family to yours", 5.0, 5.0, y = -0.55f, size = 0.055f, font = FontChoice.ROUNDED, reveal = TextReveal.WORDS),
                    sticker("✨", 0.5, 9.5, x = 0.6f, y = 0.6f),
                    sticker("🎉", 1.0, 9.0, x = -0.6f, y = 0.55f, loop = OverlayLoop.WIGGLE),
                ),
            ),
            template(
                "Birthday", "Six photos, a wish and some confetti.", AspectRatio.R9_16,
                List(6) { i -> shot(1.5, motion = if (i % 2 == 0) Motion.ZOOM_IN else Motion.PAN_UP, way = if (i > 0 && i % 2 == 0) Transition.SPIN else Transition.NONE) },
                listOf(
                    text("Happy birthday!", 0.2, 4.3, y = 0.55f, size = 0.1f, font = FontChoice.CURSIVE, animIn = OverlayAnim.POP),
                    text("Their name", 4.5, 4.5, y = 0.55f, size = 0.11f, font = FontChoice.ROUNDED_HEAVY, look = TextLook.OUTLINE, color = 0xFFFF375F.toInt(), animIn = OverlayAnim.BOUNCE),
                    sticker("🎂", 0.4, 8.6, x = 0f, y = -0.6f, scale = 1.4f, loop = OverlayLoop.PULSE),
                    sticker("🎈", 0.8, 8.2, x = -0.65f, y = 0.1f),
                    sticker("🎈", 1.0, 8.0, x = 0.65f, y = 0.2f),
                ),
            ),
            template(
                "Status update", "Three calm shots that fit one WhatsApp Status.", AspectRatio.R9_16,
                List(3) { i -> shot(5.0, way = if (i > 0) Transition.DIP_BLACK else Transition.NONE, fill = true) },
                listOf(text("What's new", 0.3, 4.0, y = -0.5f, size = 0.075f, font = FontChoice.ROUNDED_HEAVY, look = TextLook.BOX, animIn = OverlayAnim.SLIDE_UP)),
            ),
            template(
                "Wide opener", "A title card and two shots, for the start of a YouTube video.", AspectRatio.R16_9,
                listOf(shot(3.0, keys = push(3.0, 1.1f, 1f)), shot(2.5, way = Transition.DIP_BLACK), shot(2.5, way = Transition.SLIDE)),
                listOf(
                    text("THE TITLE", 0.2, 2.8, y = 0.1f, size = 0.14f, font = FontChoice.POSTER, look = TextLook.SHADOW, animIn = OverlayAnim.ZOOM, caps = true),
                    text("and what this one is about", 0.8, 2.2, y = -0.3f, size = 0.055f, font = FontChoice.LIGHT, animIn = OverlayAnim.FADE),
                ),
            ),
            template(
                "Square five", "Five photos for a square post, the picture never cropped.", AspectRatio.R1_1,
                List(5) { i -> shot(1.8, fill = false, motion = Motion.ZOOM_IN, way = if (i > 0) Transition.DIP_BLACK else Transition.NONE) },
                listOf(text("A caption for the set", 0.2, 8.6, y = -0.78f, size = 0.05f, font = FontChoice.SANS)),
                blur = true,
            ),
        )
    }
}
