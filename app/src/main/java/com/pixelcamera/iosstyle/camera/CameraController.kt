package com.pixelcamera.iosstyle.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.hardware.camera2.CaptureRequest
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Range
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.extensions.ExtensionMode
import androidx.camera.extensions.ExtensionsManager
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.MediaStoreOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.Recording
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import com.pixelcamera.iosstyle.data.AspectRatioMode
import com.pixelcamera.iosstyle.data.CameraMode
import com.pixelcamera.iosstyle.data.FlashMode
import com.pixelcamera.iosstyle.data.MediaRepository
import com.pixelcamera.iosstyle.data.PhotoQualityMode
import com.pixelcamera.iosstyle.data.SensorProfile
import com.pixelcamera.iosstyle.data.VideoResolution
import kotlinx.coroutines.suspendCancellableCoroutine
import java.nio.ByteBuffer
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

class CameraController(private val context: Context) {

    companion object {
        const val SUPER_ZOOM_MAX = 100f
    }

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var activeCamera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private val captureExecutor = Executors.newSingleThreadExecutor()

    var hardwareMinZoom: Float = 1f
        private set
    var hardwareMaxZoom: Float = 10f
        private set
    var exposureRange: Range<Int> = Range(0, 0)
        private set
    var availableZoomPresets: List<Float> = listOf(0.5f, 1f, 2f, 3f, 10f, 30f, 100f)
        private set
    var isBokehExtensionSupported: Boolean = false
        private set
    var isHdrExtensionSupported: Boolean = false
        private set
    var isNightExtensionSupported: Boolean = false
        private set
    var currentSensorProfile: SensorProfile = SensorProfile()
        private set

    fun initialize(onReady: () -> Unit, onError: (Throwable) -> Unit) {
        val providerFuture = ProcessCameraProvider.getInstance(context)
        providerFuture.addListener({
            try {
                val provider = providerFuture.get()
                cameraProvider = provider
                val extFuture = ExtensionsManager.getInstanceAsync(context, provider)
                extFuture.addListener({
                    runCatching { extensionsManager = extFuture.get() }
                    onReady()
                }, ContextCompat.getMainExecutor(context))
            } catch (t: Throwable) {
                onError(t)
            }
        }, ContextCompat.getMainExecutor(context))
    }

