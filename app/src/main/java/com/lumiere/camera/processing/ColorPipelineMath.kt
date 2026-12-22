package com.lumiere.camera.processing

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Pure-Kotlin color science math shared by unit tests, computational Smart HDR/Night fusion,
 * and mirrored in the OpenGL ES 3.0 viewfinder fragment shader.
 */
object ColorPipelineMath {

    fun clamp01(v: Float): Float = when {
        v < 0f -> 0f
        v > 1f -> 1f
        else -> v
    }

    /** Perceived Rec.709 luminance. */
    fun luma(r: Float, g: Float, b: Float): Float =
        0.2126f * r + 0.7152f * g + 0.0722f * b

    /**
     * Soft skin-tone protection factor in [0, 1].
     * Prevents warm/vibrant Photographic Styles from turning portraits orange or over-saturated.
     */
    fun skinToneWeight(r: Float, g: Float, b: Float): Float {
        if (r <= g || g <= b) return 0f
        val y = luma(r, g, b)
        if (y < 0.12f || y > 0.94f) return 0f
        val cb = -0.168736f * r - 0.331264f * g + 0.5f * b
        val cr = 0.5f * r - 0.418688f * g - 0.081312f * b
        // Typical skin ellipse centered around (Cb=-0.08, Cr=+0.12) in normalized [-0.5, 0.5]
        val dCb = (cb + 0.08f) / 0.09f
        val dCr = (cr - 0.12f) / 0.11f
        val distSq = dCb * dCb + dCr * dCr
        return if (distSq >= 3.0f) 0f else exp(-distSq * 0.9f)
    }

    /**
     * Crisp iPhone-style Smart HDR tone curve:
     * - Anchors pure black (0.0) and pure white (1.0) so photos never look hazy or washed out
     * - Gently opens deep shadows without lifting the black floor into gray
     * - Rolls off highlights smoothly with a natural photographic shoulder
     */
    fun applyToneCurve(v: Float, shadowLift: Float, highlightRolloff: Float, contrast: Float): Float {
        var x = clamp01(v)
        // Shadow lift only lifts real detail (fades smoothly to 0 at black point x=0)
        if (shadowLift > 0f && x > 0.01f && x < 0.55f) {
            val toe = (1f - x / 0.55f)
            x += shadowLift * 0.34f * x * toe * toe
        }
        // Filmic highlight roll-off (smooth shoulder compression above 0.65)
        if (highlightRolloff > 0f && x > 0.65f) {
            val t = (x - 0.65f) / 0.35f
            val compressed = t / (1f + highlightRolloff * 0.95f * t)
            x = 0.65f + 0.35f * compressed
        }
        // Subtle S-curve contrast around mid-gray (preserves black & white anchors cleanly)
        val c = contrast.coerceIn(0.85f, 1.38f)
        val centered = x - 0.5f
        val sCurve = x + centered * (c - 1f) * (1f - 4f * centered * centered).coerceAtLeast(0f)
        return clamp01(sCurve)
    }

    /**
     * Applies full Photographic Style transform to a single normalized RGB pixel.
     * Mirrors CameraPreviewView GLSL shader so viewfinder matches saved JPEGs WYSIWYG.
     */
    fun transformPixel(
        rIn: Float,
        gIn: Float,
        bIn: Float,
        params: StyleShaderParams,
        skinProtection: Float = 0.85f
    ): Triple<Float, Float, Float> {
        val skinW = skinToneWeight(rIn, gIn, bIn) * skinProtection
        val yIn = luma(rIn, gIn, bIn)

        // Luminance-mapped tone curve preserves true hue ratios
        val yMapped = applyToneCurve(yIn, params.shadowLift, params.highlightRolloff, params.contrast)
        val scale = if (yIn > 1e-4f) (yMapped / yIn).coerceIn(0.50f, 2.0f) else 1f
        var r = clamp01(rIn * scale)
        var g = clamp01(gIn * scale)
        var b = clamp01(bIn * scale)

        // Midtone-bell warmth tint: keeps pure shadows neutral and white skies clean
        val midMask = (4f * yMapped * (1f - yMapped)).coerceIn(0f, 1f)
        val warmthEff = params.warmth * midMask * (1f - skinW * 0.50f)
        r = clamp01(r + warmthEff * 0.16f)
        g = clamp01(g + warmthEff * 0.03f)
        b = clamp01(b - warmthEff * 0.18f)

        // Smart vibrance boosts muted tones without oversaturating skin
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val curSat = if (maxC > 1e-4f) (maxC - minC) / maxC else 0f
        val vibranceBoost = params.vibrance * (1f - curSat) * (1f - skinW * 0.65f)
        val satFactor = (params.saturation + vibranceBoost).coerceIn(0.75f, 1.38f)

        val yOut = luma(r, g, b)
        r = clamp01(yOut + (r - yOut) * satFactor)
        g = clamp01(yOut + (g - yOut) * satFactor)
        b = clamp01(yOut + (b - yOut) * satFactor)

        return Triple(r, g, b)
    }

    /**
     * Mertens-inspired well-exposedness weight used in multi-frame Smart HDR exposure fusion.
     * Prefers mid-exposed pixels around 0.52 and suppresses clipped white / crushed black frames.
     */
    fun exposureWeight(luma01: Float, sigma: Float = 0.22f): Float {
        val diff = luma01 - 0.52f
        return exp(-(diff * diff) / (2f * sigma * sigma)).coerceAtLeast(0.01f)
    }

    /** Format exposure time in nanoseconds as crisp camera shorthand (e.g., "1/120", "1/4", "2\""). */
    fun formatShutterSpeed(ns: Long): String {
        if (ns <= 0L) return "AUTO"
        val sec = ns / 1_000_000_000.0
        return if (sec >= 0.5) {
            if (abs(sec - sec.toInt()) < 0.05) "${sec.toInt()}\"" else "${"%.1f".format(sec)}\""
        } else {
            val denom = (1.0 / sec).toInt().coerceAtLeast(1)
            "1/$denom"
        }
    }

    /** Format exposure compensation step to EV string (e.g. "+0.7", "-1.3", "0.0"). */
    fun formatEv(ev: Float): String = when {
        abs(ev) < 0.05f -> "0.0"
        ev > 0f -> "+${"%.1f".format(ev)}"
        else -> "%.1f".format(ev)
    }

    /**
     * Compute adaptive Night Mode frame count from estimated scene luminance [0..255]
     * or measured ISO. Higher darkness = more frames stacked for cleaner noise floor.
     */
    fun recommendedNightFrames(avgLuma255: Float, baseMaxFrames: Int = 7): Int = when {
        avgLuma255 < 28f -> baseMaxFrames.coerceIn(5, 9)
        avgLuma255 < 55f -> (baseMaxFrames - 1).coerceIn(4, 7)
        avgLuma255 < 95f -> 4
        else -> 3
    }
}
