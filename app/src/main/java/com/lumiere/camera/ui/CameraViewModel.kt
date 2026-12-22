package com.lumiere.camera.ui

import android.app.Application
import android.graphics.Bitmap
import android.graphics.RectF
import android.util.Range
import android.view.Surface
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.lumiere.camera.camera.device.AspectRatioOption
import com.lumiere.camera.camera.device.CameraCapabilityProbe
import com.lumiere.camera.camera.device.CameraLensSpec
import com.lumiere.camera.camera.device.CameraMode
import com.lumiere.camera.camera.device.CameraPreferences
import com.lumiere.camera.camera.device.CameraSettings
import com.lumiere.camera.camera.device.CapturedMedia
import com.lumiere.camera.camera.device.DeviceDiagnostics
import com.lumiere.camera.camera.device.DeviceProfile
import com.lumiere.camera.camera.device.FlashMode
import com.lumiere.camera.camera.device.HdrModeOption
import com.lumiere.camera.camera.device.JpegQualityOption
import com.lumiere.camera.camera.device.LensRole
import com.lumiere.camera.camera.device.ManualSettings
import com.lumiere.camera.camera.device.SharpnessProfile
import com.lumiere.camera.camera.device.TimerOption
import com.lumiere.camera.camera.device.VideoQuality
import com.lumiere.camera.camera.device.WhiteBalancePreset
import com.lumiere.camera.camera.engine.CameraEngine
import com.lumiere.camera.camera.engine.MediaSaver
import com.lumiere.camera.camera.engine.OrientationLevelSensor
import com.lumiere.camera.processing.ColorPipelineMath
import com.lumiere.camera.processing.PhotographicStyleConfig
import com.lumiere.camera.processing.PhotographicStylePreset
import com.lumiere.camera.processing.StyleShaderParams
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class CameraUiState(
    val mode: CameraMode = CameraMode.PHOTO,
    val rearLenses: List<CameraLensSpec> = emptyList(),
    val frontLens: CameraLensSpec? = null,
    val activeLens: CameraLensSpec? = null,
    val isFrontCamera: Boolean = false,
    val zoomRatio: Float = 1.0f,
    val settings: CameraSettings = CameraSettings(),
    val streamWidthPortrait: Int = 1080,
    val streamHeightPortrait: Int = 1440,
    val flashMode: FlashMode = FlashMode.OFF,
    val timerCountdown: Int = 0,
    val rollDegrees: Float = 0f,
    val isLevel: Boolean = false,
    val styleConfig: PhotographicStyleConfig = PhotographicStyleConfig(),
    val portraitFStop: Float = 2.8f,
    val detectedFaces: List<RectF> = emptyList(),
    val videoQuality: VideoQuality = VideoQuality.UHD_4K_60,
    val hdr10BitEnabled: Boolean = false,
    val isRecording: Boolean = false,
    val isRecordingPaused: Boolean = false,
    val recordingSeconds: Int = 0,
    val manualSettings: ManualSettings = ManualSettings(),
    val liveIso: Int = 100,
    val liveShutterNs: Long = 1_000_000_000L / 120L,
    val avgLuma255: Float = 120f,
    val evRange: Range<Int> = Range(-6, 6),
    val evStep: Float = 1f / 3f,
    val evIndex: Int = 0,
    val aeAfLocked: Boolean = false,
    val focusPoint: Pair<Float, Float>? = null,
    val focusReticleVisible: Boolean = false,
    val histogramBins: FloatArray = FloatArray(48),
    val captureProgressCurrent: Int = 0,
    val captureProgressTotal: Int = 0,
    val captureProgressLabel: String = "",
    val shutterFlashTick: Long = 0L,
    val showDrawer: Boolean = false,
    val showStylesSheet: Boolean = false,
    val showSettingsSheet: Boolean = false,
    val showDeviceSheet: Boolean = false,
    val showGalleryViewer: Boolean = false,
    val galleryItems: List<CapturedMedia> = emptyList(),
    val latestThumbnail: Bitmap? = null,
    val activeError: String? = null,
    val diagnostics: DeviceDiagnostics? = null,
    val deviceProfile: DeviceProfile = DeviceProfile.GENERIC
) {
    val aspectRatio: AspectRatioOption get() = settings.aspectRatio
    val timerOption: TimerOption get() = settings.timerOption
    val showGrid: Boolean get() = settings.showGrid
    val showLevel: Boolean get() = settings.showLevel
    val isNightSuggested: Boolean get() = avgLuma255 < 55f
    val nightFrameEstimate: Int
        get() = ColorPipelineMath.recommendedNightFrames(avgLuma255, deviceProfile.defaultNightFrames)
    val resolvedStyleParams: StyleShaderParams
        get() = styleConfig.resolvedParams(
            deviceWarmthBias = deviceProfile.defaultWarmthBias,
            deviceShadowLift = deviceProfile.defaultShadowLift,
            deviceHighlightRolloff = deviceProfile.defaultHighlightRolloff
        )
}

