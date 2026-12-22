package com.pixelcamera.iosstyle.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "camera_settings")

class SettingsRepository(private val context: Context) {
    private object Keys {
        val SHOW_GRID = booleanPreferencesKey("show_grid")
        val SHOW_LEVEL = booleanPreferencesKey("show_level")
        val MIRROR_FRONT = booleanPreferencesKey("mirror_front")
        val SHUTTER_SOUND = booleanPreferencesKey("shutter_sound")
        val PRESERVE_SETTINGS = booleanPreferencesKey("preserve_settings")
        val LIVE_PHOTO = booleanPreferencesKey("live_photo")
        val OPEN_GOOGLE_PHOTOS = booleanPreferencesKey("open_google_photos")
        val AUTO_OPEN_AFTER_CAPTURE = booleanPreferencesKey("auto_open_after_capture")
        val HIGH_RES_50MP = booleanPreferencesKey("high_res_50mp")
        val DETAIL_SHARPENING = booleanPreferencesKey("detail_sharpening")
        val VIDEO_RES = stringPreferencesKey("video_res")
        val ASPECT_RATIO = stringPreferencesKey("aspect_ratio")
    }

    val settingsFlow: Flow<CameraSettings> = context.settingsDataStore.data.map { prefs ->
        mapPrefs(prefs)
    }

    private fun mapPrefs(prefs: Preferences): CameraSettings {
        val resName = prefs[Keys.VIDEO_RES] ?: VideoResolution.UHD_60.name
        val aspectName = prefs[Keys.ASPECT_RATIO] ?: AspectRatioMode.RATIO_4_3.name
        return CameraSettings(
            showGrid = prefs[Keys.SHOW_GRID] ?: true,
            showLevel = prefs[Keys.SHOW_LEVEL] ?: true,
            mirrorFrontCamera = prefs[Keys.MIRROR_FRONT] ?: true,
            shutterSound = prefs[Keys.SHUTTER_SOUND] ?: true,
            preserveSettings = prefs[Keys.PRESERVE_SETTINGS] ?: true,
            livePhotoEnabled = prefs[Keys.LIVE_PHOTO] ?: false,
            openInGooglePhotos = prefs[Keys.OPEN_GOOGLE_PHOTOS] ?: true,
            autoOpenAfterCapture = prefs[Keys.AUTO_OPEN_AFTER_CAPTURE] ?: true,
            highRes50MpMode = prefs[Keys.HIGH_RES_50MP] ?: true,
            detailSharpening = prefs[Keys.DETAIL_SHARPENING] ?: true,
            videoResolution = runCatching { VideoResolution.valueOf(resName) }.getOrDefault(VideoResolution.UHD_60),
            defaultAspectRatio = runCatching { AspectRatioMode.valueOf(aspectName) }.getOrDefault(AspectRatioMode.RATIO_4_3)
        )
    }

    suspend fun update(transform: (CameraSettings) -> CameraSettings) {
        context.settingsDataStore.edit { prefs ->
            val next = transform(mapPrefs(prefs))
            prefs[Keys.SHOW_GRID] = next.showGrid
            prefs[Keys.SHOW_LEVEL] = next.showLevel
            prefs[Keys.MIRROR_FRONT] = next.mirrorFrontCamera
            prefs[Keys.SHUTTER_SOUND] = next.shutterSound
            prefs[Keys.PRESERVE_SETTINGS] = next.preserveSettings
            prefs[Keys.LIVE_PHOTO] = next.livePhotoEnabled
            prefs[Keys.OPEN_GOOGLE_PHOTOS] = next.openInGooglePhotos
            prefs[Keys.AUTO_OPEN_AFTER_CAPTURE] = next.autoOpenAfterCapture
            prefs[Keys.HIGH_RES_50MP] = next.highRes50MpMode
            prefs[Keys.DETAIL_SHARPENING] = next.detailSharpening
            prefs[Keys.VIDEO_RES] = next.videoResolution.name
            prefs[Keys.ASPECT_RATIO] = next.defaultAspectRatio.name
        }
    }
}
