package com.cuts.editor.engine.export

/**
 * The part of a full-screen vertical video that a platform's own interface sits on top of, as
 * fractions of the frame. Text and faces placed in these margins end up under buttons, captions
 * and usernames.
 */
data class SafeZone(val top: Float, val bottom: Float, val left: Float, val right: Float)

/**
 * Guides that can be drawn over the preview. The figures are the ones each company publishes for
 * vertical video ads, which are the only ones it publishes; they are cautious for ordinary posts.
 * TikTok and WhatsApp publish none for ordinary posts. TikTok's below is the commonly quoted
 * measurement of its interface; WhatsApp Status is left out until it has been measured on phones.
 */
enum class Guide(val label: String, val zone: SafeZone?, val note: String) {
    NONE("Off", null, ""),

    // Meta Ads Guide: 14% top, 35% bottom, 6% each side, for Reels and Stories alike.
    REELS("Reels", SafeZone(top = 0.14f, bottom = 0.35f, left = 0.06f, right = 0.06f), "Instagram covers the shaded edges"),

    // Google's vertical-video safe zone diagram: 288, 672, 48 and 192 px on a 1080 x 1920 frame.
    SHORTS(
        "Shorts",
        SafeZone(top = 288f / 1920f, bottom = 672f / 1920f, left = 48f / 1080f, right = 192f / 1080f),
        "YouTube covers the shaded edges",
    ),

    // Not published by TikTok for ordinary posts: 108, 320, 60 and 120 px as widely measured.
    TIKTOK(
        "TikTok",
        SafeZone(top = 108f / 1920f, bottom = 320f / 1920f, left = 60f / 1080f, right = 120f / 1080f),
        "TikTok covers roughly the shaded edges",
    ),
}