class CameraViewModel(application: Application) : AndroidViewModel(application) {

    private val probe = CameraCapabilityProbe(application)
    private val preferences = CameraPreferences(application)
    val mediaSaver = MediaSaver(application)
    private val deviceProfile = probe.deviceProfile

    private val _uiState = MutableStateFlow(
        CameraUiState(
            settings = preferences.load(),
            deviceProfile = deviceProfile
        )
    )
    val uiState: StateFlow<CameraUiState> = _uiState.asStateFlow()

    private val cameraEngine = CameraEngine(
        context = application,
        deviceProfile = deviceProfile,
        mediaSaver = mediaSaver,
        callbacks = object : CameraEngine.Callbacks {
            override fun onCaptureProgress(current: Int, total: Int, label: String) {
                _uiState.update {
                    it.copy(
                        captureProgressCurrent = current,
                        captureProgressTotal = total,
                        captureProgressLabel = label
                    )
                }
            }

            override fun onMediaSaved(media: CapturedMedia) {
                viewModelScope.launch {
                    val thumb = if (!media.isRawDng && !media.isVideo) {
                        mediaSaver.decodeThumbnail(media.uriString, 220)
                    } else if (media.isVideo) {
                        mediaSaver.decodeThumbnail(media.uriString, 220)
                    } else {
                        null
                    }
                    _uiState.update { state ->
                        state.copy(
                            galleryItems = listOf(media) + state.galleryItems,
                            latestThumbnail = thumb ?: state.latestThumbnail
                        )
                    }
                }
            }

            override fun onExposureMetaUpdated(
                iso: Int,
                shutterNs: Long,
                evRange: Range<Int>,
                evStep: Float,
                avgLuma255: Float
            ) {
                _uiState.update {
                    it.copy(
                        liveIso = iso,
                        liveShutterNs = shutterNs,
                        evRange = evRange,
                        evStep = evStep,
                        avgLuma255 = avgLuma255
                    )
                }
            }

            override fun onFacesDetected(facesNormalized: List<RectF>) {
                _uiState.update { it.copy(detectedFaces = facesNormalized) }
            }

            override fun onRecordingStateChanged(isRecording: Boolean, isPaused: Boolean) {
                _uiState.update { it.copy(isRecording = isRecording, isRecordingPaused = isPaused) }
                if (isRecording && !isPaused) {
                    startRecordingTimer()
                } else if (!isRecording) {
                    recordingTimerJob?.cancel()
                    _uiState.update { it.copy(recordingSeconds = 0) }
                } else {
                    recordingTimerJob?.cancel()
                }
            }

            override fun onStreamAspectChanged(widthPortrait: Int, heightPortrait: Int) {
                _uiState.update {
                    it.copy(
                        streamWidthPortrait = widthPortrait,
                        streamHeightPortrait = heightPortrait
                    )
                }
            }

            override fun onError(message: String) {
                _uiState.update { it.copy(activeError = message) }
            }
        }
    )

    private val levelSensor = OrientationLevelSensor(application) { roll, isLevel, orient ->
        cameraEngine.updateOrientation(orient)
        _uiState.update { it.copy(rollDegrees = roll, isLevel = isLevel) }
    }

    private var previewReady = false
    private var focusHideJob: Job? = null
    private var timerJob: Job? = null
    private var recordingTimerJob: Job? = null

