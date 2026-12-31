package com.cuts.editor.model

import kotlinx.serialization.Serializable
import kotlin.math.max
import kotlin.math.min

/**
 * Captions.
 *
 * What was said is stored with the footage it was said in, as words timed against that file. The
 * captions on screen are worked out from those words each time the project changes. So trimming
 * a clip, moving it, speeding it up or cutting the pauses out of it never leaves captions out of
 * step, and changing how many words show at once is instant.
 *
 * Captions that don't belong to any footage (typed by hand, or read from a subtitle file) are
 * kept separately, timed against the timeline.
 */

/** One spoken word, timed against its source file. */
@Serializable
data class Word(
    val text: String,
    val startUs: Long,
    val endUs: Long,
    /**
     * True if a caption has to start at this word: it follows a pause in the speech, or the
     * captions on either side of it were corrected by hand and should stay as they were left.
     */
    val afterPause: Boolean = false,
)

/** Everything recognised in one source file. */
@Serializable
data class Transcript(
    /** Language the speech was read as, as a short code ("en", "hi"); empty if it was detected. */
    val language: String = "",
    /** Which language pack produced it. */
    val pack: String = "",
    val words: List<Word> = emptyList(),
    /**
     * A second line for the captions, usually the same speech in another language. In order, not
     * overlapping, timed against the file like the words are. A caption shows the share of a
     * phrase that matches the share of its words the caption holds.
     */
    val second: List<Phrase> = emptyList(),
)

/** A stretch of speech said again in other words: what the second line of its captions is cut from. */
@Serializable
data class Phrase(val text: String, val startUs: Long, val endUs: Long)

/** A caption that stands on its own on the timeline. */
@Serializable
data class FreeCaption(val id: String, val startUs: Long, val endUs: Long, val text: String, val second: String = "") {
    companion object {
        const val MIN_DURATION_US = 300_000L
        const val DEFAULT_DURATION_US = 2_000_000L
    }
}

@Serializable
enum class CaptionHighlight(val label: String) {
    NONE("Off"),
    COLOR("Colour"),
    BOX("Block"),
}

/** How every caption in the project looks. One style for the whole track. */
@Serializable
data class CaptionStyle(
    val visible: Boolean = true,
    val font: FontChoice = FontChoice.SANS_BOLD,
    /** Text height as a fraction of the canvas' shorter side. */
    val size: Float = 0.058f,
    val color: Int = 0xFFFFFFFF.toInt(),
    val look: TextLook = TextLook.OUTLINE,
    /** Colour of the outline or the box, depending on [look]. */
    val accent: Int = 0xFF000000.toInt(),
    val allCaps: Boolean = false,
    /** How the word being spoken is picked out. */
    val highlight: CaptionHighlight = CaptionHighlight.COLOR,
    val highlightColor: Int = 0xFFFFE04A.toInt(),
    /** Vertical position of the caption's centre: -1 is the bottom edge, 1 the top. */
    val y: Float = -0.34f,
    /** Most words shown at once. */
    val maxWords: Int = 4,
    /** Whether captions that have a second line show it. */
    val secondLine: Boolean = true,
) {
    companion object {
        const val MIN_WORDS = 1
        const val MAX_WORDS = 10
    }
}

/** A word of a caption, timed against the timeline. */
data class CueWord(val text: String, val startUs: Long, val endUs: Long)

/** Where a caption on screen comes from, which is where an edit to it has to go. */
sealed interface CueSource {
    /** Words [first]..[last] of the transcript of [uri]. */
    data class Media(val uri: String, val first: Int, val last: Int) : CueSource

    data class Free(val id: String) : CueSource
}

/** One caption as it appears: a line of text with a start and an end on the timeline. */
data class Cue(
    val startUs: Long,
    val endUs: Long,
    val text: String,
    val words: List<CueWord>,
    val source: CueSource,
    /** A second line under the caption, if it has one. */
    val second: String = "",
) {
    /** Index of the word being spoken at [timeUs], or -1 before the first. */
    fun wordAt(timeUs: Long): Int {
        var index = -1
        for (i in words.indices) if (words[i].startUs <= timeUs) index = i else break
        return index
    }
}

