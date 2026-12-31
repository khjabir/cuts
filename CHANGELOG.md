# Changelog

## 0.5.0 (31 December 2026)

Motion: things that change over time, and edits that can be handed on.

- **Keyframes** on clips, photos, text, stickers and picture layers: position, size, turn and
  opacity. Add one, move the playhead, move the picture, and Cuts adds the second and travels
  between them. Each keyframe can leave smoothly, evenly, or with a jump. They show as
  diamonds on the timeline.
- **Keyframes belong to the footage, not the timeline.** Trim a clip, split it, cut its pauses
  or change its speed, and each keyframe is still on the picture it was set on. A split leaves
  both halves looking exactly as the whole did.
- **Clips can fade.** Opacity is new for clips; a see-through clip shows the background colour,
  or its own blurred backdrop.
- **Speed curves.** Seven shapes (speed up, slow down, hero, slow middle, montage, flash in,
  flash out) and a graph to drag the points on. The filmstrip, captions and cut pauses all
  follow the curve. On a curve the sound follows the speed, like a record slowing down;
  keeping the voice's pitch is for clips at one speed.
- **Volume that changes over time**, on clips and on music and voice-overs: add points and the
  volume travels between them. On music the line is drawn on the bar.
- **Punch in.** On a talking clip with captions, the picture jumps a little closer at every
  other sentence, so one take reads as a cut sequence. After Cut pauses, it does the same on
  every other jump cut.
- **Templates.** Any edit can be saved without its footage (More → Save as template) and
  filled with other clips later. A template is a file of a few kilobytes that can be sent
  through any app and opened by tapping it. Eighteen come with the app.
- **Project files.** More → Save project file puts a project and all its media in one file,
  for backup or another phone.
- Template and project files are read as if a stranger made them: every number is pulled into
  range, nothing in them can point at a file on the phone, and a file that isn't one is
  refused in words. [docs/TEMPLATES.md](docs/TEMPLATES.md) has the formats and the checks.
- Fixed: a tap on Play could be lost if it landed in the half second in which the preview was
  replacing a player that had been slow to shut down. The tap is now remembered.
- Fixed: on a phone with no app for choosing files, any tool that asks for one (music,
  subtitle files, and now templates and project files) closed Cuts. It now says the phone has
  none. Nearly every phone has one; the test emulator does not, which is how this was found.
- Changed: choosing one speed for a clip now also takes a speed curve off it. Splitting a
  photo now gives two photos that each start their own clock, which is what their keyframes
  count from.
