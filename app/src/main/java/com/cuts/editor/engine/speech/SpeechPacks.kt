package com.cuts.editor.engine.speech

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/** One file of a language pack: where it comes from and how to know it arrived intact. */
data class PackFile(val name: String, val url: String, val bytes: Long, val sha256: String)

/** How a pack's files are handed to the recogniser. */
enum class PackKind { WHISPER, MOONSHINE }

/**
 * A language pack: a speech model the app can download and then use with no connection.
 *
 * Packs are other people's work, published under their own licences, and are fetched from where
 * their authors or packagers host them. The app ships the list, not the models.
 */
data class SpeechPack(
    val id: String,
    val title: String,
    /** One line for the pack list: what it is good for. */
    val detail: String,
    val kind: PackKind,
    /** Languages it can be told to listen for, as codes; the first is the default. */
    val languages: List<String>,
    /** True if it can work out the language by itself. */
    val detectsLanguage: Boolean,
    val files: List<PackFile>,
    val licence: String,
    /** Who made the model and who packaged it, for the credits. */
    val credit: String,
    /** How it did on test recordings, by language. A language missing here was not measured. */
    val scores: Map<String, PackScore> = emptyMap(),
    /** True if the model says when each word was spoken, so the word highlight is exact. */
    val timesWords: Boolean = false,
    /** Most memory it used while working on a computer, in megabytes. */
    val memoryMb: Int = 0,
    /**
     * How many tokens the model may write for each second of sound; zero leaves the engine's own
     * limit of six. Whisper spells Indian scripts with several tokens a letter, so the packs
     * taught one of those need far more or their text is cut short. For other packs a higher
     * limit only lets a stuck model repeat itself for longer.
     */
    val tokensPerSecond: Int = 0,
) {
    val bytes: Long get() = files.sumOf { it.bytes }

    /** Above this, a phone short of memory may close the app while captions are being made. */
    val heavy: Boolean get() = memoryMb >= 700

    fun file(suffix: String): PackFile = files.first { it.name.endsWith(suffix) }
}

/**
 * How a pack did on test recordings in one language: of every hundred words, how many it got
 * wrong, and of every hundred letters. Lower is better. Words is the harsher of the two in
 * languages that build long words, where one wrong letter spoils a whole word.
 */
data class PackScore(val words: Float, val letters: Float)

/** Language names for the codes packs use. */
object Languages {
    val names: Map<String, String> = linkedMapOf(
        "en" to "English", "hi" to "Hindi", "ta" to "Tamil", "te" to "Telugu", "ml" to "Malayalam",
        "kn" to "Kannada", "bn" to "Bengali", "mr" to "Marathi", "gu" to "Gujarati", "pa" to "Punjabi",
        "ur" to "Urdu", "ne" to "Nepali", "si" to "Sinhala", "ar" to "Arabic", "id" to "Indonesian",
        "ms" to "Malay", "th" to "Thai", "vi" to "Vietnamese", "zh" to "Chinese", "ja" to "Japanese",
        "ko" to "Korean", "es" to "Spanish", "pt" to "Portuguese", "fr" to "French", "de" to "German",
        "it" to "Italian", "nl" to "Dutch", "pl" to "Polish", "ru" to "Russian", "uk" to "Ukrainian",
        "tr" to "Turkish", "fa" to "Persian", "sw" to "Swahili", "tl" to "Filipino",
        "as" to "Assamese", "or" to "Odia", "sd" to "Sindhi",
    )

    fun name(code: String): String = names[code] ?: code
}

/** Which packs are on the phone, and where. */
class PackStore(context: Context) {

    private val root = File(context.filesDir, "speech")

    init {
        // A pack that is no longer offered can't be used or even seen in the app, so the space
        // it holds is given back.
        val known = SpeechCatalogue.packs.mapTo(HashSet()) { it.id }
        root.listFiles()?.filter { it.isDirectory && it.name !in known && !it.name.startsWith(TEST_PREFIX) }?.forEach { it.deleteRecursively() }
    }

    private val _installed = MutableStateFlow(scan())
    val installed: StateFlow<Set<String>> = _installed

    fun dir(pack: SpeechPack): File = File(root, pack.id)

    fun path(pack: SpeechPack, suffix: String): String = File(dir(pack), pack.file(suffix).name).path

    /** The file of [pack] called exactly [name]. */
    fun named(pack: SpeechPack, name: String): String = File(dir(pack), pack.files.first { it.name == name }.name).path

    fun isInstalled(pack: SpeechPack): Boolean = pack.files.all { file ->
        File(dir(pack), file.name).let { it.isFile && it.length() == file.bytes }
    }

    /** Looks again at what is on disk. Called after a download or a delete. */
    fun refresh() {
        _installed.value = scan()
    }

    fun delete(pack: SpeechPack) {
        dir(pack).deleteRecursively()
        refresh()
    }

    fun sizeBytes(): Long = root.walkTopDown().filter { it.isFile }.sumOf { it.length() }

    private fun scan(): Set<String> = SpeechCatalogue.packs.filter { isInstalled(it) }.map { it.id }.toSet()

    private companion object {
        /** Made-up packs the download tests create; they clean up after themselves. */
        const val TEST_PREFIX = "test-"
    }
}