val Project.hasCaptions: Boolean get() = freeCaptions.isNotEmpty() || transcripts.values.any { it.words.isNotEmpty() }

// A caption breaks where the speaker pauses for at least this long, measured in the footage.
private const val PAUSE_US = 600_000L
// A caption stays up this long after its last word if nothing follows, so it can be read.
private const val LINGER_US = 250_000L
// Nobody can read a caption shown for less than this.
private const val MIN_CUE_US = 120_000L
private const val MAX_CUE_CHARS = 42

/**
 * The captions as they will appear, in order. Derived from the transcripts of whatever footage
 * is on the timeline, plus the free captions.
 */
fun Project.cues(): List<Cue> {
    val out = ArrayList<Cue>()
    val total = durationUs
    val maxWords = captionStyle.maxWords.coerceIn(CaptionStyle.MIN_WORDS, CaptionStyle.MAX_WORDS)

    // Footage on the main track.
    var clipStart = 0L
    for (clip in clips) {
        val clipEnd = clipStart + clip.durationUs
        val transcript = transcripts[clip.uri]
        // A clip that can't be heard isn't captioned: either it was muted on purpose, or its
        // sound was detached and now has captions of its own wherever it was moved to.
        if (transcript != null && !clip.isImage && clip.effectiveVolume > 0f) {
            val timing = clip.timing
            val from = clipStart
            groupWords(transcript.words, clip.trimStartUs, clip.trimEndUs, maxWords) { first, last ->
                val words = (first..last).map { i ->
                    val w = transcript.words[i]
                    CueWord(
                        w.text,
                        (from + timing.localAt(w.startUs)).coerceIn(from, clipEnd),
                        (from + timing.localAt(w.endUs)).coerceIn(from, clipEnd),
                    )
                }
                out += Cue(words.first().startUs, min(clipEnd, words.last().endUs + LINGER_US), words.joinToString(" ") { it.text }, words, CueSource.Media(clip.uri, first, last), transcript.secondLine(first, last))
            }
        }
        clipStart = clipEnd
    }

    // Voice-overs and other sounds that have been transcribed.
    for (sound in audio) {
        val transcript = transcripts[sound.uri] ?: continue
        if (sound.volume <= 0f) continue
        val soundEnd = min(sound.endUs, total)
        groupWords(transcript.words, sound.trimStartUs, sound.trimEndUs, maxWords) { first, last ->
            val words = (first..last).map { i ->
                val w = transcript.words[i]
                CueWord(
                    w.text,
                    (sound.startUs + (w.startUs - sound.trimStartUs)).coerceIn(sound.startUs, max(sound.startUs, soundEnd)),
                    (sound.startUs + (w.endUs - sound.trimStartUs)).coerceIn(sound.startUs, max(sound.startUs, soundEnd)),
                )
            }
            if (words.first().startUs < total) {
                out += Cue(words.first().startUs, min(soundEnd, words.last().endUs + LINGER_US), words.joinToString(" ") { it.text }, words, CueSource.Media(sound.uri, first, last), transcript.secondLine(first, last))
            }
        }
    }

    for (caption in freeCaptions) {
        if (caption.startUs >= total || caption.text.isBlank()) continue
        val end = min(caption.endUs, total)
        out += Cue(caption.startUs, end, caption.text, spread(caption.text, caption.startUs, end), CueSource.Free(caption.id), caption.second)
    }

    out.sortBy { it.startUs }
    // One caption at a time: each gives way when the next begins.
    val settled = ArrayList<Cue>(out.size)
    for ((i, cue) in out.withIndex()) {
        val next = out.getOrNull(i + 1)
        val end = if (next != null && next.startUs < cue.endUs) next.startUs else cue.endUs
        if (end - cue.startUs >= MIN_CUE_US) settled += if (end == cue.endUs) cue else cue.copy(endUs = end)
    }
    return settled
}

