package com.cuts.editor

import com.cuts.editor.engine.ColorGrade
import com.cuts.editor.engine.ColorTransform
import com.cuts.editor.engine.CompositionFactory
import com.cuts.editor.engine.RenderConfig
import com.cuts.editor.engine.RenderSnapshot
import com.cuts.editor.engine.dipAt
import com.cuts.editor.engine.fitScale
import com.cuts.editor.engine.gainAt
import com.cuts.editor.engine.overlayPoseAt
import com.cuts.editor.engine.placementAt
import com.cuts.editor.model.Adjust
import com.cuts.editor.model.Filter
import com.cuts.editor.model.FitMode
import com.cuts.editor.model.Motion
import com.cuts.editor.model.Overlay
import com.cuts.editor.model.OverlayAnim
import com.cuts.editor.model.OverlayContent
import com.cuts.editor.model.PixelSize
import com.cuts.editor.model.Transition
import com.cuts.editor.model.addAudio
import com.cuts.editor.model.addOverlay
import com.cuts.editor.model.updateClip
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RenderMathTest {

    private val eps = 1e-4f

    @Test
    fun `no filter and neutral adjustments leave colours alone`() {
        val t = ColorGrade.combined(Filter.NONE, 1f, Adjust())
        assertArrayEquals(floatArrayOf(0.2f, 0.5f, 0.9f), t.apply(0.2f, 0.5f, 0.9f), eps)
        assertArrayEquals(ColorTransform.IDENTITY.toGlMatrix(), t.toGlMatrix(), eps)
    }

    @Test
    fun `filter strength blends from untouched to full`() {
        val full = ColorGrade.combined(Filter.MONO, 1f, Adjust()).apply(1f, 0f, 0f)
        val none = ColorGrade.combined(Filter.MONO, 0f, Adjust()).apply(1f, 0f, 0f)
        val half = ColorGrade.combined(Filter.MONO, 0.5f, Adjust()).apply(1f, 0f, 0f)
        assertArrayEquals(floatArrayOf(1f, 0f, 0f), none, eps)
        // Mono makes all three channels equal.
        assertEquals(full[0], full[1], eps)
        assertEquals(full[1], full[2], eps)
        assertEquals((full[0] + none[0]) / 2f, half[0], eps)
    }

    @Test
    fun `adjustments move colours the way their names say`() {
        val grey = floatArrayOf(0.5f, 0.5f, 0.5f)
        fun run(a: Adjust, c: FloatArray = grey) = ColorGrade.forAdjust(a).apply(c[0], c[1], c[2])
        assertTrue(run(Adjust(brightness = 0.5f))[0] > 0.5f)
        assertTrue(run(Adjust(brightness = -0.5f))[0] < 0.5f)
        // Contrast pivots on mid-grey: grey stays, light gets lighter, dark gets darker.
        assertEquals(0.5f, run(Adjust(contrast = 0.8f))[0], eps)
        assertTrue(run(Adjust(contrast = 0.8f), floatArrayOf(0.8f, 0.8f, 0.8f))[0] > 0.8f)
        assertTrue(run(Adjust(contrast = 0.8f), floatArrayOf(0.2f, 0.2f, 0.2f))[0] < 0.2f)
        // Warmth pushes red up and blue down.
        val warm = run(Adjust(warmth = 1f))
        assertTrue(warm[0] > warm[2])
        // Full desaturation removes colour but keeps brightness in range.
        val flat = run(Adjust(saturation = -1f), floatArrayOf(1f, 0f, 0f))
        assertEquals(flat[0], flat[2], eps)
        // Fade lifts black.
        assertTrue(run(Adjust(fade = 1f), floatArrayOf(0f, 0f, 0f))[0] > 0f)
    }

    @Test
    fun `gl matrix is column-major with offsets in the last column`() {
        val m = ColorTransform.offset(0.25f).toGlMatrix()
        assertEquals(16, m.size)
        assertEquals(0.25f, m[12], eps)
        assertEquals(0.25f, m[13], eps)
        assertEquals(0.25f, m[14], eps)
        assertEquals(1f, m[15], eps)
        val android = ColorTransform.offset(0.25f).toColorMatrixValues()
        assertEquals(20, android.size)
        assertEquals(63.75f, android[4], eps)
    }

    @Test
    fun `fit shows everything and fill covers everything`() {
        // Landscape clip on a portrait canvas.
        val source = 16f / 9f
        val canvas = 9f / 16f
        val (fitX, fitY) = fitScale(source, canvas, FitMode.FIT)
        assertEquals(1f, fitX, eps)
        assertTrue(fitY < 1f)
        val (fillX, fillY) = fitScale(source, canvas, FitMode.FILL)
        assertTrue(fillX > 1f)
        assertEquals(1f, fillY, eps)
        // Same shape: nothing to correct either way.
        assertEquals(1f to 1f, fitScale(canvas, canvas, FitMode.FIT))
        assertEquals(1f to 1f, fitScale(canvas, canvas, FitMode.FILL))
    }

    private fun snapshotOf(vararg clips: com.cuts.editor.model.Clip) = RenderSnapshot.of(project(*clips))

    @Test
    fun `a still clip sits centred and unscaled`() {
        val r = snapshotOf(video("a", 4)).clips.getValue("a")
        val p = placementAt(r, 9f / 16f, 9f / 16f, 2 * SECOND)
        assertEquals(1f, p.scaleX, eps)
        assertEquals(1f, p.scaleY, eps)
        assertEquals(0f, p.x, eps)
        assertEquals(0f, p.rotation, eps)
    }

    @Test
    fun `zoom-in motion grows steadily over the clip`() {
        val r = snapshotOf(video("a", 4).copy(motion = Motion.ZOOM_IN)).clips.getValue("a")
        val start = placementAt(r, 1f, 1f, 0).scaleX
        val mid = placementAt(r, 1f, 1f, 2 * SECOND).scaleX
        val end = placementAt(r, 1f, 1f, 4 * SECOND).scaleX
        assertEquals(1f, start, eps)
        assertTrue(mid > start && end > mid)
    }

    @Test
    fun `mirroring flips the horizontal scale only`() {
        val clip = video("a", 4)
        val r = snapshotOf(clip.copy(transform = clip.transform.copy(flipH = true))).clips.getValue("a")
        val p = placementAt(r, 1f, 1f, 0)
        assertEquals(-1f, p.scaleX, eps)
        assertEquals(1f, p.scaleY, eps)
    }

    @Test
    fun `a transition takes half its length from each side of the cut`() {
        val snap = snapshotOf(video("a", 4), video("b", 4).copy(transitionIn = Transition.DIP_BLACK, transitionUs = SECOND))
        val a = snap.clips.getValue("a")
        val b = snap.clips.getValue("b")
        assertEquals(SECOND / 2, a.outUs)
        assertEquals(SECOND / 2, b.inUs)
        assertEquals(Transition.DIP_BLACK, a.outTransition)
        // Fully visible well before the cut, fully dipped at it, back to normal after.
        assertEquals(0f, dipAt(a, 3 * SECOND).amount, eps)
        assertEquals(1f, dipAt(a, 4 * SECOND).amount, eps)
        assertEquals(1f, dipAt(b, 4 * SECOND).amount, eps)
        assertEquals(0f, dipAt(b, 5 * SECOND).amount, eps)
        // A flash dips to white instead.
        val flash = snapshotOf(video("a", 4), video("b", 4).copy(transitionIn = Transition.DIP_WHITE)).clips.getValue("b")
        assertTrue(dipAt(flash, 4 * SECOND).white)
    }

    @Test
    fun `a transition can never eat more than half of a short clip`() {
        val snap = snapshotOf(video("a", 4), video("b", 1).copy(transitionIn = Transition.ZOOM, transitionUs = 2 * SECOND), video("c", 4).copy(transitionIn = Transition.ZOOM, transitionUs = 2 * SECOND))
        val b = snap.clips.getValue("b")
        assertEquals(SECOND / 2, b.inUs)
        assertEquals(SECOND / 2, b.outUs)
        assertTrue(b.inUs + b.outUs <= b.durationUs)
    }

    @Test
    fun `slide transition moves the clip off-canvas at the cut`() {
        val snap = snapshotOf(video("a", 4), video("b", 4).copy(transitionIn = Transition.SLIDE))
        val a = snap.clips.getValue("a")
        val b = snap.clips.getValue("b")
        assertTrue(placementAt(a, 1f, 1f, 4 * SECOND).x <= -2f)
        assertTrue(placementAt(b, 1f, 1f, 4 * SECOND).x >= 2f)
        assertEquals(0f, placementAt(b, 1f, 1f, 6 * SECOND).x, eps)
    }

    @Test
    fun `volume and fades shape the gain`() {
        assertEquals(1f, gainAt(1f, 0, 0, 10 * SECOND, 5 * SECOND), eps)
        assertEquals(1.5f, gainAt(1.5f, 0, 0, 10 * SECOND, 5 * SECOND), eps)
        assertEquals(0f, gainAt(1f, SECOND, 0, 10 * SECOND, 0), eps)
        assertEquals(0.5f, gainAt(1f, SECOND, 0, 10 * SECOND, SECOND / 2), eps)
        assertEquals(0.5f, gainAt(1f, 0, SECOND, 10 * SECOND, 10 * SECOND - SECOND / 2), eps)
        assertEquals(0f, gainAt(1f, 0, SECOND, 10 * SECOND, 10 * SECOND), eps)
    }

    @Test
    fun `muted clips and silent clips have zero gain in the snapshot`() {
        val snap = snapshotOf(video("a", 4).copy(muted = true), video("b", 4, audio = false), video("c", 4).copy(volume = 0.4f))
        assertEquals(0f, snap.clips.getValue("a").gain, eps)
        assertEquals(0f, snap.clips.getValue("b").gain, eps)
        assertEquals(0.4f, snap.clips.getValue("c").gain, eps)
    }

    @Test
    fun `overlay animations start hidden and settle on the stored pose`() {
        val o = Overlay(
            id = "o", startUs = SECOND, durationUs = 4 * SECOND, x = 0.2f, y = -0.3f, scale = 1.5f,
            animIn = OverlayAnim.SLIDE_UP, animOut = OverlayAnim.FADE, content = OverlayContent.Text("hi"),
        )
        val atStart = overlayPoseAt(o, SECOND)
        assertEquals(0f, atStart.alpha, eps)
        assertTrue(atStart.y < o.y)
        val settled = overlayPoseAt(o, 3 * SECOND)
        assertEquals(1f, settled.alpha, eps)
        assertEquals(o.y, settled.y, eps)
        assertEquals(o.scale, settled.scale, eps)
        assertEquals(0f, overlayPoseAt(o, 5 * SECOND).alpha, eps)
    }

    @Test
    fun `a lane shows at most one overlay at a time`() {
        var p = project(video("a", 20))
        p = p.addOverlay(OverlayContent.Text("first"), 0, 2 * SECOND)!!.first
        p = p.addOverlay(OverlayContent.Text("second"), 5 * SECOND, 2 * SECOND)!!.first
        val snap = RenderSnapshot.of(p)
        assertEquals(1, snap.lanes.size)
        assertEquals("first", (snap.overlayAt(0, SECOND)!!.content as OverlayContent.Text).text)
        assertNull(snap.overlayAt(0, 3 * SECOND))
        assertEquals("second", (snap.overlayAt(0, 6 * SECOND)!!.content as OverlayContent.Text).text)
        assertNull(snap.overlayAt(4, SECOND))
    }

    @Test
    fun `only structural edits change the structure key`() {
        val config = RenderConfig(PixelSize(720, 1280), null, false)
        var p = project(video("a", 10), video("b", 10))
        p = p.addOverlay(OverlayContent.Text("hi"), 0)!!.first
        p = p.addAudio(music("m", 5))!!
        val key = CompositionFactory.structureKey(p, config)

        // Things that must be applied live, without rebuilding the player.
        val live = listOf(
            p.updateClip("a") { it.copy(filter = Filter.NOIR, adjust = Adjust(brightness = 0.3f)) },
            p.updateClip("a") { it.copy(volume = 0.2f, muted = true) },
            p.updateClip("a") { it.copy(transform = it.transform.copy(scale = 2f, x = 0.4f, rotation = 30f)) },
            p.updateClip("b") { it.copy(transitionIn = Transition.SLIDE, motion = Motion.ZOOM_IN) },
            p.copy(overlays = p.overlays.map { it.copy(x = 0.5f, startUs = 3 * SECOND, content = OverlayContent.Text("changed")) }),
            p.copy(background = p.background.copy(color = 0xFFFFFFFF.toInt())),
            p.copy(audio = p.audio.map { it.copy(volume = 0.5f, fadeInUs = SECOND) }),
            p.addOverlay(OverlayContent.Emoji("🔥"), 0)!!.first,
        )
        live.forEach { assertEquals(key, CompositionFactory.structureKey(it, config)) }

        // Things that need a new composition.
        val structural = listOf(
            p.updateClip("a") { it.copy(trimEndUs = 5 * SECOND) },
            p.updateClip("a") { it.copy(speed = 2f) },
            p.copy(clips = p.clips.reversed()),
            p.copy(audio = p.audio.map { it.copy(startUs = SECOND) }),
            p.copy(background = p.background.copy(blur = true)),
            p.copy(ratio = com.cuts.editor.model.AspectRatio.R1_1),
        )
        structural.forEach { assertNotEquals(key, CompositionFactory.structureKey(it, config)) }
        assertNotEquals(key, CompositionFactory.structureKey(p, config.copy(canvas = PixelSize(1080, 1920))))
    }
}
