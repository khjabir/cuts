package com.cuts.editor

import com.cuts.editor.engine.RenderSnapshot
import com.cuts.editor.engine.overlayPoseAt
import com.cuts.editor.engine.placementAt
import com.cuts.editor.model.Clip
import com.cuts.editor.model.ClipTiming
import com.cuts.editor.model.Ease
import com.cuts.editor.model.Keyframe
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.Pose
import com.cuts.editor.model.SpeedPoint
import com.cuts.editor.model.SpeedShape
import com.cuts.editor.model.Transcript
import com.cuts.editor.model.VolumeKey
import com.cuts.editor.model.Word
import com.cuts.editor.model.averageSpeed
import com.cuts.editor.model.clipStartUs
import com.cuts.editor.model.cues
import com.cuts.editor.model.durationUs
import com.cuts.editor.model.jumpCutRuns
import com.cuts.editor.model.keepStretches
import com.cuts.editor.model.keyTimeAt
import com.cuts.editor.model.lengthOf
import com.cuts.editor.model.localOfKey
import com.cuts.editor.model.placeOverlay
import com.cuts.editor.model.poseAt
import com.cuts.editor.model.punchInOnJumpCuts
import com.cuts.editor.model.punchInOnSentences
import com.cuts.editor.model.reversedInto
import com.cuts.editor.model.sentenceStarts
import com.cuts.editor.model.setClipSpeed
import com.cuts.editor.model.setSpeedPoint
import com.cuts.editor.model.setSpeedShape
import com.cuts.editor.model.slice
import com.cuts.editor.model.speedOn
import com.cuts.editor.model.splitClipAt
import com.cuts.editor.model.splitOverlayAt
import com.cuts.editor.model.Stretch
import com.cuts.editor.model.trimClip
import com.cuts.editor.model.trimEndForLength
import com.cuts.editor.model.trimStartForLength
import com.cuts.editor.model.volumeAt
import com.cuts.editor.model.withKeyAt
import com.cuts.editor.model.withKeyEase
import com.cuts.editor.model.withPose
import com.cuts.editor.model.withTranscript
import com.cuts.editor.model.withVolume
import com.cuts.editor.model.withoutKeyAt
import com.cuts.editor.model.withoutKeys
import com.cuts.editor.model.withoutPoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Keyframes, volume points, speed curves and punch-ins. */
class MotionTest {

    private fun key(seconds: Double, x: Float = 0f, scale: Float = 1f, opacity: Float = 1f, ease: Ease = Ease.LINEAR) =
        Keyframe((seconds * SECOND).toLong(), x = x, scale = scale, opacity = opacity, ease = ease)

    private fun near(expected: Float, actual: Float, tolerance: Float = 0.001f) =
        assertTrue("expected $expected, got $actual", abs(expected - actual) <= tolerance)

    // ---- Keyframes ----

    @Test
    fun values_travel_between_keyframes_and_hold_outside_them() {
        val keys = listOf(key(1.0, x = 0f), key(3.0, x = 1f))
        near(0f, keys.poseAt(0)!!.x)
        near(0f, keys.poseAt(1 * SECOND)!!.x)
        near(0.5f, keys.poseAt(2 * SECOND)!!.x)
        near(1f, keys.poseAt(3 * SECOND)!!.x)
        near(1f, keys.poseAt(9 * SECOND)!!.x)
        assertNull(emptyList<Keyframe>().poseAt(0))
    }

    @Test
    fun smooth_eases_in_and_out_and_jump_holds_until_the_next_keyframe() {
        val smooth = listOf(key(0.0, x = 0f, ease = Ease.SMOOTH), key(4.0, x = 1f))
        assertTrue(smooth.poseAt(1 * SECOND)!!.x < 0.25f)
        near(0.5f, smooth.poseAt(2 * SECOND)!!.x)
        assertTrue(smooth.poseAt(3 * SECOND)!!.x > 0.75f)
        val jump = listOf(key(0.0, scale = 1f, ease = Ease.HOLD), key(2.0, scale = 1.5f))
        near(1f, jump.poseAt(1_999_000)!!.scale)
        near(1.5f, jump.poseAt(2 * SECOND)!!.scale)
    }

