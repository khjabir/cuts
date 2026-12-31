# What the leading mobile editors do, and what Cuts takes from them

Research date: 30 December 2026. Sources are listed at the end; claims about a product come from
its own store listing or help pages where possible, and from named reviews otherwise. Where
something is my own judgement rather than a sourced fact, it says so.

## The short version

- **CapCut** is the feature benchmark and its users' biggest complaint is no longer the editor,
  it is the paywall. An analysis of 14,000 recent Google Play reviews found about three in ten
  written complaints were about Pro, with some users refused at the export step. Its June 2025
  terms also claim broad rights over uploaded content.
- **Edits** (Instagram) is the simplicity benchmark: one timeline, one row of tools, free,
  no watermark. Its limits are that it is built around an Instagram account and was still adding
  basics such as keyframes after launch.
- **VN** proves a free, watermark-free editor with a real multi-track timeline is viable.
  **InShot** proves that "a tap or two" beats depth for beginners. **KineMaster**,
  **PowerDirector** and **LumaFusion** serve people who want a desktop editor on a phone, and
  each pays for that with either a watermark, a subscription or a learning curve.
- Nobody treats **WhatsApp Status** as a first-class destination, even though it has the most
  unusual rules (90 seconds, no HD). That is the clearest gap.

Cuts is therefore: the Edits screen layout, the CapCut features people actually use for
short-form, nothing behind a paywall, no account, and export presets built from what each
platform does to an upload.

## The field

| App | Best at | Where it falls short | Cost and watermark |
|---|---|---|---|
| CapCut | Depth: keyframes, speed curves, chroma key, stabilisation, auto captions, text-to-speech, tracking, background removal, templates | Features that were free moved behind Pro; AI tools are capped; heavy effects slow older phones; content-rights terms | Free tier; Pro roughly $20/month after a rise from about $10 |
| Edits | Clean, beginner-friendly timeline; direct publishing and Instagram audio; no watermark | Needs an Instagram account; Instagram-centric; keyframes and collaboration arrived late | Free |
| VN | Free multi-track editing with keyframes, auto captions and 4K60 export | Fewer one-tap effects and templates; thinner colour and audio tools | Free, no watermark |
| InShot | Fastest path for trimming, music, text and stickers | Aimed at short clips only; free tier has watermark and ads | Pro about $20/year |
| KineMaster | Many layers, masking, chroma key, colour tools, asset store | Free tier is watermarked; export ceiling depends on a device check | $7.99/month or $51.99/year |
| PowerDirector | AI generation and enhancement next to a normal timeline | Ads; watermark removal and some 4K export are paid | $34.99/year |
| LumaFusion | Six video plus six audio tracks, LUTs, audio mixer: closest to desktop | Steeper to learn; no auto captions; strongest on tablets | $29.99 once |
| Adobe Premiere (mobile) | Free 4K export with no watermark and no login | On Android it needs Android 13 and 5 GB RAM; keyframes and cropping listed as "coming soon" | Free; AI uses paid credits |

## What Edits gets right about the screen

Reviewers describe the same three bands: project settings and export along the top, the timeline
in the middle, and a single toolbar at the bottom for adding text, captions, stickers and audio.
Pinch zooms the timeline, tapping a clip swaps the toolbar for that clip's tools, and there is an
undo arrow above the timeline. Reviewers who compared it directly with CapCut and InShot
preferred its interface as "smoother, cleaner, and more beginner-friendly" (Planoly).

Cuts copies that anatomy exactly, with two rules of its own:

1. **The picture is never covered.** A tool opens in the space the toolbar occupied; the preview
   shrinks slightly but stays visible, so every slider is judged against the actual frame.
2. **One slider at a time.** Colour adjustment uses a row of parameter chips over a single
   slider rather than six stacked sliders. It keeps the panel short on a small phone.

## What people use CapCut for

CapCut's own listing leads with: trim/split/merge, speed from 0.1x to 100x with curves,
zoom animations, keyframes, chroma key, stabilisation, auto captions, text-to-speech, motion
tracking and background removal. Reviews consistently single out auto captions as the feature
people would miss most.

Sorting that list by how often a short-form edit needs each item (my judgement) gives the scope
for Cuts:

| Need | In Cuts 0.1 | Notes |
|---|---|---|
| Import video and photos, trim, split, reorder, duplicate, delete | Yes | |
| Speed 0.25x to 4x with pitch correction | Yes | Speed curves are on the roadmap |
| Volume, mute, fades, detach audio | Yes | Volume goes to 200% |
| Music from the phone, voice-over, sound from another video | Yes | No bundled music library: licensing |
| Text with fonts, colours, outline/box/label looks, animation | Yes | |
| Emoji stickers, picture-in-picture images | Yes | Video-on-video overlays are on the roadmap |
| Filters and manual colour (brightness, contrast, saturation, warmth, tint, fade) | Yes | 11 filters |
| Canvas ratios, fit/fill, zoom/pan/rotate/mirror, coloured or blurred background | Yes | |
| Transitions | Yes | Fade, flash, zoom, slide, spin |
| Ken Burns motion on clips and stills | Yes | |
| Undo/redo, autosave, drafts | Yes | |
| Platform export presets and direct sharing | Yes | See below |
| Auto captions | Roadmap, first | The most-missed CapCut feature |
| Keyframes, speed curves, reverse, freeze frame | Roadmap | |
| Chroma key, background removal, tracking, stabilisation | Roadmap | Need on-device ML or extra shaders |
| Templates, effect packs, cloud projects, AI generation | Not planned | These are what CapCut charges for; they need servers and a content team |

## What users complain about

- **Paywalls that appear at export.** The review analysis above counted 900 of 2,881 substantial
  negative CapCut reviews naming Pro or a subscription, 70 of them describing an export refused
  at the last step. Cuts has no paid tier, so nothing can be refused.
- **Content rights.** Several 2026 reviews note that CapCut's mid-2025 terms grant ByteDance
  perpetual rights to uploaded content, drafts included. Cuts has no account, no upload and no
  internet permission at all.
- **Watermarks.** InShot, KineMaster and PowerDirector watermark free exports. Cuts never does.
- **Lag on ordinary phones.** CapCut's heavier effects slow older devices; Premiere needs 5 GB
  of RAM. Cuts previews at 720p, does all image work on the GPU and never copies frames through
  the CPU (see ARCHITECTURE.md).
- **Blurry uploads.** A large share of "why does my Reel look bad" advice comes down to export
  settings. That is the reason for the presets below.

## Export: what each platform does to your file

Every platform re-encodes uploads. The job of a preset is to hand over a file whose shape the
platform will not change and whose quality survives one more round of compression.

### Instagram Reels

Instagram's help centre says Reels accept aspect ratios from 1.91:1 to 9:16, at a minimum of
30 fps and 720 pixels. Guides agree on MP4, H.264, AAC, 1080x1920 and a constant 30 fps, and
several report that bitrates around 10 Mbps or higher hold up visibly better after Instagram's
processing than low-bitrate exports. Instagram also has an "Upload at highest quality" switch
under Media quality; while it is off, the app uploads a reduced copy.

Preset: 1080 on the short side, 30 fps cap, H.264, about 12 Mbps at 9:16 (0.19 bits per pixel),
AAC 192 kbps, HDR tone-mapped to SDR. The export screen reminds you about the upload switch and
warns when the canvas is a shape Instagram will crop or letterbox.

### YouTube Shorts

YouTube classifies square or vertical uploads of up to three minutes as Shorts, and caps Shorts
at 1080p. Its recommended upload bitrates for 1080p SDR are 8 Mbps at 24 to 30 fps and 12 Mbps
at 48 to 60 fps, with no upper limit.

Preset: 1080 on the short side, source frame rate up to 60, H.264, about 12 Mbps at 30 fps and
18 Mbps at 60 fps (comfortably above the recommendation, since YouTube re-encodes anyway). Warns
on landscape canvases and on projects longer than three minutes.

### WhatsApp Status

WhatsApp's help pages state that a Status video can be at most 90 seconds, that longer uploads
are cut to the first 90 seconds, and that HD media is not supported for Status.

Preset: 720 on the short side (there is no point sending detail WhatsApp will discard), 30 fps,
H.264 at about 3.5 Mbps, AAC 128 kbps, and **automatic splitting into 90-second parts**. Captions
and music continue across a split instead of restarting. After export, all parts are handed to
WhatsApp in one share.

### WhatsApp chat

WhatsApp says videos up to 64 MB send on every connection, with a 100 MB / 720p default on fast
connections and 64 MB / 480p on slow ones.