/**
 * Walks the words that fall inside [fromUs, toUs) of their source and hands back runs of them,
 * each run one caption: at most [maxWords] long, never across a pause, never too wide to read.
 */
private inline fun groupWords(words: List<Word>, fromUs: Long, toUs: Long, maxWords: Int, emit: (first: Int, last: Int) -> Unit) {
    var first = -1
    var chars = 0
    var previousEnd = 0L
    for (i in words.indices) {
        val word = words[i]
        // A word belongs to the clip if its middle does: a trim through a word keeps or drops it whole.
        val middle = (word.startUs + word.endUs) / 2
        if (middle < fromUs || middle >= toUs) {
            if (first >= 0) emit(first, i - 1)
            first = -1
            continue
        }
        val breakHere = first >= 0 && (
            i - first >= maxWords ||
                word.afterPause ||
                word.startUs - previousEnd >= PAUSE_US ||
                chars + 1 + word.text.length > MAX_CUE_CHARS
            )
        if (breakHere) {
            emit(first, i - 1)
            first = -1
        }
        if (first < 0) {
            first = i
            chars = 0
        }
        chars += word.text.length + 1
        previousEnd = word.endUs
    }
    if (first >= 0) emit(first, words.lastIndex)
}

/**
 * Gives each word of [text] a share of [startUs, endUs) in proportion to its length. Used when
 * the timing of single words isn't known: long words take longer to say than short ones, and
 * that is close enough for a highlight to follow.
 */
fun spread(text: String, startUs: Long, endUs: Long): List<CueWord> {
    val parts = text.trim().split(WHITESPACE).filter { it.isNotEmpty() }
    if (parts.isEmpty()) return emptyList()
    val span = max(0L, endUs - startUs)
    val weights = parts.map { it.length + 1 }
    val total = weights.sum().toDouble()
    val out = ArrayList<CueWord>(parts.size)
    var done = 0
    for ((i, part) in parts.withIndex()) {
        val from = startUs + (span * (done / total)).toLong()
        done += weights[i]
        val to = startUs + (span * (done / total)).toLong()
        out += CueWord(part, from, to)
    }
    return out
}

private val WHITESPACE = Regex("\\s+")

// ---------------------------------------------------------------------------------------------
// The second line

/** The phrase that covers [timeUs] in the file, by halving; -1 if none does. */
private fun List<Phrase>.indexAt(timeUs: Long): Int {
    var lo = 0
    var hi = size - 1
    while (lo <= hi) {
        val mid = (lo + hi) ushr 1
        when {
            timeUs < this[mid].startUs -> hi = mid - 1
            timeUs >= this[mid].endUs -> lo = mid + 1
            else -> return mid
        }
    }
    return -1
}

/** The words of the transcript that fall inside [phrase], as a range of indices around [near]. */
private fun Transcript.wordsIn(phrase: Phrase, near: Int): IntRange {
    var from = near
    while (from > 0 && words[from - 1].startUs >= phrase.startUs) from--
    var to = near
    while (to < words.lastIndex && words[to + 1].startUs < phrase.endUs) to++
    return from..to
}

/**
 * The second line for the caption made of words [first]..[last]. A phrase usually covers several
 * captions; each gets the share of it that matches its share of the words, in order, so the
 * pieces read on from one caption to the next and nothing is shown twice or dropped.
 */
internal fun Transcript.secondLine(first: Int, last: Int): String {
    if (second.isEmpty() || first !in words.indices) return ""
    val phrase = second.getOrNull(second.indexAt(words[first].startUs)) ?: return ""
    val said = phrase.text.split(' ').filter { it.isNotEmpty() }
    if (said.isEmpty()) return ""
    val inside = wordsIn(phrase, first)
    val count = inside.last - inside.first + 1
    val from = (said.size.toLong() * (first - inside.first) / count).toInt()
    val to = if (last >= inside.last) said.size else (said.size.toLong() * (last - inside.first + 1) / count).toInt()
    return if (to > from) said.subList(from, to).joinToString(" ") else ""
}

