package com.pixelcamera.iosstyle.camera

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Range
import androidx.camera.core.AspectRatio
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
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

    private var cameraProvider: ProcessCameraProvider? = null
    private var extensionsManager: ExtensionsManager? = null
    private var activeCamera: Camera? = null
    private var preview: Preview? = null
    private var imageCapture: ImageCapture? = null
    private var videoCapture: VideoCapture<Recorder>? = null
    private var activeRecording: Recording? = null
    private val captureExecutor = Executors.newSingleThreadExecutor()

    var minZoomRatio: Float = 1f
        private set
    var maxZoomRatio: Float = 8f
        private set
    var exposureRange: Range<Int> = Range(0, 0)
        private set
    var availableZoomPresets: List<Float> = listOf(1f, 2f)
        private set
    var isBokehExtensionSupported: Boolean = false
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

    fun bind(
        lifecycleOwner: LifecycleOwner,
        previewView: PreviewView,
        mode: CameraMode,
        lensFacing: Int,
        aspectRatioMode: AspectRatioMode,
        flashMode: FlashMode,
        videoResolution: VideoResolution,
        onZoomStateUpdated: (min: Float, max: Float, current: Float, presets: List<Float>) -> Unit,
        onExposureRangeUpdated: (Range<Int>) -> Unit,
        onError: (Throwable) -> Unit
    ) {
        val provider = cameraProvider ?: return
        try {
            provider.unbindAll()

            val baseSelector = CameraSelector.Builder()
                .requireLensFacing(lensFacing)
                .build()

            // Try real Pixel/Samsung hardware Bokeh extension in Portrait mode when available
            val extManager = extensionsManager
            isBokehExtensionSupported = extManager?.isExtensionAvailable(baseSelector, ExtensionMode.BOKEH) == true
            val selector = if (mode == CameraMode.PORTRAIT && isBokehExtensionSupported && extManager != null) {
                extManager.getExtensionEnabledCameraSelector(baseSelector, ExtensionMode.BOKEH)
            } else {
                baseSelector
            }

            val aspectStrategy = when (aspectRatioMode) {
                AspectRatioMode.RATIO_16_9 -> AspectRatioStrategy.RATIO_16_9_FALLBACK_AUTO_STRATEGY
                else -> AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY
            }
            val resSelector = ResolutionSelector.Builder()
                .setAspectRatioStrategy(aspectStrategy)
                .build()

            val previewUseCase = Preview.Builder()
                .setResolutionSelector(resSelector)
                .build()
                .also { it.surfaceProvider = previewView.surfaceProvider }
            preview = previewUseCase

            val cameraXFlash = when (flashMode) {
                FlashMode.OFF -> ImageCapture.FLASH_MODE_OFF
                FlashMode.AUTO -> ImageCapture.FLASH_MODE_AUTO
                FlashMode.ON -> ImageCapture.FLASH_MODE_ON
            }

            val imageCaptureUseCase = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .setFlashMode(cameraXFlash)
                .setResolutionSelector(resSelector)
                .build()
            imageCapture = imageCaptureUseCase

            val camera = if (mode == CameraMode.VIDEO) {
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

            activeCamera = camera
            applyTorchForVideo(mode, flashMode)

            val zState = camera.cameraInfo.zoomState.value
            minZoomRatio = (zState?.minZoomRatio ?: 1f).coerceAtLeast(0.5f)
            maxZoomRatio = (zState?.maxZoomRatio ?: 8f).coerceAtLeast(2f)
            val currentZoom = zState?.zoomRatio ?: 1f
            availableZoomPresets = buildZoomPresets(minZoomRatio, maxZoomRatio, lensFacing)
            onZoomStateUpdated(minZoomRatio, maxZoomRatio, currentZoom, availableZoomPresets)

            exposureRange = camera.cameraInfo.exposureState.exposureCompensationRange
            onExposureRangeUpdated(exposureRange)
        } catch (t: Throwable) {
            onError(t)
        }
    }

    private fun buildZoomPresets(min: Float, max: Float, lensFacing: Int): List<Float> {
        if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            return if (min <= 0.85f) listOf(0.8f, 1f) else listOf(1f)
        }
        val list = mutableListOf<Float>()
        if (min <= 0.72f) list.add(0.5f)
        list.add(1f)
        if (max >= 2f) list.add(2f)
        if (max >= 5f) list.add(5f)
        return list
    }

    fun setZoomRatio(ratio: Float) {
        val cam = activeCamera ?: return
        val clamped = ratio.coerceIn(minZoomRatio, maxZoomRatio)
        cam.cameraControl.setZoomRatio(clamped)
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