- Not built, and why: beat markers in templates (they belong to the music, which a template
  leaves out); keyframes for colour or filters; adding or sliding points on a speed curve
  (the shapes' own points can be dragged up and down, not sideways); a template gallery beyond
  the phone. Starter templates were written in code, not made by hand in the editor.

## 0.4.1 (31 December 2026)

Finishes 0.4: captions in Indian languages, a second line, and the loose ends from the first
release of it.

- **Packs made for twelve Indian languages:** Hindi, Bengali, Marathi, Telugu, Tamil, Gujarati,
  Urdu, Kannada, Malayalam, Punjabi, Assamese and Nepali. Each is a 53 MB download (Shruti,
  by Udgam Labs, Apache 2.0) and also knows English, so speech that mixes the two is fine.
  Hindi and Tamil also have a larger, slower and more accurate pack.
- **Every pack says how it did.** Each was run on forty public test recordings per language,
  and the app shows the result beside it: for Hindi, 25 words in 100 wrong. All the figures,
  and how they were measured, are in [docs/SPEECH_PACKS.md](docs/SPEECH_PACKS.md).
- **The general packs are no longer offered for Indian languages.** Measured, the small one
  got Hindi almost entirely wrong, inventing English sentences. 0.4.0 offered it for Hindi,
  Tamil and others; that was a mistake.
- **Choose the language first.** Auto captions now asks what is spoken and lists the packs
  that hear it, best first.
- **A second line under captions**, for a translation. Type it when you edit a caption, or
  open a translated .srt file and each caption takes the line that matches its time. It is
  written into saved .srt files and can be hidden. Cuts does not translate for you: the only
  translator small enough to try gave fluent nonsense on Hindi and Tamil (the page above has
  the details).
- **A stuck model no longer fills a caption with one word.** Speech models sometimes repeat a
  word or phrase until they run out of room ("every every every every"). Runs like that are
  now cut to two.
- **The larger general pack is gone.** "Many languages · better" (161 MB) was measured against
  the small one on English and was no better, so there was nothing to justify the download.
  If it was on your phone, it is removed and the space given back.
- **Downloads name an exact revision** of every file, so what is fetched later is what was
  checked now.
- Not built, and why: the phone's own built-in recogniser as a second engine. Nothing here can
  run it, and code for it would have shipped untested.

## 0.4.0 (30 December 2026)

"Words": the third release from the [roadmap](docs/ROADMAP.md). Captions made on the phone, the
pauses cut out of talking clips, and more to do with text.

- **Auto captions, on the phone.** Tap Captions, then Auto captions: the app listens to your
  clips, voice-overs and detached sound and writes down what is said. Nothing is uploaded, and
  there is no limit on length and no account. You can keep editing while it listens.
- **Language packs.** Captions need a speech model, which is too big to ship inside the app, so
  the app downloads the one you choose: 104 MB or 161 MB, once. Downloads resume if they are
  interrupted and every file is checked against a known checksum before it is used. Two packs
  to start with, both OpenAI's Whisper (MIT licence) covering English and many other languages;
  Settings lists them and deletes them.
- **This is the first version that can use the internet.** It asks for the pack files and
  nothing else. See Privacy in the README for exactly what that means.
- **Captions belong to the footage.** What was heard is stored against the clip it was heard
  in, so captions follow a clip when you trim it, move it, change its speed, split it or cut
  its pauses. Muted clips show none.
- **A caption track.** One lane on the timeline, one style for the whole track: font, look,
  colours, size, height on screen, how many words show at once, and how the word being spoken
  is picked out (a colour, a block behind it, or nothing).
- **Fix what was misheard.** Tap a caption on the lane or in the list and retype it. Type
  captions of your own anywhere, and move or stretch them.
- **Subtitle files.** Open a .srt or .vtt file to use as captions; save the captions as .srt.
- **Cut pauses.** Select a talking clip, tap Cut pauses: the app finds where the talking is,
  shades the pauses on the clip, and removes them in one step. Two controls: how long a pause
  has to be, and how much quiet to leave around each phrase. This needs no language pack.
- **Fonts that ship with the app:** Rounded and Chunky (Baloo 2, which also covers Devanagari,
  Tamil, Telugu, Malayalam, Kannada, Bengali, Gujarati and Gurmukhi) and Poster (Anton). They
  look the same on every phone.
- **Text that arrives word by word**, or letter by letter as if typed.
- **More movement for text and stickers:** in from the left or right, spin, bounce; and four
  that repeat while the layer shows (pulse, float, wiggle, blink).
- **Saved text styles.** Save a text's whole look and use it again in any project.
- **Fixed: long clips were cut short on the timeline.** A clip, sound or layer wider than one
  screen of timeline was drawn only one screen wide, and vanished as you scrolled along it.
  This has been wrong since 0.1 and was missed because every test clip was a few seconds long.
  Timeline items are now laid out at their true width, and a test scrolls to the end of a
  clip more than two screens long to check.
- The download is now one file per kind of phone processor, because the speech engine is
  native code. `Cuts-0.4.0-arm64-v8a.apk` is the one for most phones; `armeabi-v7a` is for
  older 32-bit ones.

Checked on an Android 13 emulator only: 122 unit tests and 36 on-device tests, each of which
has passed on this build, though not all in one run (the README says exactly what happened).

Known gaps in this release: the two packs are general ones and are weak on Indian languages
(packs trained for Hindi, Tamil and others exist and are next); words within a caption are
timed by their length, not measured, because these models don't report word times; translated
second-line captions and the phone's built-in recogniser are not done. Speech recognition has
only been run on an emulator.

## 0.3.0 (30 December 2026)

"Rhythm": the second release from the [roadmap](docs/ROADMAP.md). Cutting to music, the editing
moves people expect, and checks that the file is right for where it is going.

- **Reorder by dragging.** Hold a clip on the timeline (or tap Reorder) and the clips become a
  row of equal tiles: hold one, drag it, let go. One step to undo. Move left and Move right are
  still there.
- **See the frame you are trimming to.** While a trim handle is dragged, the preview shows the
  exact frame the cut will land on.
- **Waveforms** on music, voice-overs and detached audio.
- **Beats.** Select a sound, tap Beats, then Find beats: the app listens to the bass, middle and
  treble separately and marks the beat. Or play the sound and tap Mark in time. Fewer and More
  halve and double the markers; the arrows step the playhead from beat to beat.
- **Snapping.** Clip ends snap to beats as you trim. Text, stickers and sounds snap to beats,
  cuts and the playhead as you drag them, with a tick you can feel.
- **Freeze frame.** Holds the frame under the playhead for two seconds as a still that keeps the
  clip's filter, colour and framing.
- **Reverse.** Plays a clip backwards, sound included, by writing a backwards copy of it (clips
  up to a minute). Tapping it again goes back to the original footage, not through another
  re-encode.
- **Safe-area guides** for Reels, Shorts and TikTok: shades the parts of a vertical video that
  the app's own buttons and captions cover. In Canvas, on 9:16 projects.
- **Export check.** After an export the file is opened again and compared with what was asked
  for: picture size, frame rate, length against the platform's limit, codecs and file size,
  with the setting to switch on in the destination app.
- **Cover.** Tap Cover to choose the cover frame (a flag marks it on the ruler). The draft uses
  it, and Save cover on the export screen saves that frame, taken from the finished video, to
  Pictures/Cuts.
- **Lighter on memory.** Phones with 4 GB or less keep smaller picture caches, and every phone
  lets them go when Android says memory is short or the app leaves the screen.
- A baseline profile for the app's own code, so first launches run compiled code. Its effect
  has not been measured yet.
- Fixed: messages shown while the export screen was open ("WhatsApp isn't installed") were
  drawn underneath it and could not be seen.

Known gaps in this release are listed in the [README](README.md#status).

## 0.2.0 (30 December 2026)

The first release from the [roadmap](docs/ROADMAP.md): making the app dependable before making
it bigger.

- **Exports survive leaving the app.** Rendering runs under a foreground service with a
  progress notification and a Cancel button, and holds the phone awake until it is done. An
  export cut short by the app being killed is reported at the next launch.
- **Export speed is shown and recorded**: "Rendered in 14 s · 2.1× real time".
- **Lighter preview copies** of heavy footage are made in the background, with a keyframe every
  half second so scrubbing lands quickly. Phones with 4 GB of memory or less get a 540p preview
  and copies of anything above 720p.
- **Missing footage no longer breaks a draft.** The editor lists what cannot be found and lets
  you point each gap at a file or remove it.
- **Keep a copy of what I import**, off by default, in the new Settings screen.
- **Crash reports and a diagnostics report** that you share yourself; nothing is sent
  automatically.
- **Storage** in Settings: what drafts and preview copies cost, with one-tap clearing.
- Release builds sign with your own key from `keystore.properties`.
- A CI workflow for GitHub Actions in `docs/ci/github-actions.yml`. It has not been run yet;
  copy it to `.github/workflows/ci.yml` to switch it on.
- Fixed: a blurred background drew one black frame at the start of every clip.
- Fixed: pausing now lands on the exact frame under the playhead.

New permissions: notifications (asked at the first export), foreground service and wake lock
(granted at install). Still no internet permission.

## 0.1.0 (30 December 2026)

First version: timeline editing, filters and colour, text, stickers, picture layers, music and
voice-over, transitions, canvas shapes, and export presets for Instagram Reels, YouTube Shorts,
WhatsApp Status, WhatsApp chat and TikTok.
