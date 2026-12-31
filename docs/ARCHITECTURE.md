# How Cuts is built

One Gradle module, four layers. Each layer only knows about the ones above it in this list.

```
model/     The project document and every editing operation. Pure Kotlin, no Android.
engine/    Turns a project into pixels and sound: preview, effects, audio, export.
data/      Drafts on disk, media probing, thumbnails.
ui/        Jetpack Compose screens and the editor's view model.
```

## The project is a value

`model/Project.kt` describes a whole edit as immutable data: a main track of clips, overlays
(text, stickers, images) and audio clips, each with its settings. `model/Timeline.kt` holds the
operations on it (split, trim, move, slice...) as functions from one `Project` to the next.

That one decision pays for a lot:

- **Undo and redo** are a stack of previous values.
- **Autosave** is "encode the current value to JSON" (`data/ProjectStore.kt`), written atomically.
- **Testing** needs no device: 44 JVM tests cover the editing maths.
- **Preview and export cannot disagree**, because both are derived from the same value.

Times are microseconds throughout, matching Media3.

## One composition, two consumers

`engine/CompositionFactory.kt` converts a `Project` into a Media3 `Composition`:

```
Composition
├─ sequence 0  (video + audio)   one EditedMediaItem per clip on the main track
├─ sequence 1  (audio)           audio lane 0, with gaps between its clips
├─ sequence n  (audio)           further audio lanes
└─ composition effects           one OverlayEffect holding every overlay lane
```

`PreviewEngine` gives that composition to `CompositionPlayer`. `Exporter` gives the same thing to
`Transformer`. The only differences are the canvas resolution (720p for preview, the preset's
size for export), a frame-rate cap, and mipmapped sampling on export.

Every frame stays on the GPU from decoder to encoder. Nothing is copied through Java memory.

### Effects per clip

Each clip carries three video effects, in order:

1. `LiveColor` — filter and colour adjustments folded into one 4x4 matrix.
2. `ClipPlacement` — fit/fill, zoom, pan, rotation, mirroring, Ken Burns motion and the moving
   part of transitions, as one vertex matrix that outputs a canvas-sized frame. With a blurred
   background, `BlurBackdrop` replaces it.
3. `ClipFinish` — a small shader that lays the clip over the background colour and applies the
   dip that fade and flash transitions are made of.

Media3 merges neighbouring matrix effects, so 1 and 2 are a single draw call. The source texture
is sampled once, directly at the decoder's resolution, so zooming in keeps all the detail the
footage has.

`BlurBackdrop` deserves a note. Media3's built-in Gaussian blur runs at full resolution, which
costs hundreds of texture reads per pixel at the radius a backdrop needs. Cuts shrinks the frame
to about 96 pixels across, blurs it there in four cheap passes, and stretches it back up.

### Overlays as lanes

Media3 allows 15 overlays per pass and samples all of them for every pixel. Cuts never gives it
individual overlays. Overlays live on lanes, and items on a lane never overlap in time, so each
lane is one `BitmapOverlay` that swaps its bitmap as the playhead moves (`effects/Overlays.kt`).
Forty captions on one lane cost one texture read per pixel.

Bitmaps are rendered once at a 1080-pixel reference and scaled on the GPU, so text wraps
identically in the 720p preview and a 4K export. Animation is done by changing the overlay's
position, scale and alpha per frame, which needs no re-upload.

## Live edits versus structural edits

Giving `CompositionPlayer` a new composition tears down and recreates decoders. That takes a
visible moment, so it cannot happen on every tick of a slider.

The effects above therefore hold no numbers of their own. Each holds a reference to a
`LiveRender`, a single volatile pointer to an immutable `RenderSnapshot` (`engine/LiveRender.kt`),
and reads its parameters from there on every frame.

- A **live edit** (colour, filter, position, zoom, text, overlay timing, volume, fades,
  transition type, background colour) swaps the snapshot and asks the player to redraw the
  current frame. No pipeline is rebuilt.