    @Test
    fun zoom_travels_evenly_in_ratio() {
        // From 1x to 4x: half way is 2x, not 2.5x, so the zoom doesn't seem to slow down.
        val keys = listOf(key(0.0, scale = 1f), key(2.0, scale = 4f))
        near(2f, keys.poseAt(1 * SECOND)!!.scale)
    }

    @Test
    fun a_clip_without_keyframes_simply_takes_a_pose() {
        val clip = video("a", 10).withPose(3 * SECOND, Pose(0.5f, -0.25f, 2f, 30f, 0.8f))
        assertTrue(clip.keys.isEmpty())
        assertEquals(0.5f, clip.transform.x)
        assertEquals(2f, clip.transform.scale)
        assertEquals(0.8f, clip.opacity)
        // And it is in that pose at every moment.
        assertEquals(clip.poseAt(0), clip.poseAt(9 * SECOND))
    }

    @Test
    fun once_a_clip_has_a_keyframe_a_change_elsewhere_adds_another() {
        var clip = video("a", 10).withKeyAt(1 * SECOND)
        assertEquals(1, clip.keys.size)
        clip = clip.withPose(4 * SECOND, clip.poseAt(4 * SECOND).copy(scale = 2f))
        assertEquals(listOf(1 * SECOND, 4 * SECOND), clip.keys.map { it.atUs })
        near(1f, clip.poseAt(1 * SECOND).scale)
        near(2f, clip.poseAt(4 * SECOND).scale)
        // A change right beside a keyframe lands on it instead of crowding it with a new one.
        clip = clip.withPose(4 * SECOND + 30_000, clip.poseAt(4 * SECOND).copy(scale = 3f))
        assertEquals(2, clip.keys.size)
        near(3f, clip.poseAt(4 * SECOND).scale)
    }

    @Test
    fun removing_the_last_keyframe_leaves_the_clip_where_it_was() {
        val clip = video("a", 10).withKeyAt(2 * SECOND).withPose(2 * SECOND, Pose(0.3f, 0f, 1.5f, 0f, 1f))
        val bare = clip.withoutKeyAt(2 * SECOND)
        assertTrue(bare.keys.isEmpty())
        near(0.3f, bare.transform.x)
        near(1.5f, bare.transform.scale)
        // Removing them all at once keeps the look at the moment asked for.
        val two = video("b", 10).copy(keys = listOf(key(0.0, scale = 1f), key(4.0, scale = 4f)))
        near(2f, two.withoutKeys(2 * SECOND).transform.scale)
    }

    @Test
    fun the_ease_of_a_keyframe_can_be_changed() {
        val clip = video("a", 10).copy(keys = listOf(key(0.0), key(2.0, scale = 2f))).withKeyEase(0, Ease.HOLD)
        assertEquals(Ease.HOLD, clip.keys.first().ease)
        near(1f, clip.poseAt(1 * SECOND).scale)
    }

    @Test
    fun a_clips_keyframes_stay_on_the_footage_through_trim_and_speed() {
        val keyed = video("a", 10).copy(keys = listOf(key(2.0, scale = 1f), key(6.0, scale = 2f)))
        // Trimmed two seconds in, the keyframe that was at 2 s of the clip is now at its start.
        val trimmed = keyed.copy(trimStartUs = 2 * SECOND)
        assertEquals(0L, trimmed.localOfKey(2 * SECOND))
        assertEquals(4 * SECOND, trimmed.localOfKey(6 * SECOND))
        // At double speed they come up twice as soon, at the same pictures.
        val fast = keyed.copy(speed = 2f)
        assertEquals(1 * SECOND, fast.localOfKey(2 * SECOND))
        assertEquals(2 * SECOND, fast.keyTimeAt(1 * SECOND))
        // One the trim has cut away isn't on the timeline at all.
        assertNull(keyed.copy(trimStartUs = 3 * SECOND).localOfKey(2 * SECOND))
    }

