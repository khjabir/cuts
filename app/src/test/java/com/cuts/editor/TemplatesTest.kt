package com.cuts.editor

import com.cuts.editor.data.BundleFormat
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.Ease
import com.cuts.editor.model.Filter
import com.cuts.editor.model.Keyframe
import com.cuts.editor.model.Motion
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.SpeedShape
import com.cuts.editor.model.StarterTemplates
import com.cuts.editor.model.Template
import com.cuts.editor.model.TemplateFiles
import com.cuts.editor.model.TemplateProblem
import com.cuts.editor.model.TemplateSlot
import com.cuts.editor.model.Transcript
import com.cuts.editor.model.Transition
import com.cuts.editor.model.Word
import com.cuts.editor.model.checked
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.fill
import com.cuts.editor.model.keyTimeAt
import com.cuts.editor.model.poseAt
import com.cuts.editor.model.toTemplate
import com.cuts.editor.model.withTranscript
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.math.abs

/** Templates and project files: what they keep, what they leave out, and what they refuse. */
class TemplatesTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun text(words: String, startSeconds: Int, seconds: Int, lane: Int = 0) =
        Overlay(id = words, startUs = startSeconds * SECOND, durationUs = seconds * SECOND, lane = lane, content = OverlayContent.Text(words))

    private fun edit() = project(
        video("a", 10).copy(trimStartUs = 2 * SECOND, trimEndUs = 6 * SECOND, filter = Filter.FILM, keys = listOf(Keyframe(2 * SECOND, scale = 1f, ease = Ease.LINEAR), Keyframe(6 * SECOND, scale = 2f))),
        photo("b", 3).copy(motion = Motion.ZOOM_IN, transitionIn = Transition.DIP_WHITE),
        video("c", 8).copy(speed = 2f),
    ).copy(
        ratio = AspectRatio.R4_5,
        overlays = listOf(
            text("Title", 0, 3),
            Overlay(id = "pic", startUs = 0, durationUs = 2 * SECOND, lane = 1, content = OverlayContent.Image("content://secret/logo.png", 100, 100)),
        ),
        audio = listOf(music("song", 30)),
    ).withTranscript("content://media/a", Transcript(words = listOf(Word("hello", 3 * SECOND, 4 * SECOND))))

    private fun expectProblem(block: () -> Unit) {
        try {
            block()
            fail("should have been refused")
        } catch (e: TemplateProblem) {
            assertTrue(e.message!!.isNotBlank())
        }
    }

    // ---- Templates ----

    @Test
    fun a_template_keeps_the_edit_and_leaves_every_file_behind() {
        val template = edit().toTemplate("My edit").checked()
        assertEquals(3, template.slots.size)
        assertEquals(listOf(4 * SECOND, 3 * SECOND, 4 * SECOND), template.slots.map { it.durationUs })
        assertEquals(Filter.FILM, template.slots[0].filter)
        assertEquals(Transition.DIP_WHITE, template.slots[1].transitionIn)
        assertEquals(2f, template.slots[2].speed)
        // The text stays; the picture layer, the music and what was said do not.
        assertEquals(1, template.layers.size)
        val written = TemplateFiles.encode(template)
        for (trace in listOf("content://", "secret", "song", "hello", "media/a")) assertFalse("$trace leaked into the file", written.contains(trace))
    }

    @Test
    fun a_template_survives_being_written_and_read() {
        val template = edit().toTemplate("My edit").checked()
        assertEquals(template, TemplateFiles.decode(TemplateFiles.encode(template)))
    }

    @Test
    fun filling_a_template_puts_new_media_into_its_shots() {
        val template = edit().toTemplate("My edit").checked()
        val made = template.fill("new", "From template", listOf(video("x", 30), video("y", 30), photo("z")), now = 5)
        assertEquals(AspectRatio.R4_5, made.ratio)
        assertEquals(listOf("content://media/x", "content://media/y", "content://media/z"), made.clips.map { it.uri })
        // A video dropped into what was a photo's shot plays for as long; a photo in a video's shot shows for as long.
        assertEquals(listOf(4 * SECOND, 3 * SECOND, 4 * SECOND), made.clips.map { it.durationUs })
        assertEquals(Filter.FILM, made.clips[0].filter)
        assertTrue(made.clips[2].isImage)
        assertEquals(1, made.overlays.size)
        assertTrue(made.overlays.first().id.isNotBlank())
        // The push in on the first shot is there, start to finish, on the new footage.
        val first = made.clips[0]
        assertTrue(abs(first.poseAt(first.keyTimeAt(0)).scale - 1f) < 0.01f)
        assertTrue(abs(first.poseAt(first.keyTimeAt(4 * SECOND)).scale - 2f) < 0.01f)
    }

    @Test
    fun a_video_too_short_for_its_shot_shortens_the_shot_and_spare_shots_are_dropped() {
        val template = edit().toTemplate("My edit").checked()
        val made = template.fill("new", "Short", listOf(video("x", 1), photo("z")), now = 0)
        assertEquals(2, made.clips.size)
        assertEquals(1 * SECOND, made.clips[0].durationUs)
        assertEquals(4 * SECOND, made.durationUs)
        // Text that would start after the end is gone; text that would run past it is cut back.
        val late = template.copy(layers = template.layers + text("Late", 9, 2)).checked().fill("n", "n", listOf(video("x", 1), photo("z")), 0)
        assertTrue(late.overlays.none { (it.content as OverlayContent.Text).text == "Late" })
        assertTrue(late.overlays.all { it.endUs <= late.durationUs })
    }

    @Test
    fun a_shot_on_a_speed_curve_carries_its_curve() {
        val curved = project(video("a", 10).copy(speedCurve = SpeedShape.HERO.over(0, 10 * SECOND)))
        val template = curved.toTemplate().checked()
        val made = template.fill("n", "n", listOf(video("x", 60)), 0)
        assertEquals(curved.durationUs, made.durationUs)
        assertEquals(curved.clips[0].speedCurve.map { it.speed }, made.clips[0].speedCurve.map { it.speed })
    }

    @Test
    fun every_starter_template_is_valid_and_can_be_filled() {
        val starters = StarterTemplates.all
        assertTrue(starters.size >= 15)
        assertEquals(starters.size, starters.map { it.name }.toSet().size)
        for (template in starters) {
            assertEquals(template, TemplateFiles.decode(TemplateFiles.encode(template)))
            val media = List(template.slots.size) { i -> if (i % 2 == 0) video("v$i", 60) else photo("p$i") }
            val made = template.fill("id", template.name, media, 0)
            assertEquals(template.name, template.slots.size, made.clips.size)
            assertTrue(template.name, made.durationUs > 2 * SECOND)
            // Nothing on screen runs past the end, and no two layers share a lane at once.
            for (layer in made.overlays) assertTrue(template.name, layer.endUs <= made.durationUs)
            for (a in made.overlays) for (b in made.overlays) {
                if (a !== b && a.lane == b.lane) assertTrue(template.name, a.endUs <= b.startUs || b.endUs <= a.startUs)
            }
            assertTrue(template.name, template.note.isNotBlank())
        }
    }

    @Test
    fun files_that_are_not_templates_are_refused_in_words() {
        expectProblem { TemplateFiles.decode("") }
        expectProblem { TemplateFiles.decode("not json at all") }
        expectProblem { TemplateFiles.decode("""{"some":"other json"}""") }
        // Other JSON that would fit if the file didn't have to say what it is.
        expectProblem { TemplateFiles.decode("""{"name":"x","slots":[{"durationUs":1000000}]}""") }
        expectProblem { TemplateFiles.decode("""{"kind":7,"slots":[{"durationUs":1000000}]}""") }
        expectProblem { TemplateFiles.decode("""[1,2,3]""") }
        expectProblem { TemplateFiles.decode("""{"kind":"cuts-template","format":1,"slots":[]}""") }
        expectProblem { TemplateFiles.decode("""{"kind":"cuts-template","format":99,"slots":[{"durationUs":1000000}]}""") }
        expectProblem { TemplateFiles.decode("x".repeat(TemplateFiles.MAX_BYTES + 1)) }
        expectProblem { TemplateFiles.decode("""{"kind":"cuts-template","format":1,"slots":[${List(61) { """{"durationUs":1000000}""" }.joinToString(",")}]}""") }
        // Numbers that aren't numbers.
        expectProblem { TemplateFiles.decode("""{"kind":"cuts-template","format":1,"slots":[{"durationUs":1000000,"speed":NaN}]}""") }
    }

    @Test
    fun wild_values_in_a_template_file_are_pulled_into_range() {
        val hostile = """
            {"kind":"cuts-template","format":1,"name":"  x\u0007y  ","ratio":"R9_16",
             "slots":[
               {"durationUs":-5,"sourceUs":99999999999999,"speed":1000,"opacity":7,"filterStrength":-3,
                "transform":{"scale":0,"x":1e30,"y":-1e30,"rotation":1e30},
                "keys":[{"atUs":-9,"scale":0,"opacity":9,"x":50}],
                "speedCurve":[{"atUs":-1,"speed":0.0001},{"atUs":5,"speed":9999}],
                "transitionIn":"SOMETHING_NEW","transitionUs":0,"filter":"NOT_A_FILTER"}
             ],
             "layers":[
               {"id":"a","startUs":-100,"durationUs":99999999999,"lane":500,"scale":0,"opacity":-1,
                "content":{"type":"text","text":"${"long ".repeat(200)}","size":50}},
               {"id":"b","startUs":0,"durationUs":1000000,"lane":0,"content":{"type":"image","uri":"file:///data/data/other.app/secret","width":1,"height":1}}
             ]}
        """.trimIndent()
        val t = TemplateFiles.decode(hostile)
        val slot = t.slots.single()
        assertEquals("xy", t.name)
        assertTrue(slot.durationUs >= 100_000)
        assertEquals(4f, slot.speed)
        assertEquals(1f, slot.opacity)
        assertEquals(0f, slot.filterStrength)
        assertEquals(0.1f, slot.transform.scale)
        assertEquals(2f, slot.transform.x)
        assertEquals(Transition.NONE, slot.transitionIn)
        assertEquals(Filter.NONE, slot.filter)
        assertEquals(0.1f, slot.keys.single().scale)
        assertEquals(1f, slot.keys.single().opacity)
        assertTrue(slot.speedCurve.all { it.speed in 0.25f..4f && it.atUs >= 0 })
        // The picture layer pointing into another app's files is simply not there.
        val layer = t.layers.single()
        assertTrue(layer.content is OverlayContent.Text)
        assertEquals(Template.MAX_TEXT, (layer.content as OverlayContent.Text).text.length)
        assertEquals(0, layer.lane)
        assertEquals(0L, layer.startUs)
        assertTrue(layer.endUs <= t.durationUs.coerceAtLeast(200_000))
        // And what comes out can be filled like any other.
        assertEquals(1, t.fill("i", "n", listOf(video("x", 9)), 0).clips.size)
    }

    @Test
    fun layers_in_a_file_are_put_back_on_lanes_that_do_not_clash() {
        val crowded = Template(
            name = "t", slots = listOf(TemplateSlot(durationUs = 10 * SECOND)),
            layers = List(20) { text("t$it", 0, 5, lane = 0) },
        ).checked()
        // Twelve lanes, so twelve layers can show at once; the rest are dropped, never stacked.
        assertEquals(12, crowded.layers.size)
        assertEquals(12, crowded.layers.map { it.lane }.toSet().size)
    }

    // ---- Project files ----

    private fun sources(vararg files: Pair<String, ByteArray?>) = files.map { (uri, bytes) ->
        BundleFormat.Source(uri, uri.substringAfterLast('.', "mp4")) { bytes?.let { ByteArrayInputStream(it) } }
    }

    private fun bundleOf(p: com.cuts.editor.model.Project, vararg files: Pair<String, ByteArray?>): Pair<ByteArray, List<String>> {
        val out = ByteArrayOutputStream()
        val missing = BundleFormat.write(p, sources(*files), out)
        return out.toByteArray() to missing
    }

    @Test
    fun a_project_file_carries_the_project_and_each_piece_of_media_once() {
        val p = project(video("a", 10), video("a", 10).copy(id = "again"), photo("b")).copy(audio = listOf(music("song", 30)))
        assertEquals(listOf("content://media/a", "content://media/b", "content://audio/song"), BundleFormat.locations(p))
        val (bytes, missing) = bundleOf(p, "content://media/a" to "AAAA".toByteArray(), "content://media/b" to "BB".toByteArray(), "content://audio/song" to "SSS".toByteArray())
        assertTrue(missing.isEmpty())
        val dir = folder.newFolder("media")
        val opened = BundleFormat.read(ByteArrayInputStream(bytes), dir, "fresh", now = 42, roomBytes = 1_000_000)
        assertEquals("fresh", opened.id)
        assertEquals(3, opened.clips.size)
        // Both clips cut from one file point at the one copy.
        assertEquals(opened.clips[0].uri, opened.clips[1].uri)
        assertEquals(3, dir.listFiles()!!.size)
        for (uri in opened.clips.map { it.uri } + opened.audio.map { it.uri }) {
            assertTrue(uri, uri.startsWith("file://" + dir.absolutePath))
            assertTrue(java.io.File(uri.removePrefix("file://")).exists())
        }
        assertEquals("AAAA", java.io.File(opened.clips[0].uri.removePrefix("file://")).readText())
        assertEquals(p.durationUs, opened.durationUs)
    }

    @Test
    fun media_that_cannot_be_read_is_left_out_and_shows_as_missing() {
        val p = project(video("a", 10), video("gone", 10))
        val (bytes, missing) = bundleOf(p, "content://media/a" to "AAAA".toByteArray(), "content://media/gone" to null)
        assertEquals(listOf("content://media/gone"), missing)
        val opened = BundleFormat.read(ByteArrayInputStream(bytes), folder.newFolder("m"), "id", 0, 1_000_000)
        assertTrue(opened.clips[0].uri.startsWith("file://"))
        assertTrue(opened.clips[1].uri.startsWith("bundle:"))
    }

    private fun zip(vararg entries: Pair<String, ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { z -> for ((name, bytes) in entries) { z.putNextEntry(ZipEntry(name)); z.write(bytes); z.closeEntry() } }
        return out.toByteArray()
    }

    private fun manifestFor(p: com.cuts.editor.model.Project): ByteArray {
        // The manifest of a real bundle of this project, lifted out of it.
        val (bytes, _) = bundleOf(p)
        java.util.zip.ZipInputStream(ByteArrayInputStream(bytes)).use { z ->
            z.nextEntry
            return z.readBytes()
        }
    }

    @Test
    fun a_project_file_cannot_write_outside_its_folder_or_point_at_other_files() {
        val p = project(video("a", 10), video("b", 10))
        var manifest = String(manifestFor(p))
        // A stranger's file tries to make the editor read something of its own choosing.
        manifest = manifest.replaceFirst("bundle:missing", "file:///data/data/com.cuts.editor/files/projects/x/project.json")
        val dir = folder.newFolder("safe")
        val hostile = zip(
            "cuts-project.json" to manifest.toByteArray(),
            "../../escape.mp4" to "EVIL".toByteArray(),
            "media/../../escape2.mp4" to "EVIL".toByteArray(),
            "/abs/path.mp4" to "EVIL".toByteArray(),
            "media/0.mp4" to "GOOD".toByteArray(),
        )
        val opened = runCatching { BundleFormat.read(ByteArrayInputStream(hostile), dir, "id", 0, 1_000_000) }
        // Nothing was written anywhere but the folder given, under names this app chose.
        assertTrue(dir.parentFile!!.walkTopDown().none { it.name.startsWith("escape") })
        assertTrue(dir.listFiles().orEmpty().all { it.name.startsWith("bundle_") })
        opened.getOrNull()?.let { project ->
            for (clip in project.clips) assertTrue(clip.uri, clip.uri.startsWith("bundle:") || clip.uri.startsWith("file://" + dir.absolutePath))
        }
    }

    @Test
    fun things_that_are_not_project_files_are_refused_and_leave_nothing_behind() {
        val dir = folder.newFolder("empty")
        expectProblem { BundleFormat.read(ByteArrayInputStream("plain text".toByteArray()), dir, "id", 0, 1_000_000) }
        expectProblem { BundleFormat.read(ByteArrayInputStream(zip("readme.txt" to "hi".toByteArray())), dir, "id", 0, 1_000_000) }
        expectProblem { BundleFormat.read(ByteArrayInputStream(zip("cuts-project.json" to "{}".toByteArray())), dir, "id", 0, 1_000_000) }
        // A project whose numbers the editor could never have written.
        val broken = String(manifestFor(project(video("a", 10)))).replace("\"trimEndUs\":10000000", "\"trimEndUs\":-4")
        expectProblem { BundleFormat.read(ByteArrayInputStream(zip("cuts-project.json" to broken.toByteArray())), dir, "id", 0, 1_000_000) }
        // More media than there is room for.
        val p = project(video("a", 10))
        val (big, _) = bundleOf(p, "content://media/a" to ByteArray(5000))
        expectProblem { BundleFormat.read(ByteArrayInputStream(big), dir, "id", 0, roomBytes = 1000) }
        assertTrue(dir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun file_names_are_plain() {
        assertEquals("My trip 2026.cutstemplate", TemplateFiles.fileName("My/trip: 2026?"))
        assertEquals("Template.cutstemplate", TemplateFiles.fileName("///"))
        assertEquals("Diwali.cutsproject", BundleFormat.fileName("Diwali"))
    }
}