- A **structural edit** (adding or removing clips, trimming, speed, moving audio, changing the
  canvas) builds a new composition. These are debounced by 90 ms so a trim drag rebuilds once,
  when the finger pauses.

`CompositionFactory.structureKey` is the fingerprint that tells the two apart, and a unit test
pins down which edits belong to which group.

Audio works the same way: `audio/LiveGain.kt` reads volume and fades from the snapshot.

If the player reports an error (most often an old decoder that was slow to release),
`PreviewEngine` recreates it and resumes at the same position, up to twice, before showing a
message.

## Export

`engine/export/ExportPlan.kt` turns a destination and a project into a concrete plan:
resolution, frame rate, codec, bitrate, and the list of time ranges to render. It is pure Kotlin
and unit-tested. Bitrates are expressed in bits per pixel so every canvas shape gets a sensible
number; the reasoning behind each preset is in RESEARCH.md.

`Exporter` renders each range in turn. For a multi-part export it calls `Project.slice`, which
cuts clips, overlays and audio at the boundary and re-bases them to zero, so a caption or a song
continues across parts. Finished files are published to `Movies/Cuts` through MediaStore, which
needs no storage permission, and are shared by content URI.

Before exporting, the editor releases the preview player. Phones have a small fixed number of
hardware codec instances, and asking for an encoder while the preview holds decoders is a common
cause of export failures on mid-range chipsets.

## Exports outlive the screen

An export used to belong to the editor screen and died with it. It now belongs to the
application: `ExportController` owns the one export that can run, and screens only observe its
state. Starting an export also starts `ExportService`, a foreground service whose only jobs are
to tell Android the process is busy, show progress, and offer Cancel. The controller holds a
partial wake lock for the length of the render, because a foreground service keeps the process
alive but does not keep the CPU awake.

While an export runs a small marker file sits on disk. If the process is killed, the marker is
still there at the next launch, which is how the app knows to say the export was cut short.
Exports are not resumed mid-file; the person starts it again.

Each finished export records how long the video was and how long rendering took. That ratio is
shown on the result screen and kept for the diagnostics report, so "is it fast on this phone"
has a number.

## Preview copies

A phone can decode 4K, but not while also running effects and keeping a timeline responsive.
`Proxies` renders a small copy of each heavy clip in the background (720p, or 540p on phones
short of memory) with a keyframe every half second, and the preview reads that copy instead.
`CompositionFactory.build` takes a function that maps a clip to the file to read; the preview
passes one that prefers copies, and export never passes one, so it always reads the originals.

The copy is of the whole file, untrimmed, so a time on the timeline means the same in both and
no edit has to be translated. Copies live in the cache folder: Android may delete them, and a
missing one is simply made again. `ProxyPolicy` decides what counts as heavy and is pure, so it
is unit-tested.

Making a copy and exporting both need the phone's few hardware codecs. Export wins: copying
pauses while one runs.

## Missing media

Drafts point at gallery items; they do not contain them. When the editor opens a draft it
checks that every file can still be opened. If some cannot, the preview is not started and the
editor shows what is missing instead. Relinking swaps the file under a clip and keeps the edit:
trims are kept where the new file is long enough and pulled in where it is not. This is all in
`model/MediaLinks.kt` as plain functions on the project.

## The timeline

`ui/editor/Timeline.kt` keeps the playhead fixed in the centre and slides the tracks under it.
Scrolling updates 60 times a second, so item positions are computed in the layout phase from a
`State<Long>`, not in composition. Composition only depends on a coarse "which half-screen is
the playhead in" value, which decides which clips and thumbnails exist at all. A two-hour
timeline composes the same handful of items as a ten-second one.

Thumbnails (`data/Thumbnails.kt`) snap to keyframes, are bucketed to half-second steps so
scrolling does not thrash the cache, and reuse open `MediaMetadataRetriever`s.

