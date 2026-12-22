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
     * Apple-style Smart HDR tone curve:
     * - Lifts deep shadows smoothly without crushing blacks
     * - Compresses bright highlights with a natural photographic shoulder
     * - Applies a subtle filmic S-curve around mid-gray
     */
    fun applyToneCurve(v: Float, shadowLift: Float, highlightRolloff: Float, contrast: Float): Float {
        var x = clamp01(v)
        // Shadow lift via smooth quadratic toe boost (peaks around x = 0.15, fades out by 0.65)
        if (shadowLift > 0f) {
            val toe = (1f - x) * (1f - x) * (1f - x)
            x += shadowLift * 0.55f * x.pow(0.55f) * toe
        }
        // Filmic highlight roll-off (soft shoulder compression above 0.60)
        if (highlightRolloff > 0f && x > 0.58f) {
            val t = (x - 0.58f) / 0.42f
            val compressed = t / (1f + highlightRolloff * 1.35f * t)
            x = 0.58f + 0.42f * compressed * (1f + highlightRolloff * 0.30f).coerceAtMost(1.06f)
        }
        // Mild midtone contrast S-curve around 0.5
        val centered = x - 0.5f
        x = 0.5f + centered * contrast
        // Soft clip knee at extremes
        return clamp01(x)
    }

    /**
     * Applies full Photographic Style transform to a single normalized RGB pixel.
     * Mirrors camera_preview.frag so WYSIWYG viewfinder matches saved JPEGs!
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

        // Luminance-mapped tone curve preserves hue ratios better than per-channel curves
        val yMapped = applyToneCurve(yIn, params.shadowLift, params.highlightRolloff, params.contrast)
        val scale = if (yIn > 1e-4f) (yMapped / yIn).coerceIn(0.35f, 2.8f) else 1f
        var r = clamp01(rIn * scale)
        var g = clamp01(gIn * scale)
        var b = clamp01(bIn * scale)

        // Gentle warmth tint (reduced inside skin tones so faces stay natural)
        val warmthEff = params.warmth * (1f - skinW * 0.45f)
        r = clamp01(r + warmthEff * 0.22f * (1f - r * 0.4f))
        g = clamp01(g + warmthEff * 0.05f * (1f - g * 0.4f))
        b = clamp01(b - warmthEff * 0.24f * (1f - b * 0.3f))

        // Smart vibrance boosts low-saturation colors more than already saturated ones / skin
        val maxC = max(r, max(g, b))
        val minC = min(r, min(g, b))
        val curSat = if (maxC > 1e-4f) (maxC - minC) / maxC else 0f
        val vibranceBoost = params.vibrance * (1f - curSat) * (1f - skinW * 0.65f)
        val satFactor = (params.saturation + vibranceBoost).coerceIn(0.7f, 1.45f)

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
