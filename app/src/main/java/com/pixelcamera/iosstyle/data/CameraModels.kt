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
    val defaultTone: Float,     // -1.0 (richer/darker) .. +1.0 (brighter/lifted)
    val defaultColor: Float,    // -1.0 (muted) .. +1.0 (vibrant)
    val warmth: Float,          // -1.0 (cool) .. +1.0 (warm)
    val contrastBoost: Float,   // -0.3 .. +0.6
    val tintMagenta: Float,     // -0.3 .. +0.3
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
    val tone: Float = 0f,    // Y-axis on 2D pad: -1f (bottom / deep shadows) .. +1f (top / bright)
    val color: Float = 0f    // X-axis on 2D pad: -1f (left / muted) .. +1f (right / vibrant)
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

data class CameraSettings(
    val showGrid: Boolean = true,
    val showLevel: Boolean = true,
    val mirrorFrontCamera: Boolean = true,
    val shutterSound: Boolean = true,
    val preserveSettings: Boolean = true,
    val livePhotoEnabled: Boolean = false,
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
    val progress: Float = 0f, // 0f..1f
    val statusMessage: String = "Move slowly in one direction"
)