    init {
        val result = probe.probe()
        val defaultRear = result.rearLenses.firstOrNull { it.role == LensRole.WIDE } ?: result.rearLenses.firstOrNull()
        val defaultVideo = defaultRear?.supportedVideoQualities?.firstOrNull { it == VideoQuality.UHD_4K_60 }
            ?: defaultRear?.supportedVideoQualities?.firstOrNull()
            ?: VideoQuality.FHD_1080_30

        _uiState.update {
            it.copy(
                rearLenses = result.rearLenses,
                frontLens = result.frontLens,
                activeLens = defaultRear,
                videoQuality = defaultVideo,
                hdr10BitEnabled = defaultRear?.supportsHdr10BitVideo == true && deviceProfile.preferHevc10Bit,
                diagnostics = result.diagnostics
            )
        }
        cameraEngine.updateCameraSettings(_uiState.value.settings)
        cameraEngine.updateVideoQuality(defaultVideo, _uiState.value.hdr10BitEnabled)
        refreshGallery()
    }

    fun onResume() {
        levelSensor.start()
        cameraEngine.startThread()
        if (previewReady) reopenCurrentCamera()
    }

    fun onPause() {
        levelSensor.stop()
        timerJob?.cancel()
        recordingTimerJob?.cancel()
        cameraEngine.closeCamera()
    }

    override fun onCleared() {
        cameraEngine.stopThread()
        super.onCleared()
    }

    fun onPreviewSurfaceReady(surface: Surface) {
        previewReady = true
        cameraEngine.setPreviewSurface(surface)
        reopenCurrentCamera()
    }

    fun onHistogramBins(rawBins: IntArray) {
        var maxV = 1f
        for (b in rawBins) if (b > maxV) maxV = b.toFloat()
        val norm = FloatArray(rawBins.size) { rawBins[it] / maxV }
        _uiState.update { it.copy(histogramBins = norm) }
    }

    private fun reopenCurrentCamera() {
        val state = _uiState.value
        val lens = state.activeLens ?: return
        cameraEngine.updateStyle(state.styleConfig)
        cameraEngine.updatePortraitFStop(state.portraitFStop)
        cameraEngine.updateManualSettings(state.manualSettings)
        cameraEngine.updateVideoQuality(state.videoQuality, state.hdr10BitEnabled)
        cameraEngine.openCamera(lens, state.mode, state.aspectRatio)
    }

    fun selectMode(mode: CameraMode) {
        val state = _uiState.value
        if (state.mode == mode || state.isRecording) return

        // Motorola Signature DXOMARK sweet-spot: Portrait uses 3x periscope telephoto when available
        var nextLens = state.activeLens
        if (!state.isFrontCamera && mode == CameraMode.PORTRAIT) {
            state.rearLenses.firstOrNull { it.role == deviceProfile.defaultPortraitRole }?.let { nextLens = it }
        } else if (!state.isFrontCamera && state.mode == CameraMode.PORTRAIT && nextLens?.role == LensRole.TELE_3X) {
            state.rearLenses.firstOrNull { it.role == LensRole.WIDE }?.let { nextLens = it }
        }

        _uiState.update {
            it.copy(
                mode = mode,
                activeLens = nextLens,
                zoomRatio = nextLens?.zoomRatio ?: 1.0f,
                showStylesSheet = false
            )
        }
        reopenCurrentCamera()
    }

    fun selectLens(lens: CameraLensSpec) {
        val state = _uiState.value
        if (state.isRecording) {
            // Smooth optical/digital zoom during video recording
            cameraEngine.setZoomRatio(lens.zoomRatio)
            _uiState.update { it.copy(zoomRatio = lens.zoomRatio, activeLens = lens) }
            return
        }
        val samePhysical = state.activeLens?.cameraId == lens.cameraId && lens.useZoomRatio && state.activeLens?.useZoomRatio == true
        _uiState.update {
            it.copy(
                activeLens = lens,
                isFrontCamera = lens.isFront,
                zoomRatio = lens.zoomRatio,
                aeAfLocked = false
            )
        }
        if (samePhysical) {
            cameraEngine.setZoomRatio(lens.zoomRatio)
        } else {
            reopenCurrentCamera()
        }
    }

    fun onPinchZoom(scaleFactor: Float) {
        val state = _uiState.value
        val lens = state.activeLens ?: return
        val minZ = if (!state.isFrontCamera && state.rearLenses.any { it.role == LensRole.ULTRA_WIDE }) 0.5f else 1.0f
        val maxZ = lens.maxZoomRatio.coerceAtLeast(1f)
        val next = (state.zoomRatio * scaleFactor).coerceIn(minZ, maxZ)
        _uiState.update { it.copy(zoomRatio = next) }
        cameraEngine.setZoomRatio(next)
    }