    @Test
    fun splitting_a_keyframed_clip_changes_nothing_that_is_seen() {
        val p = project(video("a", 10).copy(keys = listOf(key(1.0, x = 0f, ease = Ease.SMOOTH), key(9.0, x = 1f))))
        val cut = p.splitClipAt(4 * SECOND)!!
        val left = cut.clips[0]
        val right = cut.clips[1]
        for (t in listOf(0L, 2 * SECOND, 3_999_000L)) near(p.clips[0].poseAt(t).x, left.poseAt(left.keyTimeAt(t)).x)
        for (t in listOf(0L, 1 * SECOND, 5 * SECOND)) near(p.clips[0].poseAt(4 * SECOND + t).x, right.poseAt(right.keyTimeAt(t)).x)
    }

    @Test
    fun a_photos_keyframes_count_from_when_it_appears_and_follow_a_split() {
        val p = project(photo("a", 6).copy(keys = listOf(key(0.0, scale = 1f), key(6.0, scale = 2f))))
        val cut = p.splitClipAt(3 * SECOND)!!
        val (left, right) = cut.clips
        assertEquals(3 * SECOND, left.durationUs)
        assertEquals(3 * SECOND, right.durationUs)
        near(p.clips[0].poseAt(2 * SECOND).scale, left.poseAt(left.keyTimeAt(2 * SECOND)).scale)
        // One second into the second half is four seconds into the photo as it was.
        near(p.clips[0].poseAt(4 * SECOND).scale, right.poseAt(right.keyTimeAt(1 * SECOND)).scale)
    }

    @Test
    fun the_renderer_places_a_keyframed_clip_where_its_keyframes_say() {
        val clip = video("a", 10, width = 1080, height = 1920).copy(keys = listOf(key(0.0, x = 0f, scale = 1f), key(10.0, x = 0.5f, scale = 2f, opacity = 0f)))
        val p = project(video("lead", 4), clip)
        val render = RenderSnapshot.of(p).clips.getValue("a")
        val start = p.clipStartUs(1)
        val half = placementAt(render, 9f / 16f, 9f / 16f, start + 5 * SECOND)
        near(0.25f, half.x)
        near(1.4142f, half.scaleX, 0.01f)
        near(0.5f, render.opacityAt(start + 5 * SECOND))
        near(1f, render.opacityAt(start))
    }

    @Test
    fun a_layers_keyframes_move_with_it_and_stay_put_when_its_front_is_trimmed() {
        val layer = Overlay(id = "t", startUs = 2 * SECOND, durationUs = 4 * SECOND, content = OverlayContent.Text("hi"), keys = listOf(key(0.0, x = -0.5f), key(4.0, x = 0.5f)))
        val p = project(video("a", 20)).copy(overlays = listOf(layer))
        near(0f, overlayPoseAt(layer, 4 * SECOND).x)
        // Slid two seconds later, the movement comes with it.
        val slid = p.placeOverlay("t", 4 * SECOND, 4 * SECOND).overlays.first()
        near(0f, overlayPoseAt(slid, 6 * SECOND).x)
        // Front edge dragged one second in: at any moment still showing, it is where it was.
        val trimmed = p.placeOverlay("t", 3 * SECOND, 3 * SECOND).overlays.first()
        near(overlayPoseAt(layer, 4 * SECOND).x, overlayPoseAt(trimmed, 4 * SECOND).x)
        // Split, both halves carry on as one did.
        val halves = p.splitOverlayAt("t", 4 * SECOND)!!.overlays.sortedBy { it.startUs }
        near(overlayPoseAt(layer, 3 * SECOND).x, overlayPoseAt(halves[0], 3 * SECOND).x)
        near(overlayPoseAt(layer, 5 * SECOND).x, overlayPoseAt(halves[1], 5 * SECOND).x)
    }

    // ---- Volume ----