Reordering happens in a panel of equal-sized tiles, not on the timeline itself, where a long
clip would have to be dragged across several screens. A drop is a single `reorderClips` edit.

## Sound shapes and beats

`engine/audio/LoudnessMeter.kt` turns decoded samples into one reading per hundredth of a
second: the peak (for drawing a waveform) and the energy in three bands, bass below about
200 Hz, treble above about 4 kHz, and the middle. The energies are smoothed before being read
off; without that, a bass note whose wave is longer than a hundredth of a second makes the
reading bob with the wave and look like a row of onsets. `data/Waveforms.kt` runs a file
through `MediaCodec` into the meter once and caches the result on disk.

`engine/audio/BeatFinder.kt` is plain arithmetic on those readings, so it is tested on the JVM
with made-up sound:

1. Onset strength per band: the rise in log energy, less its local average, summed over bands.
2. Tempo: the lag at which onset strength best repeats, between 60 and 180 beats a minute, with
   a mild preference for the region around 120 to settle double-or-half ambiguity.
3. A decision: does a grid of that spacing collect clearly more onset strength than chance
   would give it? It is judged in fifteen-second stretches and most must pass. Speech and noise
   fail, and then no beats are reported.
4. Placement by dynamic programming (Ellis, 2007), which follows small drifts that a rigid grid
   would slide off.

Beats are stored on the `AudioClip` in the source file's own time, so moving or trimming the
clip moves them with it. Snapping (`snapTo`, `snapSpan` in `model/Timeline.kt`) is pure too;
the view model decides what the targets are for each kind of drag.

## Exact frames, freeze and reverse

`Thumbnails.exactFrame` asks for the frame at a time, not the nearest keyframe. It serves the
trim preview, freeze frames and custom covers. A device test compares what it returns with
reference frames cut out of the test clips, including a clip with B-frames.

A freeze frame is that picture saved into the draft's folder and inserted as a still that
copies the clip's filter, colour and framing (`Project.insertFreeze`).

`engine/Reverser.kt` writes a stretch of video out backwards. Video only decodes forwards from
a keyframe, so it works a group of frames at a time, last group first: decode the group, hold
its frames, feed them to an encoder back to front. Frames are held as plain YUV in memory from
the system (`SharedMemory`), not on the app's heap, which Android caps. A group too long to hold
is decoded again for each slice. This is the one place frames leave the GPU path, and so the
one place that depends on how each phone's decoder and encoder lay out raw frames; the copy
routines go through `Image` planes and their strides for that reason. A reversed clip remembers
where it came from (`Clip.reversedFrom`), so reversing again restores the original footage.

## Checking the export

`engine/export/ExportCheck.kt` opens each finished file with `MediaExtractor`, counts its
frames, and compares size, frame rate, length, codecs and file size with the plan and the
destination's limits. The comparison is a pure function with unit tests; the result travels in
`ExportState.Done` to the export screen.

## Media access

Clips are referenced by the picker's content URI with a persisted read grant; source files are
never copied into the app. Voice-overs are the exception, since the app records them itself;
they live in the project's folder.

The app asks the user for one permission, the microphone, and only when they tap Record. From
0.4 it holds `INTERNET`, used by one class (`PackDownloader`) to fetch language packs.
`ACCESS_NETWORK_STATE` (to warn before a download on mobile data) and `WAKE_LOCK` are
install-time permissions with no prompt.

## Speech: captions and pauses

Two models, run by sherpa-onnx (`engine/speech`).

A small voice detector (Silero VAD, 0.6 MB, inside the app) marks where someone is talking.
`SpeechAudio` decodes a file's sound with `MediaCodec`, mixes it to mono and brings it down to
16 kHz by averaging, a block at a time, so an hour of footage costs no more memory than a
minute. `Recognizer.findSpeech` feeds that to the detector and returns stretches of speech.
That alone is what Cut pauses needs: `planSilenceCut` (pure, in `model/Silences.kt`) turns the
stretches into the parts of the clip to keep, and `keepStretches` replaces the clip with one
piece per part.

