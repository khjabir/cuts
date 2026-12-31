# Templates and project files

Cuts has two file types of its own. Both are plain, documented here, and read with the same
suspicion whoever made them.

| | Template | Project file |
|---|---|---|
| Ends in | `.cutstemplate` | `.cutsproject` |
| Holds | An edit with the footage taken out | A project and every file it uses |
| Size | A few kilobytes | The size of its videos, photos and sounds |
| Is | One JSON object | A zip |
| For | Sending an edit to someone to fill with their own clips | Backup, or moving a project to another phone |

## Templates

A template is what is left of a project when its media is removed: how long each shot lasts,
how it moves (keyframes, speed curve, slow zoom), its look (filter, adjustments, fit, flips),
the way into it (transition), and the text and stickers over the top with their timing and
animation.

What is left out, on purpose:

- **Every video, photo and sound, and every location of one.** A template cannot point at a
  file. Pictures laid over the video are footage and are dropped.
- **Music and its beat markers.** Music is somebody's recording. The rhythm survives in the
  lengths of the shots, which is where it was put to use.
- **Captions and what was said.** They belong to the speech that was in the footage.

### Using one

*Start from a template* on the first screen lists the templates that come with Cuts and the
ones you have saved or opened. Choosing one asks for up to as many clips as it has shots, in
order.

- A photo lasts as long as its shot.
- A video is used from its start for as long as the shot needs. If it is too short, the shot
  becomes shorter.
- Fewer clips than shots: the shots left over are dropped, and text that would then start after
  the end goes with them.

What comes out is an ordinary project. Everything in it can be changed.

### Making and sharing one

*More → Save as template* in the editor. The template joins your list; *Share* on its card
sends the file through any app. Whoever receives it taps the file and chooses Cuts, or uses
*Open a file* on the templates screen.

Android does not know what a `.cutstemplate` is, so Cuts offers itself for files of unknown
type. It appears as *Open in Cuts* in that list for other unknown files too; opening something
that isn't a template says so and does nothing else.

### The format

```json
{
  "kind": "cuts-template",
  "format": 1,
  "name": "Before and after",
  "note": "Two shots and a flash between them.",
  "ratio": "R9_16",
  "background": { "color": -16777216, "blur": false },
  "slots": [
    { "durationUs": 3000000, "sourceUs": 3000000, "filter": "FADED" },
    { "durationUs": 3000000, "sourceUs": 3000000, "filter": "VIVID", "transitionIn": "DIP_WHITE" }
  ],
  "layers": [
    { "startUs": 0, "durationUs": 3000000, "y": 0.6,
      "content": { "type": "text", "text": "BEFORE", "font": "POSTER", "style": "BOX" } }
  ]
}
```

Times are microseconds. `durationUs` is how long a shot lasts on the timeline; `sourceUs` is
how much footage that takes at the shot's speed. A shot's keyframes are timed from when the
shot starts; its speed curve is timed in its own footage. Positions are in canvas units from
-1 to 1 with y pointing up. The names of filters, transitions, fonts and so on are the ones in
`model/Project.kt`.

### How a file is read

Nothing in a template file is believed.

- It must be under 512 KB, be a JSON object, and say `"kind": "cuts-template"`. A `format`
  higher than this version knows is refused with a message saying so.
- 1 to 60 shots; at most 60 layers, 64 keyframes on anything, 32 points on a speed curve.
- Every number is pulled into the range the editor itself allows: lengths, speeds, zoom,
  position, opacity, text size. Numbers that aren't numbers make the file unreadable.
- An effect, font or transition this version has never heard of becomes "none" or the default,
  so a template from a newer Cuts still opens in an older one.
- Text is cut to 300 characters and stripped of control characters.
- Layers are put back on lanes by the reader; the lanes in the file are ignored, so no file
  can stack two layers on one lane.
- Anything that refers to a file is dropped.

The checks are in `model/Templates.kt` (`Template.checked`) and the tests that try to break
them in `TemplatesTest`.

## Project files

*More → Save project file* writes the project and one copy of each file it uses into a zip, at
a place you choose. Opening one (*Open a file*, or tapping it) makes a new draft and copies the
media into Cuts, after asking: it takes as much space as the file.

Inside the zip:

```
cuts-project.json      the project; it refers to media only as bundle:media/<n>.<ext>
media/0.mp4
media/1.jpg
...
```

Media is stored without compression, since video and photos are compressed already.

### How a file is read

- Only entries named `cuts-project.json` and `media/<number>.<extension>` are looked at. The
  copy on disk is named by Cuts from that pattern, never from the name in the zip, so there is
  no path for an entry to climb out of the draft's folder.
- The project may refer only to the bundle's own files. Any other location in it (a file path,
  another app's content address) is replaced with one that cannot be opened, and the clip shows
  as missing.
- The project's numbers are checked against what the editor could have written; one that fails
  is refused as damaged.
- Copying stops if the media would not fit in the free space with 300 MB to spare, and whatever
  was copied so far is removed.

A file that could not be read when the bundle was made is left out, and the count is reported.
When the bundle is opened those clips show as missing and can be relinked like any other.

## Not tested

Tapping a file inside WhatsApp or a file manager was not done: the test hands the app the same
kind of request those apps send. Project files were round-tripped with a few megabytes of
media, not gigabytes. A project file larger than 4 GB depends on the phone's zip support and
has not been tried.
