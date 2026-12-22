package com.lumiere.camera.gl

import android.content.Context
import android.graphics.SurfaceTexture
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES11Ext
import android.opengl.GLES30
import android.os.Handler
import android.os.HandlerThread
import android.view.Surface
import android.view.TextureView
import com.lumiere.camera.processing.StyleShaderParams
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Hardware-composited TextureView + EGL14 OpenGL ES 3.0 camera viewfinder.
 * Unlike GLSurfaceView, TextureView strictly obeys Compose size, clip, rounded corners,
 * and aspect ratio transitions (4:3, 16:9, 1:1) with zero SurfaceFlinger bleed-through.
 */
class CameraPreviewView(
    context: Context,
    private val onSurfaceReady: (Surface) -> Unit,
    private val onFrameHistogramSample: ((IntArray) -> Unit)? = null
) : TextureView(context), TextureView.SurfaceTextureListener {

    @Volatile var styleParams: StyleShaderParams = StyleShaderParams(
        contrast = 1.05f,
        saturation = 1.03f,
        warmth = 0.01f,
        shadowLift = 0.03f,
        highlightRolloff = 0.14f,
        vibrance = 0.10f
    )
    @Volatile var skinProtection: Float = 0.88f
    @Volatile var portraitEnabled: Boolean = false
    @Volatile var portraitFStop: Float = 2.8f
    @Volatile var focusX: Float = 0.5f
    @Volatile var focusY: Float = 0.42f
    @Volatile var mirrorHorizontal: Boolean = false
    @Volatile private var streamPortraitAspect: Float = 3f / 4f
    @Volatile private var bufferWidth: Int = 1440
    @Volatile private var bufferHeight: Int = 1080

    private var renderThread: HandlerThread? = null
    private var renderHandler: Handler? = null
    private var eglDisplay: EGLDisplay = EGL14.EGL_NO_DISPLAY
    private var eglContext: EGLContext = EGL14.EGL_NO_CONTEXT
    private var eglSurface: EGLSurface = EGL14.EGL_NO_SURFACE

    private var programId = 0
    private var cameraTextureId = 0
    private var cameraSurfaceTexture: SurfaceTexture? = null
    private var cameraOutputSurface: Surface? = null
    private var viewWidth = 1
    private var viewHeight = 1
    private var frameCounter = 0
    private val frameDirty = AtomicBoolean(false)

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
    private var uScaleLoc = -1

    private val stMatrix = FloatArray(16)
    private val quadVertices: FloatBuffer = ByteBuffer
        .allocateDirect(4 * 4 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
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

    init {
        surfaceTextureListener = this
        isOpaque = true
    }

    fun updateStyle(params: StyleShaderParams, skinProtection: Float) {
        styleParams = params
        this.skinProtection = skinProtection
        scheduleRender()
    }

    fun updatePortraitPreview(enabled: Boolean, fStop: Float, focusX: Float, focusY: Float) {
        portraitEnabled = enabled
        portraitFStop = fStop
        this.focusX = focusX
        this.focusY = focusY
        scheduleRender()
    }

    fun updateMirror(mirror: Boolean) {
        mirrorHorizontal = mirror
        scheduleRender()
    }

    fun updateStreamAspect(widthPortrait: Int, heightPortrait: Int) {
        if (widthPortrait > 0 && heightPortrait > 0) {
            streamPortraitAspect = (widthPortrait.toFloat() / heightPortrait.toFloat()).coerceIn(0.45f, 1.8f)
            bufferWidth = heightPortrait
            bufferHeight = widthPortrait
            renderHandler?.post {
                runCatching { cameraSurfaceTexture?.setDefaultBufferSize(bufferWidth, bufferHeight) }
                drawFrame()
            }
        }
    }

    fun releaseSurface() {
        val h = renderHandler
        if (h != null) {
            h.post { tearDownGl() }
        } else {
            tearDownGl()
        }
        renderThread?.quitSafely()
        renderThread = null
        renderHandler = null
    }

    override fun onSurfaceTextureAvailable(surface: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        startGlThread(surface)
    }

    override fun onSurfaceTextureSizeChanged(surface: SurfaceTexture, width: Int, height: Int) {
        viewWidth = width.coerceAtLeast(1)
        viewHeight = height.coerceAtLeast(1)
        scheduleRender()
    }

    override fun onSurfaceTextureDestroyed(surface: SurfaceTexture): Boolean {
        releaseSurface()
        return true
    }

    override fun onSurfaceTextureUpdated(surface: SurfaceTexture) = Unit

    private fun startGlThread(outputTexture: SurfaceTexture) {
        releaseSurface()
        val thread = HandlerThread("LumiereGlPreview").apply { start() }
        val handler = Handler(thread.looper)
        renderThread = thread
        renderHandler = handler

        handler.post {
            if (!initEgl(outputTexture)) return@post
            initShaders()

            val texIds = IntArray(1)
            GLES30.glGenTextures(1, texIds, 0)
            cameraTextureId = texIds[0]
            GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE)
            GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE)

            val st = SurfaceTexture(cameraTextureId).apply {
                setDefaultBufferSize(bufferWidth, bufferHeight)
                setOnFrameAvailableListener({
                    frameDirty.set(true)
                    renderHandler?.post { drawFrame() }
                }, handler)
            }
            cameraSurfaceTexture = st
            val camSurface = Surface(st)
            cameraOutputSurface = camSurface
            post { onSurfaceReady(camSurface) }
        }
    }

    private fun scheduleRender() {
        renderHandler?.post { drawFrame() }
    }

    private fun initEgl(windowTexture: SurfaceTexture): Boolean {
        eglDisplay = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        if (eglDisplay == EGL14.EGL_NO_DISPLAY) return false
        val version = IntArray(2)
        if (!EGL14.eglInitialize(eglDisplay, version, 0, version, 1)) return false

        val attribs = intArrayOf(
            EGL14.EGL_RED_SIZE, 8,
            EGL14.EGL_GREEN_SIZE, 8,
            EGL14.EGL_BLUE_SIZE, 8,
            EGL14.EGL_ALPHA_SIZE, 8,
            EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT or 0x40, // ES3
            EGL14.EGL_NONE
        )
        val configs = arrayOfNulls<EGLConfig>(1)
        val numConfigs = IntArray(1)
        if (!EGL14.eglChooseConfig(eglDisplay, attribs, 0, configs, 0, 1, numConfigs, 0) || configs[0] == null) {
            return false
        }
        val config = configs[0]!!
        val ctxAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 3, EGL14.EGL_NONE)
        eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, ctxAttribs, 0)
        if (eglContext == EGL14.EGL_NO_CONTEXT) {
            // Fallback to ES2 context flag if needed
            val fallbackAttribs = intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE)
            eglContext = EGL14.eglCreateContext(eglDisplay, config, EGL14.EGL_NO_CONTEXT, fallbackAttribs, 0)
        }
        val surfAttribs = intArrayOf(EGL14.EGL_NONE)
        eglSurface = EGL14.eglCreateWindowSurface(eglDisplay, config, windowTexture, surfAttribs, 0)
        if (eglSurface == EGL14.EGL_NO_SURFACE) return false
        return EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)
    }

    private fun initShaders() {
        GLES30.glDisable(GLES30.GL_CULL_FACE)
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
        uScaleLoc = GLES30.glGetUniformLocation(programId, "uScale")
    }

    private fun drawFrame() {
        if (eglDisplay == EGL14.EGL_NO_DISPLAY || eglSurface == EGL14.EGL_NO_SURFACE) return
        val st = cameraSurfaceTexture ?: return
        if (!EGL14.eglMakeCurrent(eglDisplay, eglSurface, eglSurface, eglContext)) return

        if (frameDirty.compareAndSet(true, false)) {
            runCatching { st.updateTexImage() }
            st.getTransformMatrix(stMatrix)
        }

        GLES30.glViewport(0, 0, viewWidth, viewHeight)
        GLES30.glClearColor(0f, 0f, 0f, 1f)
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT)
        GLES30.glUseProgram(programId)

        GLES30.glActiveTexture(GLES30.GL_TEXTURE0)
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, cameraTextureId)
        GLES30.glUniform1i(uTextureLoc, 0)
        GLES30.glUniformMatrix4fv(uTexMatrixLoc, 1, false, stMatrix, 0)

        // Exact aspect center-crop inside TextureView so 4:3, 16:9, and 1:1 never stretch
        val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
        val scaleX: Float
        val scaleY: Float
        if (streamPortraitAspect > viewAspect) {
            scaleX = streamPortraitAspect / viewAspect
            scaleY = 1f
        } else {
            scaleX = 1f
            scaleY = viewAspect / streamPortraitAspect
        }
        GLES30.glUniform2f(uScaleLoc, scaleX, scaleY)
        GLES30.glUniform1f(uMirrorLoc, if (mirrorHorizontal) 1f else 0f)

        val p = styleParams
        GLES30.glUniform1f(uContrastLoc, p.contrast)
        GLES30.glUniform1f(uSaturationLoc, p.saturation)
        GLES30.glUniform1f(uWarmthLoc, p.warmth)
        GLES30.glUniform1f(uShadowLiftLoc, p.shadowLift)
        GLES30.glUniform1f(uHighlightRolloffLoc, p.highlightRolloff)
        GLES30.glUniform1f(uVibranceLoc, p.vibrance)
        GLES30.glUniform1f(uSkinProtectionLoc, skinProtection)
        val pStrength = if (portraitEnabled) {
            ((16f - portraitFStop.coerceIn(1.4f, 16f)) / 14.6f).coerceIn(0f, 1f)
        } else 0f
        GLES30.glUniform1f(uPortraitStrengthLoc, pStrength)
        GLES30.glUniform2f(uFocusPointLoc, focusX, 1f - focusY)
        GLES30.glUniform2f(uTexelSizeLoc, 1f / viewWidth.toFloat(), 1f / viewHeight.toFloat())

        quadVertices.position(0)
        GLES30.glEnableVertexAttribArray(0)
        GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 16, quadVertices)
        quadVertices.position(2)
        GLES30.glEnableVertexAttribArray(1)
        GLES30.glVertexAttribPointer(1, 2, GLES30.GL_FLOAT, false, 16, quadVertices)

        GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4)
        GLES30.glDisableVertexAttribArray(0)
        GLES30.glDisableVertexAttribArray(1)

        frameCounter++
        if (onFrameHistogramSample != null && frameCounter % 15 == 0) {
            sampleHistogram()
        }

        EGL14.eglSwapBuffers(eglDisplay, eglSurface)
    }

    private fun sampleHistogram() {
        val sampleW = 32
        val sampleH = 24
        val buf = ByteBuffer.allocateDirect(sampleW * sampleH * 4).order(ByteOrder.nativeOrder())
        GLES30.glReadPixels(
            ((viewWidth - sampleW) / 2).coerceAtLeast(0),
            ((viewHeight - sampleH) / 2).coerceAtLeast(0),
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

    private fun tearDownGl() {
        cameraOutputSurface?.release()
        cameraOutputSurface = null
        cameraSurfaceTexture?.release()
        cameraSurfaceTexture = null
        if (cameraTextureId != 0) {
            GLES30.glDeleteTextures(1, intArrayOf(cameraTextureId), 0)
            cameraTextureId = 0
        }
        if (programId != 0) {
            GLES30.glDeleteProgram(programId)
            programId = 0
        }
        if (eglDisplay != EGL14.EGL_NO_DISPLAY) {
            EGL14.eglMakeCurrent(eglDisplay, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
            if (eglSurface != EGL14.EGL_NO_SURFACE) {
                EGL14.eglDestroySurface(eglDisplay, eglSurface)
                eglSurface = EGL14.EGL_NO_SURFACE
            }
            if (eglContext != EGL14.EGL_NO_CONTEXT) {
                EGL14.eglDestroyContext(eglDisplay, eglContext)
                eglContext = EGL14.EGL_NO_CONTEXT
            }
            EGL14.eglTerminate(eglDisplay)
            eglDisplay = EGL14.EGL_NO_DISPLAY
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

    companion object {
        private const val VERTEX_SHADER = """#version 300 es
layout(location = 0) in vec4 aPosition;
layout(location = 1) in vec2 aTexCoord;
uniform mat4 uTexMatrix;
uniform float uMirror;
uniform vec2 uScale;
out vec2 vTexCoord;
out vec2 vScreenUv;
void main() {
    float x = aPosition.x * uScale.x;
    if (uMirror > 0.5) {
        x = -x;
    }
    gl_Position = vec4(x, aPosition.y * uScale.y, aPosition.z, 1.0);
    vScreenUv = aTexCoord;
    vTexCoord = (uTexMatrix * vec4(aTexCoord, 0.0, 1.0)).xy;
}
"""

        // Includes crisp 12-tap creamy live Portrait Bokeh preview around focus subject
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
    if (uShadowLift > 0.0 && x > 0.01 && x < 0.55) {
        float toe = 1.0 - x / 0.55;
        x += uShadowLift * 0.34 * x * toe * toe;
    }
    if (uHighlightRolloff > 0.0 && x > 0.65) {
        float t = (x - 0.65) / 0.35;
        float compressed = t / (1.0 + uHighlightRolloff * 0.95 * t);
        x = 0.65 + 0.35 * compressed;
    }
    float c = clamp(uContrast, 0.85, 1.38);
    float centered = x - 0.5;
    float sCurve = x + centered * (c - 1.0) * max(0.0, 1.0 - 4.0 * centered * centered);
    return clamp(sCurve, 0.0, 1.0);
}

void main() {
    vec3 col = texture(uTexture, vTexCoord).rgb;

    if (uPortraitStrength > 0.05) {
        vec2 dp = (vScreenUv - uFocusPoint) * vec2(1.0, 0.85);
        float dist = length(dp);
        float blurMask = smoothstep(0.16, 0.38, dist) * uPortraitStrength;
        if (blurMask > 0.02) {
            vec2 r1 = uTexelSize * (10.0 * blurMask);
            vec2 r2 = uTexelSize * (19.0 * blurMask);
            vec3 acc = col * 0.12;
            acc += texture(uTexture, vTexCoord + vec2( r1.x,  0.0)).rgb * 0.08;
            acc += texture(uTexture, vTexCoord + vec2(-r1.x,  0.0)).rgb * 0.08;
            acc += texture(uTexture, vTexCoord + vec2( 0.0,  r1.y)).rgb * 0.08;
            acc += texture(uTexture, vTexCoord + vec2( 0.0, -r1.y)).rgb * 0.08;
            acc += texture(uTexture, vTexCoord + vec2( r1.x,  r1.y) * 0.72).rgb * 0.07;
            acc += texture(uTexture, vTexCoord + vec2(-r1.x,  r1.y) * 0.72).rgb * 0.07;
            acc += texture(uTexture, vTexCoord + vec2( r1.x, -r1.y) * 0.72).rgb * 0.07;
            acc += texture(uTexture, vTexCoord + vec2(-r1.x, -r1.y) * 0.72).rgb * 0.07;
            acc += texture(uTexture, vTexCoord + vec2( r2.x,  r2.y) * 0.5).rgb * 0.07;
            acc += texture(uTexture, vTexCoord + vec2(-r2.x,  r2.y) * 0.5).rgb * 0.07;
            acc += texture(uTexture, vTexCoord + vec2( r2.x, -r2.y) * 0.5).rgb * 0.07;
            acc += texture(uTexture, vTexCoord + vec2(-r2.x, -r2.y) * 0.5).rgb * 0.07;
            col = mix(col, acc, blurMask);
        }
    }

    float skinW = calcSkinWeight(col) * uSkinProtection;
    float yIn = calcLuma(col);
    float yMapped = applyToneCurve(yIn);
    float scale = yIn > 0.0001 ? clamp(yMapped / yIn, 0.50, 2.0) : 1.0;
    vec3 mapped = clamp(col * scale, 0.0, 1.0);

    float midMask = clamp(4.0 * yMapped * (1.0 - yMapped), 0.0, 1.0);
    float warmthEff = uWarmth * midMask * (1.0 - skinW * 0.50);
    mapped.r = clamp(mapped.r + warmthEff * 0.16, 0.0, 1.0);
    mapped.g = clamp(mapped.g + warmthEff * 0.03, 0.0, 1.0);
    mapped.b = clamp(mapped.b - warmthEff * 0.18, 0.0, 1.0);

    float maxC = max(mapped.r, max(mapped.g, mapped.b));
    float minC = min(mapped.r, min(mapped.g, mapped.b));
    float curSat = maxC > 0.0001 ? (maxC - minC) / maxC : 0.0;
    float vibBoost = uVibrance * (1.0 - curSat) * (1.0 - skinW * 0.65);
    float satFactor = clamp(uSaturation + vibBoost, 0.75, 1.38);

    float yOut = calcLuma(mapped);
    mapped = clamp(mix(vec3(yOut), mapped, satFactor), 0.0, 1.0);

    fragColor = vec4(mapped, 1.0);
}
"""
    }
}
