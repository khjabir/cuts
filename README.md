# Cuts

A video editor for Android, built for Reels, Shorts and WhatsApp Status. One timeline, one row
of tools, no account, no watermark, nothing behind a paywall.

Native Kotlin and Jetpack Compose on top of AndroidX Media3: hardware decode, OpenGL effects and
hardware encode, with frames staying on the GPU the whole way in preview and export.

| Editor | Filters | Canvas | Export |
|---|---|---|---|
| ![Editor](docs/screens/editor.png) | ![Filters](docs/screens/filters.png) | ![Canvas](docs/screens/canvas.png) | ![Export](docs/screens/export.png) |

| Beats | Reorder | Safe area | Export check |
|---|---|---|---|
| ![Beats](docs/screens/beats.png) | ![Reorder](docs/screens/reorder.png) | ![Safe area](docs/screens/safe-area.png) | ![Export check](docs/screens/export-check.png) |

| Choosing a language pack | Captions | Two lines | Cut pauses |
|---|---|---|---|
| ![Language packs](docs/screens/caption-packs.png) | ![Captions](docs/screens/captions.png) | ![Two lines](docs/screens/caption-two-lines.png) | ![Cut pauses](docs/screens/cut-pauses.png) |

| Keyframes | Speed curve | Punch in | Templates |
|---|---|---|---|
| ![Keyframes](docs/screens/keyframes.png) | ![Speed curve](docs/screens/speed-curve.png) | ![Punch in](docs/screens/punch-in.png) | ![Templates](docs/screens/templates.png) |

## Status

Version 0.5.0. Everything below was checked on an Android 13 emulator with software graphics,
not on a phone.

Checked:

- 178 unit tests pass: timeline editing, render maths, export planning, media relinking,
  reordering, snapping, freeze frames, reversing, covers, the export check, beat finding,
  captions (grouping words, following trims, speed and moves, corrections, second lines,
  subtitle files), cutting pauses, text that arrives word by word, movement, saved styles, the
  list of language packs (every file pinned to a revision with a checksum; no pack offered
  for a language it did badly in), keyframes and volume points (through trims, splits, speed
  changes and reversing), speed curves (the app's arithmetic against the player's), punch-ins,
  templates, and project files, including files built to break the reader.
