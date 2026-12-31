@file:OptIn(UnstableApi::class)

package com.cuts.editor.engine.effects

import android.content.Context
import android.opengl.GLES20
import android.opengl.Matrix
import androidx.annotation.OptIn
import androidx.media3.common.VideoFrameProcessingException
import androidx.media3.common.util.GlProgram
import androidx.media3.common.util.GlUtil
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.BaseGlShaderProgram
import androidx.media3.effect.GlEffect
import com.cuts.editor.engine.LiveRender
import com.cuts.editor.engine.Placement
import com.cuts.editor.engine.fitScale
import com.cuts.editor.engine.placementAt
import com.cuts.editor.model.FitMode
import com.cuts.editor.model.PixelSize
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Places a clip on the canvas over a blurred, zoomed copy of itself: the look every vertical
 * platform uses for landscape footage.
 *
 * A full-resolution Gaussian blur costs hundreds of texture reads per pixel, which is too much
 * for a live preview on a phone. A backdrop only needs to be soft, so instead the frame is shrunk
 * to roughly 96 pixels across, blurred there (where a wide blur is almost free), and stretched
 * back up. The sharp clip is then drawn on top with the same placement maths as [ClipPlacement].
 */
class BlurBackdrop(
    private val clipId: String,
    private val live: LiveRender,
    private val canvas: PixelSize,
) : GlEffect {
    override fun toGlShaderProgram(context: Context, useHdr: Boolean): BaseGlShaderProgram =
        BlurBackdropProgram(clipId, live, canvas, useHdr)
}

