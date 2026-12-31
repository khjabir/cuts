# Roadmap: how Cuts gets ahead of CapCut, Edits and the rest

Written 30 December 2026, after a second look at what the rivals shipped this year. It builds
on [RESEARCH.md](RESEARCH.md); the new sources are listed at the end.

Effort sizes are rough estimates for one experienced Android developer working full time:
**S** is up to a week, **M** is two to four weeks, **L** is one to three months. They are for
ordering the work, not for promising dates.

## The short version

Cuts will not win by having more features than CapCut, or by being closer to Instagram than
Edits. CapCut has years of effects, a template economy and cloud AI behind it. Edits is free,
gets an update every few weeks, and Instagram gives videos shared from it priority processing.
A small open-source project that chases either of them feature for feature stays behind.

It can win on the things those apps cannot do without breaking their own business model:

1. **Nothing is ever taken away.** No paid tier, no account, no watermark, no ads, no upload of
   your footage. CapCut's own help pages say free features may move to paid. Edits needs an
   Instagram login. InShot's free tier carries ads and a watermark.
2. **Smart tools run on the phone, with no caps.** Captions, silence removal, beat sync and
   cut-outs cost nothing to serve when the phone does the work, so there is nothing to ration.
   These are the tools most rivals meter with credits or minute limits.
3. **The file looks right where it lands.** Every destination is first-class, WhatsApp Status
   above all. None of the editors reviewed here builds for Status.
4. **Fast on a mid-range phone.** Speed is measured, published and defended release by release.
5. **Templates are files.** A template you can forward in a WhatsApp group needs no server, no
   feed and no account, and it carries the app's name with it.

The work comes in three kinds: getting the app ready for real phones, closing the table-stakes
gap, and building those five bets. Finishing every table-stakes item before starting a bet
would take most of a year and give nobody a reason to switch, so each release pairs gap-closing
work with at least one bet.

| Release | Theme | Table stakes it closes | Bet it ships | Rough size |
|---|---|---|---|---|
| 0.2 | Real phones | Readiness list R1 to R8 | Published speed numbers | 2 to 4 months |
| 0.3 | Rhythm | Drag reorder, waveforms, beat markers, freeze, reverse | Safe-zone guides, export check, low-memory mode | 3 to 4 months. **Built**; see the notes on each item |
| 0.4 | Words | Text upgrades | Unlimited offline captions, remove silences | 3 to 5 months. **Built** (0.4.1); see Bet A for what the measurements say |
| 0.5 | Motion | Keyframes, speed curves | Templates as files, punch-in cuts | 3 to 5 months. **Built**; see T5, T6 and Bet D for what was left out |
| 0.6 | Layers | Video overlays, cross-dissolves, chroma key, masks, crop, LUTs | Smart Status splits, one edit in every shape | 4 to 6 months |
| 0.7 | Finish | Sound tools | HDR preset, loudness, fast export, edit by transcript | 4 to 6 months |
| 1.0 onward | Widen | | Cut-outs, tracking, teleprompter and the rest | ongoing |

Added up, that is roughly two years of one developer's time to reach 0.7. More hands shorten
it, though not in proportion. The order matters more than the dates: after 0.4 Cuts has
unlimited captions that need no account or subscription and work offline, and each later release adds
another advantage of that kind.

### If time is short

The smallest set that still gives people a reason to switch, in order:

1. Readiness (R1 to R8).
2. Drag reorder, waveforms and beat markers (T1, T2).
3. Offline captions and remove silences (Bet A and the first item of Bet B).
4. Safe-zone guides and the export check (Bet C).
5. Templates as files (Bet D).

That is under a year of one developer's time. Keyframes, video overlays and HDR are the costly
items it leaves out. An app without them loses feature-table comparisons, but it has captions,
destination checks and shareable templates with no account, limit or network behind them.

## Where the rivals stand