    @OptIn(ExperimentalCamera2Interop::class)
    fun bind(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        mode: CameraMode,
        lensFacing: Int,
        aspectRatioMode: AspectRatioMode,
        flashMode: FlashMode,
        videoResolution: VideoResolution,
        photoQualityMode: PhotoQualityMode,
        highRes50MpMode: Boolean,
        onZoomStateUpdated: (min: Float, maxHardware: Float, current: Float, presets: List<Float>) -> Unit,
        onExposureRangeUpdated: (Range<Int>) -> Unit,
        onSensorProfileUpdated: (SensorProfile) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val provider = cameraProvider ?: return
        try {
            provider.unbindAll()

            val baseSelector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            val extManager = extensionsManager
            isBokehExtensionSupported = extManager?.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH) == true
            isHdrExtensionSupported = extManager?.isExtensionAvailable(baseSelector, ExtensionMode.HDR) == true
            isNightExtensionSupported = extManager?.isExtensionAvailable(baseSelector, ExtensionMode.NIGHT) == true

            // Only engage vendor CameraX Extensions when explicitly selected or in Portrait Bokeh.
            // Regular Photo PRO_MAX uses direct Camera2 MAXIMIZE_QUALITY + full-res ISP controls
            // to pull peak sharpness out of Sony LYT-828 & LYT-600.
            val selector = when {
                mode == CameraMode.PORTRAIT && isBokehExtensionSupported && extManager != null -> {
                    extManager.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.BOKEH)
                }
                (mode == CameraMode.PHOTO || mode == CameraMode.SELFIE) &&
                    photoQualityMode == PhotoQualityMode.HDR &&
                    isHdrExtensionSupported && extManager != null -> {
                    extManager.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.HDR)
                }
                (mode == CameraMode.PHOTO || mode == CameraMode.SELFIE) &&
                    photoQualityMode == PhotoQualityMode.NIGHT &&
                    isNightExtensionSupported && extManager != null -> {
                    extManager.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.NIGHT)
                }
                else -> baseSelector
            }

            val aspectStrategy = when (aspectRatioMode) {
                AspectRatioMode.RATIO_16_9 -> AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                else -> AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            }

            // Pick the ABSOLUTE HIGHEST available sensor resolution so zooming into captured photos stays sharp!
            val captureResSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(aspectStrategy)
                .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                .build()

            val previewResSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(aspectStrategy)
                .build()

            val previewUseCase = Preview.Builder()
                .setResolutionSelector(previewResSelector)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            preview = previewUseCase

            val cameraXFlash = when (flashMode) {
                FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
                FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                FlashMode.ON -> ImageCapture.FLASH_MODE_ON
            }

            val imageCaptureBuilder = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setJpegQuality(100)
                .setFlashMode(cameraXFlash)
                .setResolutionSelector(captureResSelector)

            // Apply peak-quality Camera2 ISP pipeline hints for Sony LYT-828 / LYT-600 / LYT-500
            val usingExtension = selector !== baseSelector
            if (!usingExtension) {
                val extender = Camera2Interop.Extender(imageCaptureBuilder)
                extender.setCaptureRequestOption(
                    CaptureRequest.CONTROL_MODE,
                    CaptureRequest.CONTROL_MODE_AUTO
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.EDGE_MODE,
                    CaptureRequest.EDGE_MODE_HIGH_QUALITY
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.NOISE_REDUCTION_MODE,
                    CaptureRequest.NOISE_REDUCTION_MODE_HIGH_QUALITY
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE,
                    CaptureRequest.COLOR_CORRECTION_ABERRATION_MODE_HIGH_QUALITY
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.HOT_PIXEL_MODE,
                    CaptureRequest.HOT_PIXEL_MODE_HIGH_QUALITY
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.SHADING_MODE,
                    CaptureRequest.SHADING_MODE_HIGH_QUALITY
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.TONEMAP_MODE,
                    CaptureRequest.TONEMAP_MODE_HIGH_QUALITY
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.JPEG_QUALITY,
                    100.toByte()
                )
                extender.setCaptureRequestOption(
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE,
                    CaptureRequest.LENS_OPTICAL_STABILIZATION_MODE_ON
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && highRes50MpMode) {
                    runCatching {
                        extender.setCaptureRequestOption(
                            CaptureRequest.SENSOR_PIXEL_MODE,
                            CaptureRequest.SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION
                        )
                    }
                }
            }

            val imageCaptureUseCase = imageCaptureBuilder.build()
            imageCapture = imageCaptureUseCase

            val camera = bindUseCasesSafely(
                provider = provider,
                lifecycleOwner = lifecycleOwner,
                selector = selector,
                fallbackSelector = baseSelector,
                mode = mode,
                videoResolution = videoResolution,
                previewUseCase = previewUseCase,
                imageCaptureUseCase = imageCaptureUseCase,
                aspectStrategy = aspectStrategy,
                cameraXFlash = cameraXFlash
            )

            activeCamera = camera
            applyTorchForVideo(mode, flashMode)

            val zState = camera.cameraInfo.zoomState.value
            hardwareMinZoom = (zState?.minZoomRatio ?: 1f).coerceAtLeast(0.5f)
            hardwareMaxZoom = (zState?.maxZoomRatio ?: 10f).coerceAtLeast(2f)
            val currentZoom = zState?.zoomRatio ?: 1f

            // Inspect physical Camera2 hardware details for Motorola Signature / Pixel / Samsung
            val cameraId = runCatching { Camera2CameraInfo.from(camera.cameraInfo).cameraId }.getOrNull()
            if (cameraId != null) {
                currentSensorProfile = CameraHardwareInfo.inspectCamera(
                    context = context,
                    cameraId = cameraId,
                    lensFacing = lensFacing,
                    supportsHdrExt = isHdrExtensionSupported,
                    supportsNightExt = isNightExtensionSupported,
                    supportsBokehExt = isBokehExtensionSupported
                )
                onSensorProfileUpdated(currentSensorProfile)
            }

            availableZoomPresets = buildZoomPresets(hardwareMinZoom, lensFacing)
            onZoomStateUpdated(hardwareMinZoom, hardwareMaxZoom, currentZoom, availableZoomPresets)

            exposureRange = camera.cameraInfo.exposureState.exposureCompensationRange
            onExposureRangeUpdated(exposureRange)
        } catch (t: Throwable) {
            onError(t)
        }
    }

    private fun bindUseCasesSafely(
        provider: ProcessCameraProvider,
        lifecycleOwner: LifecycleOwner,
        selector: CameraSelector,
        fallbackSelector: CameraSelector,
        mode: CameraMode,
        videoResolution: VideoResolution,
        previewUseCase: Preview,
        imageCaptureUseCase: ImageCapture,
        aspectStrategy: AspectRatioStrategy,
        cameraXFlash: Int
    ): Camera {
        return try {
            if (mode == CameraMode.VIDEO) {
                val quality = when (videoResolution) {
                    VideoResolution.UHD_60, VideoResolution.UHD_30 -> Quality.UHD
                    VideoResolution.FHD_60, VideoResolution.FHD_30 -> Quality.FHD
                }
                val recorder = Recorder.Builder()
                    .setQualitySelector(QualitySelector.from(quality))
                    .build()
                val videoCaptureUseCase = VideoCapture.withOutput(recorder)
                videoCapture = videoCaptureUseCase
                provider.bindToLifecycle(lifecycleOwner, selector, previewUseCase, videoCaptureUseCase)
            } else {
                videoCapture = null
                provider.bindToLifecycle(lifecycleOwner, selector, previewUseCase, imageCaptureUseCase)
            }
        } catch (_: Throwable) {
            // Safe fallback without Camera2 MAX_RESOLUTION / extension if HAL rejects combo
            provider.unbindAll()
            val safeCapture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY)
                .setJpegQuality(100)
                .setFlashMode(cameraXFlash)
                .setResolutionSelector(
                    ResolutionSelector.Builder()
                        .setAspectRatioStrategy(aspectStrategy)
                        .setResolutionStrategy(ResolutionStrategy.HIGHEST_AVAILABLE_STRATEGY)
                        .build()
                )
                .build()
            imageCapture = safeCapture
            videoCapture = null
            provider.bindToLifecycle(lifecycleOwner, fallbackSelector, previewUseCase, safeCapture)
        }
    }

    private fun buildZoomPresets(min: Float, lensFacing: Int): List<Float> {
        if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            return if (min <= 0.85f) listOf(0.8f, 1f, 2f) else listOf(1f, 2f)
        }
        val list = mutableListOf<Float>()
        if (min <= 0.72f) list.add(0.5f)
        list.add(1f)
        list.add(2f)
        list.add(3f) // Native Sony LYT-600 3x periscope optical lens on Motorola Signature!
        list.add(10f)
        list.add(30f)
        list.add(100f) // Hybrid 100x Super Zoom
        return list
    }

    /**
     * Applies hybrid 100x zoom: drives real optical/logical CameraX lenses up to hardwareMaxZoom,
     * and returns any extra digital zoom factor (1.0f .. 100f / hardwareMaxZoom) to apply via
     * high-precision preview scaling & full-resolution crop + unsharp mask on capture!
     */
    fun applyZoom(targetZoom: Float): Float {
        val clampedTarget = targetZoom.coerceIn(hardwareMinZoom, SUPER_ZOOM_MAX)
        val hwTarget = clampedTarget.coerceAtMost(hardwareMaxZoom)
        activeCamera?.cameraControl?.setZoomRatio(hwTarget)
        return (clampedTarget / hwTarget).coerceAtLeast(1f)
    }

    fun setFlashMode(mode: CameraMode, flashMode: FlashMode) {
        imageCapture?.flashMode = when (flashMode) {
            FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
            FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
            FlashMode.ON -> ImageCapture.FLASH_MODE_ON
        }
        applyTorchForVideo(mode, flashMode)
    }

    private fun applyTorchForVideo(mode: CameraMode, flashMode: FlashMode) {
        val cam = activeCamera ?: return
        if (cam.cameraInfo.hasFlashUnit()) {
            cam.cameraControl.enableTorch(mode == CameraMode.VIDEO && flashMode == FlashMode.ON)
        }
    }

    fun focusAt(previewView: PreviewView, x: Float, y: Float) {
        val cam = activeCamera ?: return
        val point = previewView.meteringPointFactory.createPoint(x, y)
        val action = FocusMeteringAction.Builder(point, FocusMeteringAction.FLAG_AF or FocusMeteringAction.FLAG_AE)
            .setAutoCancelDuration(4, TimeUnit.SECONDS)
            .build()
        cam.cameraControl.startFocusAndMetering(action)
    }

    fun setExposureCompensation(index: Int) {
        val cam = activeCamera ?: return
        if (!cam.cameraInfo.exposureState.isExposureCompensationSupported) return
        val range = cam.cameraInfo.exposureState.exposureCompensationRange
        cam.cameraControl.setExposureCompensationIndex(index.coerceIn(range.lower, range.upper))
    }

    suspend fun captureJpegBytes(): ByteArray = suspendCancellableCoroutine { cont ->
        val capture = imageCapture
        if (capture == null) {
            cont.resumeWithException(IllegalStateException("ImageCapture not bound"))
            return@suspendCancellableCoroutine
        }
        capture.takePicture(
            captureExecutor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    try {
                        val buffer: ByteBuffer = image.planes[0].buffer
                        val bytes = ByteArray(buffer.remaining())
                        buffer.get(bytes)
                        image.close()
                        if (cont.isActive) cont.resume(bytes)
                    } catch (e: Exception) {
                        image.close()
                        if (cont.isActive) cont.resumeWithException(e)
                    }
                }

                override fun onError(exception: ImageCaptureException) {
                    if (cont.isActive) cont.resumeWithException(exception)
                }
            }
        )
    }

    @SuppressLint("MissingPermission")
    fun startVideoRecording(
        withAudio: Boolean,
        onDurationTick: (Long) -> Unit,
        onFinalized: (Uri?, String?) -> Unit
    ) {
        val vc = videoCapture ?: run {
            onFinalized(null, "Video capture unavailable")
            return
        }
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val contentValues = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, "VID_${stamp}.mp4")
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Video.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DCIM}/${MediaRepository.ALBUM_FOLDER}"
                )
            }
        }
        val options = MediaStoreOutputOptions.Builder(
            context.contentResolver,
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        ).setContentValues(contentValues).build()

        val pending = vc.output.prepareRecording(context, options)
        if (withAudio) pending.withAudioEnabled()

        activeRecording = pending.start(ContextCompat.getMainExecutor(context)) { event ->
            when (event) {
                is VideoRecordEvent.Status -> {
                    onDurationTick(event.recordingStats.recordedDurationNanos / 1_000_000L)
                }
                is VideoRecordEvent.Finalize -> {
                    activeRecording = null
                    if (event.hasError()) {
                        onFinalized(null, "Recording stopped (code ${event.error})")
                    } else {
                        onFinalized(event.outputResults.outputUri, null)
                    }
                }
            }
        }
    }

    fun stopVideoRecording() {
        activeRecording?.stop()
        activeRecording = null
    }

    fun release() {
        activeRecording?.stop()
        activeRecording = null
        captureExecutor.shutdown()
    }
}