/** Gives the file at [uri] a second line throughout, replacing any it had. */
fun Project.withSecond(uri: String, phrases: List<Phrase>): Project {
    val transcript = transcripts[uri] ?: return this
    val tidy = phrases.filter { it.endUs > it.startUs && it.text.isNotBlank() }.sortedBy { it.startUs }
    val apart = ArrayList<Phrase>(tidy.size)
    for (p in tidy) {
        val start = max(p.startUs, apart.lastOrNull()?.endUs ?: Long.MIN_VALUE)
        if (p.endUs > start) apart += p.copy(startUs = start)
    }
    return copy(transcripts = transcripts + (uri to transcript.copy(second = apart)))
}

/**
 * Sets the second line of one caption. For a caption that belongs to speech, the phrase it was
 * cut from is split around it, so its neighbours keep the words they were showing.
 */
fun Project.setCueSecond(source: CueSource, text: String): Project {
    val line = text.trim().replace(Regex("\\s+"), " ")
    return when (source) {
        is CueSource.Free -> copy(freeCaptions = freeCaptions.map { if (it.id == source.id) it.copy(second = line) else it })
        is CueSource.Media -> {
            val t = transcripts[source.uri] ?: return this
            if (source.first !in t.words.indices || source.last !in t.words.indices || source.last < source.first) return this
            val from = t.words[source.first].startUs
            val at = t.second.indexAt(from)
            val pieces = ArrayList<Phrase>()
            val until: Long
            if (at >= 0) {
                val phrase = t.second[at]
                val inside = t.wordsIn(phrase, source.first)
                until = if (source.last >= inside.last) phrase.endUs else t.words[source.last + 1].startUs
                val before = t.secondLine(inside.first, source.first - 1).takeIf { source.first > inside.first }.orEmpty()
                val after = t.secondLine(source.last + 1, inside.last).takeIf { source.last < inside.last }.orEmpty()
                if (before.isNotBlank() && from > phrase.startUs) pieces += Phrase(before, phrase.startUs, from)
                if (line.isNotEmpty() && until > from) pieces += Phrase(line, from, until)
                if (after.isNotBlank() && phrase.endUs > until) pieces += Phrase(after, until, phrase.endUs)
                copy(transcripts = transcripts + (source.uri to t.copy(second = t.second.subList(0, at) + pieces + t.second.subList(at + 1, t.second.size))))
            } else {
                if (line.isEmpty()) return this
                // No second line here yet: this caption gets one of its own, up to the next word
                // or the next phrase, whichever comes first.
                val nextWord = t.words.getOrNull(source.last + 1)?.startUs ?: Long.MAX_VALUE
                val nextPhrase = t.second.firstOrNull { it.startUs > from }?.startUs ?: Long.MAX_VALUE
                until = minOf(nextWord, nextPhrase, max(t.words[source.last].endUs, from + 1) + LINGER_US).coerceAtLeast(from + 1)
                copy(transcripts = transcripts + (source.uri to t.copy(second = (t.second + Phrase(line, from, until)).sortedBy { it.startUs })))
            }
        }
    }
}

/**
 * Uses the captions of a subtitle file as second lines: each existing caption takes the text of
 * whatever in the file is on screen at its middle. Returns the project and how many were filled.
 */
fun Project.withSecondLinesFrom(file: List<FreeCaption>): Pair<Project, Int> {
    var project = this
    var filled = 0
    // Later captions first: setting a second line never moves the words, so sources stay valid.
    for (cue in cues().asReversed()) {
        val middle = (cue.startUs + cue.endUs) / 2
        val match = file.firstOrNull { middle >= it.startUs && middle < it.endUs } ?: continue
        if (match.text.isBlank()) continue
        project = project.setCueSecond(cue.source, match.text.replace('\n', ' '))
        filled++
    }
    return project to filled
}