For captions, each stretch of speech (never longer than eight seconds) is handed to the speech
model of a language pack, which returns its text. A pack is a few files listed in
`SpeechCatalogue` with their sizes and SHA-256 checksums; `PackDownloader` fetches them over
HTTPS into the app's private storage, resumes a part-finished file with a `Range` request, and
refuses any file that doesn't match. It is the only code that opens a connection.

**Transcripts belong to the footage.** `Project.transcripts` maps a source file to its words,
each timed against that file. The captions on screen (`Project.cues()`) are derived from them
every time the project changes: for each clip, the words inside its trim are mapped through
its position and speed and grouped into captions (so many words, never across a pause, never
too wide to read). So trimming, moving, splitting, speed changes and cutting pauses all keep
captions in step without any code that updates them. Correcting a caption replaces the words
it covers and pins its edges. Captions typed by hand or read from a subtitle file have no
footage to belong to; they are kept separately, timed against the timeline.

**Drawing.** The caption track is one more overlay on the GPU (`CaptionLane`), added to the
composition only when a project has captions. For each frame it finds the caption at that
time by binary search and asks for its picture with the current word picked out; pictures are
cached, so a caption of four words costs five small bitmaps. Text that arrives word by word
uses the same idea: the words still to come are laid out but drawn in nothing, so what has
arrived never moves.

**Packs.** A pack is one of two kinds of model, loaded differently and otherwise treated the
same: Whisper (an encoder and a decoder) or a Moonshine-style model (four small files), which is
what the per-language Indian packs are. `SpeechCatalogue.kt` is not written by hand. It is
generated from measurements by `tools/speech/make_catalogue.py`, which takes each file's size
and checksum from the copy that was actually run, so the list cannot name something that was
not tried. `docs/SPEECH_PACKS.md` has the results. Two guards sit between a model and the
caption text: a per-pack limit on how much it may write for each second of sound, and a filter
that cuts a stuck model's repeated words to two.

**The second line.** A transcript can also carry phrases: stretches of the file with a line of
text each, meant for a translation. They are timed against the file, like the words, so they
survive the same edits. A caption shows the share of a phrase that matches its share of the
phrase's words, which is why changing how many words show at once never loses or repeats any
of it. Editing one caption's second line splits its phrase in three around it.

Captions are made by an app-wide `Captioner`, not by the editor screen, with a foreground
service showing progress. Its result waits until the project's editor takes it, so leaving the
editor doesn't lose it.

The sherpa-onnx library is a 58 MB file holding native code for four kinds of processor. It is
not kept in the repository: the first build downloads the published release and checks its
checksum. The app is then built as one APK per processor type, each carrying only its own
native code.

## Motion: keyframes, speed curves and templates

**Where time is counted from.** Everything a clip does over time is pinned to its footage:
a keyframe, a volume point and a point on a speed curve each hold a time in the source file,
not on the timeline. That one decision is why trimming, splitting, cutting pauses and changing
speed need no code to "carry keyframes along": the clip's window onto its file moves, and the
keyframes are where they always were. Both halves of a split keep all of the clip's keyframes,
the ones beyond the cut included, so the movement up to the cut is exactly what it was, and
trimming a half back out finds the rest of the movement still there. Photos and layers have no
time of their own; their keyframes count from when they appear, and a split gives each half the
keyframes inside it and the nearest one beyond each edge.

**One map from timeline to footage.** `ClipTiming` (in `model/Motion.kt`) answers "which moment
of the file is on screen now" and its inverse. Everything that used to divide by the clip's
speed asks it instead: split, trim, slicing for multi-part export, captions, cut pauses, the
filmstrip, freeze frames. A clip at one speed is the one-step case of the same code.