- 47 tests on the emulator pass, all in one run of 47 minutes, on the build that is delivered here:
  - **Motion.** A clip with keyframes is exported and the frames read back: the picture is in
    the middle at the start, has moved up a second later, and has faded into the background by
    the end, while a text box travels from the bottom of the frame to the top. A clip on a
    speed curve is exported and the right frame of the footage is on screen at the right
    moment (the test clip's frames are numbered), and sound and picture end together. The
    editor's own player plays a clip on a curve.
  - **Templates and project files.** A template is filled with a video and a photo and the
    result exports. A template file is read from storage; a file that isn't one is refused. A
    project file takes a draft and its media to a new draft, each file copied once and
    readable. Android offers Cuts for a template file handed over by another app, and opening
    it adds the template.
  - **Through the real screen:** a keyframe added, the playhead moved, the picture dragged and
    a second keyframe made by that; a speed curve chosen; a punch-in on a jump cut; the edit
    saved as a template. And Save project file on a system with no file-choosing screen: it
    used to close the app, and now says there is none.
  - **Speech.** In a fourteen-second clip of someone reading, the voice detector finds the two
    sentences and the pause between them. With the English pack, the opening words come back
    right. With the Hindi pack, three seconds of Hindi from a public test set come back as
    Hindi, one word off what was said, the same as on a computer.
  - **Downloads**, against a stand-in host on the test computer: a whole pack, checked; a
    download that stopped half-way, carried on from where it stopped; a host that can't carry
    on; a file with the wrong checksum, refused and not kept; cancelling.
  - **Captions.** Drawn with the spoken word picked out and a second line under it; burned
    into an exported MP4 at the moments their words are spoken, and gone in the pauses; still
    in step after the pauses are cut out of the clip.
  - **Fonts.** The fonts that ship with the app draw Latin and eight Indian scripts.
  - **Through the real screen:** English captions made, one corrected, the style changed, one
    typed, all hidden. Hindi chosen, the Hindi pack downloaded inside the app (its real files,
    from the stand-in host, checksums checked), Hindi captions made with it, and a second
    line typed under one. The pause in a clip found, cut and undone; a clip more than two
    screens long scrolled to its end.
- **Each language pack was measured** on a computer before it went on the list: forty public
  test recordings per language, through the same steps the app uses. The figures, and what
  was tried and left out, are in [docs/SPEECH_PACKS.md](docs/SPEECH_PACKS.md).
- **A real download inside the app** (done on 0.4.1; the download code has not changed since).
  A debug build fetched the Bengali pack from
  huggingface.co over HTTPS, and the five files that arrived on the device matched their
  checksums. One caveat: the only way out of the test machine is a proxy that inspects
  traffic, so it was that proxy's certificate the app checked, not the host's own. A debug
  build can be told to trust such a certificate; a release build cannot.
- The minified release build was tried by hand: the templates screen opened and showed a
  built-in template; in a draft with Hindi captions a keyframe was added and a second made by
  dragging the picture; a speed curve was chosen and the clip played through it to its end; the
  edit was saved as a template and was there in the list afterwards. Save project file was
  asked for too: this emulator has no screen for choosing where a file goes, and Cuts said so
  and stayed open. No crashes.

Not checked:

- **It has never run on a physical phone.** Real GPUs and hardware codecs behave differently
  from an emulator, and preview smoothness could not be judged at all.
- **How a speed curve sounds.** The emulator has no sound output and nobody has listened. A
  curve is played in steps a tenth of a second long with the pitch following the speed; the
  test shows the sound is there and the right length, not that it is pleasant.
- **Tapping a template in WhatsApp or a file manager.** The test sends the app what such an
  app sends. Whether each of them does send it for a file type it has never heard of is not
  known. *Open a file* on the templates screen works whatever they do.
- **Choosing clips for a template through the system photo picker**, for the same reason as
  importing (below): the test hands the files over directly.
- **Project files with real footage.** The round trip was done with a few megabytes. Gigabytes,
  and files over 4 GB, are untried.
- **Saving and opening a project file through Android's own file screen.** The emulator image
  has none. Writing and reading the file were run on the device against the app's own storage.
- **Keyframes on 4K footage, and a 4x speed curve on a phone's decoder.**
- **How fast captions are on a phone, and how much memory and battery they take.** Nobody
  knows yet. On a two-core computer the small packs read speech six to fourteen times faster
  than it is spoken and use about 300 MB; the two heavy packs are slower than the speech
  itself and use nearly 1 GB. The emulator is hundreds of times slower than that and says
  nothing about phones. The heavy packs have never run on Android at all.
- **A download in the release build, on a real connection.** See the caveat above. Carrying
  on an interrupted download was proved against the stand-in host only; the real host was
  checked from a computer to honour such requests.
- **Languages on a device.** English and Hindi were run on the emulator. The other eleven
  Indian-language packs were measured on a computer only; they are the same kind of model
  loaded the same way.
- **Captions on real recordings:** music under speech, noise, two people talking at once.
- **Whether the Indian scripts are shaped correctly.** The tests prove the app's own fonts are
  used and that letters are drawn. Whether every conjunct is right needs a reader of each.
- **Opening and saving subtitle files through Android's file picker.** Reading and writing the
  format is unit-tested; the picker step was not driven.
- **Android 14 and 15 behaviour of background work** (export, downloads, captioning). Only
  Android 13 was run.
- **Importing through the system photo picker.** The emulator image could not serve picker
  files to any app, so that step was only exercised with files handed to the app directly.
- **Reverse at 1080p.** The emulator's software encoder stalled on Full HD frames, so reverse
  was proved frame for frame only at 640 by 360. HDR clips are untested.
- **Beat finding on real songs.** It was tested on generated music. Tapping the beats in by
  hand is the fallback.
- **The tick on snapping**, since the emulator has no vibration motor.
- **Safe-area figures.** Instagram's and YouTube's are the ones each publishes for vertical
  ads. TikTok's are widely quoted measurements, not published figures. WhatsApp publishes none,
  so there is no Status guide.
- A frozen frame is read by a different decoder path from the moving picture and may differ
  very slightly in colour on some phones.

Expect rough edges. [docs/ROADMAP.md](docs/ROADMAP.md) lists what is known to be missing, and
[CHANGELOG.md](CHANGELOG.md) what each version added.

## What it does

**Timeline**
- Import videos and photos together; trim with handles, split, duplicate, delete
- Hold a clip to reorder by dragging; the preview shows the exact frame under a trim handle
- Freeze a frame; play a clip backwards
- Pinch to zoom the timeline, scrub with one thumb, frame thumbnails on every clip
- Undo and redo for everything; projects save themselves; drafts with a cover you choose

**Picture**
- Canvas in 9:16, 4:5, 1:1, 16:9, 3:4 or 4:3, with a coloured or blurred background
- Fit or fill, then drag, pinch and twist the clip directly on the preview; mirror and flip
- 11 filters with strength, plus brightness, contrast, saturation, warmth, tint and fade
- Speed from 0.25x to 4x with optional pitch correction, or a speed curve: seven shapes, and a
  graph to drag
- Keyframes for position, size, turn and opacity on clips, photos and layers; they stay on the
  footage through trims, splits and speed changes
- Punch in: a slight zoom on every other sentence, or every other jump cut
- Slow zoom and pan motion for clips and stills
- Transitions on any cut: fade, flash, zoom, slide, spin

**Captions and speech**
- Auto captions made on the phone from the sound of your clips and voice-overs: no upload, no
  account, no limit on length. A language pack is downloaded once
- Packs made for Hindi, Bengali, Marathi, Telugu, Tamil, Gujarati, Urdu, Kannada, Malayalam,
  Punjabi, Assamese and Nepali (53 MB each), and one for English and other world languages
  (104 MB). Each shows how it did on test recordings; [the figures](docs/SPEECH_PACKS.md)
- Captions stay with their footage through trims, moves, splits and speed changes
- One caption track with one style; the word being spoken can be picked out
- A second line under each caption for a translation: typed, or taken from a subtitle file
- Tap a caption to correct it; type your own; open or save subtitle files (.srt)
- Cut pauses: finds the gaps in a talking clip and removes them in one step

**Text and layers**
- Text in twelve typefaces with shadow, outline, box and label looks, any colour, three
  alignments. Three of the typefaces ship with the app, and two of those cover eight Indian
  scripts as well as Latin
- Text can arrive word by word or as if typed; a text's whole look can be saved and reused
- Emoji stickers and picture-in-picture images
- Move, scale and rotate layers on the preview. Nine ways to arrive and leave, and four kinds of
  movement that repeat while a layer shows
- Layers sit on timeline lanes: drag to move, drag the ends to trim, split at the playhead

**Sound**
- Music from the phone, sound from any video, voice-over recorded against the picture
- Volume up to 200%, fades in and out, mute, detach a clip's audio onto its own lane
- Volume that changes over time: add points and it travels between them
- Waveforms on every sound; beats found automatically or tapped in by hand
- Cuts, text, stickers and sounds snap to the beat

**Templates and project files**
- Save any edit as a template, without its footage, and fill it with other clips later
- Eighteen templates come with the app; a template is a small file that can be sent through any
  app and opened by tapping it
- Save a project and all its media as one file, for backup or another phone
- Both kinds of file are read as if a stranger made them: [how](docs/TEMPLATES.md)

**Export**
- Presets for Instagram Reels, YouTube Shorts, WhatsApp Status, WhatsApp chat and TikTok, plus
  full manual control (480p to 4K, 24 to 60 fps, H.264 or HEVC)
- WhatsApp Status exports are split into 90-second parts automatically
- Warnings when the project is a shape or length the platform will not treat well
- Saved to Movies/Cuts, then one tap to open the destination app with the video attached
- Exports carry on when you leave the app, with progress and Cancel in the notification shade
- Safe-area guides show what Reels, Shorts and TikTok will cover with their own buttons
- Every finished file is read back and checked against what was asked for
- The cover frame can be saved as a picture, taken from the finished video

**Dependability**
- Heavy footage (4K, slow motion; 1080p on small phones) gets a lighter copy for the preview,
  made in the background. Export always reads the original
- If footage a draft uses is deleted, the draft says so and lets you find each file again or
  drop it; every cut and setting is kept
- Optional private copies of everything you import, so gallery clean-ups cannot break a draft
- After a crash, the next launch offers to share the report. Settings has a diagnostics report
  and shows what drafts and preview copies cost in storage

| Destination | Output | Why |
|---|---|---|
| Instagram Reels | 1080p, 30 fps, H.264, ~12 Mbps | Matches Instagram's preferred input so its re-encode does the least damage |
| YouTube Shorts | 1080p, up to 60 fps, ~12 to 18 Mbps | Shorts cap at 1080p; bitrate sits above YouTube's recommendation |
| WhatsApp Status | 720p, 30 fps, ~3.5 Mbps, 90 s parts | Status has no HD and a 90-second limit |
| WhatsApp chat | 720p, sized to stay under 64 MB | Sends on any connection without being refused |
| TikTok | 1080p, up to 60 fps | |
| Custom | You choose | |

The research behind these numbers, and behind the feature set, is in
[docs/RESEARCH.md](docs/RESEARCH.md).

## Build and run

You need Android Studio (a version that supports Android Gradle Plugin 9.5) or JDK 17+ and the
Android SDK. The phone needs Android 10 or newer.

```
./gradlew installDebug        # build and install on a connected phone
./gradlew test                # unit tests
./gradlew connectedAndroidTest  # on-device render and UI tests
./gradlew assembleRelease     # minified build
```

Or open the folder in Android Studio and press Run.

Release builds are signed with your own key once you copy `keystore.properties.example` to
`keystore.properties` and fill it in; until then they use the debug key so they still install.

The first build downloads the speech library (sherpa-onnx, 58 MB) from its GitHub release and
checks it against a fixed checksum; after that it builds offline. Because that library is
native code, the build makes one APK per kind of processor, plus a universal one:
`app/build/outputs/apk/release/app-arm64-v8a-release.apk` is the one for most phones.

To run the download tests, start the stand-in pack host first, on the computer the emulator
runs on: `python3 tools/pack_test_server.py`. Given a folder of real pack files as well, it
lets the test that downloads the Hindi pack inside the app run too; the top of that file says
how.

Ready-built copies of this version are in `dist/`: `Cuts-0.4.1-arm64-v8a.apk` for most phones,
`Cuts-0.4.1-armeabi-v7a.apk` for older 32-bit ones, and `Cuts-0.4.1-x86_64.apk` for emulators
and Chromebooks. They are signed with a throwaway debug key, so uninstall one before
installing a build of your own.

### Optional: share straight into the Reels composer

Instagram only accepts its direct "add to Reel" intent from apps registered with Meta. Register
one at developers.facebook.com and add the ID to `~/.gradle/gradle.properties`:

```
CUTS_META_APP_ID=1234567890
```

Without it, "Share to Instagram Reels" opens Instagram's normal share screen, where Reel is one
tap away.

## Layout

```
app/src/main/java/com/cuts/editor/
  model/      Project document and editing operations (pure Kotlin)
  engine/     Media3 composition, GL effects, audio and beat finding, preview player, preview
              copies, reverse, speech (voice detection, language packs, captions), export
              and its checks
  data/       Drafts, media probing and importing, thumbnails, waveforms, settings, crash log
  ui/         Compose screens: home, editor (timeline, preview, tool panels), export, settings
tools/
  pack_test_server.py  Stand-in download host for the language-pack tests
  speech/              How each language pack was measured, and what writes the app's list
docs/
  RESEARCH.md      Competitive analysis and platform export research
  SPEECH_PACKS.md  The language packs, how each was measured, and the results
  ARCHITECTURE.md  How the engine works and why
  ROADMAP.md       Known limits and what comes next
```

## Privacy

Your videos, photos and sound never leave the phone, and neither does anything made from them:
captions are written on the phone, by a speech model running on the phone. There is no account
and no analytics. Media is read through Android's photo picker, so the app only ever sees the
files you choose.

Until 0.3 the app could not use the internet at all. From 0.4 it can, for one purpose:
downloading a language pack when you tap Download. It asks huggingface.co, where the packs are
hosted, and the delivery network that site hands downloads to, for that pack's files, and
checks each against a checksum built into the app. Like any
download, that shows the host your IP address and that some copy of Cuts fetched that pack;
nothing about you or your projects is sent. If you never download a pack, the app makes no
connection at all. Everything except auto captions works without one, Cut pauses included.

It asks you for two things, each at the moment it is needed:

- the microphone, when you record a voice-over;
- notifications, at your first export, so it can show progress and tell you when a video is
  saved. Exports work the same if you say no.

The rest are granted silently at install: internet access, used as described above; reading
whether the phone is on mobile data, to warn you before a large download; running exports,
downloads and captioning as foreground services; and keeping the phone awake while it renders.

Crash and diagnostics reports are plain text that stays on the phone until you choose an app to
send it with.

## Licence

None chosen yet for Cuts itself. Add a `LICENSE` file before publishing. What it is built on,
and the licences of the fonts, the speech engine and the language packs, are listed in
[THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
