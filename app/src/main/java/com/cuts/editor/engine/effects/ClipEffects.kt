@file:OptIn(UnstableApi::class)

package com.cuts.editor.engine.effects

import android.content.Context
import android.graphics.Matrix
import android.opengl.GLES20
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import androidx.media3.effect.MatrixTransformation
import androidx.media3.effect.RgbMatrix
import com.cuts.editor.engine.ClipRender
import com.cuts.editor.engine.LiveRender
import com.cuts.editor.engine.dipAt
import com.cuts.editor.engine.fitScale
import com.cuts.editor.engine.placementAt
import com.cuts.editor.model.FitMode
import com.cuts.editor.model.PixelSize

private val IDENTITY_4X4 = floatArrayOf(1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 0f, 1f)

/**
 * Filter + colour adjustments for one clip, as a single matrix.
 *
 * Media3 merges neighbouring matrix effects into one shader pass, so this and [ClipPlacement]
 * together cost one draw call per frame.
 */
class LiveColor(private val clipId: String, private val live: LiveRender) : RgbMatrix {
    override fun getMatrix(presentationTimeUs: Long, useHdr: Boolean): FloatArray =
        live.snapshot.clips[clipId]?.color ?: IDENTITY_4X4
}

/**
 * Places a clip on the project canvas: fit/fill, zoom, pan, rotation, flips, Ken Burns motion
 * and the geometric part of transitions.
 *
 * The output frame is always the canvas size and the source texture is sampled exactly once,
 * straight from the decoder's resolution, so zooming in keeps all the detail the source has.
 */
class ClipPlacement(
    private val clipId: String,
    private val live: LiveRender,
    private val canvas: PixelSize,
    private val highQuality: Boolean,
) : MatrixTransformation {

    private var sourceAspect = 1f
    private val matrix = Matrix()

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        sourceAspect = inputWidth.toFloat() / inputHeight.coerceAtLeast(1)
        return Size(canvas.width, canvas.height)
    }

    // Mipmaps stop shimmer when 4K footage is squeezed into a 1080p canvas; worth it for export.
    override fun getGlTextureMinFilter(): Int =
        if (highQuality) C.TEXTURE_MIN_FILTER_LINEAR_MIPMAP_LINEAR else C.TEXTURE_MIN_FILTER_LINEAR

    override fun getMatrix(presentationTimeUs: Long): Matrix {
        val canvasAspect = canvas.aspect
        val render: ClipRender? = live.snapshot.clips[clipId]
        matrix.reset()
        if (render == null) {
            val (fx, fy) = fitScale(sourceAspect, canvasAspect, FitMode.FIT)
            matrix.setScale(fx, fy)
            return matrix
        }
        val p = placementAt(render, sourceAspect, canvasAspect, presentationTimeUs)
        // NDC is a square, the canvas usually isn't. Rotate in a space where one unit is the same
        // length on both axes, otherwise the picture would shear as it turns.
        matrix.postScale(p.scaleX * canvasAspect, p.scaleY)
        matrix.postRotate(p.rotation)
        matrix.postTranslate(p.x * canvasAspect, p.y)
        matrix.postScale(1f / canvasAspect, 1f)
        return matrix
    }

    // Never report "no-op": the transform can change at any time while the user is editing.
    override fun isNoOp(inputWidth: Int, inputHeight: Int): Boolean = false
}

/**
 * Last step for a clip: lays it over the canvas background colour and applies the brightness
 * dip that fade/flash transitions are made of.
 */
class ClipFinish(private val clipId: String, private val live: LiveRender) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram =
        FinishProgram(clipId, live, useHdr)
}

private class FinishProgram(
    private val clipId: String,
    private val live: LiveRender,
    useHdr: Boolean,
) : BaseGlShaderProgram(/* useHighPrecisionColorComponents = */ useHdr, /* texturePoolCapacity = */ 1) {

    private val program: GlProgram = try {
        GlProgram(VERTEX_SHADER, FRAGMENT_SHADER).also {
            it.setBufferAttribute(
                "aFramePosition",
                GlUtil.getNormalizedCoordinateBounds(),
                GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
            )
        }
    } catch (e: GlUtil.GlException) {
        throw VideoFrameProcessingException(e)
    }

    private val background = FloatArray(3)
    private val dip = FloatArray(4)
    private val opacity = FloatArray(1)

    override fun configure(inputWidth: Int, inputHeight: Int): Size = Size(inputWidth, inputHeight)

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            val snapshot = live.snapshot
            val bg = snapshot.background
            background[0] = ((bg shr 16) and 0xFF) / 255f
            background[1] = ((bg shr 8) and 0xFF) / 255f
            background[2] = (bg and 0xFF) / 255f

            val render = snapshot.clips[clipId]
            opacity[0] = render?.opacityAt(presentationTimeUs) ?: 1f
            val d = render?.let { dipAt(it, presentationTimeUs) }
            val tone = if (d != null && d.white) 1f else 0f
            dip[0] = tone
            dip[1] = tone
            dip[2] = tone
            dip[3] = d?.amount ?: 0f

            program.use()
            program.setSamplerTexIdUniform("uTexSampler", inputTexId, /* texUnitIndex = */ 0)
            program.setFloatsUniformIfPresent("uBackground", background)
            program.setFloatsUniformIfPresent("uDip", dip)
            program.setFloatsUniformIfPresent("uOpacity", opacity)
            program.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    override fun release() {
        super.release()
        try {
            program.delete()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private companion object {
        const val VERTEX_SHADER = """#version 100
attribute vec4 aFramePosition;
varying vec2 vTexSamplingCoord;
void main() {
  gl_Position = aFramePosition;
  vTexSamplingCoord = vec2(aFramePosition.x * 0.5 + 0.5, aFramePosition.y * 0.5 + 0.5);
}
"""

        // Pixels the clip does not cover arrive with alpha 0, so alpha doubles as a coverage mask.
        const val FRAGMENT_SHADER = """#version 100
precision mediump float;
uniform sampler2D uTexSampler;
uniform vec3 uBackground;
uniform vec4 uDip;
uniform float uOpacity;
varying vec2 vTexSamplingCoord;
void main() {
  vec4 src = texture2D(uTexSampler, vTexSamplingCoord);
  vec3 rgb = mix(uBackground, src.rgb, src.a * uOpacity);
  rgb = mix(rgb, uDip.rgb, uDip.a);
  gl_FragColor = vec4(rgb, 1.0);
}
"""
    }
}
