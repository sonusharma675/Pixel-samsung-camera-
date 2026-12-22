package com.lumiere.camera.camera.engine

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.RectF
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.CaptureFailure
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.hardware.camera2.params.DynamicRangeProfiles
import android.hardware.camera2.params.MeteringRectangle
import android.hardware.camera2.params.OutputConfiguration
import android.hardware.camera2.params.RggbChannelVector
import android.hardware.camera2.params.SessionConfiguration
import android.media.Image
import android.media.ImageReader
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import com.lumiere.camera.camera.device.AspectRatioOption
import com.lumiere.camera.camera.device.CameraLensSpec
import com.lumiere.camera.camera.device.CameraMode
import com.lumiere.camera.camera.device.CameraSettings
import com.lumiere.camera.camera.device.CapturedMedia
import com.lumiere.camera.camera.device.DeviceProfile
import com.lumiere.camera.camera.device.FlashMode
import com.lumiere.camera.camera.device.ManualSettings
import com.lumiere.camera.camera.device.VideoQuality
import com.lumiere.camera.camera.device.WhiteBalancePreset
import com.lumiere.camera.processing.ColorPipelineMath
import com.lumiere.camera.processing.ImageProcessor
import com.lumiere.camera.processing.PhotographicStyleConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.Executor
import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit
import kotlin.math.roundToInt

/**
 * Direct Camera2 engine for Motorola Signature 5G (and Pixel/Samsung/generic Android).
 * Handles:
 * - Physical multi-camera switching (0.5x / 1x / 2x / 3x / 6x / Front 50MP AF)
 * - Smart HDR true exposure-bracketed burst fusion with sharp-anchor fallback
 * - Adaptive Night Mode multi-frame stacking with progress callback
 * - Portrait Mode face detection + optical bokeh processing
 * - Pro Mode RAW/DNG + JPEG dual capture, manual ISO, shutter, WB, focus
 * - Hardware-encoded Video (up to 4K@60/8K@30) with OIS+EIS, clean stereo AAC audio, pause/resume
 */