private class BlurBackdropProgram(
    private val clipId: String,
    private val live: LiveRender,
    private val canvas: PixelSize,
    useHdr: Boolean,
) : BaseGlShaderProgram(/* useHighPrecisionColorComponents = */ useHdr, /* texturePoolCapacity = */ 1) {

    private val shrink: GlProgram
    private val blur: GlProgram
    private val copy: GlProgram

    private val smallWidth: Int
    private val smallHeight: Int
    private var texA = 0
    private var fboA = 0
    private var texB = 0
    private var fboB = 0

    private var sourceAspect = 1f
    private var sourceWidth = 1
    private var sourceHeight = 1

    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }
    private val transform = FloatArray(16)
    private val boundFbo = IntArray(1)
    private val vec2 = FloatArray(2)

    init {
        val k = SMALL_SIDE.toFloat() / min(canvas.width, canvas.height)
        smallWidth = max(8, (canvas.width * k).roundToInt())
        smallHeight = max(8, (canvas.height * k).roundToInt())
        try {
            shrink = quadProgram(SHRINK_FRAGMENT)
            blur = quadProgram(BLUR_FRAGMENT)
            copy = quadProgram(COPY_FRAGMENT)
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private fun quadProgram(fragment: String): GlProgram = GlProgram(VERTEX, fragment).also {
        it.setBufferAttribute(
            "aFramePosition",
            GlUtil.getNormalizedCoordinateBounds(),
            GlUtil.HOMOGENEOUS_COORDINATE_VECTOR_SIZE,
        )
    }

    override fun configure(inputWidth: Int, inputHeight: Int): Size {
        sourceWidth = inputWidth
        sourceHeight = max(1, inputHeight)
        sourceAspect = inputWidth.toFloat() / sourceHeight
        return Size(canvas.width, canvas.height)
    }

    private fun ensureTargets() {
        if (texA != 0) return
        texA = GlUtil.createTexture(smallWidth, smallHeight, /* useHighPrecisionColorComponents = */ false)
        fboA = GlUtil.createFboForTexture(texA)
        texB = GlUtil.createTexture(smallWidth, smallHeight, /* useHighPrecisionColorComponents = */ false)
        fboB = GlUtil.createFboForTexture(texB)
    }

    override fun drawFrame(inputTexId: Int, presentationTimeUs: Long) {
        try {
            // The base class has already bound the output frame buffer; remember it so it can be
            // restored after the off-screen passes. This has to be read before the scratch
            // targets are created: creating a frame buffer leaves it bound, and the first frame
            // of every clip would otherwise be drawn into a scratch buffer and come out black.
            GLES20.glGetIntegerv(GLES20.GL_FRAMEBUFFER_BINDING, boundFbo, 0)
            val outputFbo = boundFbo[0]
            ensureTargets()

            // 1. Shrink, cropping the source so it covers the canvas shape.
            val (coverX, coverY) = fitScale(sourceAspect, canvas.aspect, FitMode.FILL)
            GlUtil.focusFramebufferUsingCurrentContext(fboA, smallWidth, smallHeight)
            shrink.use()
            shrink.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            shrink.setFloatsUniformIfPresent("uTransform", identity)
            vec2[0] = 1f / coverX
            vec2[1] = 1f / coverY
            shrink.setFloatsUniformIfPresent("uUvScale", vec2)
            // Spread 4x4 taps across the source area that lands in one small pixel.
            vec2[0] = (1f / coverX) / smallWidth / 4f
            vec2[1] = (1f / coverY) / smallHeight / 4f
            shrink.setFloatsUniformIfPresent("uStep", vec2)
            shrink.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            // 2. Blur the small copy: horizontal into B, vertical back into A, twice over.
            repeat(BLUR_ROUNDS) {
                blurPass(fromTex = texA, toFbo = fboB, dx = 1f / smallWidth, dy = 0f)
                blurPass(fromTex = texB, toFbo = fboA, dx = 0f, dy = 1f / smallHeight)
            }

            // 3. Backdrop: the blurred copy, stretched over the whole canvas and dimmed a touch so
            //    the sharp clip reads as the subject.
            GlUtil.focusFramebufferUsingCurrentContext(outputFbo, canvas.width, canvas.height)
            copy.use()
            copy.setSamplerTexIdUniform("uTexSampler", texA, 0)
            copy.setFloatsUniformIfPresent("uTransform", identity)
            vec2[0] = 1f
            vec2[1] = 1f
            copy.setFloatsUniformIfPresent("uUvScale", vec2)
            copy.setFloatUniform("uGain", BACKDROP_GAIN)
            copy.bindAttributesAndUniforms()
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

            // 4. The clip itself, on top.
            val render = live.snapshot.clips[clipId]
            val p = if (render != null) {
                placementAt(render, sourceAspect, canvas.aspect, presentationTimeUs)
            } else {
                val (fx, fy) = fitScale(sourceAspect, canvas.aspect, FitMode.FIT)
                Placement(fx, fy, 0f, 0f, 0f)
            }
            val ca = canvas.aspect
            Matrix.setIdentityM(transform, 0)
            Matrix.scaleM(transform, 0, 1f / ca, 1f, 1f)
            Matrix.translateM(transform, 0, p.x * ca, p.y, 0f)
            Matrix.rotateM(transform, 0, p.rotation, 0f, 0f, 1f)
            Matrix.scaleM(transform, 0, p.scaleX * ca, p.scaleY, 1f)
            copy.setSamplerTexIdUniform("uTexSampler", inputTexId, 0)
            copy.setFloatsUniformIfPresent("uTransform", transform)
            copy.setFloatUniform("uGain", 1f)
            copy.bindAttributesAndUniforms()
            // A see-through clip lets its own blurred backdrop show through it.
            val opacity = render?.opacityAt(presentationTimeUs) ?: 1f
            if (opacity < 1f) {
                GLES20.glEnable(GLES20.GL_BLEND)
                GLES20.glBlendColor(0f, 0f, 0f, opacity)
                GLES20.glBlendFunc(GLES20.GL_CONSTANT_ALPHA, GLES20.GL_ONE_MINUS_CONSTANT_ALPHA)
            }
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
            if (opacity < 1f) GLES20.glDisable(GLES20.GL_BLEND)
            GlUtil.checkGlError()
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e, presentationTimeUs)
        }
    }

    private fun blurPass(fromTex: Int, toFbo: Int, dx: Float, dy: Float) {
        GlUtil.focusFramebufferUsingCurrentContext(toFbo, smallWidth, smallHeight)
        blur.use()
        blur.setSamplerTexIdUniform("uTexSampler", fromTex, 0)
        blur.setFloatsUniformIfPresent("uTransform", identity)
        vec2[0] = 1f
        vec2[1] = 1f
        blur.setFloatsUniformIfPresent("uUvScale", vec2)
        vec2[0] = dx
        vec2[1] = dy
        blur.setFloatsUniformIfPresent("uDir", vec2)
        blur.bindAttributesAndUniforms()
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
    }

    override fun release() {
        super.release()
        try {
            shrink.delete()
            blur.delete()
            copy.delete()
            if (texA != 0) {
                GlUtil.deleteFbo(fboA)
                GlUtil.deleteTexture(texA)
                GlUtil.deleteFbo(fboB)
                GlUtil.deleteTexture(texB)
                texA = 0
            }
        } catch (e: GlUtil.GlException) {
            throw VideoFrameProcessingException(e)
        }
    }

    private companion object {
        const val SMALL_SIDE = 96
        const val BLUR_ROUNDS = 2
        const val BACKDROP_GAIN = 0.82f

        const val VERTEX = """#version 100
attribute vec4 aFramePosition;
uniform mat4 uTransform;
uniform vec2 uUvScale;
varying vec2 vUv;
void main() {
  gl_Position = uTransform * aFramePosition;
  vUv = aFramePosition.xy * 0.5 * uUvScale + 0.5;
}
"""

        const val SHRINK_FRAGMENT = """#version 100
precision highp float;
uniform sampler2D uTexSampler;
uniform vec2 uStep;
varying vec2 vUv;
void main() {
  vec3 sum = vec3(0.0);
  for (int i = 0; i < 4; i++) {
    for (int j = 0; j < 4; j++) {
      vec2 offset = (vec2(float(i), float(j)) - 1.5) * uStep;
      sum += texture2D(uTexSampler, vUv + offset).rgb;
    }
  }
  gl_FragColor = vec4(sum / 16.0, 1.0);
}
"""

        // Nine-tap Gaussian folded into five bilinear reads.
        const val BLUR_FRAGMENT = """#version 100
precision highp float;
uniform sampler2D uTexSampler;
uniform vec2 uDir;
varying vec2 vUv;
void main() {
  vec3 c = texture2D(uTexSampler, vUv).rgb * 0.2270270270;
  c += texture2D(uTexSampler, vUv + uDir * 1.3846153846).rgb * 0.3162162162;
  c += texture2D(uTexSampler, vUv - uDir * 1.3846153846).rgb * 0.3162162162;
  c += texture2D(uTexSampler, vUv + uDir * 3.2307692308).rgb * 0.0702702703;
  c += texture2D(uTexSampler, vUv - uDir * 3.2307692308).rgb * 0.0702702703;
  gl_FragColor = vec4(c, 1.0);
}
"""

        const val COPY_FRAGMENT = """#version 100
precision mediump float;
uniform sampler2D uTexSampler;
uniform float uGain;
varying vec2 vUv;
void main() {
  gl_FragColor = vec4(texture2D(uTexSampler, vUv).rgb * uGain, 1.0);
}
"""
    }
}
