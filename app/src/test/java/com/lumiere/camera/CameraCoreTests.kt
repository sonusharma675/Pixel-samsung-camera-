package com.lumiere.camera

import com.lumiere.camera.camera.device.DeviceProfile
import com.lumiere.camera.camera.device.LensRole
import com.lumiere.camera.processing.ColorPipelineMath
import com.lumiere.camera.processing.PhotographicStyleConfig
import com.lumiere.camera.processing.PhotographicStylePreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraCoreTests {

    @Test
    fun deviceProfileDetectsMotorolaSignature5G() {
        val profile = DeviceProfile.detect(
            manufacturer = "motorola",
            brand = "motorola",
            model = "motorola signature",
            device = "signature"
        )
        assertEquals(DeviceProfile.MOTOROLA_SIGNATURE_5G, profile)
        assertEquals(LensRole.TELE_3X, profile.defaultPortraitRole)
        assertEquals(7, profile.defaultNightFrames)
        assertTrue(profile.preferHevc10Bit)
    }

    @Test
    fun deviceProfileDetectsPixelSamsungAndGeneric() {
        assertEquals(
            DeviceProfile.GOOGLE_PIXEL,
            DeviceProfile.detect(manufacturer = "Google", brand = "google", model = "Pixel 9 Pro", device = "caiman")
        )
        assertEquals(
            DeviceProfile.SAMSUNG_GALAXY,
            DeviceProfile.detect(manufacturer = "samsung", brand = "samsung", model = "SM-S938B", device = "pa3q")
        )
        assertEquals(
            DeviceProfile.GENERIC,
            DeviceProfile.detect(manufacturer = "Acme", brand = "acme", model = "Phone X", device = "x1")
        )
    }

    @Test
    fun smartHdrToneCurveLiftsShadowsAndRollsOffHighlights() {
        val blackOut = ColorPipelineMath.applyToneCurve(0.0f, shadowLift = 0.22f, highlightRolloff = 0.24f, contrast = 1.08f)
        assertEquals("Pure black must stay anchored cleanly at 0", 0.0f, blackOut, 0.002f)

        val shadowIn = 0.14f
        val shadowOut = ColorPipelineMath.applyToneCurve(shadowIn, shadowLift = 0.22f, highlightRolloff = 0.24f, contrast = 1.0f)
        assertTrue("Expected gentle shadow lift ($shadowOut > $shadowIn)", shadowOut > shadowIn)

        val hiIn = 0.90f
        val hiOut = ColorPipelineMath.applyToneCurve(hiIn, shadowLift = 0.08f, highlightRolloff = 0.30f, contrast = 1.0f)
        assertTrue("Expected soft highlight roll-off ($hiOut < $hiIn)", hiOut < hiIn)
    }

    @Test
    fun skinToneProtectionWeightsHumanSkinOverBlueSky() {
        val skinWeight = ColorPipelineMath.skinToneWeight(0.78f, 0.56f, 0.44f)
        val skyWeight = ColorPipelineMath.skinToneWeight(0.24f, 0.52f, 0.88f)
        assertTrue("Skin tone should receive meaningful protection ($skinWeight)", skinWeight > 0.35f)
        assertEquals(0f, skyWeight, 0.001f)
    }

    @Test
    fun photographicStyleTransformStaysNormalized() {
        val cfg = PhotographicStyleConfig(preset = PhotographicStylePreset.WARM, tone = 45, warmth = 65)
        val params = cfg.resolvedParams(deviceWarmthBias = 0.015f, deviceShadowLift = 0.05f, deviceHighlightRolloff = 0.18f)
        assertTrue(cfg.isCustomized)
        val (r, g, b) = ColorPipelineMath.transformPixel(0.55f, 0.48f, 0.42f, params, skinProtection = 0.88f)
        assertTrue(r in 0f..1f && g in 0f..1f && b in 0f..1f)
        assertTrue("Warm style should preserve R >= B on warm-neutral tones", r >= b)
        assertFalse(PhotographicStyleConfig().isCustomized)
    }

    @Test
    fun exposureWeightFavorsWellExposedMidtones() {
        val mid = ColorPipelineMath.exposureWeight(0.52f)
        val dark = ColorPipelineMath.exposureWeight(0.05f)
        val bright = ColorPipelineMath.exposureWeight(0.99f)
        assertTrue(mid > dark && mid > bright)
    }

    @Test
    fun nightModeFrameCountScalesWithDarkness() {
        val veryDark = ColorPipelineMath.recommendedNightFrames(12f, 7)
        val dim = ColorPipelineMath.recommendedNightFrames(45f, 7)
        val bright = ColorPipelineMath.recommendedNightFrames(140f, 7)
        assertEquals(7, veryDark)
        assertEquals(6, dim)
        assertEquals(3, bright)
    }

    @Test
    fun shutterAndEvFormattingAreCrisp() {
        assertEquals("1/120", ColorPipelineMath.formatShutterSpeed(1_000_000_000L / 120L))
        assertEquals("1\"", ColorPipelineMath.formatShutterSpeed(1_000_000_000L))
        assertEquals("AUTO", ColorPipelineMath.formatShutterSpeed(0L))
        assertEquals("0.0", ColorPipelineMath.formatEv(0f))
        assertEquals("+0.7", ColorPipelineMath.formatEv(0.7f))
        assertEquals("-1.3", ColorPipelineMath.formatEv(-1.3f))
    }

    @Test
    fun aspectRatioPortraitValuesAndDefaultsAreExact() {
        assertEquals(0.75f, com.lumiere.camera.camera.device.AspectRatioOption.RATIO_4_3.portraitAspectRatio(), 0.001f)
        assertEquals(9f / 16f, com.lumiere.camera.camera.device.AspectRatioOption.RATIO_16_9.portraitAspectRatio(), 0.001f)
        assertEquals(1.0f, com.lumiere.camera.camera.device.AspectRatioOption.RATIO_1_1.portraitAspectRatio(), 0.001f)
        val defaults = com.lumiere.camera.camera.device.CameraSettings()
        assertEquals(com.lumiere.camera.camera.device.HdrModeOption.AUTO_ISP, defaults.hdrMode)
        assertTrue(defaults.mirrorFrontCamera)
    }
}