val Project.hasSecondLines: Boolean
    get() = freeCaptions.any { it.second.isNotBlank() } || transcripts.values.any { it.second.isNotEmpty() }

// ---------------------------------------------------------------------------------------------
// What there is to listen to

/** A file with speech worth transcribing, and the stretch of it the project actually uses. */
data class SpokenSource(val uri: String, val label: String, val startUs: Long, val endUs: Long)

/**
 * Everything on the timeline that might have someone talking in it: clips with sound, voice-overs
 * and sound taken from videos. Music is left out, and so is anything that can't be heard. A file
 * used several times is listed once, covering all the parts in use.
 */
fun Project.spokenSources(): List<SpokenSource> {
    val found = LinkedHashMap<String, SpokenSource>()
    fun add(uri: String, label: String, fromUs: Long, toUs: Long) {
        val had = found[uri]
        found[uri] = if (had == null) SpokenSource(uri, label, fromUs, toUs) else had.copy(startUs = min(had.startUs, fromUs), endUs = max(had.endUs, toUs))
    }
    clips.forEachIndexed { i, clip ->
        // Speech played backwards is not speech.
        if (!clip.isImage && clip.effectiveVolume > 0f && clip.reversedFrom == null) add(clip.uri, "Clip ${i + 1}", clip.trimStartUs, clip.trimEndUs)
    }
    for (sound in audio) {
        if (sound.kind != AudioKind.MUSIC && sound.volume > 0f) add(sound.uri, sound.name.ifBlank { "Voice-over" }, sound.trimStartUs, sound.trimEndUs)
    }
    return found.values.toList()
}

// ---------------------------------------------------------------------------------------------
// Editing

fun Project.withTranscript(uri: String, transcript: Transcript): Project = copy(transcripts = transcripts + (uri to transcript))

fun Project.withoutTranscript(uri: String): Project = copy(transcripts = transcripts - uri)

fun Project.withoutCaptions(): Project = copy(transcripts = emptyMap(), freeCaptions = emptyList())

/**
 * Changes what a caption says. For speech, the caption's words are replaced and share out the
 * time the old ones took; the words around it are untouched. An empty text removes the caption.
 */
fun Project.setCueText(source: CueSource, text: String): Project = when (source) {
    is CueSource.Free -> {
        if (text.isBlank()) copy(freeCaptions = freeCaptions.filterNot { it.id == source.id })
        else copy(freeCaptions = freeCaptions.map { if (it.id == source.id) it.copy(text = text.trim()) else it })
    }
    is CueSource.Media -> {
        val transcript = transcripts[source.uri]
        if (transcript == null || source.first !in transcript.words.indices || source.last !in transcript.words.indices || source.last < source.first) this
        else {
            val old = transcript.words.subList(source.first, source.last + 1)
            // A corrected caption keeps its edges: it must not swallow the next caption's first
            // word because it got shorter, nor be swallowed by the one before.
            val fresh = spread(text, old.first().startUs, old.last().endUs).mapIndexed { i, w ->
                Word(w.text, w.startUs, w.endUs, afterPause = i == 0)
            }
            val words = ArrayList<Word>(transcript.words.size - old.size + fresh.size)
            words += transcript.words.subList(0, source.first)
            words += fresh
            val rest = transcript.words.subList(source.last + 1, transcript.words.size)
            if (rest.isNotEmpty()) words += rest.first().copy(afterPause = true)
            if (rest.size > 1) words += rest.subList(1, rest.size)
            withTranscript(source.uri, transcript.copy(words = words))
        }
    }
}

fun Project.deleteCue(source: CueSource): Project = setCueText(source, "")

/** Adds a caption of its own at [atUs], shortened if it would run into the next free caption. */
fun Project.addFreeCaption(atUs: Long, text: String, id: String = newId()): Project {
    val start = atUs.coerceIn(0, max(0, durationUs - FreeCaption.MIN_DURATION_US))
    val end = min(start + FreeCaption.DEFAULT_DURATION_US, max(durationUs, start + FreeCaption.MIN_DURATION_US))
    return copy(freeCaptions = tidy(freeCaptions + FreeCaption(id, start, end, text)))
}

