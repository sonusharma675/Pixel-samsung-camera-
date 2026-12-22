package com.lumiere.camera.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.opengl.GLSurfaceView
import android.view.Surface
import com.lumiere.camera.processing.StyleShaderParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Zero-lag OpenGL ES 3.0 camera viewfinder renderer.
 * Runs at display refresh rate (up to 120/165Hz on Motorola Signature 5G Extreme AMOLED)
 * applying the exact Photographic Style tone curve, warmth, vibrance, skin protection,
 * and subtle Portrait Mode edge-bokeh preview in real time!
 */
class CameraPreviewView(
    context: Context,
    private val onSurfaceReady: (Surface) -> Unit,
    private val onFrameHistogramSample: ((IntArray) -> Unit)? = null
) : GLSurfaceView(context) {

    val renderer = CameraShaderRenderer(onSurfaceReady)

    init {
        setEGLContextClientVersion(3)
        setRenderer(renderer)
        renderMode = RENDERMODE_WHEN_DIRTY
        preserveEGLContextOnPause = true
    }

    fun updateStyle(params: StyleShaderParams, skinProtection: Float) {
        renderer.styleParams = params
        renderer.skinProtection = skinProtection
        requestRender()
    }

    fun updatePortraitPreview(enabled: Boolean, fStop: Float, focusX: Float, focusY: Float) {
        renderer.portraitEnabled = enabled
        renderer.portraitFStop = fStop
        renderer.focusX = focusX
        renderer.focusY = focusY
        requestRender()
    }

    fun updateMirror(mirror: Boolean) {
        renderer.mirrorHorizontal = mirror
        requestRender()
    }

    fun releaseSurface() {
        queueEvent { renderer.release() }
    }

    inner class CameraShaderRenderer(
        private val onSurfaceReadyCallback: (Surface) -> Unit
    ) : Renderer, SurfaceTexture.OnFrameAvailableListener {

        @Volatile var styleParams: StyleShaderParams = StyleShaderParams(
            contrast = 1.04f,
            saturation = 1.02f,
            warmth = 0.045f,
            shadowLift = 0.14f,
            highlightRolloff = 0.24f,
            vibrance = 0.10f
        )
        @Volatile var skinProtection: Float = 0.85f
        @Volatile var portraitEnabled: Boolean = false
        @Volatile var portraitFStop: Float = 2.8f
        @Volatile var focusX: Float = 0.5f
        @Volatile var focusY: Float = 0.45f
        @Volatile var mirrorHorizontal: Boolean = false

        private var programId = 0
        private var textureId = 0
        private var surfaceTexture: SurfaceTexture? = null
        private var outputSurface: Surface? = null
        private val frameAvailable = AtomicBoolean(false)
        private val stMatrix = FloatArray(16)
        private var viewWidth = 1
        private var viewHeight = 1
        private var bufferWidth = 1440
        private var bufferHeight = 1080
        private var frameCounter = 0

        // Uniform locations
        private var uTexMatrixLoc = -1
        private var uTextureLoc = -1
        private var uContrastLoc = -1
        private var uSaturationLoc = -1
        private var uWarmthLoc = -1
        private var uShadowLiftLoc = -1
        private var uHighlightRolloffLoc = -1
        private var uVibranceLoc = -1
        private var uSkinProtectionLoc = -1
        private var uPortraitStrengthLoc = -1
        private var uFocusPointLoc = -1
        private var uTexelSizeLoc = -1
        private var uMirrorLoc = -1

        private val quadVertices: FloatBuffer = ByteBuffer
            .allocateDirect(4 * 4 * 4)
            .order(ByteOrder.nativeOrder())
            .asFloatBuffer()
            .apply {
                // x, y, u, v (triangle strip)
                put(
                    floatArrayOf(
                        -1f, -1f, 0f, 0f,
                         1f, -1f, 1f, 0f,
                        -1f,  1f, 0f, 1f,
                         1f,  1f, 1f, 1f
                    )
                )
                position(0)
            }

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            GLES30.glClearColor(0f, 0f, 0f, 1f)
            programId = createProgram(VERTEX_SHADER, FRAGMENT_SHADER)
            uTexMatrixLoc = GLES30.glGetUniformLocation(programId, "uTexMatrix")
            uTextureLoc = GLES30.glGetUniformLocation(programId, "uTexture")
            uContrastLoc = GLES30.glGetUniformLocation(programId, "uContrast")
            uSaturationLoc = GLES30.glGetUniformLocation(programId, "uSaturation")
            uWarmthLoc = GLES30.glGetUniformLocation(programId, "uWarmth")
            uShadowLiftLoc = GLES30.glGetUniformLocation(programId, "uShadowLift")
            uHighlightRolloffLoc = GLES30.glGetUniformLocation(programId, "uHighlightRolloff")
            uVibranceLoc = GLES30.glGetUniformLocation(programId, "uVibrance")
            uSkinProtectionLoc = GLES30.glGetUniformLocation(programId, "uSkinProtection")
            uPortraitStrengthLoc = GLES30.glGetUniformLocation(programId, "uPortraitStrength")
            uFocusPointLoc = GLES30.glGetUniformLocation(programId, "uFocusPoint")
            uTexelSizeLoc = GLES30.glGetUniformLocation(programId, "uTexelSize")
            uMirrorLoc = GLES30.glGetUniformLocation(programId, "uMirror")

            val texIds = IntArray(1)
            GLES30.glGenTextures(1, texIds, 0)
            textureId = texIds[0]
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            surfaceTexture?.release()
            outputSurface?.release()

            val st = SurfaceTexture(textureId).apply {
                setDefaultBufferSize(bufferWidth, bufferHeight)
                setOnFrameAvailableListener(this@CameraShaderRenderer)
            }
            surfaceTexture = st
            val surface = Surface(st)
            outputSurface = surface
            post { onSurfaceReadyCallback(surface) }
        }

        fun setBufferSize(width: Int, height: Int) {
            bufferWidth = width
            bufferHeight = height
            surfaceTexture?.setDefaultBufferSize(width, height)
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            viewWidth = width.coerceAtLeast(1)
            viewHeight = height.coerceAtLeast(1)
            GLES30.glViewport(0, 0, viewWidth, viewHeight)
        }

        override fun onFrameAvailable(st: SurfaceTexture?) {
            frameAvailable.set(true)
            requestRender()
        }

        override fun onDrawFrame(gl: GL10?) {
            val st = surfaceTexture ?: return
            if (frameAvailable.compareAndSet(true, false)) {
                runCatching { st.updateTexImage() }
                st.getTransformMatrix(stMatrix)
            }

            GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
            GLES30.glUseProgram(programId)

            GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
            GLES30.glUniform1i(uTextureLoc, 0)
            GLES30.glUniformMatrix4fv(uTexMatrixLoc, 1, false, stMatrix, 0)

            val p = styleParams
            GLES30.glUniform1f(uContrastLoc, p.contrast)
            GLES30.glUniform1f(uSaturationLoc, p.saturation)
            GLES30.glUniform1f(uWarmthLoc, p.warmth)
            GLES30.glUniform1f(uShadowLiftLoc, p.shadowLift)
            GLES30.glUniform1f(uHighlightRolloffLoc, p.highlightRolloff)
            GLES30.glUniform1f(uVibranceLoc, p.vibrance)
            GLES30.glUniform1f(uSkinProtectionLoc, skinProtection)
            val pStrength = if (portraitEnabled) ((16f - portraitFStop.coerceIn(1.4f, 16f)) / 14.6f).coerceIn(0f, 1f) else 0f
            GLES30.glUniform1f(uPortraitStrengthLoc, pStrength)
            GLES30.glUniform2f(uFocusPointLoc, focusX, 1f - focusY)
            GLES30.glUniform2f(uTexelSizeLoc, 1f / viewWidth.toFloat(), 1f / viewHeight.toFloat())
            GLES30.glUniform1f(uMirrorLoc, if (mirrorHorizontal) 1f else 0f)

            quadVertices.position(0)
            GLES30.glEnableVertexAttribArray(0)
            GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadVertices)
            quadVertices.position(2)
            GLES30.glEnableVertexAttribArray(1)
            GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadVertices)

            GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
            GLES30.glDisableVertexAttribArray(0)
            GLES30.glDisableVertexAttribArray(1)

            // Periodically sample low-res luminance for Pro live histogram without stalling GPU
            frameCounter++
            if (onFrameHistogramSample != null && frameCounter % 12 == 0) {
                sampleHistogram()
            }
        }

        private fun sampleHistogram() {
            val sampleW = 32
            val sampleH = 24
            val buf = ByteBuffer.allocateDirect(sampleW * sampleH * 4).order(ByteOrder.nativeOrder())
            GLES30.glReadPixels(
                (viewWidth - sampleW) / 2,
                (viewHeight - sampleH) / 2,
                sampleW,
                sampleH,
                GLES30.GL_RGBA,
                GLES30.GL_UNSIGNED_BYTE,
                buf
            )
            val bins = IntArray(48)
            var i = 0
            val total = sampleW * sampleH * 4
            while (i + 2 < total) {
                val r = buf.get(i).toInt() and 0xFF
                val g = buf.get(i + 1).toInt() and 0xFF
                val b = buf.get(i + 2).toInt() and 0xFF
                val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b)
                val bin = ((lum / 256f) * 48f).toInt().coerceIn(0, 47)
                bins[bin]++
                i += 4
            }
            onFrameHistogramSample?.invoke(bins)
        }

        fun release() {
            outputSurface?.release()
            outputSurface = null
            surfaceTexture?.release()
            surfaceTexture = null
            if (textureId != 0) {
                GLES30.glDeleteTextures(1, intArrayOf(textureId), 0)
                textureId = 0
            }
            if (programId != 0) {
                GLES30.glDeleteProgram(programId)
                programId = 0
            }
        }

        private fun createProgram(vsCode: String, fsCode: String): Int {
            val vs = compileShader(GLES30.GL_VERTEX_SHADER, vsCode)
            val fs = compileShader(GLES30.GL_FRAGMENT_SHADER, fsCode)
            val program = GLES30.glCreateProgram()
            GLES30.glAttachShader(program, vs)
            GLES30.glAttachShader(program, fs)
            GLES30.glLinkProgram(program)
            GLES30.glDeleteShader(vs)
            GLES30.glDeleteShader(fs)
            return program
        }

        private fun compileShader(type: Int, code: String): Int {
            val shader = GLES30.glCreateShader(type)
            GLES30.glShaderSource(shader, code)
            GLES30.glCompileShader(shader)
            return shader
        }
    }

    companion object {
        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec4 aPosition;
layout(location = 1) in vec2 aTexCoord;
uniform mat4 uTexMatrix;
uniform float uMirror;
out vec2 vTexCoord;
out vec2 vScreenUv;
void main() {
    gl_Position = aPosition;
    vec2 uv = aTexCoord;
    if (uMirror > 0.5) {
        uv.x = 1.0 - uv.x;
    }
    vScreenUv = aTexCoord;
    vTexCoord = (uTexMatrix * vec4(uv, 0.0, 1.0)).xy;
}
"""

        private const val FRAGMENT_SHADER = """#version 300 es
#extension GL_OES_EGL_image_external_essl3 : require
precision mediump float;
in vec2 vTexCoord;
in vec2 vScreenUv;
uniform samplerExternalOES uTexture;
uniform float uContrast;
uniform float uSaturation;
uniform float uWarmth;
uniform float uShadowLift;
uniform float uHighlightRolloff;
uniform float uVibrance;
uniform float uSkinProtection;
uniform float uPortraitStrength;
uniform vec2 uFocusPoint;
uniform vec2 uTexelSize;
out vec4 fragColor;

float calcLuma(vec3 c) {
    return dot(c, vec3(0.2126, 0.7152, 0.0722));
}

float calcSkinWeight(vec3 c) {
    if (c.r <= c.g || c.g <= c.b) return 0.0;
    float y = calcLuma(c);
    if (y < 0.12 || y > 0.94) return 0.0;
    float cb = -0.168736 * c.r - 0.331264 * c.g + 0.5 * c.b;
    float cr = 0.5 * c.r - 0.418688 * c.g - 0.081312 * c.b;
    float dCb = (cb + 0.08) / 0.09;
    float dCr = (cr - 0.12) / 0.11;
    float distSq = dCb * dCb + dCr * dCr;
    return distSq >= 3.0 ? 0.0 : exp(-distSq * 0.9);
}

float applyToneCurve(float v) {
    float x = clamp(v, 0.0, 1.0);
    if (uShadowLift > 0.0) {
        float toe = pow(1.0 - x, 3.0);
        x += uShadowLift * 0.55 * pow(max(x, 0.0001), 0.55) * toe;
    }
    if (uHighlightRolloff > 0.0 && x > 0.58) {
        float t = (x - 0.58) / 0.42;
        float compressed = t / (1.0 + uHighlightRolloff * 1.35 * t);
        x = 0.58 + 0.42 * compressed * min(1.06, 1.0 + uHighlightRolloff * 0.30);
    }
    x = 0.5 + (x - 0.5) * uContrast;
    return clamp(x, 0.0, 1.0);
}

void main() {
    vec3 col = texture(uTexture, vTexCoord).rgb;

    // Live Portrait optical edge bokeh preview
    if (uPortraitStrength > 0.05) {
        float dist = length((vScreenUv - uFocusPoint) * vec2(1.0, 1.15));
        float blurMask = smoothstep(0.24, 0.58, dist) * uPortraitStrength;
        if (blurMask > 0.01) {
            vec2 off = uTexelSize * (5.5 * blurMask);
            vec3 acc = col * 0.20;
            acc += texture(uTexture, vTexCoord + vec2(off.x, 0.0)).rgb * 0.12;
            acc += texture(uTexture, vTexCoord - vec2(off.x, 0.0)).rgb * 0.12;
            acc += texture(uTexture, vTexCoord + vec2(0.0, off.y)).rgb * 0.12;
            acc += texture(uTexture, vTexCoord - vec2(0.0, off.y)).rgb * 0.12;
            acc += texture(uTexture, vTexCoord + off * 0.72).rgb * 0.08;
            acc += texture(uTexture, vTexCoord - off * 0.72).rgb * 0.08;
            acc += texture(uTexture, vTexCoord + vec2(off.x, -off.y) * 0.72).rgb * 0.08;
            acc += texture(uTexture, vTexCoord + vec2(-off.x, off.y) * 0.72).rgb * 0.08;
            col = mix(col, acc, blurMask * 0.92);
        }
    }

    float skinW = calcSkinWeight(col) * uSkinProtection;
    float yIn = calcLuma(col);
    float yMapped = applyToneCurve(yIn);
    float scale = yIn > 0.0001 ? clamp(yMapped / yIn, 0.35, 2.8) : 1.0;
    vec3 mapped = clamp(col * scale, 0.0, 1.0);

    float warmthEff = uWarmth * (1.0 - skinW * 0.45);
    mapped.r = clamp(mapped.r + warmthEff * 0.22 * (1.0 - mapped.r * 0.4), 0.0, 1.0);
    mapped.g = clamp(mapped.g + warmthEff * 0.05 * (1.0 - mapped.g * 0.4), 0.0, 1.0);
    mapped.b = clamp(mapped.b - warmthEff * 0.24 * (1.0 - mapped.b * 0.3), 0.0, 1.0);

    float maxC = max(mapped.r, max(mapped.g, mapped.b));
    float minC = min(mapped.r, min(mapped.g, mapped.b));
    float curSat = maxC > 0.0001 ? (maxC - minC) / maxC : 0.0;
    float vibBoost = uVibrance * (1.0 - curSat) * (1.0 - skinW * 0.65);
    float satFactor = clamp(uSaturation + vibBoost, 0.7, 1.45);

    float yOut = calcLuma(mapped);
    mapped = clamp(mix(vec3(yOut), mapped, satFactor), 0.0, 1.0);

    fragColor = vec4(mapped, 1.0);
}
"""
    }
}
