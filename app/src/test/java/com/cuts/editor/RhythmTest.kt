package com.cuts.editor

import com.cuts.editor.engine.audio.BeatFinder
import com.cuts.editor.engine.export.CheckLine
import com.cuts.editor.engine.export.Codec
import com.cuts.editor.engine.export.CustomSettings
import com.cuts.editor.engine.export.Destination
import com.cuts.editor.engine.export.ExportCheck
import com.cuts.editor.engine.export.ExportPlanner
import com.cuts.editor.engine.export.Guide
import com.cuts.editor.engine.export.Measured
import com.cuts.editor.engine.export.Quality
import com.cuts.editor.model.AspectRatio
import com.cuts.editor.model.AudioClip
import com.cuts.editor.model.AudioKind
import com.cuts.editor.model.Clip
import com.cuts.editor.model.MediaKind
import com.cuts.editor.model.Project
import com.cuts.editor.model.beatTimes
import com.cuts.editor.model.coverSource
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.frozenStill
import com.cuts.editor.model.insertFreeze
import com.cuts.editor.model.markBeat
import com.cuts.editor.model.remapMedia
import com.cuts.editor.model.reorderClips
import com.cuts.editor.model.reversedInto
import com.cuts.editor.model.unreversed
import com.cuts.editor.model.snapPoints
import com.cuts.editor.model.snapTo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class RhythmTest {

    private fun video(id: String, seconds: Long = 4) = Clip(
        id = id, uri = "content://$id", kind = MediaKind.VIDEO, sourceDurationUs = seconds * 1_000_000,
        width = 1080, height = 1920, hasAudio = true, trimEndUs = seconds * 1_000_000,
    )

    private fun project(vararg clips: Clip, audio: List<AudioClip> = emptyList()) =
        Project(id = "p", name = "T", createdAt = 0, updatedAt = 0, ratio = AspectRatio.R9_16, clips = clips.toList(), audio = audio)

    // ---- Reordering ----

    @Test
    fun clips_take_the_order_they_are_given() {
        val p = project(video("a"), video("b", 2), video("c"))
        val moved = p.reorderClips(listOf("c", "a", "b"))
        assertEquals(listOf("c", "a", "b"), moved.clips.map { it.id })
        assertEquals(p.durationUs, moved.durationUs)
    }

    @Test
    fun a_wrong_or_unchanged_order_changes_nothing() {
        val p = project(video("a"), video("b"), video("c"))
        assertSame(p, p.reorderClips(listOf("a", "b", "c")))
        assertSame(p, p.reorderClips(listOf("a", "b")))
        assertSame(p, p.reorderClips(listOf("a", "a", "b")))
        assertSame(p, p.reorderClips(listOf("a", "b", "zzz")))
    }

    // ---- Beats and snapping ----

    private fun song(startUs: Long = 0, beats: List<Long> = emptyList(), trimStartUs: Long = 0, trimEndUs: Long = 20_000_000) = AudioClip(
        id = "m", uri = "content://song", name = "Song", kind = AudioKind.MUSIC, sourceDurationUs = 20_000_000,
        trimStartUs = trimStartUs, trimEndUs = trimEndUs, startUs = startUs, beats = beats,
    )

    @Test
    fun beats_follow_the_clip_when_it_is_moved_or_trimmed() {
        val beats = listOf(500_000L, 1_000_000L, 1_500_000L, 2_000_000L)
        assertEquals(beats, song(beats = beats).beatsOnTimeline())
        // Moved two seconds later: so are the beats.
        assertEquals(beats.map { it + 2_000_000 }, song(startUs = 2_000_000, beats = beats).beatsOnTimeline())
        // Head trimmed by 0.8 s: the first beat is gone and the rest come 0.8 s sooner.
        assertEquals(listOf(200_000L, 700_000L, 1_200_000L), song(beats = beats, trimStartUs = 800_000).beatsOnTimeline())
    }

    @Test
    fun marking_a_beat_stores_it_in_the_songs_own_time() {
        val p = project(video("a", 10), audio = listOf(song(startUs = 3_000_000, trimStartUs = 1_000_000)))
        val marked = p.markBeat("m", 4_500_000).markBeat("m", 4_510_000).markBeat("m", 1_000_000)
        // 4.5 s on the timeline is 1.5 s into the visible part, which starts 1 s into the song.
        assertEquals(listOf(2_500_000L), marked.audio.single().beats)
        assertEquals(listOf(4_500_000L), marked.beatTimes())
    }

    @Test
    fun snapping_takes_the_nearest_point_within_reach() {
        val points = listOf(0L, 1_000_000L, 2_000_000L)
        assertEquals(1_000_000L, snapTo(1_040_000, points, 50_000))
        assertEquals(1_000_000L, snapTo(960_000, points, 50_000))
        assertEquals(1_200_000L, snapTo(1_200_000, points, 50_000))
        assertEquals(2_000_000L, snapTo(2_030_000, points, 50_000))
        assertEquals(1_490_000L, snapTo(1_490_000, points, 400_000))
        assertEquals(1_000_000L, snapTo(1_490_000, points, 600_000))
        assertEquals(2_000_000L, snapTo(1_510_000, points, 600_000))
        assertEquals(777L, snapTo(777, emptyList(), 50_000))
    }

    @Test
    fun cuts_and_beats_are_both_snap_points() {
        val p = project(video("a", 4), video("b", 2), audio = listOf(song(beats = listOf(1_000_000, 4_000_000, 5_500_000))))
        assertEquals(listOf(0L, 1_000_000L, 4_000_000L, 5_500_000L, 6_000_000L), p.snapPoints())
    }

    // ---- Finding the beat ----

    /** Loudness of a click track: a sharp hit on each beat over a little background noise. */
    private fun clicks(bpm: Float, seconds: Int, offsetSeconds: Float = 0.13f, seed: Int = 1): FloatArray {
        val random = Random(seed)
        val out = FloatArray(seconds * BeatFinder.RATE) { 0.02f + random.nextFloat() * 0.02f }
        val period = 60f / bpm
        var t = offsetSeconds
        while (t < seconds) {
            val index = (t * BeatFinder.RATE).toInt()
            for (k in 0 until 6) if (index + k < out.size) out[index + k] += 0.9f * (1f - k / 6f)
            t += period
        }
        return out
    }

    private fun assertOnTheBeat(found: List<Long>, bpm: Float, offsetSeconds: Float, toleranceMs: Int) {
        val period = 60_000_000.0 / bpm
        val offset = offsetSeconds * 1_000_000.0
        assertTrue("found only ${found.size} beats", found.size >= 10)
        for (beat in found) {
            val phase = (beat - offset) / period
            val errorMs = abs(phase - Math.round(phase)) * period / 1000.0
            assertTrue("beat at ${beat / 1000} ms is ${errorMs.toInt()} ms off", errorMs <= toleranceMs)
        }
    }

    @Test
    fun finds_a_steady_beat_and_its_spacing() {
        for (bpm in listOf(120f, 100f, 90f, 140f)) {
            val found = BeatFinder.find(clicks(bpm, seconds = 30))
            assertOnTheBeat(found, bpm, 0.13f, toleranceMs = 30)
            val spacing = (found.last() - found.first()).toDouble() / (found.size - 1)
            val expected = 60_000_000.0 / bpm
            // Either the beat itself or, at worst, every second one.
            assertTrue("spacing ${spacing / 1000} ms for $bpm bpm", abs(spacing - expected) < 6_000 || abs(spacing - 2 * expected) < 12_000)
        }
    }

    @Test
    fun stays_on_the_beat_to_the_end_of_a_long_song_at_an_awkward_tempo() {
        // 128 bpm is 46.875 hundredths of a second per beat: not a whole number of samples.
        val found = BeatFinder.find(clicks(128f, seconds = 180))
        assertOnTheBeat(found, 128f, 0.13f, toleranceMs = 45)
        assertTrue(found.last() > 170_000_000)
    }

    /** Something closer to a song: kick on the beat, snare on two and four, hats between, loose timing. */
    private fun drums(bpm: Float, seconds: Int, seed: Int = 3, silentIntroSeconds: Int = 0): FloatArray {
        val random = Random(seed)
        val out = FloatArray(seconds * BeatFinder.RATE) { 0.03f + random.nextFloat() * 0.03f }
        fun hit(at: Float, strength: Float, length: Int) {
            val index = ((at + (random.nextFloat() - 0.5f) * 0.016f) * BeatFinder.RATE).toInt()
            for (k in 0 until length) if (index + k in out.indices) out[index + k] += strength * (1f - k.toFloat() / length)
        }
        val beat = 60f / bpm
        var t = 0.21f + silentIntroSeconds
        var count = 0
        while (t < seconds) {
            hit(t, if (count % 2 == 0) 0.8f else 0.6f, 9)          // kick, then snare
            hit(t + beat / 2, 0.22f, 3)                             // hat on the "and"
            if (random.nextFloat() < 0.3f) hit(t + beat * 0.75f, 0.15f, 3)
            t += beat
            count++
        }
        return out
    }

    @Test
    fun follows_a_drum_pattern_with_loose_timing_and_a_quiet_intro() {
        for (bpm in listOf(96f, 110f, 124f)) {
            val found = BeatFinder.find(drums(bpm, seconds = 60))
            assertTrue("$bpm bpm: found ${found.size}", found.size in (bpm * 0.9f).toInt()..(bpm * 1.1f).toInt())
            assertOnTheBeat(found, bpm, 0.21f, toleranceMs = 40)
        }
        val late = BeatFinder.find(drums(110f, seconds = 60, silentIntroSeconds = 12))
        val period = 60_000_000.0 / 110
        val inSong = late.filter { it > 13_000_000 }
        assertTrue("found ${inSong.size} beats after the intro", inSong.size >= 75)
        assertOnTheBeat(inSong, 110f, 12.21f, toleranceMs = 40)
        assertTrue(period > 0)
    }

    @Test
    fun beats_can_be_thinned_and_thickened() {
        val beats = listOf(0L, 500_000L, 1_000_000L, 1_500_000L, 2_000_000L)
        assertEquals(listOf(0L, 1_000_000L, 2_000_000L), BeatFinder.halve(beats))
        assertEquals(9, BeatFinder.double(beats).size)
        assertEquals(250_000L, BeatFinder.double(beats)[1])
        assertEquals(beats, BeatFinder.halve(BeatFinder.double(beats)))
        assertEquals(listOf(7L), BeatFinder.double(listOf(7L)))
    }

    @Test
    fun reports_no_beat_where_there_is_none() {
        assertTrue(BeatFinder.find(FloatArray(3000)).isEmpty())
        val random = Random(7)
        assertTrue("found a beat in noise", BeatFinder.find(FloatArray(3000) { random.nextFloat() * 0.3f }).isEmpty())
        // Speech-like: bursts at irregular moments, sparse and dense.
        for (seed in 1..12) {
            val r = Random(seed)
            val speech = FloatArray(6000) { 0.02f + r.nextFloat() * 0.01f }
            var t = 30
            while (t < 5990) {
                val level = 0.3f + r.nextFloat() * 0.5f
                for (k in 0 until 8) if (t + k < speech.size) speech[t + k] = level
                t += if (seed % 2 == 0) 25 + r.nextInt(140) else 12 + r.nextInt(30)
            }
            assertTrue("found a beat in irregular bursts, seed $seed", BeatFinder.find(speech).isEmpty())
        }
        assertTrue("too short to judge", BeatFinder.find(clicks(120f, seconds = 2)).isEmpty())
    }

    // ---- From sound to beats ----

    /** A few bars of made-up music as raw samples: kick, hats, a bass note and a loud held chord. */
    private fun song(bpm: Float, seconds: Int, rate: Int = 22_050, firstBeat: Float = 0.25f): FloatArray {
        val random = Random(11)
        val out = FloatArray(seconds * rate)
        for (i in out.indices) {
            val t = i.toDouble() / rate
            // The chord never stops, so the overall level hardly moves when the drum hits.
            out[i] = (0.14 * (Math.sin(2 * Math.PI * 220 * t) + Math.sin(2 * Math.PI * 277.18 * t) + Math.sin(2 * Math.PI * 329.63 * t))).toFloat()
        }
        val beat = 60f / bpm
        var at = firstBeat
        var count = 0
        while (at < seconds) {
            val start = (at * rate).toInt()
            for (k in 0 until (0.18f * rate).toInt()) {
                val t = k.toDouble() / rate
                if (start + k < out.size) out[start + k] += (0.5 * Math.sin(2 * Math.PI * (55 + 60 * Math.exp(-t * 30)) * t) * Math.exp(-t * 22)).toFloat()
            }
            val hat = ((at + beat / 2) * rate).toInt()
            for (k in 0 until (0.04f * rate).toInt()) {
                if (hat + k < out.size) out[hat + k] += (0.1 * (random.nextFloat() * 2 - 1) * Math.exp(-k.toDouble() / rate * 90)).toFloat()
            }
            at += beat
            count++
        }
        return out
    }

    private fun meter(samples: FloatArray, rate: Int) = com.cuts.editor.engine.audio.LoudnessMeter(rate).also { m -> samples.forEach { m.add(it) } }

    @Test
    fun the_meter_reports_one_slot_per_hundredth_of_a_second_in_three_bands() {
        val rate = 22_050
        val m = meter(song(120f, seconds = 5, rate = rate), rate)
        assertTrue("slots: ${m.size}", m.size in 498..502)
        assertEquals(3, m.bands().size)
        assertEquals(m.size, m.peaks().size)
        // The kick lives in the bass: that band must rise and fall far more than the middle does.
        fun swing(band: FloatArray) = band.max() / band.average().toFloat()
        assertTrue(swing(m.bands()[0]) > swing(m.bands()[1]) * 1.5f)
    }

    @Test
    fun finds_the_beat_of_music_with_a_drum_under_a_held_chord() {
        for (bpm in listOf(100f, 120f, 128f)) {
            val rate = 22_050
            val bands = meter(song(bpm, seconds = 40, rate = rate), rate).bands()
            val found = BeatFinder.find(bands)
            assertTrue("$bpm bpm: ${found.size} beats", found.size in (bpm * 40 / 60 * 0.9f).toInt()..(bpm * 40 / 60 * 1.1f).toInt())
            assertOnTheBeat(found, bpm, 0.25f, toleranceMs = 40)
            assertTrue("tempo read as ${BeatFinder.tempo(found)}", abs(BeatFinder.tempo(found) - bpm) <= 2)
        }
    }

    @Test
    fun beats_found_from_sound_are_not_late() {
        // The smoothing in the meter delays every onset by the same small amount, and the meter
        // says by how much. With that taken off, beats must sit on the drum hits, not after them.
        val rate = 22_050
        val firstBeat = 0.25f
        val found = BeatFinder.find(meter(song(120f, seconds = 40, rate = rate, firstBeat = firstBeat), rate).bands())
        val period = 500_000.0
        val errors = found.map { beat ->
            val phase = (beat - com.cuts.editor.engine.audio.LoudnessMeter.DELAY_US - firstBeat * 1_000_000.0) / period
            (phase - Math.round(phase)) * period
        }
        val average = errors.average()
        assertTrue("beats are ${(average / 1000).toInt()} ms off on average", abs(average) < 8_000)
    }

    @Test
    fun speech_like_sound_has_no_beat() {
        val rate = 16_000
        val random = Random(4)
        val out = FloatArray(30 * rate)
        var i = 0
        // Syllables of uneven length and loudness with uneven gaps: a voice, roughly.
        while (i < out.size) {
            val length = (rate * (0.08f + random.nextFloat() * 0.22f)).toInt()
            val level = 0.15f + random.nextFloat() * 0.4f
            val pitch = 110 + random.nextInt(120)
            for (k in 0 until length) {
                if (i + k >= out.size) break
                val shape = Math.sin(Math.PI * k / length)
                out[i + k] = (level * shape * Math.sin(2 * Math.PI * pitch * k / rate)).toFloat()
            }
            i += length + (rate * (0.02f + random.nextFloat() * 0.35f)).toInt()
        }
        assertTrue(BeatFinder.find(meter(out, rate).bands()).isEmpty())
    }

    // ---- Dragging, freezing, covers ----

    @Test
    fun a_dragged_bar_snaps_by_whichever_end_is_nearer() {
        val points = listOf(0L, 2_000_000L, 5_000_000L)
        // Head 30 ms short of 2 s: it lands on it.
        assertEquals(2_000_000L, com.cuts.editor.model.snapSpan(1_970_000, 1_000_000, points, 60_000))
        // Tail 40 ms past 5 s: the bar is pulled back so the tail lands on it.
        assertEquals(4_000_000L, com.cuts.editor.model.snapSpan(4_040_000, 1_000_000, points, 60_000))
        // Both ends in reach (a 3 s bar between 2 s and 5 s): the nearer one decides.
        assertEquals(2_000_000L, com.cuts.editor.model.snapSpan(2_010_000, 3_050_000, points, 60_000))
        assertEquals(1_950_000L, com.cuts.editor.model.snapSpan(1_960_000, 3_050_000, points, 60_000))
        // Nothing near: left alone.
        assertEquals(3_000_000L, com.cuts.editor.model.snapSpan(3_000_000, 500_000, points, 60_000))
    }

    @Test
    fun freezing_cuts_the_clip_and_holds_the_frame_between_the_halves() {
        val a = video("a", 6).copy(filter = com.cuts.editor.model.Filter.entries[1], speed = 2f)
        val p = project(a, video("b", 2))
        val still = a.frozenStill("file:///freeze.jpg", 1080, 1920)
        assertEquals(MediaKind.IMAGE, still.kind)
        assertEquals(a.filter, still.filter)
        assertEquals(com.cuts.editor.model.Clip.DEFAULT_FREEZE_US, still.durationUs)

        // 1 s into a clip playing at double speed is 2 s into its file.
        val (frozen, index) = p.insertFreeze(1_000_000, still)!!
        assertEquals(1, index)
        assertEquals(listOf("a", still.id), frozen.clips.take(2).map { it.id })
        assertEquals(4, frozen.clips.size)
        assertEquals(2_000_000L, frozen.clips[0].trimEndUs)
        assertEquals(2_000_000L, frozen.clips[2].trimStartUs)
        assertEquals(p.durationUs + still.durationUs, frozen.durationUs)

        // At the very start there is nothing to cut: the still goes in front.
        val (atStart, first) = p.insertFreeze(0, still)!!
        assertEquals(0, first)
        assertEquals(3, atStart.clips.size)
        assertEquals(still.id, atStart.clips.first().id)
        // And at the very end, behind.
        val (atEnd, last) = p.insertFreeze(p.durationUs, still)!!
        assertEquals(2, last)
        assertEquals(still.id, atEnd.clips.last().id)
    }

    @Test
    fun reversing_twice_gives_back_the_original_footage() {
        val original = video("a", 10).copy(trimStartUs = 2_000_000, trimEndUs = 8_000_000, name = "Beach", speed = 2f, volume = 0.5f)
        val reversed = original.reversedInto("file:///reversed.mp4", durationUs = 6_000_000, hasAudio = true)
        assertEquals("a", reversed.id)
        assertEquals("file:///reversed.mp4", reversed.uri)
        assertEquals(0L to 6_000_000L, reversed.trimStartUs to reversed.trimEndUs)
        assertEquals(original.durationUs, reversed.durationUs)
        assertEquals("the look and sound settings stay", 0.5f to 2f, reversed.volume to reversed.speed)
        assertEquals(original.uri, reversed.reversedFrom!!.uri)

        assertEquals(original, reversed.unreversed())
        assertEquals(null, original.unreversed())

        // A copy that came out a frame's rounding short still stands for the whole stretch.
        assertEquals(original, original.reversedInto("file:///reversed.mp4", durationUs = 5_999_999, hasAudio = true).unreversed())
    }

    @Test
    fun a_trim_made_while_reversed_keeps_the_same_moments_when_turned_back() {
        val original = video("a", 10).copy(trimStartUs = 2_000_000, trimEndUs = 8_000_000)
        // Backwards, the copy runs from the original's 8 s down to its 2 s. Cutting 1 s off its
        // front removes 8 s..7 s; cutting 2 s off its end removes 4 s..2 s.
        val trimmed = original.reversedInto("file:///r.mp4", 6_000_000, true).copy(trimStartUs = 1_000_000, trimEndUs = 4_000_000)
        val back = trimmed.unreversed()!!
        assertEquals(4_000_000L to 7_000_000L, back.trimStartUs to back.trimEndUs)
        assertEquals(trimmed.durationUs, back.durationUs)
        assertEquals(10_000_000L, back.sourceDurationUs)
    }

    @Test
    fun a_copied_draft_keeps_track_of_where_reversed_footage_came_from() {
        val clip = video("a", 4).copy(uri = "file:///projects/p/media/x.mp4").reversedInto("file:///projects/p/media/reversed_1.mp4", 4_000_000, false)
        val moved = project(clip).remapMedia { it.replace("/projects/p/", "/projects/q/") }.clips.single()
        assertEquals("file:///projects/q/media/reversed_1.mp4", moved.uri)
        assertEquals("file:///projects/q/media/x.mp4", moved.reversedFrom!!.uri)
    }

    @Test
    fun the_cover_points_at_a_clip_and_a_moment_in_its_file() {
        val a = video("a", 4).copy(trimStartUs = 1_000_000, speed = 2f)   // 1.5 s on the timeline
        val b = video("b", 3)
        val p = project(a, b)
        assertEquals("a" to 1_000_000L, p.coverSource()!!.let { it.first.id to it.second })
        // 1 s along the timeline is 1 s + 2 x 1 s into a's file.
        assertEquals("a" to 3_000_000L, p.copy(coverUs = 1_000_000).coverSource()!!.let { it.first.id to it.second })
        assertEquals("b" to 500_000L, p.copy(coverUs = 2_000_000).coverSource()!!.let { it.first.id to it.second })
        // A cover left beyond the end by later trimming falls back to the last frame.
        assertEquals("b", p.copy(coverUs = 99_000_000).coverSource()!!.first.id)
        assertEquals(null, project().coverSource())
    }

    @Test
    fun the_cover_is_looked_up_in_the_right_part_of_a_split_export() {
        val parts = listOf(0L..59_999_999L, 60_000_000L..119_999_999L, 120_000_000L..130_000_000L)
        assertEquals(0 to 5_000_000L, com.cuts.editor.engine.export.CoverSaver.locate(5_000_000, parts))
        assertEquals(1 to 1_000_000L, com.cuts.editor.engine.export.CoverSaver.locate(61_000_000, parts))
        assertEquals(2 to 10_000_000L, com.cuts.editor.engine.export.CoverSaver.locate(500_000_000, parts))
        assertEquals(0 to 7L, com.cuts.editor.engine.export.CoverSaver.locate(7, emptyList()))
    }

    // ---- Checking a finished export ----

    private val statusPlan = ExportPlanner.plan(project(video("a", 7)), Destination.WHATSAPP_STATUS, 30, CustomSettings())

    private fun measured(
        width: Int = 720, height: Int = 1280, frames: Int = 210, durationUs: Long = 7_000_000,
        video: String = "video/avc", audio: String? = "audio/mp4a-latm", bytes: Long = 2_000_000,
    ) = Measured(width, height, frames, durationUs, video, audio, bytes)

    @Test
    fun a_file_that_matches_the_plan_passes_every_check() {
        val lines = ExportCheck.evaluate(statusPlan, 7_000_000, measured())
        assertEquals(5, lines.size)
        assertTrue(lines.toString(), lines.all { it.ok })
        assertEquals("720×1280", lines[0].text)
        assertTrue(lines[2].text.contains("90 s limit"))
    }

    @Test
    fun each_kind_of_mismatch_is_called_out() {
        fun failing(m: Measured, expectedUs: Long = 7_000_000) = ExportCheck.evaluate(statusPlan, expectedUs, m).mapIndexedNotNull { i, l -> i.takeIf { !l.ok } }
        assertEquals("smaller picture", listOf(0), failing(measured(width = 540, height = 960)))
        assertEquals("half the frames", listOf(1), failing(measured(frames = 105)))
        assertEquals("cut short", listOf(2), failing(measured(frames = 150, durationUs = 5_000_000)))
        assertEquals("over the limit", listOf(2), failing(measured(frames = 2850, durationUs = 95_000_000), expectedUs = 95_000_000))
        assertEquals("wrong codec", listOf(3), failing(measured(video = "video/hevc")))
        assertEquals("no sound", listOf(3), failing(measured(audio = null)))
        // A rotated file with the same picture is fine: width and height are compared as displayed.
        assertTrue(failing(measured()).isEmpty())
    }

    @Test
    fun parts_are_folded_into_one_list_that_names_the_part_at_fault() {
        val good = ExportCheck.evaluate(statusPlan, 7_000_000, measured())
        val shorter = ExportCheck.evaluate(statusPlan, 5_000_000, measured(frames = 150, durationUs = 5_000_000, bytes = 1_400_000))
        val merged = ExportCheck.merge(listOf(good, shorter))
        assertTrue(merged.toString(), merged.all { it.ok })
        assertEquals("All 2 parts are the right length", merged[2].text)

        val broken = ExportCheck.evaluate(statusPlan, 7_000_000, measured(audio = null))
        val withFault = ExportCheck.merge(listOf(good, broken))
        assertFalse(withFault[3].ok)
        assertTrue(withFault[3].text.startsWith("Part 2:"))
        assertEquals(listOf(CheckLine(true, "x")), ExportCheck.merge(listOf(listOf(CheckLine(true, "x")))))
    }

    // ---- Safe zones ----

    @Test
    fun guides_leave_a_usable_middle() {
        for (guide in Guide.entries) {
            val zone = guide.zone ?: continue
            assertTrue(guide.name, zone.top in 0.03f..0.3f && zone.bottom in 0.1f..0.45f)
            assertTrue(guide.name, 1f - zone.top - zone.bottom > 0.4f)
            assertTrue(guide.name, 1f - zone.left - zone.right > 0.7f)
        }
        // The published figures, on a 1080 x 1920 frame.
        assertEquals(288, (Guide.SHORTS.zone!!.top * 1920).toInt())
        assertEquals(672, Math.round(Guide.REELS.zone!!.bottom * 1920))
    }
}
