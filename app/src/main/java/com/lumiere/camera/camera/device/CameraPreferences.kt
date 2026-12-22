package com.lumiere.camera.camera.device

import android.content.Context

enum class SharpnessProfile(val label: String, val strength: Float) {
    NATURAL("Natural", 0.14f),
    BALANCED("Balanced", 0.24f),
    CRISP("Crisp", 0.36f)
}

enum class JpegQualityOption(val label: String, val quality: Int) {
    Q95("95%", 95),
    Q98("98%", 98),
    Q100("100%", 100)
}

data class CameraSettings(
    val aspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3,
    val mirrorFrontCamera: Boolean = true,
    val smartHdrEnabled: Boolean = true,
    val highDetailCapture: Boolean = false,
    val jpegQuality: JpegQualityOption = JpegQualityOption.Q98,
    val sharpnessProfile: SharpnessProfile = SharpnessProfile.BALANCED,
    val videoStabilizationEnabled: Boolean = true,
    val showGrid: Boolean = true,
    val showLevel: Boolean = true,
    val timerOption: TimerOption = TimerOption.OFF
)

/**
 * Lightweight SharedPreferences persistence for Camera Settings.
 */
class CameraPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("lumiere_camera_settings", Context.MODE_PRIVATE)

    fun load(): CameraSettings {
        val ratio = runCatching {
            AspectRatioOption.valueOf(prefs.getString("aspect_ratio", AspectRatioOption.RATIO_4_3.name)!!)
        }.getOrDefault(AspectRatioOption.RATIO_4_3)
        val jpegQ = runCatching {
            JpegQualityOption.valueOf(prefs.getString("jpeg_quality", JpegQualityOption.Q98.name)!!)
        }.getOrDefault(JpegQualityOption.Q98)
        val sharp = runCatching {
            SharpnessProfile.valueOf(prefs.getString("sharpness", SharpnessProfile.BALANCED.name)!!)
        }.getOrDefault(SharpnessProfile.BALANCED)
        val timer = runCatching {
            TimerOption.valueOf(prefs.getString("timer", TimerOption.OFF.name)!!)
        }.getOrDefault(TimerOption.OFF)

        return CameraSettings(
            aspectRatio = ratio,
            mirrorFrontCamera = prefs.getBoolean("mirror_front", true),
            smartHdrEnabled = prefs.getBoolean("smart_hdr", true),
            highDetailCapture = prefs.getBoolean("high_detail", false),
            jpegQuality = jpegQ,
            sharpnessProfile = sharp,
            videoStabilizationEnabled = prefs.getBoolean("video_stab", true),
            showGrid = prefs.getBoolean("show_grid", true),
            showLevel = prefs.getBoolean("show_level", true),
            timerOption = timer
        )
    }

    fun save(settings: CameraSettings) {
        prefs.edit()
            .putString("aspect_ratio", settings.aspectRatio.name)
            .putBoolean("mirror_front", settings.mirrorFrontCamera)
            .putBoolean("smart_hdr", settings.smartHdrEnabled)
            .putBoolean("high_detail", settings.highDetailCapture)
            .putString("jpeg_quality", settings.jpegQuality.name)
            .putString("sharpness", settings.sharpnessProfile.name)
            .putBoolean("video_stab", settings.videoStabilizationEnabled)
            .putBoolean("show_grid", settings.showGrid)
            .putBoolean("show_level", settings.showLevel)
            .putString("timer", settings.timerOption.name)
            .apply()
    }
}