    @Test
    fun volume_travels_evenly_between_points_and_points_stay_on_the_sound() {
        val keys = listOf(VolumeKey(1 * SECOND, 1f), VolumeKey(3 * SECOND, 0f))
        near(1f, keys.volumeAt(0)!!)
        near(0.5f, keys.volumeAt(2 * SECOND)!!)
        near(0f, keys.volumeAt(5 * SECOND)!!)
        val added = keys.withVolume(2 * SECOND, 2f)
        assertEquals(3, added.size)
        // Beside an existing point, the point is changed.
        assertEquals(3, added.withVolume(2 * SECOND + 20_000, 0.2f).size)
        assertEquals(2, added.withoutPoint(2 * SECOND).size)
        // A clip at double speed reaches its points in half the time.
        val clip = video("a", 10).copy(speed = 2f, volumeKeys = keys)
        val render = RenderSnapshot.of(project(clip)).clips.getValue("a")
        near(0.5f, render.volumeAt(1 * SECOND))
        near(0f, RenderSnapshot.of(project(clip.copy(muted = true))).clips.getValue("a").volumeAt(0))
        near(1f, music("m", 10).copy(volumeKeys = keys).volumeAt(1 * SECOND))
    }

    // ---- Speed curves ----

    @Test
    fun one_speed_is_one_step_and_matches_the_old_arithmetic() {
        val clip = video("a", 10).copy(speed = 2f, trimStartUs = 1 * SECOND, trimEndUs = 9 * SECOND)
        assertEquals(4 * SECOND, clip.durationUs)
        assertEquals(1, clip.timing.stepCount)
        assertEquals(5 * SECOND, clip.timing.sourceAt(2 * SECOND))
        assertEquals(2 * SECOND, clip.timing.localAt(5 * SECOND))
        near(2f, clip.averageSpeed)
    }

    @Test
    fun a_curve_makes_the_clip_as_long_as_its_stairs_add_up_to() {
        // Two seconds at 1x, then two at 4x, with the change squeezed into one step.
        val curve = listOf(SpeedPoint(0, 1f), SpeedPoint(1_950_000, 1f), SpeedPoint(2_050_000, 4f), SpeedPoint(4 * SECOND, 4f))
        val clip = video("a", 4).copy(speedCurve = curve)
        // 2 s at 1x is 2 s; 2 s at 4x is half a second. The step holding the change is in between.
        assertTrue(abs(clip.durationUs - 2_500_000L) < 80_000)
        assertEquals(1 * SECOND, clip.timing.sourceAt(1 * SECOND))
        // Every moment maps there and back.
        for (t in listOf(0L, 700_000L, 2_100_000L, clip.durationUs)) assertTrue(abs(clip.timing.localAt(clip.timing.sourceAt(t)) - t) <= 2)
        assertTrue(clip.averageSpeed > 1.5f)
    }

    @Test
    fun the_player_is_given_the_same_stairs() {
        val clip = video("a", 6).copy(speedCurve = SpeedShape.RAMP_UP.over(0, 6 * SECOND))
        val timing = clip.timing
        assertTrue(timing.stepCount > 10)
        // Walk the stairs the way the player does and add up the time: it is the clip's length.
        var t = 0L
        var out = 0.0
        while (t < 6 * SECOND) {
            val next = timing.nextChangeAfterRel(t).let { if (it < 0) 6 * SECOND else it }
            assertTrue(next > t)
            out += (minOf(next, 6 * SECOND) - t) / timing.speedAtRel(t).toDouble()
            t = next
        }
        assertEquals(clip.durationUs, out.toLong())
    }

    @Test
    fun splitting_a_clip_on_a_curve_keeps_its_length_and_every_moment() {
        val p = project(video("a", 8).copy(speedCurve = SpeedShape.HERO.over(0, 8 * SECOND)), video("b", 3))
        val before = p.durationUs
        val cut = p.splitClipAt(1_730_000)!!
        // The two halves last, together, what the whole did (to the microsecond or two lost in rounding).
        assertTrue(abs(cut.durationUs - before) <= 2)
        val whole = p.clips[0]
        val right = cut.clips[1]
        // A moment in the second half shows the same picture it did before the split.
        assertTrue(abs(right.timing.sourceAt(1 * SECOND) - whole.timing.sourceAt(1_730_000 + 1 * SECOND)) <= 8)
    }

