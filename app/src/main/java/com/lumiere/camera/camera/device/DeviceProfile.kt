package com.lumiere.camera.camera.device

import android.os.Build

enum class CameraMode(val label: String) {
    NIGHT("NIGHT"),
    VIDEO("VIDEO"),
    PHOTO("PHOTO"),
    PORTRAIT("PORTRAIT"),
    PRO("PRO")
}

enum class AspectRatioOption(val label: String, val widthRatio: Int, val heightRatio: Int) {
    RATIO_4_3("4:3", 4, 3),
    RATIO_16_9("16:9", 16, 9),
    RATIO_1_1("1:1", 1, 1);

    fun portraitAspectRatio(): Float = heightRatio.toFloat() / widthRatio.toFloat()
}

enum class FlashMode(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On")
}

enum class TimerOption(val seconds: Int, val label: String) {
    OFF(0, "Off"),
    THREE(3, "3s"),
    TEN(10, "10s")
}

enum class LensRole(val displayZoom: String, val shortLabel: String, val targetZoomRatio: Float) {
    ULTRA_WIDE("0.5", "0.5x", 0.5f),
    WIDE("1x", "1x", 1.0f),
    TWO_X("2", "2x", 2.0f),
    TELE_3X("3", "3x", 3.0f),
    TELE_6X("6", "6x", 6.0f),
    FRONT("1x", "Front", 1.0f)
}

enum class VideoQuality(
    val label: String,
    val badge: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val bitrate: Int
) {
    UHD_8K_30("8K · 30", "8K", 7680, 4320, 30, 80_000_000),
    UHD_4K_120("4K · 120", "4K120", 3840, 2160, 120, 68_000_000),
    UHD_4K_60("4K · 60", "4K60", 3840, 2160, 60, 50_000_000),
    UHD_4K_30("4K · 30", "4K30", 3840, 2160, 30, 36_000_000),
    FHD_1080_120("1080p · 120", "120", 1920, 1080, 120, 32_000_000),
    FHD_1080_60("1080p · 60", "HD60", 1920, 1080, 60, 20_000_000),
    FHD_1080_30("1080p · 30", "HD30", 1920, 1080, 30, 14_000_000)
}

enum class WhiteBalancePreset(val label: String, val kelvin: Int, val rGain: Float, val bGain: Float) {
    AUTO("AUTO", 0, 1.0f, 1.0f),
    DAYLIGHT("5200K", 5200, 1.04f, 0.96f),
    CLOUDY("6500K", 6500, 1.12f, 0.89f),
    SHADE("7500K", 7500, 1.18f, 0.84f),
    TUNGSTEN("3200K", 3200, 0.82f, 1.24f),
    FLUORESCENT("4000K", 4000, 0.91f, 1.12f)
}

data class CameraLensSpec(
    val role: LensRole,
    val cameraId: String,
    val physicalCameraId: String? = null,
    val isFront: Boolean = false,
    val focalLengthMm: Float,
    val equiv35mm: Int,
    val aperture: Float,
    val sensorName: String,
    val megapixels: Int,
    val hasOis: Boolean,
    val hasAutofocus: Boolean,
    val useZoomRatio: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val supportsRaw: Boolean = false,
    val supportsManualSensor: Boolean = false,
    val isoMin: Int = 100,
    val isoMax: Int = 3200,
    val exposureMinNs: Long = 100_000L,
    val exposureMaxNs: Long = 30_000_000_000L,
    val minFocusDistance: Float = 0f,
    val hardwareLevel: String = "LIMITED",
    val supportedVideoQualities: List<VideoQuality> = listOf(VideoQuality.FHD_1080_30),
    val supportsHdr10BitVideo: Boolean = false,
    val maxZoomRatio: Float = 10f
)

data class ManualSettings(
    val isoAuto: Boolean = true,
    val iso: Int = 100,
    val shutterAuto: Boolean = true,
    val shutterSpeedNs: Long = 1_000_000_000L / 120L,
    val whiteBalancePreset: WhiteBalancePreset = WhiteBalancePreset.AUTO,
    val focusAuto: Boolean = true,
    val focusDistance: Float = 0f,
    val captureRaw: Boolean = false
)