class CameraEngine(
    private val context: Context,
    private val deviceProfile: DeviceProfile,
    private val mediaSaver: MediaSaver,
    private val callbacks: Callbacks
) {
    interface Callbacks {
        fun onCaptureProgress(current: Int, total: Int, label: String)
        fun onMediaSaved(media: CapturedMedia)
        fun onExposureMetaUpdated(iso: Int, shutterNs: Long, evRange: Range<Int>, evStep: Float, avgLuma255: Float)
        fun onFacesDetected(facesNormalized: List<RectF>)
        fun onRecordingStateChanged(isRecording: Boolean, isPaused: Boolean)
        fun onStreamAspectChanged(widthPortrait: Int, heightPortrait: Int)
        fun onError(message: String)
    }

    private val tag = "LumiereCameraEngine"
    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var backgroundThread: HandlerThread? = null
    private var backgroundHandler: Handler? = null
    private val backgroundExecutor: Executor = Executor { cmd ->
        backgroundHandler?.post(cmd) ?: cmd.run()
    }
    private val openCloseLock = Semaphore(1)

    private var cameraDevice: CameraDevice? = null
    private var captureSession: CameraCaptureSession? = null
    private var previewRequestBuilder: CaptureRequest.Builder? = null
    private var characteristics: CameraCharacteristics? = null
    private var activeLens: CameraLensSpec? = null
    private var activeMode: CameraMode = CameraMode.PHOTO
    private var activeAspectRatio: AspectRatioOption = AspectRatioOption.RATIO_4_3
    private var previewSurface: Surface? = null

    private var jpegReader: ImageReader? = null
    private var rawReader: ImageReader? = null
    private var mediaRecorder: MediaRecorder? = null
    private var pendingVideoFile: File? = null
    private var isRecording = false
    private var isRecordingPaused = false

    private var currentZoomRatio = 1.0f
    private var currentEvIndex = 0
    private var evStepFloat = 1f / 3f
    private var evRange = Range(-6, 6)
    private var flashMode = FlashMode.OFF
    private var isAeAfLocked = false
    private var manualSettings = ManualSettings()
    private var cameraSettings = CameraSettings()
    private var activeStyle = PhotographicStyleConfig()
    private var activePortraitFStop = 2.8f
    private var activeVideoQuality = VideoQuality.UHD_4K_60
    private var latestFocusPoint = Pair(0.5f, 0.45f)
    private var latestOrientationDegrees = 0
    private var latestDetectedFaces = emptyList<RectF>()
    private var latestIso = 100
    private var latestExposureNs = 1_000_000_000L / 120L
    private var latestAvgLuma255 = 110f
    private var hdr10BitEnabled = false

    // Burst collection state
    private val burstFrames = mutableListOf<Bitmap>()
    private var expectedBurstCount = 0
    private var burstLabel = ""
    private var burstIsNight = false
    private var lastRawImage: Image? = null
    private var lastCaptureResult: TotalCaptureResult? = null
    private var pendingDualRaw = false
    private var pendingSingleCapture = false
    private var captureModeSnapshot = CameraMode.PHOTO
    private var captureAspectSnapshot = AspectRatioOption.RATIO_4_3

    fun startThread() {
        if (backgroundThread != null) return
        backgroundThread = HandlerThread("CameraBackground").also {
            it.start()
            backgroundHandler = Handler(it.looper)
        }
    }

    fun stopThread() {
        closeCamera()
        backgroundThread?.quitSafely()
        runCatching { backgroundThread?.join(800) }
        backgroundThread = null
        backgroundHandler = null
    }

    fun setPreviewSurface(surface: Surface) {
        previewSurface = surface
    }

    fun updateOrientation(degrees: Int) {
        latestOrientationDegrees = degrees
    }

    fun updateStyle(style: PhotographicStyleConfig) {
        activeStyle = style
    }

    fun updateCameraSettings(settings: CameraSettings) {
        val resChanged = settings.highDetailCapture != cameraSettings.highDetailCapture ||
            settings.aspectRatio != cameraSettings.aspectRatio
        cameraSettings = settings
        activeAspectRatio = settings.aspectRatio
        if (resChanged && activeLens != null && previewSurface != null && !isRecording) {
            createSession()
        } else {
            applyRepeatingRequest()
        }
    }

    fun updatePortraitFStop(fStop: Float) {
        activePortraitFStop = fStop
    }

    fun updateFlashMode(mode: FlashMode) {
        flashMode = mode
        applyRepeatingRequest()
    }

    fun updateVideoQuality(quality: VideoQuality, hdr10Bit: Boolean) {
        activeVideoQuality = quality
        hdr10BitEnabled = hdr10Bit
        val lens = activeLens
        val surface = previewSurface
        if (activeMode == CameraMode.VIDEO && lens != null && surface != null && !isRecording) {
            createSession()
        }
    }

    fun updateManualSettings(settings: ManualSettings) {
        val rawChanged = settings.captureRaw != manualSettings.captureRaw
        manualSettings = settings
        if (rawChanged && activeMode == CameraMode.PRO && !isRecording) {
            createSession()
        } else {
            applyRepeatingRequest()
        }
    }

    fun setZoomRatio(zoomRatio: Float) {
        val lens = activeLens ?: return
        val maxZ = lens.maxZoomRatio.coerceAtLeast(1f)
        val minZ = if (lens.useZoomRatio && lens.role.targetZoomRatio < 1f) 0.5f else 1.0f
        currentZoomRatio = zoomRatio.coerceIn(minZ, maxZ)
        applyRepeatingRequest()
    }

    fun setExposureCompensation(evIndex: Int) {
        currentEvIndex = evIndex.coerceIn(evRange.lower, evRange.upper)
        applyRepeatingRequest()
    }

    fun toggleAeAfLock(locked: Boolean) {
        isAeAfLocked = locked
        applyRepeatingRequest()
    }

    @SuppressLint("MissingPermission")
    fun openCamera(
        lens: CameraLensSpec,
        mode: CameraMode,
        aspectRatio: AspectRatioOption
    ) {
        startThread()
        val handler = backgroundHandler ?: return
        handler.post {
            val needReopen = cameraDevice == null || activeLens?.cameraId != lens.cameraId
            activeLens = lens
            activeMode = mode
            activeAspectRatio = aspectRatio
            currentZoomRatio = lens.zoomRatio.coerceAtLeast(
                if (lens.useZoomRatio && lens.role.targetZoomRatio < 1f) 0.5f else 1.0f
            )

            if (!needReopen && captureSession != null) {
                createSessionInternal()
                return@post
            }

            closeCameraInternal()
            try {
                if (!openCloseLock.tryAcquire(2500, TimeUnit.MILLISECONDS)) {
                    callbacks.onError("Camera busy — please retry.")
                    return@post
                }
                val chars = cameraManager.getCameraCharacteristics(lens.cameraId)
                characteristics = chars
                evRange = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_RANGE) ?: Range(-6, 6)
                evStepFloat = chars.get(CameraCharacteristics.CONTROL_AE_COMPENSATION_STEP)?.toFloat() ?: (1f / 3f)

                cameraManager.openCamera(
                    lens.cameraId,
                    object : CameraDevice.StateCallback() {
                        override fun onOpened(camera: CameraDevice) {
                            openCloseLock.release()
                            cameraDevice = camera
                            createSessionInternal()
                        }

                        override fun onDisconnected(camera: CameraDevice) {
                            openCloseLock.release()
                            camera.close()
                            cameraDevice = null
                        }

                        override fun onError(camera: CameraDevice, error: Int) {
                            openCloseLock.release()
                            camera.close()
                            cameraDevice = null
                            callbacks.onError("Camera open error ($error). Retrying may help.")
                        }
                    },
                    handler
                )
            } catch (e: CameraAccessException) {
                openCloseLock.release()
                callbacks.onError("Camera access denied: ${e.message}")
            } catch (e: Exception) {
                openCloseLock.release()
                callbacks.onError("Unable to open camera: ${e.message}")
            }
        }
    }

    fun closeCamera() {
        val handler = backgroundHandler
        if (handler != null) {
            handler.post { closeCameraInternal() }
        } else {
            closeCameraInternal()
        }
    }

    private fun closeCameraInternal() {
        if (isRecording) {
            runCatching { stopRecordingInternal() }
        }
        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { cameraDevice?.close() }
        cameraDevice = null
        runCatching { jpegReader?.close() }
        jpegReader = null
        runCatching { rawReader?.close() }
        rawReader = null
        runCatching { lastRawImage?.close() }
        lastRawImage = null
    }

    private fun createSession() {
        backgroundHandler?.post { createSessionInternal() }
    }

    private fun createSessionInternal() {
        val camera = cameraDevice ?: return
        val surface = previewSurface ?: return
        val chars = characteristics ?: return
        val lens = activeLens ?: return

        runCatching { captureSession?.close() }
        captureSession = null
        runCatching { jpegReader?.close() }
        jpegReader = null
        runCatching { rawReader?.close() }
        rawReader = null

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP) ?: return
        val jpegSize = pickBestJpegSize(map, activeAspectRatio, cameraSettings.highDetailCapture)
        val previewW = if (activeMode == CameraMode.VIDEO) activeVideoQuality.height else jpegSize.height
        val previewH = if (activeMode == CameraMode.VIDEO) activeVideoQuality.width else jpegSize.width
        scope.launch { callbacks.onStreamAspectChanged(previewW, previewH) }

        val outputConfigs = mutableListOf<OutputConfiguration>()
        val targetSurfaces = mutableListOf<Surface>()

        val previewConfig = OutputConfiguration(surface).apply {
            if (!lens.useZoomRatio && lens.physicalCameraId != null) {
                runCatching { setPhysicalCameraId(lens.physicalCameraId) }
            }
            if (activeMode == CameraMode.VIDEO && hdr10BitEnabled && lens.supportsHdr10BitVideo &&
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
            ) {
                dynamicRangeProfile = DynamicRangeProfiles.HLG10
            }
        }
        outputConfigs.add(previewConfig)
        targetSurfaces.add(surface)

        if (activeMode == CameraMode.VIDEO) {
            val rec = prepareMediaRecorder(lens, activeVideoQuality)
            if (rec != null) {
                mediaRecorder = rec
                val recSurface = rec.surface
                val recConfig = OutputConfiguration(recSurface).apply {
                    if (!lens.useZoomRatio && lens.physicalCameraId != null) {
                        runCatching { setPhysicalCameraId(lens.physicalCameraId) }
                    }
                    if (hdr10BitEnabled && lens.supportsHdr10BitVideo &&
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                    ) {
                        dynamicRangeProfile = DynamicRangeProfiles.HLG10
                    }
                }
                outputConfigs.add(recConfig)
                targetSurfaces.add(recSurface)
            }
        } else {
            val jReader = ImageReader.newInstance(jpegSize.width, jpegSize.height, ImageFormat.JPEG, 8)
            jReader.setOnImageAvailableListener({ reader ->
                val img = reader.acquireNextImage() ?: return@setOnImageAvailableListener
                handleJpegImage(img)
            }, backgroundHandler)
            jpegReader = jReader

            val jpegConfig = OutputConfiguration(jReader.surface).apply {
                if (!lens.useZoomRatio && lens.physicalCameraId != null) {
                    runCatching { setPhysicalCameraId(lens.physicalCameraId) }
                }
            }
            outputConfigs.add(jpegConfig)
            targetSurfaces.add(jReader.surface)

            if (activeMode == CameraMode.PRO && manualSettings.captureRaw && lens.supportsRaw) {
                val rawSizes = map.getOutputSizes(ImageFormat.RAW_SENSOR)
                val rawSize = rawSizes?.maxByOrNull { it.width.toLong() * it.height.toLong() }
                if (rawSize != null) {
                    val rReader = ImageReader.newInstance(rawSize.width, rawSize.height, ImageFormat.RAW_SENSOR, 2)
                    rReader.setOnImageAvailableListener({ reader ->
                        val img = reader.acquireNextImage() ?: return@setOnImageAvailableListener
                        handleRawImage(img)
                    }, backgroundHandler)
                    rawReader = rReader
                    val rawConfig = OutputConfiguration(rReader.surface).apply {
                        if (!lens.useZoomRatio && lens.physicalCameraId != null) {
                            runCatching { setPhysicalCameraId(lens.physicalCameraId) }
                        }
                    }
                    outputConfigs.add(rawConfig)
                    targetSurfaces.add(rReader.surface)
                }
            }
        }

        val template = if (activeMode == CameraMode.VIDEO) {
            CameraDevice.TEMPLATE_RECORD
        } else {
            CameraDevice.TEMPLATE_PREVIEW
        }
        val builder = runCatching { camera.createCaptureRequest(template) }.getOrNull() ?: return
        builder.addTarget(surface)
        previewRequestBuilder = builder

        val sessionConfig = SessionConfiguration(
            SessionConfiguration.SESSION_REGULAR,
            outputConfigs,
            backgroundExecutor,
            object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(session: CameraCaptureSession) {
                    if (cameraDevice == null) return
                    captureSession = session
                    applyRepeatingRequestInternal()
                }

                override fun onConfigureFailed(session: CameraCaptureSession) {
                    // Fallback without physicalCameraId/HLG10 if OEM firmware rejects specific pairing
                    if (lens.physicalCameraId != null || hdr10BitEnabled) {
                        Log.w(tag, "Retrying session without physical ID / HLG10")
                        hdr10BitEnabled = false
                        activeLens = lens.copy(physicalCameraId = null, useZoomRatio = true)
                        createSessionInternal()
                    } else {
                        callbacks.onError("Failed to configure camera session.")
                    }
                }
            }
        )

        runCatching { camera.createCaptureSession(sessionConfig) }
            .onFailure { callbacks.onError("Session error: ${it.message}") }
    }

    private fun applyRepeatingRequest() {
        backgroundHandler?.post { applyRepeatingRequestInternal() }
    }

    private fun applyRepeatingRequestInternal() {
        val session = captureSession ?: return
        val builder = previewRequestBuilder ?: return
        val lens = activeLens ?: return

        configureCommonControls(builder, lens, isRecordingMode = isRecording || activeMode == CameraMode.VIDEO)

        runCatching {
            session.setRepeatingRequest(builder.build(), repeatingCallback, backgroundHandler)
        }
    }

    private fun configureCommonControls(
        builder: CaptureRequest.Builder,
        lens: CameraLensSpec,
        isRecordingMode: Boolean
    ) {
        builder.set(CaptureRequest.CONTROL_MODE, CameraMetadata.CONTROL_MODE_AUTO)

        // OIS + EIS
        if (lens.hasOis) {
            builder.set(
                CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                if (!isRecordingMode || cameraSettings.videoStabilizationEnabled) CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON
                else CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_OFF
            )
        }
        builder.set(
            CaptureRequest.CONTROL_VIDEO_STABILIZATION_MODE,
            if (isRecordingMode && cameraSettings.videoStabilizationEnabled) CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_ON
            else CameraMetadata.CONTROL_VIDEO_STABILIZATION_MODE_OFF
        )

        // Seamless Android 11+ Zoom Ratio (maps smoothly 0.5x..100x across physical sensors)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.set(CaptureRequest.CONTROL_ZOOM_RATIO, currentZoomRatio)
        }

        // Video target FPS
        if (isRecordingMode) {
            val fps = activeVideoQuality.fps.coerceIn(24, 60)
            builder.set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(fps, fps))
        }

        // Focus mode
        if (activeMode == CameraMode.PRO && !manualSettings.focusAuto && lens.minFocusDistance > 0f) {
            builder.set(CaptureRequest.CONTROL_AF_MODE, CameraMetadata.CONTROL_AF_MODE_OFF)
            builder.set(
                CaptureRequest.LENS_FOCUS_DISTANCE,
                manualSettings.focusDistance.coerceIn(0f, lens.minFocusDistance)
            )
        } else {
            val afMode = if (isRecordingMode) {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_VIDEO
            } else {
                CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE
            }
            if (lens.hasAutofocus) builder.set(CaptureRequest.CONTROL_AF_MODE, afMode)
        }

        // Exposure: Manual (Pro) vs Auto + EV slider
        val useManualExposure = activeMode == CameraMode.PRO && lens.supportsManualSensor &&
            (!manualSettings.isoAuto || !manualSettings.shutterAuto)
        if (useManualExposure) {
            builder.set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
            val iso = if (manualSettings.isoAuto) latestIso else manualSettings.iso
            val expNs = if (manualSettings.shutterAuto) latestExposureNs else manualSettings.shutterSpeedNs
            builder.set(CaptureRequest.SENSOR_SENSITIVITY, iso.coerceIn(lens.isoMin, lens.isoMax))
            builder.set(CaptureRequest.SENSOR_EXPOSURE_TIME, expNs.coerceIn(lens.exposureMinNs, lens.exposureMaxNs))
        } else {
            val aeMode = when {
                isRecordingMode -> CameraMetadata.CONTROL_AE_MODE_ON
                flashMode == FlashMode.ON -> CameraMetadata.CONTROL_AE_MODE_ON_ALWAYS_FLASH
                flashMode == FlashMode.AUTO -> CameraMetadata.CONTROL_AE_MODE_ON_AUTO_FLASH
                else -> CameraMetadata.CONTROL_AE_MODE_ON
            }
            builder.set(CaptureRequest.CONTROL_AE_MODE, aeMode)
            builder.set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentEvIndex)
            builder.set(CaptureRequest.CONTROL_AE_LOCK, isAeAfLocked)
        }

        // White balance (Pro manual WB presets via color correction gains)
        if (activeMode == CameraMode.PRO && manualSettings.whiteBalancePreset != WhiteBalancePreset.AUTO) {
            val wb = manualSettings.whiteBalancePreset
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_OFF)
            builder.set(CaptureRequest.COLOR_CORRECTION_MODE, CameraMetadata.COLOR_CORRECTION_MODE_TRANSFORM_MATRIX)
            builder.set(CaptureRequest.COLOR_CORRECTION_GAINS, RggbChannelVector(wb.rGain * 1.8f, 1.0f, 1.0f, wb.bGain * 1.8f))
        } else {
            builder.set(CaptureRequest.CONTROL_AWB_MODE, CameraMetadata.CONTROL_AWB_MODE_AUTO)
        }

        // Flash torch in Video when set to ON
        builder.set(
            CaptureRequest.FLASH_MODE,
            if (isRecordingMode && flashMode == FlashMode.ON) CameraMetadata.FLASH_MODE_TORCH
            else CameraMetadata.FLASH_MODE_OFF
        )

        // Face detection for Portrait Mode optical bokeh
        val faceModes = characteristics?.get(CameraCharacteristics.STATISTICS_INFO_AVAILABLE_FACE_DETECT_MODES) ?: IntArray(0)
        if (activeMode == CameraMode.PORTRAIT && faceModes.contains(CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)) {
            builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_SIMPLE)
        } else {
            builder.set(CaptureRequest.STATISTICS_FACE_DETECT_MODE, CameraMetadata.STATISTICS_FACE_DETECT_MODE_OFF)
        }
    }

    private val repeatingCallback = object : CameraCaptureSession.CaptureCallback() {
        private var lastMetaPostMs = 0L

        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            val now = System.currentTimeMillis()
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: latestIso
            val expNs = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: latestExposureNs
            latestIso = iso
            latestExposureNs = expNs
            // Estimate scene luminance [0..255] inversely from ISO & exposure product
            val evProxy = (iso.toDouble() * (expNs / 1_000_000_000.0)).coerceAtLeast(0.05)
            latestAvgLuma255 = (255.0 / (1.0 + kotlin.math.sqrt(evProxy) * 0.42)).toFloat().coerceIn(8f, 220f)

            if (now - lastMetaPostMs > 180L) {
                lastMetaPostMs = now
                val capturedFaces = extractNormalizedFaces(result)
                latestDetectedFaces = capturedFaces
                scope.launch {
                    callbacks.onExposureMetaUpdated(iso, expNs, evRange, evStepFloat, latestAvgLuma255)
                    if (activeMode == CameraMode.PORTRAIT) {
                        callbacks.onFacesDetected(capturedFaces)
                    }
                }
            }
        }
    }

    private fun extractNormalizedFaces(result: CaptureResult): List<RectF> {
        val faces = result.get(CaptureResult.STATISTICS_FACES) ?: return emptyList()
        val sensorRect = characteristics?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return emptyList()
        if (sensorRect.width() <= 0 || sensorRect.height() <= 0) return emptyList()
        val isFront = activeLens?.isFront == true
        return faces.map { face ->
            val b = face.bounds
            // Map landscape sensor coordinates into portrait [0..1] viewfinder coordinates
            val left = 1f - (b.bottom.toFloat() / sensorRect.height())
            val right = 1f - (b.top.toFloat() / sensorRect.height())
            val top = b.left.toFloat() / sensorRect.width()
            val bottom = b.right.toFloat() / sensorRect.width()
            val finalLeft = if (isFront) 1f - right else left
            val finalRight = if (isFront) 1f - left else right
            RectF(
                finalLeft.coerceIn(0f, 1f),
                top.coerceIn(0f, 1f),
                finalRight.coerceIn(0f, 1f),
                bottom.coerceIn(0f, 1f)
            )
        }
    }

    fun triggerFocus(normX: Float, normY: Float) {
        latestFocusPoint = Pair(normX.coerceIn(0.05f, 0.95f), normY.coerceIn(0.05f, 0.95f))
        backgroundHandler?.post {
            val session = captureSession ?: return@post
            val builder = previewRequestBuilder ?: return@post
            val sensorRect = characteristics?.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) ?: return@post
            val lens = activeLens ?: return@post

            // Convert portrait normalized tap (normX, normY) to landscape sensor coordinates
            val mappedX = if (lens.isFront) normY else normY
            val mappedY = if (lens.isFront) normX else 1f - normX
            val cx = (mappedX * sensorRect.width()).roundToInt().coerceIn(0, sensorRect.width() - 1)
            val cy = (mappedY * sensorRect.height()).roundToInt().coerceIn(0, sensorRect.height() - 1)
            val half = (minOf(sensorRect.width(), sensorRect.height()) * 0.08f).roundToInt()
            val rect = Rect(
                (cx - half).coerceAtLeast(0),
                (cy - half).coerceAtLeast(0),
                (cx + half).coerceAtMost(sensorRect.width()),
                (cy + half).coerceAtMost(sensorRect.height())
            )
            val metering = arrayOf(MeteringRectangle(rect, MeteringRectangle.METERING_WEIGHT_MAX))

            builder.set(CaptureRequest.CONTROL_AF_REGIONS, metering)
            builder.set(CaptureRequest.CONTROL_AE_REGIONS, metering)
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_START)
            runCatching { session.capture(builder.build(), null, backgroundHandler) }
            builder.set(CaptureRequest.CONTROL_AF_TRIGGER, CameraMetadata.CONTROL_AF_TRIGGER_IDLE)
            applyRepeatingRequestInternal()
        }
    }

    private fun applyStillIspQuality(builder: CaptureRequest.Builder) {
        builder.set(CaptureRequest.NOISE_REDUCTION_MODE, CameraMetadata.NOISE_REDUCTION_MODE_HIGH_QUALITY)
        builder.set(CaptureRequest.EDGE_MODE, CameraMetadata.EDGE_MODE_HIGH_QUALITY)
        builder.set(CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE, CameraMetadata.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY)
        builder.set(CaptureRequest.SHADING_MODE, CameraMetadata.SHADING_MODE_HIGH_QUALITY)
        builder.set(CaptureRequest.HOT_PIXEL_MODE, CameraMetadata.HOT_PIXEL_MODE_HIGH_QUALITY)
        builder.set(CaptureRequest.TONEMAP_MODE, CameraMetadata.TONEMAP_MODE_HIGH_QUALITY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            val dcModes = characteristics?.get(CameraCharacteristics.DISTORTION_CORRECTION_AVAILABLE_MODES) ?: IntArray(0)
            if (dcModes.contains(CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY)) {
                builder.set(CaptureRequest.DISTORTION_CORRECTION_MODE, CameraMetadata.DISTORTION_CORRECTION_MODE_HIGH_QUALITY)
            }
        }
        builder.set(CaptureRequest.JPEG_QUALITY, cameraSettings.jpegQuality.quality.toByte())
    }

    fun capturePhoto() {
        backgroundHandler?.post {
            val camera = cameraDevice ?: return@post
            val session = captureSession ?: return@post
            val jReader = jpegReader ?: return@post
            val lens = activeLens ?: return@post

            captureModeSnapshot = activeMode
            captureAspectSnapshot = activeAspectRatio
            burstFrames.clear()
            pendingDualRaw = (activeMode == CameraMode.PRO && manualSettings.captureRaw && rawReader != null)

            when (activeMode) {
                CameraMode.NIGHT -> {
                    val frameCount = ColorPipelineMath.recommendedNightFrames(
                        latestAvgLuma255,
                        deviceProfile.defaultNightFrames
                    )
                    expectedBurstCount = frameCount
                    burstLabel = "Night Mode"
                    burstIsNight = true
                    pendingSingleCapture = false
                    scope.launch { callbacks.onCaptureProgress(0, frameCount, burstLabel) }

                    val requests = (0 until frameCount).map {
                        camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                            addTarget(jReader.surface)
                            configureCommonControls(this, lens, isRecordingMode = false)
                            set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, currentEvIndex)
                            applyStillIspQuality(this)
                            set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(lens))
                        }.build()
                    }
                    runCatching { session.captureBurst(requests, stillCaptureCallback, backgroundHandler) }
                        .onFailure { callbacks.onError("Night capture failed: ${it.message}") }
                }

                CameraMode.PHOTO -> {
                    if (!cameraSettings.smartHdrEnabled) {
                        expectedBurstCount = 1
                        pendingSingleCapture = true
                        val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                            addTarget(jReader.surface)
                            configureCommonControls(this, lens, isRecordingMode = false)
                            applyStillIspQuality(this)
                            set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(lens))
                        }
                        runCatching { session.capture(req.build(), stillCaptureCallback, backgroundHandler) }
                            .onFailure { callbacks.onError("Capture failed: ${it.message}") }
                        return@post
                    }

                    // True per-frame exposure bracketing using locked ISO + exact SENSOR_EXPOSURE_TIME
                    // avoids Snapdragon AE convergence lag that caused blurred/identical HDR frames.
                    val canExactBracket = lens.supportsManualSensor && flashMode == FlashMode.OFF && latestExposureNs > 0L
                    expectedBurstCount = 3
                    burstLabel = "Smart HDR"
                    burstIsNight = false
                    pendingSingleCapture = false
                    scope.launch { callbacks.onCaptureProgress(0, 3, burstLabel) }

                    val requests = if (canExactBracket) {
                        val baseExp = latestExposureNs.coerceIn(125_000L, 66_000_000L)
                        val lockedIso = latestIso.coerceIn(lens.isoMin, lens.isoMax)
                        val mults = listOf(0.42, 1.0, 2.0)
                        mults.map { m ->
                            val targetExp = (baseExp * m).toLong().coerceIn(lens.exposureMinNs, lens.exposureMaxNs.coerceAtMost(80_000_000L))
                            camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                addTarget(jReader.surface)
                                configureCommonControls(this, lens, isRecordingMode = false)
                                set(CaptureRequest.CONTROL_AE_MODE, CameraMetadata.CONTROL_AE_MODE_OFF)
                                set(CaptureRequest.SENSOR_SENSITIVITY, lockedIso)
                                set(CaptureRequest.SENSOR_EXPOSURE_TIME, targetExp)
                                applyStillIspQuality(this)
                                set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(lens))
                            }.build()
                        }
                    } else {
                        val evOffsets = listOf(
                            (currentEvIndex - (1.5f / evStepFloat).roundToInt()).coerceIn(evRange.lower, evRange.upper),
                            currentEvIndex,
                            (currentEvIndex + (1.0f / evStepFloat).roundToInt()).coerceIn(evRange.lower, evRange.upper)
                        )
                        evOffsets.map { ev ->
                            camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                                addTarget(jReader.surface)
                                configureCommonControls(this, lens, isRecordingMode = false)
                                set(CaptureRequest.CONTROL_AE_EXPOSURE_COMPENSATION, ev)
                                applyStillIspQuality(this)
                                set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(lens))
                            }.build()
                        }
                    }
                    runCatching { session.captureBurst(requests, stillCaptureCallback, backgroundHandler) }
                        .onFailure { callbacks.onError("Capture failed: ${it.message}") }
                }

                CameraMode.PORTRAIT, CameraMode.PRO -> {
                    expectedBurstCount = 1
                    pendingSingleCapture = true
                    val req = camera.createCaptureRequest(CameraDevice.TEMPLATE_STILL_CAPTURE).apply {
                        addTarget(jReader.surface)
                        if (pendingDualRaw) rawReader?.surface?.let { addTarget(it) }
                        configureCommonControls(this, lens, isRecordingMode = false)
                        applyStillIspQuality(this)
                        set(CaptureRequest.JPEG_ORIENTATION, computeJpegOrientation(lens))
                    }
                    runCatching { session.capture(req.build(), stillCaptureCallback, backgroundHandler) }
                        .onFailure { callbacks.onError("Capture failed: ${it.message}") }
                }

                CameraMode.VIDEO -> Unit
            }
        }
    }

    private val stillCaptureCallback = object : CameraCaptureSession.CaptureCallback() {
        override fun onCaptureCompleted(
            session: CameraCaptureSession,
            request: CaptureRequest,
            result: TotalCaptureResult
        ) {
            lastCaptureResult = result
            result.get(CaptureResult.SENSOR_SENSITIVITY)?.let { latestIso = it }
            result.get(CaptureResult.SENSOR_EXPOSURE_TIME)?.let { latestExposureNs = it }
            maybeSavePendingRaw()
        }

        override fun onCaptureFailed(
            session: CameraCaptureSession,
            request: CaptureRequest,
            failure: CaptureFailure
        ) {
            Log.w(tag, "Still frame capture failed: ${failure.reason}")
        }
    }

    private fun handleJpegImage(image: Image) {
        val lens = activeLens ?: run { image.close(); return }
        val buffer = image.planes[0].buffer
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        image.close()

        val shouldMirror = lens.isFront && cameraSettings.mirrorFrontCamera
        val targetAspectWtoH = captureAspectSnapshot.widthRatio.toFloat() / captureAspectSnapshot.heightRatio.toFloat()
        val decoded = mediaSaver.decodeAndRotateJpegBytes(
            bytes = bytes,
            orientationDegrees = 0,
            mirrorHorizontal = shouldMirror,
            targetAspectWidthToHeight = targetAspectWtoH
        ) ?: return

        val styleParams = activeStyle.resolvedParams(
            deviceWarmthBias = deviceProfile.defaultWarmthBias,
            deviceShadowLift = deviceProfile.defaultShadowLift,
            deviceHighlightRolloff = deviceProfile.defaultHighlightRolloff
        )
        val sharpStrength = cameraSettings.sharpnessProfile.strength
        val jpegQ = cameraSettings.jpegQuality.quality

        if (pendingSingleCapture) {
            pendingSingleCapture = false
            scope.launch {
                val finalBmp = if (captureModeSnapshot == CameraMode.PORTRAIT) {
                    callbacks.onCaptureProgress(1, 1, "Portrait Bokeh")
                    ImageProcessor.applyPortraitBokeh(
                        source = decoded,
                        faceRectsNormalized = latestDetectedFaces,
                        focusPointNormalized = latestFocusPoint,
                        fStop = activePortraitFStop,
                        params = styleParams,
                        skinProtection = deviceProfile.skinProtectionStrength
                    )
                } else {
                    ImageProcessor.applyPhotographicStyle(
                        source = decoded,
                        params = styleParams,
                        skinProtection = deviceProfile.skinProtectionStrength,
                        sharpenStrength = sharpStrength
                    )
                }
                val saved = mediaSaver.saveJpeg(
                    bitmap = finalBmp,
                    lens = lens,
                    iso = latestIso,
                    exposureTimeNs = latestExposureNs,
                    orientationDegrees = latestOrientationDegrees,
                    modeTag = captureModeSnapshot.label,
                    styleName = activeStyle.preset.label,
                    jpegQuality = jpegQ
                )
                if (finalBmp !== decoded) decoded.recycle()
                callbacks.onCaptureProgress(0, 0, "")
                saved?.let { callbacks.onMediaSaved(it) }
            }
            return
        }

        burstFrames.add(decoded)
        val captured = burstFrames.size
        val total = expectedBurstCount.coerceAtLeast(1)
        scope.launch { callbacks.onCaptureProgress(captured, total, burstLabel) }

        if (captured >= total) {
            val framesCopy = burstFrames.toList()
            burstFrames.clear()
            val isNight = burstIsNight
            scope.launch {
                callbacks.onCaptureProgress(total, total, if (isNight) "Stacking Night..." else "Fusing HDR...")
                val fused = if (isNight) {
                    ImageProcessor.fuseNightModeFrames(
                        frames = framesCopy,
                        params = styleParams,
                        skinProtection = deviceProfile.skinProtectionStrength,
                        sharpenStrength = (sharpStrength + 0.04f).coerceAtMost(0.42f)
                    )
                } else {
                    ImageProcessor.fuseSmartHdrFrames(
                        frames = framesCopy,
                        params = styleParams,
                        skinProtection = deviceProfile.skinProtectionStrength,
                        sharpenStrength = sharpStrength
                    )
                }
                framesCopy.forEach { if (!it.isRecycled) it.recycle() }
                val saved = mediaSaver.saveJpeg(
                    bitmap = fused,
                    lens = lens,
                    iso = latestIso,
                    exposureTimeNs = latestExposureNs,
                    orientationDegrees = latestOrientationDegrees,
                    modeTag = if (isNight) "NIGHT" else "HDR",
                    styleName = activeStyle.preset.label,
                    jpegQuality = jpegQ
                )
                callbacks.onCaptureProgress(0, 0, "")
                saved?.let { callbacks.onMediaSaved(it) }
            }
        }
    }

    private fun handleRawImage(image: Image) {
        lastRawImage?.close()
        lastRawImage = image
        maybeSavePendingRaw()
    }

    private fun maybeSavePendingRaw() {
        val raw = lastRawImage ?: return
        val result = lastCaptureResult ?: return
        val chars = characteristics ?: return
        lastRawImage = null
        pendingDualRaw = false
        val orient = latestOrientationDegrees
        scope.launch {
            val saved = mediaSaver.saveRawDng(raw, chars, result, orient)
            raw.close()
            saved?.let { callbacks.onMediaSaved(it) }
        }
    }

    fun toggleVideoRecording() {
        backgroundHandler?.post {
            if (isRecording) {
                stopRecordingInternal()
            } else {
                startRecordingInternal()
            }
        }
    }

    fun togglePauseRecording() {
        backgroundHandler?.post {
            if (!isRecording) return@post
            val rec = mediaRecorder ?: return@post
            if (isRecordingPaused) {
                runCatching { rec.resume(); isRecordingPaused = false }
            } else {
                runCatching { rec.pause(); isRecordingPaused = true }
            }
            scope.launch { callbacks.onRecordingStateChanged(isRecording, isRecordingPaused) }
        }
    }

    private fun startRecordingInternal() {
        val session = captureSession ?: return
        val camera = cameraDevice ?: return
        val surface = previewSurface ?: return
        val rec = mediaRecorder ?: run {
            callbacks.onError("Video recorder unavailable on this lens.")
            return
        }
        val lens = activeLens ?: return

        runCatching {
            val builder = camera.createCaptureRequest(CameraDevice.TEMPLATE_RECORD).apply {
                addTarget(surface)
                addTarget(rec.surface)
                configureCommonControls(this, lens, isRecordingMode = true)
            }
            previewRequestBuilder = builder
            session.setRepeatingRequest(builder.build(), repeatingCallback, backgroundHandler)
            rec.start()
            isRecording = true
            isRecordingPaused = false
            scope.launch { callbacks.onRecordingStateChanged(true, false) }
        }.onFailure {
            callbacks.onError("Could not start recording: ${it.message}")
            isRecording = false
            isRecordingPaused = false
            scope.launch { callbacks.onRecordingStateChanged(false, false) }
        }
    }

    private fun stopRecordingInternal() {
        val file = pendingVideoFile
        val qualityLabel = activeVideoQuality.label
        isRecording = false
        isRecordingPaused = false

        runCatching { mediaRecorder?.stop() }
        runCatching { mediaRecorder?.reset() }
        runCatching { mediaRecorder?.release() }
        mediaRecorder = null
        pendingVideoFile = null

        scope.launch {
            callbacks.onRecordingStateChanged(false, false)
            if (file != null) {
                val saved = mediaSaver.publishVideoToGallery(file, qualityLabel)
                saved?.let { callbacks.onMediaSaved(it) }
            }
        }
        // Re-create clean preview/next-video session
        createSessionInternal()
    }

    @Suppress("DEPRECATION")
    private fun prepareMediaRecorder(lens: CameraLensSpec, quality: VideoQuality): MediaRecorder? {
        return runCatching {
            val outFile = mediaSaver.createPendingVideoFile()
            pendingVideoFile = outFile
            val recorder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                MediaRecorder(context)
            } else {
                MediaRecorder()
            }
            recorder.apply {
                setAudioSource(MediaRecorder.AudioSource.CAMCORDER)
                setVideoSource(MediaRecorder.VideoSource.SURFACE)
                setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
                setOutputFile(outFile.absolutePath)
                setVideoEncodingBitRate(quality.bitrate)
                setVideoFrameRate(quality.fps.coerceAtMost(60))
                setVideoSize(quality.width, quality.height)
                setVideoEncoder(
                    if (deviceProfile.preferHevc10Bit || quality.width >= 3840) {
                        MediaRecorder.VideoEncoder.HEVC
                    } else {
                        MediaRecorder.VideoEncoder.H264
                    }
                )
                setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
                setAudioEncodingBitRate(256_000)
                setAudioSamplingRate(48_000)
                setAudioChannels(2)
                setOrientationHint(computeJpegOrientation(lens))
                prepare()
            }
        }.onFailure {
            Log.e(tag, "MediaRecorder prepare failed: ${it.message}")
            pendingVideoFile?.delete()
            pendingVideoFile = null
        }.getOrNull()
    }

    private fun pickBestJpegSize(
        map: android.hardware.camera2.params.StreamConfigurationMap,
        aspectRatio: AspectRatioOption,
        highDetail: Boolean
    ): Size {
        val sizes = map.getOutputSizes(ImageFormat.JPEG)?.filterNotNull().orEmpty()
        if (sizes.isEmpty()) return Size(1920, 1440)
        // Always prefer native 4:3 when shooting 1:1 (we center-crop cleanly in software)
        val targetRatio = if (aspectRatio == AspectRatioOption.RATIO_1_1) {
            4f / 3f
        } else {
            aspectRatio.widthRatio.toFloat() / aspectRatio.heightRatio.toFloat()
        }
        val matchingRatio = sizes.filter {
            val r = it.width.toFloat() / it.height.toFloat()
            kotlin.math.abs(r - targetRatio) < 0.08f
        }.ifEmpty { sizes }

        return if (highDetail) {
            matchingRatio.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(4096, 3072)
        } else {
            matchingRatio
                .filter { it.width <= 4608 }
                .maxByOrNull { it.width.toLong() * it.height.toLong() }
                ?: matchingRatio.maxByOrNull { it.width.toLong() * it.height.toLong() }
                ?: Size(1920, 1440)
        }
    }

    private fun computeJpegOrientation(lens: CameraLensSpec): Int {
        val sensorOrientation = characteristics?.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
        return if (lens.isFront) {
            (sensorOrientation - latestOrientationDegrees + 360) % 360
        } else {
            (sensorOrientation + latestOrientationDegrees) % 360
        }
    }
}