| Rival | Where it went in 2026 | The limit Cuts can use |
|---|---|---|
| **CapCut** | Mostly AI: new generation models and one-tap AI edits, metered by credits. Its own trend summary leans on templates, beat sync and remix culture | Free features move to paid by stated policy. Third-party guides report caps on the free plan such as ten minutes of auto captions per video. Not installable in India at all |
| **Edits** | Fast catch-up: keyframes, beat markers, overlays, templates, storyboards, bilingual captions in 15+ languages, an AI assistant, custom LUTs in beta, a Mac app | Requires an Instagram account. Built around Reels, with no sign of WhatsApp-specific export. Its advantages (priority processing, Instagram audio) only apply inside Instagram |
| **VN** | Still the free, no-watermark, multi-track choice with local 4K export | Fewer smart tools and templates. Reviews disagree on whether its auto captions are free |
| **InShot** | Quick trims and stickers; added AI tools behind Pro | Ads and a watermark on the free tier; ad frequency is the most common complaint |
| **KineMaster, PowerDirector, Filmora** | Subscription plus AI credits is now the norm | Watermarks or project limits on free tiers; AI tools rationed |
| **Open source (Videomator, LibreCuts, Open Video Editor)** | Videomator (AGPL) has a multi-track timeline with video overlays. LibreCuts (MIT, beta) has video overlays, reverse, freeze frames and subtitle-file import. Open Video Editor's last release was in 2024 | Both active ones are ahead of Cuts on overlays. Neither listing mentions auto captions or platform presets |

Two facts in that table shape everything below.

**Edits is no longer "simple but thin".** It has added most of what the earlier research listed
as missing, and it is free. Matching it is necessary and worth nothing as a selling point. What
Meta will not ship is an editor that works without an Instagram account, treats other platforms
as equals, and needs no network at all.

**CapCut is absent from India.** It has been blocked there since June 2020 and still was in
December 2026. For an editor whose strongest card is WhatsApp Status, that is the obvious first
market: the feature benchmark cannot be installed, and the realistic competition is VN, InShot
and Edits.

## Principles

These are the promises the roadmap protects. A feature that needs one of them broken does not
ship.

- No paid tier, account, watermark or ads. Ever, for any feature.
- Footage never leaves the phone. Nothing made from it (sound, captions, a transcript) does
  either. Since 0.4 the app can use the internet, for one thing: downloading a language pack you
  ask for. It sends nothing but the request for those files.
- Every smart feature runs on the device and has no usage limit.
- Every feature works on a mid-range phone, or degrades without breaking the project.
- What you see in the preview is what the export contains.

## Readiness: prove it on real phones (release 0.2)

The app has only run on an emulator. Nothing else on this page matters until the items below
are done, and several of them will change the order of what follows. Version 0.2 built the ones
that could be built without phones in hand.

| # | Item | Why | Size | State |
|---|---|---|---|---|
| R1 | **Device pass.** Run every feature on at least four phones: a recent Snapdragon, a MediaTek mid-ranger, an Exynos Samsung and one low-RAM phone. Cover gallery import, 4K60, HDR (HLG and Dolby Vision), variable frame rate, long clips. Fix what breaks | The picker import path and all hardware codecs are untested | M | **Open.** Needs phones |
| R2 | **Foreground-service export** with progress notification, cancel and recovery after interruption | Export used to die if the app was backgrounded for long | S | **Done in 0.2.** An interrupted export is reported and restarted by hand, not resumed mid-file |
| R3 | **Measure before tuning.** Cold start, scrub latency, dropped preview frames and export speed as a multiple of real time, on each test phone | Bet E needs numbers; so does every later performance decision | S | **Partly.** Every export's speed is recorded, shown and included in the diagnostics report. The other measurements need phones |
| R4 | **Proxy previews.** Background 540p or 720p copies of heavy sources; preview uses the proxy, export uses the original | A phone that cannot decode the source in real time drops preview frames | M | **Done in 0.2**, with low-memory mode and a storage screen from Bet E |
| R5 | **Media safety.** Relink missing media; optional copy-into-project on import | Drafts broke when a gallery original was deleted | S | **Done in 0.2** |
| R6 | **Project plumbing.** Choose a licence, set up CI (unit tests plus the on-device tests), a real signing key, and releases on GitHub, F-Droid and Google Play | Nothing can be distributed without these | M | **Partly.** Signing from a private key file is in place. A CI workflow is written (`docs/ci/github-actions.yml`) but has not been run. Licence and store listings are yours to do |
| R7 | **Strings into resources**, ready for translation | Needed before any localisation | M | **Open.** Bigger than first sized: labels live in the model and in export planning as well as in screens |
| R8 | **Crash reports without a network.** On next launch after a crash, offer to share the saved log through the Android share sheet | Keeps the no-internet promise and still gets bug reports | S | **Done in 0.2**, plus a diagnostics report in Settings |