    @Test
    fun trimming_does_not_change_the_speed_of_what_is_left() {
        val clip = video("a", 8).copy(speedCurve = SpeedShape.RAMP_UP.over(0, 8 * SECOND))
        val trimmed = project(clip).trimClip("a", trimStartUs = 2 * SECOND).clips.first()
        // The stretch from 3 s to 5 s of the file takes just as long either way.
        val was = clip.timing.localAt(5 * SECOND) - clip.timing.localAt(3 * SECOND)
        val now = trimmed.timing.localAt(5 * SECOND) - trimmed.timing.localAt(3 * SECOND)
        assertTrue(abs(was - now) <= 3)
        assertEquals(clip.lengthOf(2 * SECOND, 8 * SECOND), trimmed.durationUs)
    }

    @Test
    fun a_trim_can_be_found_for_a_wanted_length() {
        val clip = video("a", 8).copy(speedCurve = SpeedShape.DIP.over(0, 8 * SECOND), trimStartUs = 1 * SECOND, trimEndUs = 7 * SECOND)
        val wanted = clip.durationUs - 400_000
        val end = clip.trimEndForLength(wanted)
        assertTrue(abs(clip.copy(trimEndUs = end).durationUs - wanted) <= 8)
        val start = clip.trimStartForLength(wanted)
        assertTrue(abs(clip.copy(trimStartUs = start).durationUs - wanted) <= 8)
    }

    @Test
    fun shapes_curve_between_their_points_and_setting_one_speed_removes_the_curve() {
        val curve = SpeedShape.RAMP_UP.over(0, 10 * SECOND)
        near(0.6f, speedOn(curve, 0))
        near(3.5f, speedOn(curve, 10 * SECOND))
        assertTrue(speedOn(curve, 8 * SECOND) > speedOn(curve, 6 * SECOND))
        var p = project(video("a", 10)).setSpeedShape("a", SpeedShape.MONTAGE)
        assertEquals(SpeedShape.MONTAGE.points.size, p.clips.first().speedCurve.size)
        p = p.setSpeedPoint("a", 1, 9f)
        assertEquals(Clip.MAX_SPEED, p.clips.first().speedCurve[1].speed)
        p = p.setClipSpeed("a", 2f)
        assertTrue(p.clips.first().speedCurve.isEmpty())
        assertEquals(5 * SECOND, p.durationUs)
        // A photo has no speed to curve.
        assertTrue(project(photo("s")).setSpeedShape("s", SpeedShape.HERO).clips.first().speedCurve.isEmpty())
    }

    @Test
    fun captions_and_cut_pauses_follow_a_speed_curve() {
        val clip = video("a", 8).copy(speedCurve = listOf(SpeedPoint(0, 2f), SpeedPoint(8 * SECOND, 2f)))
        val words = listOf(Word("hello", 2 * SECOND, 3 * SECOND, afterPause = true), Word("there", 3 * SECOND, 4 * SECOND))
        val p = project(clip).withTranscript(clip.uri, Transcript(words = words))
        // At 2x throughout, a word spoken at 2 s of the file is on screen at 1 s.
        assertEquals(1 * SECOND, p.cues().first().startUs)
        val kept = p.keepStretches("a", listOf(Stretch(0, 2 * SECOND), Stretch(5 * SECOND, 8 * SECOND)))
        assertEquals(2, kept.clips.size)
        assertEquals(2_500_000L, kept.durationUs)
    }

    @Test
    fun slicing_for_export_in_parts_keeps_keyframes_and_curves_in_place() {
        val clip = video("a", 10).copy(
            speedCurve = listOf(SpeedPoint(0, 2f), SpeedPoint(10 * SECOND, 2f)),
            keys = listOf(key(0.0, x = 0f), key(10.0, x = 1f)),
        )
        val p = project(clip)
        val part = p.slice(2 * SECOND, 4 * SECOND)
        assertEquals(2 * SECOND, part.durationUs)
        val c = part.clips.first()
        assertEquals(4 * SECOND, c.trimStartUs)
        // The first frame of the part is the frame that was 2 s in, in the same place.
        near(clip.poseAt(clip.keyTimeAt(2 * SECOND)).x, c.poseAt(c.keyTimeAt(0)).x)
    }