**A curve is a staircase.** Media3 changes speed in steps, so the curve is sampled into steps a
tenth of a second long, each at one speed. The steps are counted from the start of the *file*,
not of the trim, which makes two things true at once: the two halves of a split play exactly as
the whole did, and their lengths add up to the whole's. `CompositionFactory` hands Media3 the
same steps the model used, and Media3's own duration formula is the one `ClipTiming` uses, so
the model and the player agree to the microsecond. On a curve the audio's pitch follows the
speed: holding it would restart Media3's time-stretcher at every step.

**Drawing.** Keyframes take over a clip's position, size and turn in `placementAt`; transitions
and slow motion are then added on top, as before. Opacity goes to the finishing shader (and to
a constant-alpha blend in the blurred backdrop). Layers get theirs in `overlayPoseAt`. Volume
points are read by `LiveGain` per block of samples. All of it comes from the same snapshot the
render threads already read, so dragging a keyframed picture is a live edit; only a change to a
speed curve rebuilds the player.

**Editing.** There is one way to change where something is: `pose { }` in the view model. With
no keyframes it changes the clip or layer. With keyframes it changes the keyframe at the
playhead, or adds one. Dragging on the preview, the sliders and Reset all go through it.

**Templates and project files** are described in [TEMPLATES.md](TEMPLATES.md). A template is
`Project` with the media taken out and a strict reader (`Template.checked`); filling one is a
pure function from a template and a list of freshly probed clips to a project. A project file
is a zip written and read by `BundleFormat`, which is plain Kotlin and tested on the JVM with
hostile archives.

## Testing

- `app/src/test` — JVM tests for editing operations, render maths, export planning, media
  relinking, snapping, beat finding (from generated sound), freeze, reverse and the export check.
- `app/src/androidTest/ExportPipelineTest` — renders real projects on a device and inspects the
  output file's pixels: proves the custom shaders compile and run on that GPU, that overlays,
  background, blur and audio all make it into the file, and that multi-part export works.
- `app/src/androidTest/ReadinessTest` — background export, cancelling, missing footage,
  private copies, preview copies and crash reports.
- `app/src/androidTest/RhythmDeviceTest` — beats from a real audio file, snapping, reordering,
  exact frames, reverse (compared frame by frame with reference pictures), freeze frames, the
  export check and the cover.
- `app/src/androidTest/EditorSmokeTest` — opens a draft in the real UI, plays it, uses several
  tools, drags a clip to a new place, reaches the export screen, and saves a screenshot of each
  step.

- `app/src/androidTest/SpeechDeviceTest` — the voice detector on a clip of someone reading,
  and (when a pack is on the device) the speech model.
- `app/src/androidTest/PackDownloadTest` — downloads against a stand-in host
  (`tools/pack_test_server.py`, run on the computer the emulator is on): a whole pack, a
  resumed one, a host that can't resume, a file with the wrong checksum, and cancelling.
- `app/src/androidTest/WordsDeviceTest` — caption pictures with the spoken word picked out,
  captions burned into an export and following a pause cut, the bundled fonts in nine scripts,
  and text that arrives word by word.
- `app/src/androidTest/WordsSmokeTest` — makes, corrects, types and restyles captions and cuts
  a pause, all through the real screen.

- `app/src/androidTest/MotionDeviceTest` — a keyframed clip and layer in an export (where they
  are, and that the clip fades), a speed curve in an export (which frame is on screen when, and
  that sound and picture end together), a curve in the preview player, a template filled and
  exported, template files read and refused, and a project file taken to a new draft.
- `app/src/androidTest/MotionSmokeTest` — keyframes, a speed curve, a punch-in and Save as
  template through the real screen, and a template file arriving from another app.

Run them with `./gradlew test` and `./gradlew connectedAndroidTest`. The download and speech
tests skip themselves, saying why, when the stand-in host or the pack isn't there.