/** In order, and each ending where the next begins if they would otherwise overlap. */
private fun tidy(captions: List<FreeCaption>): List<FreeCaption> {
    val sorted = captions.sortedBy { it.startUs }
    return sorted.mapIndexed { i, caption ->
        val next = sorted.getOrNull(i + 1)
        if (next != null && next.startUs < caption.endUs && next.startUs - caption.startUs >= FreeCaption.MIN_DURATION_US) caption.copy(endUs = next.startUs) else caption
    }
}

/** Moves or resizes a caption of its own. */
fun Project.placeFreeCaption(id: String, startUs: Long, endUs: Long): Project = copy(
    freeCaptions = tidy(
        freeCaptions.map { caption ->
            if (caption.id != id) caption
            else {
                val start = startUs.coerceIn(0, max(0, durationUs - FreeCaption.MIN_DURATION_US))
                caption.copy(startUs = start, endUs = max(endUs, start + FreeCaption.MIN_DURATION_US).coerceAtMost(max(durationUs, start + FreeCaption.MIN_DURATION_US)))
            }
        },
    ),
)

// ---------------------------------------------------------------------------------------------
// Subtitle files

/** The captions as a SubRip (.srt) file, the format every player and platform reads. */
fun formatSrt(cues: List<Cue>, withSecondLine: Boolean = true): String = buildString {
    cues.forEachIndexed { i, cue ->
        append(i + 1).append('\n')
        append(srtTime(cue.startUs)).append(" --> ").append(srtTime(cue.endUs)).append('\n')
        append(cue.text).append('\n')
        if (withSecondLine && cue.second.isNotBlank()) append(cue.second).append('\n')
        append('\n')
    }
}

private fun srtTime(us: Long): String {
    val ms = max(0L, us) / 1000
    return "%02d:%02d:%02d,%03d".format(ms / 3_600_000, ms / 60_000 % 60, ms / 1000 % 60, ms % 1000)
}

/**
 * Reads a SubRip (.srt) or WebVTT (.vtt) file. Forgiving about the things real files get wrong:
 * missing numbers, dots for commas, Windows line endings, a byte-order mark, styling tags.
 */
fun parseSubtitles(file: String): List<FreeCaption> {
    val timing = Regex("""(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})\s*-->\s*(\d{1,2}:)?(\d{1,2}):(\d{2})[,.](\d{1,3})""")
    val lines = file.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').split('\n')
    val out = ArrayList<FreeCaption>()
    var i = 0
    while (i < lines.size) {
        val match = timing.find(lines[i])
        if (match == null) {
            i++
            continue
        }
        fun time(hours: String, minutes: String, seconds: String, fraction: String): Long {
            val h = hours.removeSuffix(":").toLongOrNull() ?: 0
            return ((h * 3600 + minutes.toLong() * 60 + seconds.toLong()) * 1000 + fraction.padEnd(3, '0').toLong()) * 1000
        }
        val g = match.groupValues
        val start = time(g[1], g[2], g[3], g[4])
        val end = time(g[5], g[6], g[7], g[8])
        i++
        val text = StringBuilder()
        while (i < lines.size && lines[i].isNotBlank() && timing.find(lines[i]) == null) {
            // A bare number just before the next timing line is that caption's counter, not text.
            val counter = lines[i].trim().toIntOrNull() != null && i + 1 < lines.size && timing.find(lines[i + 1]) != null
            if (counter) break
            if (text.isNotEmpty()) text.append(' ')
            text.append(lines[i].trim())
            i++
        }
        val clean = text.toString().replace(Regex("<[^>]+>"), "").replace(Regex("\\{[^}]*\\}"), "").trim()
        if (clean.isNotEmpty() && end > start) out += FreeCaption(newId(), start, end, clean)
    }
    return out.sortedBy { it.startUs }
}