Preset: 720p with the bitrate lowered as needed so the whole file stays under 60 MB, and a
warning when that costs visible quality.

### TikTok and Custom

TikTok gets the same treatment as Shorts. Custom exposes resolution (480p to 4K), frame rate,
H.264 or HEVC, and four quality levels, for everything else.

### Getting it into the app

Android apps can hand a video to Instagram's Reels composer with the
`com.instagram.share.ADD_TO_REEL` intent, but only with a Meta app ID. Cuts uses that when an ID
is configured at build time and falls back to a normal share targeted at the Instagram package,
which opens Instagram's own Reel/Story/Feed chooser. WhatsApp and YouTube are reached the same
way. Files are saved to Movies/Cuts first, so nothing depends on the share succeeding.

## Technology choice

Three ways to build the engine were considered.

| Option | For | Against |
|---|---|---|
| FFmpeg (ffmpeg-kit and similar) | Does everything | CPU filters are far too slow for live preview; GPL/LGPL obligations; large native binaries; the original ffmpeg-kit project was retired |
| Hand-written MediaCodec + OpenGL pipeline | Full control | Months of work on decoder quirks, A/V sync and muxing before the first feature |
| **AndroidX Media3 Transformer + CompositionPlayer** | Google-maintained, Apache-2.0, hardware decode and encode, GL effects, one composition object for both preview and export | The preview player is still marked experimental; multi-video-track preview is not finished |

Media3 won. Its preview player arrived as an experimental API in Media3 1.9 (December 2025) and
is driven by the same `Composition` object the exporter takes, which removes the classic source
of "it looked different in the preview". Cuts is built on Media3 1.11.2. The official guide lists
one video sequence plus audio as supported today and multi-video-sequence preview as in
development, which is why video-on-video overlays are on the roadmap rather than in 0.1.

## Sources

Products and reviews
- Meta, "Introducing Edits" and its update log: https://about.fb.com/news/2025/04/introducing-edits-streamlined-video-creation-app/
- Planoly, Edits review: https://planoly.com/blog/instagrams-edits-app-review
- Kapwing, how to use Edits (interface walkthrough): https://www.kapwing.com/resources/how-to-use-instagram-edits-step-1-pre-order-2/
- Buffer, Edits tips: https://buffer.com/resources/how-to-use-instagram-edits/
- NapoleonCat, Edits walkthrough: https://napoleoncat.com/blog/instagram-edits/
- CapCut App Store listing: https://apps.apple.com/us/app/-/id1500855883
- Unstar, analysis of CapCut Google Play reviews: https://unstar.app/blog/capcut-everything-is-pro-now-cant-export-reviews-2026
- VEED, CapCut review (pricing and terms): https://www.veed.io/learn/capcut-review
- eesel, CapCut alternatives: https://eesel.ai/blog/capcut-alternatives
- Pixflow, CapCut vs VN vs InShot vs LumaFusion: https://pixflow.net/blog/best-mobile-video-editing-apps/
- TechRepublic, best Android video editors 2026: https://www.techrepublic.com/article/news-best-video-editing-apps-android-2026/

Platform rules
- Instagram Help, Reels resolution and size: https://help.instagram.com/1038071743007909
- Reels export guidance: https://www.lilachbullock.com/fix-instagram-reels-quality-dropping-after-upload/ and https://programminginsider.com/how-to-make-instagram-reels-that-actually-upload-cleanly/
- YouTube Help, three-minute Shorts: https://support.google.com/youtube/answer/15424877
- YouTube Help, creating Shorts (1080p cap): https://support.google.com/youtube/answer/10059070
- YouTube Help, recommended upload encoding settings: https://support.google.com/youtube/answer/1722171
- WhatsApp Help, creating and sharing a status: https://faq.whatsapp.com/643144237275579/
- WhatsApp Help, can't send longer videos: https://faq.whatsapp.com/823886715479103/
- Meta for Developers, Sharing to Reels from Android: https://developers.facebook.com/docs/android/sharing-to-reels-instagram

Engineering
- Android Developers Blog, Media3 1.9.0: https://android-developers.googleblog.com/2025/12/media3-190-whats-new.html
- Android Developers, CompositionPlayer guide: https://developer.android.com/media/media3/transformer/compositionplayer
- Media3 1.11.2 source (read directly for API behaviour)