    fun toggleCameraFacing() {
        val state = _uiState.value
        if (state.isRecording) return
        val targetLens = if (state.isFrontCamera) {
            state.rearLenses.firstOrNull { it.role == LensRole.WIDE } ?: state.rearLenses.firstOrNull()
        } else {
            state.frontLens
        } ?: return

        _uiState.update {
            it.copy(
                isFrontCamera = targetLens.isFront,
                activeLens = targetLens,
                zoomRatio = 1.0f,
                aeAfLocked = false
            )
        }
        reopenCurrentCamera()
    }

    fun cycleFlashMode() {
        val next = when (_uiState.value.flashMode) {
            FlashMode.OFF -> FlashMode.AUTO
            FlashMode.AUTO -> FlashMode.ON
            FlashMode.ON -> FlashMode.OFF
        }
        _uiState.update { it.copy(flashMode = next) }
        cameraEngine.updateFlashMode(next)
    }

    private fun updateSettings(transform: (CameraSettings) -> CameraSettings) {
        val next = transform(_uiState.value.settings)
        preferences.save(next)
        _uiState.update { it.copy(settings = next) }
        cameraEngine.updateCameraSettings(next)
    }

    fun cycleAspectRatio() {
        val next = when (_uiState.value.aspectRatio) {
            AspectRatioOption.RATIO_4_3 -> AspectRatioOption.RATIO_16_9
            AspectRatioOption.RATIO_16_9 -> AspectRatioOption.RATIO_1_1
            AspectRatioOption.RATIO_1_1 -> AspectRatioOption.RATIO_4_3
        }
        setAspectRatio(next)
    }

    fun setAspectRatio(ratio: AspectRatioOption) {
        updateSettings { it.copy(aspectRatio = ratio) }
    }

    fun setMirrorFrontCamera(mirror: Boolean) = updateSettings { it.copy(mirrorFrontCamera = mirror) }
    fun setHdrMode(mode: HdrModeOption) = updateSettings { it.copy(hdrMode = mode) }
    fun setHighDetailCapture(enabled: Boolean) = updateSettings { it.copy(highDetailCapture = enabled) }
    fun setJpegQuality(quality: JpegQualityOption) = updateSettings { it.copy(jpegQuality = quality) }
    fun setSharpnessProfile(profile: SharpnessProfile) = updateSettings { it.copy(sharpnessProfile = profile) }
    fun setVideoStabilization(enabled: Boolean) = updateSettings { it.copy(videoStabilizationEnabled = enabled) }
    fun setTimerOption(option: TimerOption) = updateSettings { it.copy(timerOption = option) }
    fun setGridEnabled(enabled: Boolean) = updateSettings { it.copy(showGrid = enabled) }
    fun setLevelEnabled(enabled: Boolean) = updateSettings { it.copy(showLevel = enabled) }
    fun resetAllSettings() = updateSettings { CameraSettings() }

    fun cycleTimer() {
        val next = when (_uiState.value.timerOption) {
            TimerOption.OFF -> TimerOption.THREE
            TimerOption.THREE -> TimerOption.TEN
            TimerOption.TEN -> TimerOption.OFF
        }
        setTimerOption(next)
    }

    fun toggleGrid() = setGridEnabled(!_uiState.value.showGrid)
    fun toggleLevel() = setLevelEnabled(!_uiState.value.showLevel)
    fun toggleDrawer() = _uiState.update { it.copy(showDrawer = !it.showDrawer, showStylesSheet = false, showSettingsSheet = false) }
    fun toggleStylesSheet() = _uiState.update { it.copy(showStylesSheet = !it.showStylesSheet, showDrawer = false, showSettingsSheet = false) }
    fun setSettingsSheetVisible(visible: Boolean) = _uiState.update { it.copy(showSettingsSheet = visible, showDrawer = false, showStylesSheet = false) }
    fun setDeviceSheetVisible(visible: Boolean) = _uiState.update { it.copy(showDeviceSheet = visible, showSettingsSheet = false) }
    fun setGalleryVisible(visible: Boolean) = _uiState.update { it.copy(showGalleryViewer = visible) }
    fun dismissError() = _uiState.update { it.copy(activeError = null) }