Done when: a new user on each test phone can import from the gallery, edit and export for all
five destinations without a crash, and the measurements in R3 exist.

## Table stakes: close the gap

These are the features reviewers check for and serious rivals already have. None is a reason
to choose Cuts; each missing one is a reason not to.

| # | Item | Notes | Size | Release |
|---|---|---|---|---|
| T1 | **Drag to reorder clips; continuous trim preview** | **Done in 0.3.** Hold a clip to reorder in a row of tiles. While trimming, the preview shows the frame under the handle (the source frame, without the clip's filter or framing) | M | 0.3 |
| T2 | **Audio waveforms and beat markers** | **Done in 0.3.** Waveforms from a one-off decode. Beats from onset detection in three frequency bands, with manual tap-to-mark. Cuts, text and sounds snap to markers. Tested on generated music only; real songs come with R1 | M | 0.3 |
| T3 | **Freeze frame and reverse** | **Done in 0.3.** Freeze is a frame grab inserted as a still. Reverse re-encodes the clip once (up to a minute), and reversing again restores the original. Reverse could not be run at 1080p on the emulator and is unproven on phone hardware | M | 0.3 |
| T4 | **Text upgrades.** **Done in 0.4.** Bundled open-licence fonts including Indic scripts, saved text styles, more animations, per-word animation | Text is the most-used tool in short-form, and captions build on it | M | 0.4 |
| T5 | **Keyframes** for position, scale, rotation and opacity, then volume. **Done in 0.5** for clips, photos and layers, with volume points on clips and sounds. Keyframes are pinned to the footage, so they survive trims, splits and speed changes. Not done: keyframes for colour and filters; dragging a keyframe along the timeline (remove it and add it again) | The placement maths already takes time as an argument. Mostly timeline UI | L | 0.5 |
| T6 | **Speed curves** with presets (ramp in, ramp out, montage). **Done in 0.5**: seven shapes and a graph whose points drag up and down. Not done: adding points or sliding them sideways. On a curve the sound's pitch follows the speed; how the steps of a curve sound on a phone has not been listened to | Media3's `SpeedProvider` already supports changing speed over time | M | 0.5 |
| T7 | **Video overlays and true cross-dissolves** | Both need two videos on screen. Media3 1.11 ships a multi-input video graph, but its preview is still listed as in development. Start with a one-week spike; if preview is not usable, ship overlays as export-accurate with a simplified preview | L | 0.6 |
| T8 | **Chroma key, shape masks, blend modes** for overlays | One shader each, after T7 | M | 0.6 |
| T9 | **Crop tool** with a draggable frame, and **LUT import** (.cube) | Media3 has `Crop` and `SingleColorLut`. Edits has LUTs in beta | M | 0.6 |
| T10 | **Sound.** A small bundled set of public-domain sound effects, auto-ducking of music under speech, noise reduction for voice | Ducking reuses the voice detection built for captions | M | 0.7 |
| T11 | **Translated interface** in the first six to eight languages | Follows R7; can start any time after 0.2 | S each | rolling |

## The five bets: take the lead

Each is something a rival either charges for, rations, or cannot offer.

### Bet A: captions without limits, in the languages people speak (0.4)

**Where this stands after 0.4.1.** Built: captions made on the phone with sherpa-onnx; language
packs downloaded in the app; packs made for twelve Indian languages, each measured on public
test recordings before it was listed, with the figures shown in the app and published in
[SPEECH_PACKS.md](SPEECH_PACKS.md); a caption track with one style; editing as a list; a
highlight on the spoken word; a second line per caption, typed or taken from a translated
subtitle file; SRT in and out (VTT in).

What the measurements say about the bet: it is built, and not yet won. The small packs get
between a quarter and nearly half of the words wrong on read speech, which is captions you
correct, not captions you post untouched. The better Hindi pack gets a fifth wrong and is too
heavy for most phones. And none of it has run on a phone.

Not built, with reasons:

- **Automatic translation for the second line.** Tried with Whisper base's translate mode;
  on Hindi and Tamil it wrote fluent English unrelated to the speech. It waits for a
  translator that is both small and right.
- **The phone's own recogniser as a second engine.** Dropped from 0.4. It exists on few
  phones, takes sound from a file only on recent ones, and cannot be run on anything
  available here, so it would have shipped untested. Worth returning to with a device lab.
- **Measured word times.** These models don't say when each word was spoken, so words share
  their caption's time by length. One model that does report times (Dolphin) was measured and
  was far less accurate, so it is not offered.

Reviewers now call auto captions non-negotiable. CapCut caps them on its free plan, several
other apps put them behind a subscription, and Edits ties them to an Instagram account.

- **Two engines behind one interface.** Where the phone has a system recogniser (Google's
  ML Kit speech API covers Android 12 and later in its basic mode), use it: nothing to ship.
  Everywhere else, and for languages the system lacks, use open model packs run with
  sherpa-onnx. Open models exist today for Hindi, Tamil, Telugu, Malayalam, Kannada and others,
  at roughly 30 to 100 MB per language for the small ones and about 360 MB for the larger.
- **A caption track**, not loose text boxes: one lane, one style for the whole track, edited as
  a list. Word-level timing so the current word can be highlighted.
- **Subtitle files in and out** (SRT), burned in or exported alongside.
- **Bilingual captions** as a second line, translated on the device.
- **Mixed-language speech** (Hindi-English and similar) as a named test case, because that is
  how many people talk and where generic models are weakest.

Size: L. Risks: accuracy varies a lot between models and languages, so build a fixed test set
per language and publish the word error rates; word-level timestamps are not available from
every model; each model has its own licence to check.

Decided, 30 December 2026: the app downloads packs itself, which means it holds the internet
permission from 0.4 on. The other route (each pack as a separate add-on app, so the editor's
permission list never changed) was turned down as too awkward to use. What keeps the promise
now is not the missing permission but the code: one class makes network requests, it only
fetches files listed in the catalogue, and each file is checked against a checksum.

### Bet B: tools for people who talk to camera

These fall out of the same speech and audio analysis and need no model beyond Bet A's.

| Item | What it does | Size | Release |
|---|---|---|---|
| **Remove silences** | Finds pauses, shows them on the timeline, removes them in one tap with a padding control. **Done in 0.4** as Cut pauses, one clip at a time; needs no language pack | S to M | 0.4 |
| **Punch-in cuts** | Alternates a slight zoom on each sentence so jump cuts look intended. **Done in 0.5**: on the sentences of a captioned clip, or on every other jump cut after Cut pauses. It zooms on the centre of the frame, not on the face | S, after keyframes | 0.5 |
| **Edit by transcript** | Delete a sentence in the caption list and the video cuts with it | M | 0.7 |
| **Filler words** | Marks "um" and repeated starts for review; never deletes without asking | M | after 0.7 |

### Bet C: the file looks right where it lands

| Item | What it does | Size | Release |
|---|---|---|---|
| **Safe-zone guides** | Shows where each platform's buttons and captions cover the frame, per destination. **Done in 0.3** for Reels, Shorts and TikTok. No Status guide: WhatsApp publishes no figures, so they need measuring on phones | S | 0.3 |
| **Export check** | Reopens the finished file, checks it against the preset (size, frame rate, length, codecs, file size) and shows a tick list with the platform setting to flip. **Done in 0.3.** Bitrate is not judged separately; file size against the platform's limit is | S to M | 0.3 |
| **Cover frame** | Pick the cover in the editor and export it as an image alongside the video. **Done in 0.3**; the image is saved on request from the export screen, cut from the finished video | S | 0.3 |
| **Smart Status splits** | Splits at a pause or a cut near 90 seconds instead of exactly at 90, with optional "1/3" badges and correct share order | M | 0.6 |
| **One edit, every shape** | "Duplicate as 1:1 / 4:5 / 16:9" with per-shape layout overrides, exported in one batch | M | 0.6 |
| **Loudness** | Measures the mix and normalises it with a limiter so videos are not quiet or clipped after upload | S to M | 0.7 |
| **HDR done properly** | First verify tone-mapping on real HDR footage (R1). Then add an HDR Reels preset: Instagram's own creator guidance now recommends 2K, HDR and 60 fps, which the current 1080p SDR preset undershoots | L | 0.7 |

One limit to be plain about: Instagram gives priority processing to videos shared from Edits.
No preset can match that. Cuts can only make sure the file it hands over is the best one
Instagram will accept.

### Bet D: templates as files (0.5)

CapCut's templates need its servers and its feed. Cuts can do the useful half with neither.

- **A template is a small file**: the project with the media removed. Slot lengths, moves,
  filters, transitions, text styles, placeholder text and beat markers stay; clips do not.
- **"Save as template"** from any project; **"Use template"** asks for the right number of
  clips and fills the slots.
- **Opens from anywhere**: tap the file in WhatsApp, a file manager or a browser download and
  Cuts opens it. Sharing a template shares the app.
- **A starter set** of 15 to 20 templates bundled with the app, made in the app.
- **Project bundles**: one file containing a project and its media, for backup or moving to a
  new phone.
- Later, outside the app: a public repository of community templates. The app still needs no
  network.

Size: M. The project format is already serialisable; this is mostly interface work, plus strict
validation because template files come from strangers.

**Built in 0.5.** Save as template, use template, open from another app, share, eighteen
starters, and project files. [docs/TEMPLATES.md](TEMPLATES.md) has the formats and how they are
checked. Three things differ from the plan above:

- **Beat markers are not kept.** In Cuts they belong to a piece of music, and a template leaves
  music out. The rhythm stays in the lengths of the shots.
- **The starter templates were written in code**, with the same pieces a project is made of,
  not made by hand in the editor. None has music.
- **"Tap the file in WhatsApp" was not tried.** The test hands the app the request such an app
  sends, and Android does offer Cuts for it. Whether each chat and file app sends that request
  for a file type it has never heard of is for real phones to show.

### Bet E: speed as a feature

| Item | What it does | Size | Release |
|---|---|---|---|
| **Published benchmarks** | The same 60-second project exported on the test phones, every release, in the README | S, recurring | from 0.2 |
| **Baseline profile and macrobenchmarks** | Faster cold start, and a regression alarm for timeline scrolling. **Partly in 0.3:** a hand-written profile covering the app's own code ships, unmeasured. A generated profile and the benchmarks need a phone | S | 0.3 |
| **Low-memory mode** | Fewer decoders, smaller caches and a 540p preview on phones with 4 GB or less. **Done** across 0.2 and 0.3, except "fewer decoders": the number in use follows from the edit, and R1 will show whether that needs a cap | S to M | 0.3 |
| **Storage screen** | Shows what proxies, caches and drafts cost, with one-tap cleanup. **Done in 0.2**, in Settings | S | 0.4 |
| **Heat and battery awareness** | Slows a long export instead of letting the phone throttle or the system kill it | S | 0.6 |
| **Fast export for simple edits** | When a section has no effects and already matches the output format, copy it instead of re-encoding | M, device-dependent | 0.7 |

## Later: widen (1.0 onward)

Order these by what users ask for once the app is in their hands.

- **Cut-out and background replacement** on the device, using an open segmentation model.
- **Stickers and text that follow a subject**; **auto-reframe** when changing shape.
- **Face blur** for filming in public.
- **Voice-over from text** using the phone's installed voices.
- **Stabilisation.** Hard without gyroscope data; treat as research.
- **Camera with a teleprompter** that scrolls the script from the caption list.
- **Brand kit**: saved colours, fonts, logo and intro/outro clips reused across projects.
- **Tablet, foldable and keyboard layouts.**
- **Effect packs as files**: shaders shared the same way as templates.

## What not to build

- **Cloud video generation.** It is where CapCut spent 2026, and it needs servers, credits and
  therefore a paywall.
- **An in-app feed or inspiration tab.** Needs accounts, moderation and a network permission.
- **Cloud sync.** Project bundles cover moving between phones without a server.
- **A licensed music library.** Licensing costs money that has to come from users.
- **Anything with a usage counter.**

## How to tell it is working

Set the actual thresholds after the R3 measurements; these are the things to track.

- Time from first launch to first exported video for someone who has never seen the app.
- Preview frame rate and export speed on each test phone, per release.
- Crash-free sessions, from the reports users choose to share.
- Install size without language packs (0.1 is 4.3 MB).
- Caption word error rate per language on the fixed test set.
- Share of exports that pass the export check first time.

## Risks and open decisions

- **Media3's preview player is experimental.** Its API can change and multi-video preview is
  unfinished. Keep Media3 behind the existing engine classes, and budget time each release for
  upgrades.
- **Two builds.** ML Kit is not open source, so the F-Droid build must use open models only.
  Keep the speech and segmentation engines behind interfaces from the first commit.
- **Model downloads against the no-internet promise.** Decided in favour of downloading in the
  app; see Bet A. The cost is that "it cannot reach the internet" is no longer something a
  person can check from the permission list. A second build without the permission, taking
  packs from a file, would win that back for the people who care most.
- **Licence.** A copyleft licence stops someone taking the code, closing it and adding a
  paywall; a permissive one makes reuse by others easier. Pick before accepting contributions.
- **Who pays.** With nothing paywalled, the project runs on volunteer time, donations or
  sponsorship. That limits pace, which is another reason not to race Edits on feature count.
- **Edits moves every few weeks.** Any table-stakes item may be matched or bettered before it
  ships. The five bets are chosen because Meta and ByteDance have reasons not to copy them.

## Known limits

The item that fixes each is in brackets.

- Not yet run on a physical phone; photo-picker import is untested (R1).
- The Android 15 path of the export service, and its daily time allowance, are untested: the
  emulator used runs Android 13 (R1).
- Opening a second draft while another is exporting can leave the preview short of a hardware
  decoder on phones with few of them (R1 will show how common that is).
- Reverse is limited to clips of a minute, has not run at 1080p or on HDR footage, and goes
  through each phone's raw-frame formats, which only real hardware can prove (R1).
- Beat finding has only heard generated music (R1). There is no beat-matched auto-cut yet:
  beats are something to snap to, not something that edits for you.
- The trim preview shows the source frame, without the clip's filter or framing.
- Backwards copies and frozen frames stay in the draft's folder until the draft is deleted,
  even after the clip that used them is removed.
- There is no safe-area guide for WhatsApp Status.
- Transitions are dip-style, not true cross-dissolves (T7).
- Variable-frame-rate footage is capped at the preset's rate, not resampled to a constant rate
  (the R1 device pass will show whether this matters).
- No licence file, English-only interface (R6, R7, T11).
- Captions: in Indian languages the packs get a quarter to a half of the words wrong on clear
  read speech, and will do worse on real talk; words inside a caption are timed by length, not
  measured; a typed caption that overlaps a spoken one hides it until the next one starts;
  captions made while the editor is closed are lost if the app is killed before the draft is
  opened again; the second line has to be typed or imported, not translated for you.
- Ten Indian languages that packs exist for are not offered: nine (Odia, Bodo, Dogri, Konkani,
  Kashmiri, Maithili, Manipuri, Sanskrit, Santali) because there were no test recordings to
  measure them on, or the recordings could not be fetched, and Sindhi because its pack scored
  badly, probably over a difference of script that was not looked into.
- Speech recognition has only run on an emulator, where it is hundreds of times slower than a
  phone. How fast it is, how much memory it needs and how hot it runs on real phones is
  unknown (R1).
- Cut pauses works on one clip at a time and does not ripple layers or music that sit over the
  clip: they stay where they were on the timeline.
- Keyframes: a keyframe cannot be dragged along the timeline; colour and filters cannot be
  keyframed; a video dropped into a template shot is always used from its start.
- Speed curves: the points of a shape can be raised and lowered but not added or slid; the
  pitch of the sound follows the speed; a curve is played as steps a tenth of a second long,
  and nobody has yet listened to how that sounds on a phone (R1).
- Punch-ins zoom on the middle of the frame. Following a face needs tracking (1.0 onward).
- Opening a project file copies all its media into the app. There is no way yet to open one
  in place, and files over 4 GB are untried.
- Text that arrives word by word splits on spaces, so it does nothing useful for scripts written
  without them (Chinese, Japanese, Thai).

## Sources

Rivals
- CapCut Help, free features moving to paid: https://www.capcut.com/help/payment-for-additional-features and https://www.capcut.com/help/why-is-this-feature-now-paid
- Pixflow, what changed in CapCut in 2026: https://pixflow.net/blog/capcut-2026-update/
- Vidpros, CapCut free-plan limits: https://vidpros.com/capcut-pro-vs-free/
- CapCut availability by country, December 2026: https://videodubber.ai/blogs/capcut-ban-status and https://argil.ai/blog/is-capcut-getting-banned
- Meta, Edits announcement and update log: https://about.fb.com/news/2025/04/introducing-edits/
- SocialBee, Instagram and Edits updates to December 2026: https://socialbee.com/blog/instagram-updates/
- FoneArena, Edits bilingual captions and overlays: https://www.fonearena.com/blog/486573/instagram-edits-bilingual-captions-overlay-templates-clip-lock-seasonal-sound-effects.html
- Hypebeast, Edits beat markers and AI assistant: https://hypebeast.com/2026/6/instagram-edits-app-adds-beat-markers-and-ai-tools
- Digital Trends, Edits for Mac: https://www.digitaltrends.com/computing/instagram-brings-its-edits-app-to-mac-with-free-4k-exports-and-multi-layer-edits/
- Pixflow, InShot in 2026: https://pixflow.net/blog/inshot-app-review/
- BlitzCut, VN auto captions: https://blitzcutai.com/blog/vn-video-editor-auto-captions-review-2026
- KineMaster, what subscriptions unlock across apps: https://kinemaster.com/blog/Video-app-price-comparison
- F-Droid listings: https://f-droid.org/en/packages/org.videomator/ , https://f-droid.org/en/packages/com.tharunbirla.librecuts/ , https://f-droid.org/packages/io.github.devhyper.openvideoeditor

Platforms
- Instagram for Creators, recommended export settings and priority processing: https://creators.instagram.com/blog/best-camera-settings-instagram-reels
- Engineering at Meta, HDR video in Reels: https://engineering.fb.com/2023/07/17/video-engineering/hdr-video-reels-meta/
- Google Ads Help, video ad specs with the vertical safe-zone diagram (the Shorts guide): https://support.google.com/google-ads/answer/13547298 and https://services.google.com/fh/files/misc/universalsafezones-youtube.pdf
- Strike Social, safe-zone margins for Reels, Shorts and TikTok ads, quoting Meta's Ads Guide and Google's diagram: https://strikesocial.com/blog/maximize-ad-visibility-and-cut-through-the-noise-with-safe-zone-guides

Engineering
- Android Developers, CompositionPlayer guide (supported and in-development cases): https://developer.android.com/media/media3/transformer/compositionplayer
- Google, ML Kit speech recognition API: https://developers.google.com/ml-kit/genai/speech-recognition/android
- Google Developers Blog, on-device speech recognition: https://developers.googleblog.com/en/on-device-speech-recognition-and-text-to-speech-in-google-ai-edge-gallery/
- Open speech model packs for Indian languages: https://huggingface.co/ippocode/indic-asr-onnx and https://huggingface.co/Prahaladha/hima-asr
- Analytics India Magazine, small multilingual speech models: https://analyticsindiamag.com/ai-news/telegram-just-open-sourced-a-family-of-tiny-speech-models
- Media3 1.11.2 source, read directly for `MultipleInputVideoGraph`, `SingleColorLut`, `Crop` and `SpeedProvider`