data class DeviceDiagnostics(
    val displayName: String,
    val manufacturer: String,
    val model: String,
    val androidVersion: String,
    val apiLevel: Int,
    val chipset: String,
    val profileMatched: String,
    val cameraCount: Int,
    val mainHardwareLevel: String,
    val rawSupported: Boolean,
    val manualSensorSupported: Boolean,
    val oisSupported: Boolean,
    val hdr10BitVideoSupported: Boolean,
    val maxVideoLabel: String,
    val lensSummaries: List<String>
)

data class CapturedMedia(
    val uriString: String,
    val displayName: String,
    val isVideo: Boolean,
    val timestampMs: Long,
    val isRawDng: Boolean = false,
    val metadataSummary: String = ""
)

data class DeviceProfile(
    val id: String,
    val displayName: String,
    val chipsetHint: String,
    val defaultWarmthBias: Float,
    val defaultShadowLift: Float,
    val defaultHighlightRolloff: Float,
    val skinProtectionStrength: Float,
    val defaultPortraitRole: LensRole,
    val defaultNightFrames: Int,
    val defaultHdrFrames: Int,
    val targetMaxZoom: Float,
    val preferHevc10Bit: Boolean
) {
    companion object {
        val MOTOROLA_SIGNATURE_5G = DeviceProfile(
            id = "motorola_signature_5g",
            displayName = "Motorola Signature 5G",
            chipsetHint = "Snapdragon 8 Gen 5",
            // Motorola Signature's Sony LYTIA sensors run slightly punchy/cool;
            // bias gently warm with soft highlight roll-off for natural iPhone-like tone.
            defaultWarmthBias = 0.045f,
            defaultShadowLift = 0.14f,
            defaultHighlightRolloff = 0.24f,
            skinProtectionStrength = 0.85f,
            defaultPortraitRole = LensRole.TELE_3X,
            defaultNightFrames = 7,
            defaultHdrFrames = 3,
            targetMaxZoom = 100f,
            preferHevc10Bit = true
        )

        val GOOGLE_PIXEL = DeviceProfile(
            id = "google_pixel",
            displayName = "Google Pixel",
            chipsetHint = "Google Tensor",
            defaultWarmthBias = 0.025f,
            defaultShadowLift = 0.12f,
            defaultHighlightRolloff = 0.22f,
            skinProtectionStrength = 0.82f,
            defaultPortraitRole = LensRole.WIDE,
            defaultNightFrames = 6,
            defaultHdrFrames = 3,
            targetMaxZoom = 30f,
            preferHevc10Bit = true
        )

        val SAMSUNG_GALAXY = DeviceProfile(
            id = "samsung_galaxy",
            displayName = "Samsung Galaxy",
            chipsetHint = "Exynos / Snapdragon",
            defaultWarmthBias = 0.03f,
            defaultShadowLift = 0.10f,
            defaultHighlightRolloff = 0.26f,
            skinProtectionStrength = 0.88f,
            defaultPortraitRole = LensRole.TELE_3X,
            defaultNightFrames = 6,
            defaultHdrFrames = 3,
            targetMaxZoom = 100f,
            preferHevc10Bit = true
        )

        val GENERIC = DeviceProfile(
            id = "generic_android",
            displayName = "Android Device",
            chipsetHint = Build.HARDWARE ?: "Unknown SoC",
            defaultWarmthBias = 0.03f,
            defaultShadowLift = 0.12f,
            defaultHighlightRolloff = 0.20f,
            skinProtectionStrength = 0.78f,
            defaultPortraitRole = LensRole.WIDE,
            defaultNightFrames = 5,
            defaultHdrFrames = 3,
            targetMaxZoom = 10f,
            preferHevc10Bit = false
        )

        fun detect(
            manufacturer: String = Build.MANUFACTURER ?: "",
            brand: String = Build.BRAND ?: "",
            model: String = Build.MODEL ?: "",
            device: String = Build.DEVICE ?: ""
        ): DeviceProfile {
            val combined = "$manufacturer $brand $model $device".lowercase()
            return when {
                combined.contains("motorola") && combined.contains("signature") -> MOTOROLA_SIGNATURE_5G
                combined.contains("moto") && (combined.contains("signature") || combined.contains("xt26") || combined.contains("lytia")) -> MOTOROLA_SIGNATURE_5G
                combined.contains("google") || combined.contains("pixel") -> GOOGLE_PIXEL
                combined.contains("samsung") || combined.contains("sm-") -> SAMSUNG_GALAXY
                else -> GENERIC
            }
        }
    }
}