    @Test
    fun reversing_keeps_what_a_clip_does_over_time_in_the_same_order() {
        val clip = video("a", 10).copy(trimStartUs = 2 * SECOND, trimEndUs = 6 * SECOND, keys = listOf(key(2.0, x = 0f), key(6.0, x = 1f)))
        val backwards = clip.reversedInto("file:///r.mp4", 4 * SECOND, hasAudio = true)
        near(0f, backwards.poseAt(backwards.keyTimeAt(0)).x)
        near(1f, backwards.poseAt(backwards.keyTimeAt(4 * SECOND)).x)
    }

    // ---- Punch-ins ----

    private fun talk(): com.cuts.editor.model.Project {
        // Three sentences: 0.5–3 s, 3.2–6 s (after a full stop), 7–10 s (after a pause).
        val words = listOf(
            Word("So", 500_000, 900_000, afterPause = true), Word("this", 1_000_000, 1_500_000), Word("works.", 1_600_000, 3_000_000),
            Word("Then", 3_200_000, 3_700_000), Word("more", 4_000_000, 4_600_000), Word("talk", 4_800_000, 6_000_000),
            Word("and", 7_000_000, 7_400_000, afterPause = true), Word("done", 7_600_000, 10_000_000),
        )
        val clip = video("a", 12)
        return project(clip).withTranscript(clip.uri, Transcript(words = words))
    }

    @Test
    fun sentences_start_after_a_full_stop_or_a_pause() {
        val p = talk()
        val starts = p.sentenceStarts(p.clips.first())
        assertEquals(3, starts.size)
        assertEquals(0L, starts[0])
        assertTrue(starts[1] in 3_000_000L..3_200_000L)
        assertTrue(starts[2] in 6_000_000L..7_000_000L)
    }

    @Test
    fun punching_in_jumps_closer_on_every_other_sentence_and_back() {
        val p = talk().punchInOnSentences("a", 0.2f)
        assertNotNull(p)
        val clip = p!!.clips.first()
        assertEquals(3, clip.keys.size)
        assertTrue(clip.keys.all { it.ease == Ease.HOLD })
        near(1f, clip.poseAt(1 * SECOND).scale)
        near(1.2f, clip.poseAt(5 * SECOND).scale)
        near(1f, clip.poseAt(9 * SECOND).scale)
        // Nothing heard, nothing to punch in on.
        assertNull(project(video("b", 10)).punchInOnSentences("b"))
    }

    @Test
    fun jump_cuts_are_neighbours_cut_from_one_take_and_every_other_one_moves_closer() {
        val take = video("a", 20)
        val p = project(
            take.copy(id = "1", trimEndUs = 3 * SECOND),
            take.copy(id = "2", trimStartUs = 4 * SECOND, trimEndUs = 7 * SECOND),
            take.copy(id = "3", trimStartUs = 9 * SECOND, trimEndUs = 12 * SECOND),
            video("other", 5),
        )
        assertEquals(listOf(0..2), p.jumpCutRuns())
        val punched = p.punchInOnJumpCuts(0.1f)!!
        assertEquals(listOf(1f, 1.1f, 1f, 1f), punched.clips.map { it.transform.scale })
        // Doing it again changes nothing: the amount is measured from the first clip of the run.
        assertEquals(punched.clips.map { it.transform.scale }, punched.punchInOnJumpCuts(0.1f)!!.clips.map { it.transform.scale })
        assertNull(project(video("x", 5), video("y", 5)).punchInOnJumpCuts())
        assertNull(project(photo("s"), photo("s")).punchInOnJumpCuts())
    }

    @Test
    fun timing_of_a_long_flat_clip_is_still_one_step() {
        val flat = ClipTiming.of(0, 600 * SECOND, 1f, listOf(SpeedPoint(0, 1.5f), SpeedPoint(600 * SECOND, 1.5f)))
        assertEquals(1, flat.stepCount)
        assertEquals(400 * SECOND, flat.durationUs)
    }
}