    fun setVideoQuality(quality: VideoQuality) {
        _uiState.update { it.copy(videoQuality = quality) }
        cameraEngine.updateVideoQuality(quality, _uiState.value.hdr10BitEnabled)
    }

    fun setHdr10BitVideo(enabled: Boolean) {
        val lens = _uiState.value.activeLens ?: return
        if (!lens.supportsHdr10BitVideo) return
        _uiState.update { it.copy(hdr10BitEnabled = enabled) }
        cameraEngine.updateVideoQuality(_uiState.value.videoQuality, enabled)
    }

    fun selectStylePreset(preset: PhotographicStylePreset) {
        val next = _uiState.value.styleConfig.copy(preset = preset)
        _uiState.update { it.copy(styleConfig = next) }
        cameraEngine.updateStyle(next)
    }

    fun updateStyleTone(tone: Int) {
        val next = _uiState.value.styleConfig.copy(tone = tone.coerceIn(-100, 100))
        _uiState.update { it.copy(styleConfig = next) }
        cameraEngine.updateStyle(next)
    }

    fun updateStyleWarmth(warmth: Int) {
        val next = _uiState.value.styleConfig.copy(warmth = warmth.coerceIn(-100, 100))
        _uiState.update { it.copy(styleConfig = next) }
        cameraEngine.updateStyle(next)
    }

    fun resetStyle() {
        val next = PhotographicStyleConfig()
        _uiState.update { it.copy(styleConfig = next) }
        cameraEngine.updateStyle(next)
    }

    fun updatePortraitFStop(fStop: Float) {
        val clamped = fStop.coerceIn(1.4f, 16f)
        _uiState.update { it.copy(portraitFStop = clamped) }
        cameraEngine.updatePortraitFStop(clamped)
    }

    fun cycleVideoQuality() {
        val lens = _uiState.value.activeLens ?: return
        val list = lens.supportedVideoQualities.ifEmpty { listOf(VideoQuality.FHD_1080_30) }
        val curIdx = list.indexOf(_uiState.value.videoQuality).coerceAtLeast(0)
        val next = list[(curIdx + 1) % list.size]
        _uiState.update { it.copy(videoQuality = next) }
        cameraEngine.updateVideoQuality(next, _uiState.value.hdr10BitEnabled)
    }

    fun toggleHdr10BitVideo() {
        val lens = _uiState.value.activeLens ?: return
        if (!lens.supportsHdr10BitVideo) return
        val next = !_uiState.value.hdr10BitEnabled
        _uiState.update { it.copy(hdr10BitEnabled = next) }
        cameraEngine.updateVideoQuality(_uiState.value.videoQuality, next)
    }

    fun updateManualIso(iso: Int?) {
        val next = if (iso == null) {
            _uiState.value.manualSettings.copy(isoAuto = true)
        } else {
            _uiState.value.manualSettings.copy(isoAuto = false, iso = iso)
        }
        _uiState.update { it.copy(manualSettings = next) }
        cameraEngine.updateManualSettings(next)
    }

    fun updateManualShutter(ns: Long?) {
        val next = if (ns == null) {
            _uiState.value.manualSettings.copy(shutterAuto = true)
        } else {
            _uiState.value.manualSettings.copy(shutterAuto = false, shutterSpeedNs = ns)
        }
        _uiState.update { it.copy(manualSettings = next) }
        cameraEngine.updateManualSettings(next)
    }

    fun updateManualWb(preset: WhiteBalancePreset) {
        val next = _uiState.value.manualSettings.copy(whiteBalancePreset = preset)
        _uiState.update { it.copy(manualSettings = next) }
        cameraEngine.updateManualSettings(next)
    }

    fun updateManualFocus(distance: Float?) {
        val next = if (distance == null) {
            _uiState.value.manualSettings.copy(focusAuto = true)
        } else {
            _uiState.value.manualSettings.copy(focusAuto = false, focusDistance = distance)
        }
        _uiState.update { it.copy(manualSettings = next) }
        cameraEngine.updateManualSettings(next)
    }

    fun toggleRawCapture() {
        val lens = _uiState.value.activeLens
        if (lens?.supportsRaw != true) {
            _uiState.update { it.copy(activeError = "RAW/DNG capture is not supported by this lens.") }
            return
        }
        val next = _uiState.value.manualSettings.copy(captureRaw = !_uiState.value.manualSettings.captureRaw)
        _uiState.update { it.copy(manualSettings = next) }
        cameraEngine.updateManualSettings(next)
    }

