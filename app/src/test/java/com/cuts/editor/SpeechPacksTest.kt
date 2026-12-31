package com.cuts.editor

import com.cuts.editor.engine.speech.Languages
import com.cuts.editor.engine.speech.PackKind
import com.cuts.editor.engine.speech.SpeechCatalogue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The list of language packs: that every entry is complete, pinned, and offered only where it works. */
class SpeechPacksTest {

    private val packs = SpeechCatalogue.packs

    @Test
    fun every_pack_names_exact_files_at_an_exact_revision() {
        assertEquals("pack ids must be unique", packs.size, packs.map { it.id }.toSet().size)
        val address = Regex("""https://huggingface\.co/[\w.-]+/[\w.-]+/resolve/[0-9a-f]{40}/[\w./-]+""")
        for (pack in packs) {
            assertTrue("${pack.id} has no files", pack.files.isNotEmpty())
            assertEquals("${pack.id}: two files with one name", pack.files.size, pack.files.map { it.name }.toSet().size)
            for (file in pack.files) {
                assertTrue("${pack.id}/${file.name}: checksum", Regex("[0-9a-f]{64}").matches(file.sha256))
                assertTrue("${pack.id}/${file.name}: size", file.bytes > 0)
                // A revision, not a branch: what is fetched next year is what was checked this year.
                assertTrue("${pack.id}/${file.name}: ${file.url}", address.matches(file.url))
            }
            assertTrue("${pack.id}: licence and credit", pack.licence.isNotBlank() && pack.credit.isNotBlank())
            assertTrue("${pack.id}: a pack is tens or hundreds of megabytes, not ${pack.bytes}", pack.bytes in 20_000_000L..600_000_000L)
        }
    }

    @Test
    fun each_kind_of_pack_has_the_files_its_model_is_loaded_from() {
        for (pack in packs) when (pack.kind) {
            PackKind.WHISPER -> for (end in listOf("encoder.int8.onnx", "decoder.int8.onnx", "tokens.txt")) {
                assertEquals("${pack.id}: exactly one file ending $end", 1, pack.files.count { it.name.endsWith(end) })
            }
            PackKind.MOONSHINE -> assertEquals(
                pack.id, setOf("preprocess.onnx", "encode.onnx", "uncached_decode.onnx", "cached_decode.onnx", "tokens.txt"), pack.files.map { it.name }.toSet(),
            )
        }
    }

    @Test
    fun a_pack_is_only_offered_for_a_language_it_did_passably_in() {
        for (pack in packs) for ((language, score) in pack.scores) {
            assertTrue("${pack.id} is scored in $language but does not offer it", language in pack.languages)
            assertTrue("${pack.id} got ${score.words} words in 100 wrong in $language and is still offered", score.words <= 60f)
            assertTrue("${pack.id} $language: letters can't do worse than words here", score.letters <= score.words + 5f)
        }
    }

    @Test
    fun every_language_offered_has_a_name_and_a_pack_and_the_best_pack_comes_first() {
        assertEquals("a language listed twice", SpeechCatalogue.languages.size, SpeechCatalogue.languages.toSet().size)
        assertEquals("English first", "en", SpeechCatalogue.languages.first())
        assertEquals(packs.flatMap { it.languages }.toSet(), SpeechCatalogue.languages.toSet())
        for (language in SpeechCatalogue.languages) {
            assertTrue("no name for $language", Languages.name(language) != language)
            val offered = SpeechCatalogue.packsFor(language)
            assertTrue("nothing hears $language", offered.isNotEmpty())
            // Packs any phone can run come first, best first among them; heavy ones follow.
            val light = offered.filterNot { it.heavy }
            assertEquals("$language: the packs any phone can run come first", light, offered.take(light.size))
            assertTrue("$language: nothing but heavy packs", light.isNotEmpty())
            val scored = light.mapNotNull { it.scores[language]?.words }
            assertEquals("$language: best first", scored.sorted(), scored)
            // Packs with a score come before packs without one.
            assertTrue(light.dropWhile { language in it.scores }.none { language in it.scores })
        }
        // The languages the app is aimed at first each have a pack made for them, with a score.
        for (language in listOf("hi", "ta", "te", "ml", "bn", "mr", "gu")) {
            assertTrue("$language has no measured pack", SpeechCatalogue.packsFor(language).first().scores.containsKey(language))
        }
    }

    @Test
    fun not_sure_offers_only_packs_that_can_tell_the_language_themselves() {
        val offered = SpeechCatalogue.packsFor("")
        assertTrue(offered.isNotEmpty() && offered.all { it.detectsLanguage })
        assertTrue(SpeechCatalogue.byId("whisper-tiny") in offered)
        assertEquals(null, SpeechCatalogue.byId("no-such-pack"))
    }
}
