package com.pixelcamera.iosstyle.data

import android.net.Uri
import androidx.compose.ui.geometry.Offset

enum class CameraMode(val label: String) {
    VIDEO("VIDEO"),
    PHOTO("PHOTO"),
    SELFIE("SELFIE"),
    PORTRAIT("PORTRAIT"),
    PANO("PANO")
}

enum class FlashMode(val label: String) {
    OFF("Off"),
    AUTO("Auto"),
    ON("On")
}

enum class AspectRatioMode(val label: String, val ratio: Float) {
    RATIO_4_3("4:3", 3f / 4f),
    RATIO_16_9("16:9", 9f / 16f),
    RATIO_1_1("1:1", 1f)
}

enum class TimerMode(val label: String, val seconds: Int) {
    OFF("Off", 0),
    THREE_SEC("3s", 3),
    TEN_SEC("10s", 10)
}

enum class VideoResolution(val label: String, val fpsLabel: String) {
    FHD_30("HD", "30"),
    FHD_60("HD", "60"),
    UHD_30("4K", "30"),
    UHD_60("4K", "60")
}

enum class PhotoQualityMode(val label: String, val shortLabel: String) {
    PRO_MAX("Maximize Quality", "PRO MAX"),
    HDR("Auto HDR", "HDR"),
    NIGHT("Night Vision", "NIGHT")
}

enum class PortraitLighting(val displayName: String, val badgeLabel: String) {
    NATURAL("Natural Light", "NATURAL LIGHT"),
    STUDIO("Studio Light", "STUDIO LIGHT"),
    CONTOUR("Contour Light", "CONTOUR LIGHT"),
    STAGE("Stage Light", "STAGE LIGHT"),
    STAGE_MONO("Stage Light Mono", "STAGE MONO"),
    HIGH_KEY_MONO("High-Key Light Mono", "HIGH-KEY MONO")
}

data class PhotographicStylePreset(
    val id: String,
    val name: String,
    val defaultTone: Float,
    val defaultColor: Float,
    val warmth: Float,
    val contrastBoost: Float,
    val tintMagenta: Float,
    val isMonochrome: Boolean = false
) {
    companion object {
        val ALL = listOf(
            PhotographicStylePreset("standard", "Standard", 0f, 0f, 0f, 0f, 0f),
            PhotographicStylePreset("amber", "Amber", 0.05f, 0.25f, 0.45f, 0.08f, -0.04f),
            PhotographicStylePreset("gold", "Gold", 0.10f, 0.22f, 0.55f, 0.04f, 0.02f),
            PhotographicStylePreset("rosegold", "Rose Gold", 0.08f, 0.18f, 0.28f, 0.04f, 0.16f),
            PhotographicStylePreset("neutral", "Neutral", 0.02f, -0.22f, -0.03f, -0.06f, 0f),
            PhotographicStylePreset("coolrose", "Cool Rose", 0.04f, 0.10f, -0.22f, 0.05f, 0.18f),
            PhotographicStylePreset("vibrant", "Vibrant", 0.04f, 0.48f, 0.06f, 0.12f, 0f),
            PhotographicStylePreset("luminous", "Luminous", 0.30f, 0.12f, 0.05f, -0.08f, 0f),
            PhotographicStylePreset("dramatic", "Dramatic", -0.28f, -0.10f, -0.04f, 0.38f, 0f),
            PhotographicStylePreset("stark_bw", "Stark B&W", -0.18f, -1f, 0f, 0.42f, 0f, isMonochrome = true)
        )
    }
}

data class StyleAdjustment(
    val preset: PhotographicStylePreset = PhotographicStylePreset.ALL.first(),
    val tone: Float = 0f,
    val color: Float = 0f
) {
    val isDefault: Boolean
        get() = preset.id == "standard" && kotlin.math.abs(tone) < 0.02f && kotlin.math.abs(color) < 0.02f

    fun effectiveTone(): Float = (preset.defaultTone + tone * 0.75f).coerceIn(-1f, 1f)
    fun effectiveColor(): Float = if (preset.isMonochrome) -1f else (preset.defaultColor + color * 0.85f).coerceIn(-1f, 1f)
}

data class FocusPointState(
    val screenOffset: Offset,
    val normalizedX: Float,
    val normalizedY: Float,
    val isLocked: Boolean = false,
    val timestampMs: Long = System.currentTimeMillis()
)

data class SensorProfile(
    val deviceName: String = "",
    val activeCameraLabel: String = "Main Sensor",
    val maxJpegWidth: Int = 0,
    val maxJpegHeight: Int = 0,
    val highResWidth: Int = 0,
    val highResHeight: Int = 0,
    val aperture: Float? = null,
    val focalLengthMm: Float? = null,
    val hardwareMinZoom: Float = 1f,
    val hardwareMaxZoom: Float = 10f,
    val hasOis: Boolean = false,
    val hasUltraHighRes: Boolean = false,
    val physicalLensCount: Int = 1,
    val supportsHdrExtension: Boolean = false,
    val supportsNightExtension: Boolean = false,
    val supportsBokehExtension: Boolean = false,
    val isMotorolaSignature: Boolean = false
) {
    val standardMp: Float
        get() = if (maxJpegWidth > 0 && maxJpegHeight > 0) (maxJpegWidth * maxJpegHeight) / 1_000_000f else 0f
    val highResMp: Float
        get() = if (highResWidth > 0 && highResHeight > 0) (highResWidth * highResHeight) / 1_000_000f else 0f
}

data class CameraSettings(
    val showGrid: Boolean = true,
    val showLevel: Boolean = true,
    val mirrorFrontCamera: Boolean = true,
    val shutterSound: Boolean = true,
    val preserveSettings: Boolean = true,
    val livePhotoEnabled: Boolean = false,
    val openInGooglePhotos: Boolean = true,
    val autoOpenAfterCapture: Boolean = true,
    val highRes50MpMode: Boolean = true,
    val detailSharpening: Boolean = true,
    val videoResolution: VideoResolution = VideoResolution.UHD_60,
    val defaultAspectRatio: AspectRatioMode = AspectRatioMode.RATIO_4_3,
    val saveFolderName: String = "AppleStyleCamera"
)

data class MediaItem(
    val uri: Uri,
    val displayName: String,
    val mimeType: String,
    val dateAddedSec: Long,
    val sizeBytes: Long,
    val width: Int,
    val height: Int,
    val durationMs: Long = 0L
) {
    val isVideo: Boolean get() = mimeType.startsWith("video/")
}

data class PanoramaState(
    val isCapturing: Boolean = false,
    val frameCount: Int = 0,
    val progress: Float = 0f,
    val statusMessage: String = "Move slowly in one direction"
)