    fun onTapFocus(normX: Float, normY: Float) {
        cameraEngine.triggerFocus(normX, normY)
        _uiState.update {
            it.copy(
                focusPoint = Pair(normX, normY),
                focusReticleVisible = true,
                aeAfLocked = false
            )
        }
        scheduleFocusHide()
    }

    fun onLongPressAeAfLock(normX: Float, normY: Float) {
        cameraEngine.triggerFocus(normX, normY)
        cameraEngine.toggleAeAfLock(true)
        _uiState.update {
            it.copy(
                focusPoint = Pair(normX, normY),
                focusReticleVisible = true,
                aeAfLocked = true
            )
        }
        focusHideJob?.cancel()
    }

    fun onEvDragDelta(deltaFraction: Float) {
        val state = _uiState.value
        val span = (state.evRange.upper - state.evRange.lower).coerceAtLeast(1)
        val deltaSteps = (deltaFraction * span).toInt()
        if (deltaSteps != 0) {
            val next = (state.evIndex + deltaSteps).coerceIn(state.evRange.lower, state.evRange.upper)
            _uiState.update { it.copy(evIndex = next, focusReticleVisible = true) }
            cameraEngine.setExposureCompensation(next)
            if (!state.aeAfLocked) scheduleFocusHide()
        }
    }

    fun setEvIndex(index: Int) {
        val state = _uiState.value
        val next = index.coerceIn(state.evRange.lower, state.evRange.upper)
        _uiState.update { it.copy(evIndex = next) }
        cameraEngine.setExposureCompensation(next)
    }

    fun onShutterPressed() {
        val state = _uiState.value
        if (state.mode == CameraMode.VIDEO) {
            cameraEngine.toggleVideoRecording()
            return
        }
        if (state.captureProgressTotal > 0) return

        val countdown = state.timerOption.seconds
        if (countdown > 0 && state.timerCountdown == 0) {
            timerJob?.cancel()
            timerJob = viewModelScope.launch {
                for (sec in countdown downTo 1) {
                    _uiState.update { it.copy(timerCountdown = sec) }
                    delay(1000L)
                }
                _uiState.update { it.copy(timerCountdown = 0, shutterFlashTick = System.currentTimeMillis()) }
                cameraEngine.capturePhoto()
            }
        } else {
            _uiState.update { it.copy(shutterFlashTick = System.currentTimeMillis()) }
            cameraEngine.capturePhoto()
        }
    }

    fun togglePauseRecording() {
        cameraEngine.togglePauseRecording()
    }

    private fun startRecordingTimer() {
        recordingTimerJob?.cancel()
        recordingTimerJob = viewModelScope.launch {
            while (true) {
                delay(1000L)
                _uiState.update { it.copy(recordingSeconds = it.recordingSeconds + 1) }
            }
        }
    }

    private fun scheduleFocusHide() {
        focusHideJob?.cancel()
        focusHideJob = viewModelScope.launch {
            delay(3200L)
            if (!_uiState.value.aeAfLocked) {
                _uiState.update { it.copy(focusReticleVisible = false) }
            }
        }
    }

    fun refreshGallery() {
        viewModelScope.launch {
            val items = mediaSaver.loadLatestMedia()
            val latest = items.firstOrNull { !it.isRawDng }
            val thumb = latest?.let { mediaSaver.decodeThumbnail(it.uriString, 220) }
            _uiState.update { it.copy(galleryItems = items, latestThumbnail = thumb) }
        }
    }

    fun deleteMedia(media: CapturedMedia) {
        viewModelScope.launch {
            if (mediaSaver.deleteMedia(media.uriString)) {
                val remaining = _uiState.value.galleryItems.filterNot { it.uriString == media.uriString }
                val latest = remaining.firstOrNull { !it.isRawDng }
                val thumb = latest?.let { mediaSaver.decodeThumbnail(it.uriString, 220) }
                _uiState.update {
                    it.copy(
                        galleryItems = remaining,
                        latestThumbnail = thumb,
                        showGalleryViewer = remaining.isNotEmpty()
                    )
                }
            }
        }
    }
}
