package com.pixelcamera.iosstyle.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.media.MediaActionSound
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.view.PreviewView
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pixelcamera.iosstyle.R
import com.pixelcamera.iosstyle.camera.CameraController
import com.pixelcamera.iosstyle.camera.rememberHorizonRollDegrees
import com.pixelcamera.iosstyle.data.AspectRatioMode
import com.pixelcamera.iosstyle.data.CameraMode
import com.pixelcamera.iosstyle.data.CameraSettings
import com.pixelcamera.iosstyle.data.FlashMode
import com.pixelcamera.iosstyle.data.FocusPointState
import com.pixelcamera.iosstyle.data.GooglePhotosHelper
import com.pixelcamera.iosstyle.data.MediaItem
import com.pixelcamera.iosstyle.data.MediaRepository
import com.pixelcamera.iosstyle.data.PanoramaState
import com.pixelcamera.iosstyle.data.PhotoQualityMode
import com.pixelcamera.iosstyle.data.PhotographicStylePreset
import com.pixelcamera.iosstyle.data.PortraitLighting
import com.pixelcamera.iosstyle.data.SensorProfile
import com.pixelcamera.iosstyle.data.SettingsRepository
import com.pixelcamera.iosstyle.data.StyleAdjustment
import com.pixelcamera.iosstyle.data.TimerMode
import com.pixelcamera.iosstyle.data.VideoResolution
import com.pixelcamera.iosstyle.processing.ImageProcessor
import com.pixelcamera.iosstyle.ui.components.CameraBottomDeck
import com.pixelcamera.iosstyle.ui.components.CameraTopBar
import com.pixelcamera.iosstyle.ui.components.CaptureProcessingPill
import com.pixelcamera.iosstyle.ui.components.CountdownOverlay
import com.pixelcamera.iosstyle.ui.components.HorizonLevelIndicator
import com.pixelcamera.iosstyle.ui.components.PanoramaGuideOverlay
import com.pixelcamera.iosstyle.ui.components.PhotographicStylesPanel
import com.pixelcamera.iosstyle.ui.components.PortraitControlDeck
import com.pixelcamera.iosstyle.ui.components.PortraitLightingPreviewOverlay
import com.pixelcamera.iosstyle.ui.components.PortraitSubjectReticle
import com.pixelcamera.iosstyle.ui.components.RuleOfThirdsGrid
import com.pixelcamera.iosstyle.ui.components.SuperZoomRadarMinimap
import com.pixelcamera.iosstyle.ui.components.TapFocusReticle
import com.pixelcamera.iosstyle.ui.components.ZoomPillSelector
import com.pixelcamera.iosstyle.ui.theme.CameraColors
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

@Composable
fun CameraScreen(
    settingsRepository: SettingsRepository
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    val settings by settingsRepository.settingsFlow.collectAsState(initial = CameraSettings())

    // Runtime permission state
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var hasAudioPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        hasCameraPermission = result[Manifest.permission.CAMERA] == true || hasCameraPermission
        hasAudioPermission = result[Manifest.permission.RECORD_AUDIO] == true || hasAudioPermission
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            val perms = mutableListOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                perms.add(Manifest.permission.READ_MEDIA_IMAGES)
                perms.add(Manifest.permission.READ_MEDIA_VIDEO)
            }
            permLauncher.launch(perms.toTypedArray())
        }
    }

    if (!hasCameraPermission) {
        PermissionRequestView {
            permLauncher.launch(arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO))
        }
        return
    }

    // Core UI state
    val modes = remember { CameraMode.entries }
    var currentMode by remember { mutableStateOf(CameraMode.PHOTO) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashMode by remember { mutableStateOf(FlashMode.OFF) }
    var aspectRatio by remember { mutableStateOf(AspectRatioMode.RATIO_4_3) }
    var timerMode by remember { mutableStateOf(TimerMode.OFF) }
    var photoQualityMode by remember { mutableStateOf(PhotoQualityMode.PRO_MAX) }
    var isDrawerOpen by remember { mutableStateOf(false) }
    var isStylePadOpen by remember { mutableStateOf(false) }
    var isDepthSliderOpen by remember { mutableStateOf(true) } // Visible immediately in Portrait mode!
    var showZoomSlider by remember { mutableStateOf(false) }
    var showGallery by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    // Portrait state
    var portraitLighting by remember { mutableStateOf(PortraitLighting.STUDIO) }
    var apertureFStop by remember { mutableFloatStateOf(2.8f) }

    // Photographic Styles state
    var styleAdjustment by remember { mutableStateOf(StyleAdjustment()) }

    // Zoom & focus state (up to 100x Super Zoom!)
    var hardwareMinZoom by remember { mutableFloatStateOf(0.5f) }
    var hardwareMaxZoom by remember { mutableFloatStateOf(10f) }
    var currentZoom by remember { mutableFloatStateOf(1f) }
    var digitalZoomFactor by remember { mutableFloatStateOf(1f) }
    var zoomPresets by remember { mutableStateOf(listOf(0.5f, 1f, 2f, 3f, 10f, 30f, 100f)) }
    var exposureIndexRange by remember { mutableStateOf(android.util.Range(0, 0)) }
    var exposureValue by remember { mutableFloatStateOf(0f) }
    var focusPoint by remember { mutableStateOf<FocusPointState?>(null) }
    var sensorProfile by remember { mutableStateOf(SensorProfile()) }

    // Video & Pano & Capture feedback state
    var isRecording by remember { mutableStateOf(false) }
    var recordingDurationMs by remember { mutableLongStateOf(0L) }
    var countdownSec by remember { mutableIntStateOf(0) }
    var isCapturing by remember { mutableStateOf(false) }
    var processingLabel by remember { mutableStateOf<String?>(null) }
    var lastCapturedUri by remember { mutableStateOf<Uri?>(null) }
    var showPhotosChip by remember { mutableStateOf(false) }
    var shutterFlashAlpha by remember { mutableFloatStateOf(0f) }
    var flipRotationDeg by remember { mutableFloatStateOf(0f) }
    var panoramaState by remember { mutableStateOf(PanoramaState()) }
    val panoFrames = remember { mutableStateListOf<Bitmap>() }

    // Gallery cache
    var galleryItems by remember { mutableStateOf<List<MediaItem>>(emptyList()) }
    val shutterSound = remember { MediaActionSound().apply { load(MediaActionSound.SHUTTER_CLICK) } }
    val controller = remember { CameraController(context) }
    var cameraReady by remember { mutableStateOf(false) }

    val previewView = remember {
        PreviewView(context).apply {
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
            scaleType = PreviewView.ScaleType.FILL_CENTER
        }
    }

    val horizonRoll by rememberHorizonRollDegrees()

    LaunchedEffect(settings.defaultAspectRatio) {
        aspectRatio = settings.defaultAspectRatio
    }

    fun refreshGallery() {
        scope.launch {
            galleryItems = MediaRepository.loadCapturedMedia(context)
        }
    }

    LaunchedEffect(Unit) {
        refreshGallery()
        controller.initialize(
            onReady = { cameraReady = true },
            onError = { err ->
                Toast.makeText(context, "Camera error: ${err.localizedMessage}", Toast.LENGTH_LONG).show()
            }
        )
    }

    DisposableEffect(Unit) {
        onDispose {
            controller.release()
            shutterSound.release()
            panoFrames.forEach { it.recycle() }
            panoFrames.clear()
        }
    }

    // Bind CameraX with peak quality hints whenever lens/mode/resolution/50MP changes
    LaunchedEffect(
        cameraReady,
        currentMode,
        lensFacing,
        aspectRatio,
        settings.videoResolution,
        photoQualityMode,
        settings.highRes50MpMode
    ) {
        if (!cameraReady) return@LaunchedEffect
        controller.bind(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            mode = currentMode,
            lensFacing = lensFacing,
            aspectRatioMode = aspectRatio,
            flashMode = flashMode,
            videoResolution = settings.videoResolution,
            photoQualityMode = photoQualityMode,
            highRes50MpMode = settings.highRes50MpMode,
            onZoomStateUpdated = { minZ, maxHwZ, curZ, presets ->
                hardwareMinZoom = minZ
                hardwareMaxZoom = maxHwZ
                currentZoom = curZ
                digitalZoomFactor = 1f
                zoomPresets = presets
            },
            onExposureRangeUpdated = { range ->
                exposureIndexRange = range
                exposureValue = 0f
            },
            onSensorProfileUpdated = { profile ->
                sensorProfile = profile
            },
            onError = { err ->
                Toast.makeText(context, "Bind error: ${err.localizedMessage}", Toast.LENGTH_SHORT).show()
            }
        )
    }

    // Apply live Photographic Styles + Portrait Lighting ColorMatrix directly to PreviewView on API 31+
    LaunchedEffect(styleAdjustment, currentMode, portraitLighting) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val isPortrait = currentMode == CameraMode.PORTRAIT
            val matrix = ImageProcessor.buildColorMatrix(
                style = styleAdjustment,
                portraitMode = isPortrait,
                lighting = portraitLighting
            )
            if (isPortrait || !styleAdjustment.isDefault) {
                previewView.setRenderEffect(
                    RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(matrix))
                )
            } else {
                previewView.setRenderEffect(null)
            }
        }
    }

    LaunchedEffect(focusPoint?.timestampMs) {
        val fp = focusPoint ?: return@LaunchedEffect
        delay(4500L)
        if (focusPoint?.timestampMs == fp.timestampMs) focusPoint = null
    }

    LaunchedEffect(showPhotosChip) {
        if (showPhotosChip) {
            delay(4200L)
            showPhotosChip = false
        }
    }

    val animatedFlash by animateFloatAsState(
        targetValue = shutterFlashAlpha,
        animationSpec = tween(durationMillis = 110),
        label = "shutterFlash"
    )
    LaunchedEffect(shutterFlashAlpha) {
        if (shutterFlashAlpha > 0f) {
            delay(75L)
            shutterFlashAlpha = 0f
        }
    }

    // Panorama periodic frame capture loop
    LaunchedEffect(panoramaState.isCapturing) {
        if (!panoramaState.isCapturing) return@LaunchedEffect
        panoFrames.forEach { it.recycle() }
        panoFrames.clear()
        val maxFrames = 9
        for (i in 0 until maxFrames) {
            if (!panoramaState.isCapturing) break
            previewView.bitmap?.let { panoFrames.add(it) }
            panoramaState = panoramaState.copy(
                frameCount = panoFrames.size,
                progress = (i + 1).toFloat() / maxFrames,
                statusMessage = "Captured ${panoFrames.size}/$maxFrames · Pan steadily →"
            )
            delay(480L)
        }
        if (panoramaState.isCapturing) {
            panoramaState = panoramaState.copy(statusMessage = "Stitching panorama…")
            val uri = ImageProcessor.stitchAndSavePanorama(context, panoFrames.toList())
            panoFrames.forEach { it.recycle() }
            panoFrames.clear()
            panoramaState = PanoramaState()
            if (uri != null) {
                refreshGallery()
                lastCapturedUri = uri
                if (settings.autoOpenAfterCapture) {
                    GooglePhotosHelper.openMedia(context, uri, "image/jpeg")
                } else {
                    showPhotosChip = true
                }
            }
        }
    }

    fun applyTargetZoom(target: Float) {
        val clamped = target.coerceIn(hardwareMinZoom, CameraController.SUPER_ZOOM_MAX)
        currentZoom = clamped
        digitalZoomFactor = controller.applyZoom(clamped)
    }

    fun executePhotoCapture() {
        if (isCapturing) return
        isCapturing = true
        processingLabel = when {
            currentMode == CameraMode.PORTRAIT -> "Applying AI Background Blur…"
            digitalZoomFactor > 1.05f -> "Enhancing ${currentZoom.roundToInt()}× Super Zoom…"
            else -> "Capturing Full Detail…"
        }
        if (settings.shutterSound) {
            runCatching { shutterSound.play(MediaActionSound.SHUTTER_CLICK) }
        }
        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
        shutterFlashAlpha = 0.85f

        scope.launch {
            try {
                val bytes = controller.captureJpegBytes()
                val shouldMirror = lensFacing == CameraSelector.LENS_FACING_FRONT && settings.mirrorFrontCamera
                val uri = ImageProcessor.processAndSavePhoto(
                    context = context,
                    jpegBytes = bytes,
                    mode = currentMode,
                    aspectRatio = aspectRatio,
                    style = styleAdjustment,
                    lighting = portraitLighting,
                    apertureFStop = apertureFStop,
                    focusNormalizedX = focusPoint?.normalizedX ?: 0.5f,
                    focusNormalizedY = focusPoint?.normalizedY ?: 0.44f,
                    mirrorHorizontally = shouldMirror,
                    digitalZoomFactor = digitalZoomFactor,
                    detailSharpening = settings.detailSharpening
                )
                if (uri != null) {
                    refreshGallery()
                    lastCapturedUri = uri
                    if (settings.autoOpenAfterCapture) {
                        GooglePhotosHelper.openMedia(context, uri, "image/jpeg")
                    } else {
                        showPhotosChip = true
                    }
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Capture failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            } finally {
                processingLabel = null
                isCapturing = false
            }
        }
    }

    fun handleShutterClick() {
        when (currentMode) {
            CameraMode.VIDEO -> {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                if (isRecording) {
                    controller.stopVideoRecording()
                    isRecording = false
                    recordingDurationMs = 0L
                } else {
                    isRecording = true
                    recordingDurationMs = 0L
                    controller.startVideoRecording(
                        withAudio = hasAudioPermission,
                        onDurationTick = { recordingDurationMs = it },
                        onFinalized = { uri, err ->
                            isRecording = false
                            recordingDurationMs = 0L
                            if (uri != null) {
                                refreshGallery()
                                lastCapturedUri = uri
                                showPhotosChip = true
                            } else if (err != null) {
                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }
            CameraMode.PANO -> {
                if (panoramaState.isCapturing) {
                    scope.launch {
                        panoramaState = panoramaState.copy(isCapturing = false, statusMessage = "Stitching panorama…")
                        val uri = ImageProcessor.stitchAndSavePanorama(context, panoFrames.toList())
                        panoFrames.forEach { it.recycle() }
                        panoFrames.clear()
                        panoramaState = PanoramaState()
                        if (uri != null) {
                            refreshGallery()
                            lastCapturedUri = uri
                            if (settings.autoOpenAfterCapture) {
                                GooglePhotosHelper.openMedia(context, uri, "image/jpeg")
                            } else {
                                showPhotosChip = true
                            }
                        }
                    }
                } else {
                    panoramaState = PanoramaState(
                        isCapturing = true,
                        frameCount = 0,
                        progress = 0.05f,
                        statusMessage = "Pan slowly to the right →"
                    )
                }
            }
            else -> {
                if (timerMode == TimerMode.OFF) {
                    executePhotoCapture()
                } else if (countdownSec == 0) {
                    scope.launch {
                        for (sec in timerMode.seconds downTo 1) {
                            countdownSec = sec
                            delay(1000L)
                        }
                        countdownSec = 0
                        executePhotoCapture()
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CameraColors.Black)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            CameraTopBar(
                mode = currentMode,
                flashMode = flashMode,
                aspectRatio = aspectRatio,
                timerMode = timerMode,
                showGrid = settings.showGrid,
                videoResolution = settings.videoResolution,
                photoQualityMode = photoQualityMode,
                highRes50MpMode = settings.highRes50MpMode,
                isRecording = isRecording,
                recordingDurationMs = recordingDurationMs,
                isDrawerOpen = isDrawerOpen,
                isStylePadOpen = isStylePadOpen,
                hasActiveStyle = !styleAdjustment.isDefault,
                isDepthSliderOpen = isDepthSliderOpen,
                apertureFStop = apertureFStop,
                onCycleFlash = {
                    val vals = FlashMode.entries
                    flashMode = vals[(vals.indexOf(flashMode) + 1) % vals.size]
                    controller.setFlashMode(currentMode, flashMode)
                },
                onToggleDrawer = { isDrawerOpen = !isDrawerOpen },
                onToggleStylePad = {
                    isStylePadOpen = !isStylePadOpen
                    if (isStylePadOpen) isDepthSliderOpen = false
                },
                onToggleDepthSlider = {
                    isDepthSliderOpen = !isDepthSliderOpen
                    if (isDepthSliderOpen) isStylePadOpen = false
                },
                onCyclePhotoQuality = {
                    val vals = PhotoQualityMode.entries
                    photoQualityMode = vals[(vals.indexOf(photoQualityMode) + 1) % vals.size]
                },
                onToggleHighRes = {
                    scope.launch {
                        settingsRepository.update { it.copy(highRes50MpMode = !it.highRes50MpMode) }
                    }
                },
                onCycleVideoResolution = {
                    val vals = VideoResolution.entries
                    val next = vals[(vals.indexOf(settings.videoResolution) + 1) % vals.size]
                    scope.launch { settingsRepository.update { it.copy(videoResolution = next) } }
                },
                onCycleAspectRatio = {
                    val vals = AspectRatioMode.entries
                    aspectRatio = vals[(vals.indexOf(aspectRatio) + 1) % vals.size]
                },
                onCycleTimer = {
                    val vals = TimerMode.entries
                    timerMode = vals[(vals.indexOf(timerMode) + 1) % vals.size]
                },
                onToggleGrid = {
                    scope.launch { settingsRepository.update { it.copy(showGrid = !it.showGrid) } }
                },
                onOpenSettings = { showSettings = true }
            )

            // Center Rounded Viewfinder Container
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.Center
            ) {
                val frameModifier = when (aspectRatio) {
                    AspectRatioMode.RATIO_16_9 -> Modifier.fillMaxSize()
                    AspectRatioMode.RATIO_1_1 -> Modifier.fillMaxWidth().aspectRatio(1f)
                    AspectRatioMode.RATIO_4_3 -> Modifier.fillMaxWidth().aspectRatio(3f / 4f)
                }

                Box(
                    modifier = frameModifier
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.Black)
                        .pointerInput(Unit) {
                            detectTapGestures { offset ->
                                controller.focusAt(previewView, offset.x, offset.y)
                                focusPoint = FocusPointState(
                                    screenOffset = offset,
                                    normalizedX = (offset.x / size.width).coerceIn(0f, 1f),
                                    normalizedY = (offset.y / size.height).coerceIn(0f, 1f)
                                )
                            }
                        }
                        .pointerInput(hardwareMinZoom) {
                            detectTransformGestures { _, _, zoomChange, _ ->
                                applyTargetZoom(currentZoom * zoomChange)
                            }
                        }
                ) {
                    // Hybrid 100x live preview scaling matches captured digitalZoomFactor pixel-for-pixel
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer(
                                scaleX = digitalZoomFactor,
                                scaleY = digitalZoomFactor
                            )
                    )

                    if (currentMode == CameraMode.PORTRAIT) {
                        PortraitLightingPreviewOverlay(
                            lighting = portraitLighting,
                            focusX = focusPoint?.normalizedX ?: 0.5f,
                            focusY = focusPoint?.normalizedY ?: 0.44f
                        )
                    }

                    if (settings.showGrid) RuleOfThirdsGrid()

                    if (settings.showLevel && currentMode != CameraMode.PANO) {
                        HorizonLevelIndicator(
                            rollDegrees = horizonRoll,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    // 100x Super Zoom Radar Minimap in top-left corner when zoomed >= 10x
                    if (currentZoom >= 10f && currentMode != CameraMode.PANO) {
                        SuperZoomRadarMinimap(
                            currentZoom = currentZoom,
                            modifier = Modifier
                                .align(Alignment.TopStart)
                                .padding(12.dp)
                        )
                    }

                    // Subtle live processing pill (AI Portrait Bokeh / 100x Super Zoom)
                    processingLabel?.let { label ->
                        CaptureProcessingPill(
                            label = label,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                        )
                    }

                    // Quick "Open in Google Photos →" pill after capture when auto-open is off
                    if (showPhotosChip && lastCapturedUri != null && processingLabel == null) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xDD141416))
                                .border(0.8.dp, CameraColors.AppleYellow, RoundedCornerShape(18.dp))
                                .clickable {
                                    lastCapturedUri?.let {
                                        GooglePhotosHelper.openMedia(context, it, "image/jpeg")
                                    }
                                    showPhotosChip = false
                                }
                                .padding(horizontal = 14.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = "Open in Google Photos →",
                                color = CameraColors.AppleYellow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (currentMode == CameraMode.PORTRAIT && !isStylePadOpen) {
                        PortraitSubjectReticle(
                            lighting = portraitLighting,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(bottom = 52.dp)
                        )
                    }

                    focusPoint?.let { fp ->
                        TapFocusReticle(
                            focusPoint = fp,
                            exposureValue = exposureValue,
                            onExposureChange = { ev ->
                                exposureValue = ev
                                val range = exposureIndexRange
                                val idx = ((ev + 1f) / 2f * (range.upper - range.lower) + range.lower).roundToInt()
                                controller.setExposureCompensation(idx)
                            }
                        )
                    }

                    if (currentMode == CameraMode.PANO) {
                        PanoramaGuideOverlay(
                            state = panoramaState,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    if (countdownSec > 0) {
                        CountdownOverlay(
                            secondsRemaining = countdownSec,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    // 0.5x – 100x Super Zoom Pill Bar + optional logarithmic ruler slider
                    if (currentMode != CameraMode.PANO && !isStylePadOpen && currentMode != CameraMode.PORTRAIT) {
                        ZoomPillSelector(
                            presets = zoomPresets,
                            currentZoom = currentZoom,
                            minZoom = hardwareMinZoom,
                            maxZoom = CameraController.SUPER_ZOOM_MAX,
                            showSlider = showZoomSlider,
                            onToggleSlider = { showZoomSlider = !showZoomSlider },
                            onSelectZoom = { ratio ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                applyTargetZoom(ratio)
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 12.dp)
                        )
                    }

                    // Portrait Mode: ALWAYS-VISIBLE Background Blur f-stop slider + Lighting Wheel!
                    if (currentMode == CameraMode.PORTRAIT && !isStylePadOpen) {
                        PortraitControlDeck(
                            selectedLighting = portraitLighting,
                            isDepthSliderVisible = isDepthSliderOpen,
                            apertureFStop = apertureFStop,
                            isHardwareBokehActive = controller.isBokehExtensionSupported,
                            onSelectLighting = { lighting ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                portraitLighting = lighting
                            },
                            onApertureChange = { fStop ->
                                apertureFStop = fStop
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 8.dp)
                        )
                    }

                    if (animatedFlash > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = animatedFlash))
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isStylePadOpen && !isRecording,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                PhotographicStylesPanel(
                    adjustment = styleAdjustment,
                    onSelectPreset = { preset ->
                        styleAdjustment = styleAdjustment.copy(preset = preset)
                    },
                    onPadChange = { tone, color ->
                        styleAdjustment = styleAdjustment.copy(tone = tone, color = color)
                    },
                    onReset = {
                        styleAdjustment = StyleAdjustment(preset = PhotographicStylePreset.ALL.first(), tone = 0f, color = 0f)
                    }
                )
            }

            CameraBottomDeck(
                mode = currentMode,
                availableModes = modes,
                latestMedia = galleryItems.firstOrNull(),
                isRecording = isRecording,
                isPanoramaCapturing = panoramaState.isCapturing,
                flipRotationDeg = flipRotationDeg,
                onSelectMode = { next ->
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    currentMode = next
                    showZoomSlider = false
                    when (next) {
                        CameraMode.SELFIE -> lensFacing = CameraSelector.LENS_FACING_FRONT
                        CameraMode.PORTRAIT -> {
                            isDepthSliderOpen = true
                            isStylePadOpen = false
                        }
                        CameraMode.PANO -> {
                            lensFacing = CameraSelector.LENS_FACING_BACK
                            isStylePadOpen = false
                        }
                        else -> Unit
                    }
                },
                onShutterClick = ::handleShutterClick,
                onOpenGallery = {
                    val latest = galleryItems.firstOrNull()
                    if (settings.openInGooglePhotos && latest != null) {
                        GooglePhotosHelper.openMedia(context, latest.uri, latest.mimeType)
                    } else {
                        refreshGallery()
                        showGallery = true
                    }
                },
                onFlipCamera = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    flipRotationDeg += 180f
                    showZoomSlider = false
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }
                }
            )
        }

        if (showGallery) {
            GalleryScreen(
                items = galleryItems,
                onClose = { showGallery = false },
                onDeleteItem = { item ->
                    scope.launch {
                        if (MediaRepository.deleteMedia(context, item.uri)) refreshGallery()
                    }
                }
            )
        }

        if (showSettings) {
            CameraSettingsSheet(
                settings = settings,
                sensorProfile = sensorProfile,
                onUpdate = { transform ->
                    scope.launch { settingsRepository.update(transform) }
                },
                onDismiss = { showSettings = false }
            )
        }
    }
}

@Composable
private fun PermissionRequestView(onRequestPermission: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(CameraColors.Black)
            .padding(32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(id = R.drawable.app_icon_preview),
                contentDescription = "Camera icon",
                modifier = Modifier
                    .size(104.dp)
                    .clip(RoundedCornerShape(24.dp))
            )
            Spacer(Modifier.height(22.dp))
            Text(
                text = "Camera Access",
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Allow camera and microphone access to capture photos, portraits, panoramas, and video.",
                color = CameraColors.WhiteMuted,
                fontSize = 14.sp,
                textAlign = TextAlign.Center
            )
            Spacer(Modifier.height(28.dp))
            Button(
                onClick = onRequestPermission,
                colors = ButtonDefaults.buttonColors(
                    containerColor = CameraColors.AppleYellow,
                    contentColor = CameraColors.Black
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.height(48.dp)
            ) {
                Text(
                    text = "Allow Access",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
            }
        }
    }
}
