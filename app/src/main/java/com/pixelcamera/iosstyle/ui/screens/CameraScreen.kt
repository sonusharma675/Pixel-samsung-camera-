package com.pixelcamera.iosstyle.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.media.MediaActionSound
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.pixelcamera.iosstyle.R
import com.pixelcamera.iosstyle.camera.CameraController
import com.pixelcamera.iosstyle.camera.rememberHorizonRollDegrees
import com.pixelcamera.iosstyle.data.AspectRatioMode
import com.pixelcamera.iosstyle.data.CameraMode
import com.pixelcamera.iosstyle.data.CameraSettings
import com.pixelcamera.iosstyle.data.FlashMode
import com.pixelcamera.iosstyle.data.FocusPointState
import com.pixelcamera.iosstyle.data.MediaItem
import com.pixelcamera.iosstyle.data.MediaRepository
import com.pixelcamera.iosstyle.data.PanoramaState
import com.pixelcamera.iosstyle.data.PhotographicStylePreset
import com.pixelcamera.iosstyle.data.PortraitLighting
import com.pixelcamera.iosstyle.data.SettingsRepository
import com.pixelcamera.iosstyle.data.StyleAdjustment
import com.pixelcamera.iosstyle.data.TimerMode
import com.pixelcamera.iosstyle.data.VideoResolution
import com.pixelcamera.iosstyle.processing.ImageProcessor
import com.pixelcamera.iosstyle.ui.components.CameraBottomDeck
import com.pixelcamera.iosstyle.ui.components.CameraTopBar
import com.pixelcamera.iosstyle.ui.components.CountdownOverlay
import com.pixelcamera.iosstyle.ui.components.HorizonLevelIndicator
import com.pixelcamera.iosstyle.ui.components.PanoramaGuideOverlay
import com.pixelcamera.iosstyle.ui.components.PhotographicStylesPanel
import com.pixelcamera.iosstyle.ui.components.PortraitControlDeck
import com.pixelcamera.iosstyle.ui.components.PortraitLightingPreviewOverlay
import com.pixelcamera.iosstyle.ui.components.PortraitSubjectReticle
import com.pixelcamera.iosstyle.ui.components.RuleOfThirdsGrid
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
    var isDrawerOpen by remember { mutableStateOf(false) }
    var isStylePadOpen by remember { mutableStateOf(false) }
    var isDepthSliderOpen by remember { mutableStateOf(false) }
    var showGallery by remember { mutableStateOf(false) }
    var showSettings by remember { mutableStateOf(false) }

    // Portrait state
    var portraitLighting by remember { mutableStateOf(PortraitLighting.STUDIO) }
    var apertureFStop by remember { mutableFloatStateOf(2.8f) }

    // Photographic Styles state
    var styleAdjustment by remember { mutableStateOf(StyleAdjustment()) }

    // Zoom & focus state
    var minZoom by remember { mutableFloatStateOf(1f) }
    var maxZoom by remember { mutableFloatStateOf(8f) }
    var currentZoom by remember { mutableFloatStateOf(1f) }
    var zoomPresets by remember { mutableStateOf(listOf(1f, 2f)) }
    var exposureIndexRange by remember { mutableStateOf(android.util.Range(0, 0)) }
    var exposureValue by remember { mutableFloatStateOf(0f) }
    var focusPoint by remember { mutableStateOf<FocusPointState?>(null) }

    // Video & Pano & Capture feedback state
    var isRecording by remember { mutableStateOf(false) }
    var recordingDurationMs by remember { mutableLongStateOf(0L) }
    var countdownSec by remember { mutableIntStateOf(0) }
    var isCapturing by remember { mutableStateOf(false) }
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

    // Sync default aspect ratio from DataStore initially
    LaunchedEffect(settings.defaultAspectRatio) {
        aspectRatio = settings.defaultAspectRatio
    }

    // Load gallery items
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

    // Bind CameraX whenever mode, lens, aspect ratio, or video resolution changes
    LaunchedEffect(cameraReady, currentMode, lensFacing, aspectRatio, settings.videoResolution) {
        if (!cameraReady) return@LaunchedEffect
        controller.bind(
            lifecycleOwner = lifecycleOwner,
            previewView = previewView,
            mode = currentMode,
            lensFacing = lensFacing,
            aspectRatioMode = aspectRatio,
            flashMode = flashMode,
            videoResolution = settings.videoResolution,
            onZoomStateUpdated = { minZ, maxZ, curZ, presets ->
                minZoom = minZ
                maxZoom = maxZ
                currentZoom = curZ
                zoomPresets = presets
            },
            onExposureRangeUpdated = { range ->
                exposureIndexRange = range
                exposureValue = 0f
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

    // Auto-hide tap-to-focus square after 4.5s
    LaunchedEffect(focusPoint?.timestampMs) {
        val fp = focusPoint ?: return@LaunchedEffect
        delay(4500L)
        if (focusPoint?.timestampMs == fp.timestampMs) {
            focusPoint = null
        }
    }

    // Shutter blink decay
    val animatedFlash by animateFloatAsState(
        targetValue = shutterFlashAlpha,
        animationSpec = tween(durationMillis = 120),
        label = "shutterFlash"
    )
    LaunchedEffect(shutterFlashAlpha) {
        if (shutterFlashAlpha > 0f) {
            delay(80L)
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
            val frame = previewView.bitmap
            if (frame != null) {
                panoFrames.add(frame)
            }
            val progress = (i + 1).toFloat() / maxFrames
            panoramaState = panoramaState.copy(
                frameCount = panoFrames.size,
                progress = progress,
                statusMessage = "Captured ${panoFrames.size}/$maxFrames · Pan steadily →"
            )
            delay(480L)
        }
        // Finish stitching automatically
        if (panoramaState.isCapturing) {
            panoramaState = panoramaState.copy(statusMessage = "Stitching panorama…")
            val uri = ImageProcessor.stitchAndSavePanorama(context, panoFrames.toList())
            panoFrames.forEach { it.recycle() }
            panoFrames.clear()
            panoramaState = PanoramaState()
            if (uri != null) {
                refreshGallery()
                Toast.makeText(context, "Panorama saved", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(context, "Failed to stitch panorama", Toast.LENGTH_SHORT).show()
            }
        }
    }

    fun executePhotoCapture() {
        if (isCapturing) return
        isCapturing = true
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
                    mirrorHorizontally = shouldMirror
                )
                if (uri != null) refreshGallery()
            } catch (e: Exception) {
                Toast.makeText(context, "Capture failed: ${e.localizedMessage}", Toast.LENGTH_SHORT).show()
            } finally {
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
                            } else if (err != null) {
                                Toast.makeText(context, err, Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                }
            }
            CameraMode.PANO -> {
                if (panoramaState.isCapturing) {
                    // Stop early & stitch collected frames
                    scope.launch {
                        panoramaState = panoramaState.copy(isCapturing = false, statusMessage = "Stitching panorama…")
                        val uri = ImageProcessor.stitchAndSavePanorama(context, panoFrames.toList())
                        panoFrames.forEach { it.recycle() }
                        panoFrames.clear()
                        panoramaState = PanoramaState()
                        if (uri != null) {
                            refreshGallery()
                            Toast.makeText(context, "Panorama saved", Toast.LENGTH_SHORT).show()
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

    // Main Apple Camera Layout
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
            // Top glass control bar
            CameraTopBar(
                mode = currentMode,
                flashMode = flashMode,
                aspectRatio = aspectRatio,
                timerMode = timerMode,
                showGrid = settings.showGrid,
                videoResolution = settings.videoResolution,
                isRecording = isRecording,
                recordingDurationMs = recordingDurationMs,
                isDrawerOpen = isDrawerOpen,
                isStylePadOpen = isStylePadOpen,
                hasActiveStyle = !styleAdjustment.isDefault,
                isDepthSliderOpen = isDepthSliderOpen,
                apertureFStop = apertureFStop,
                livePhotoEnabled = settings.livePhotoEnabled,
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
                onToggleLivePhoto = {
                    scope.launch {
                        settingsRepository.update { it.copy(livePhotoEnabled = !it.livePhotoEnabled) }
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
                        .pointerInput(minZoom, maxZoom) {
                            detectTransformGestures { _, _, zoomChange, _ ->
                                val nextZoom = (currentZoom * zoomChange).coerceIn(minZoom, maxZoom)
                                currentZoom = nextZoom
                                controller.setZoomRatio(nextZoom)
                            }
                        }
                ) {
                    AndroidView(
                        factory = { previewView },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Live Portrait Lighting stage/contour/high-key backdrop overlay
                    if (currentMode == CameraMode.PORTRAIT) {
                        PortraitLightingPreviewOverlay(
                            lighting = portraitLighting,
                            focusX = focusPoint?.normalizedX ?: 0.5f,
                            focusY = focusPoint?.normalizedY ?: 0.44f
                        )
                    }

                    // Rule-of-thirds grid
                    if (settings.showGrid) {
                        RuleOfThirdsGrid()
                    }

                    // Subtle Horizon Level indicator
                    if (settings.showLevel && currentMode != CameraMode.PANO) {
                        HorizonLevelIndicator(
                            rollDegrees = horizonRoll,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    // Portrait yellow bracket reticle + lighting badge (matches screenshot!)
                    if (currentMode == CameraMode.PORTRAIT && !isStylePadOpen) {
                        PortraitSubjectReticle(
                            lighting = portraitLighting,
                            modifier = Modifier
                                .align(Alignment.Center)
                                .padding(bottom = 26.dp)
                        )
                    }

                    // Tap-to-focus yellow reticle + EV slider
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

                    // Panorama guide bar
                    if (currentMode == CameraMode.PANO) {
                        PanoramaGuideOverlay(
                            state = panoramaState,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    // Countdown overlay
                    if (countdownSec > 0) {
                        CountdownOverlay(
                            secondsRemaining = countdownSec,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    // Floating zoom selector pill inside bottom of viewfinder
                    if (currentMode != CameraMode.PANO && !isStylePadOpen) {
                        ZoomPillSelector(
                            presets = zoomPresets,
                            currentZoom = currentZoom,
                            onSelectZoom = { ratio ->
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                currentZoom = ratio
                                controller.setZoomRatio(ratio)
                            },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = if (currentMode == CameraMode.PORTRAIT) 86.dp else 14.dp)
                        )
                    }

                    // Portrait Lighting wheel + Depth f/ slider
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
                                .padding(bottom = 10.dp)
                        )
                    }

                    // Capture flash pulse
                    if (animatedFlash > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = animatedFlash))
                        )
                    }
                }
            }

            // Expandable Photographic Styles 2D Dot-Matrix Pad (matches screenshot!)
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

            // Bottom Apple Mode Carousel & Shutter Deck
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
                    if (next == CameraMode.SELFIE) {
                        lensFacing = CameraSelector.LENS_FACING_FRONT
                    } else if (next == CameraMode.PANO) {
                        lensFacing = CameraSelector.LENS_FACING_BACK
                        isStylePadOpen = false
                    }
                    if (next != CameraMode.PORTRAIT) {
                        isDepthSliderOpen = false
                    }
                },
                onShutterClick = ::handleShutterClick,
                onOpenGallery = {
                    refreshGallery()
                    showGallery = true
                },
                onFlipCamera = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    flipRotationDeg += 180f
                    lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                        CameraSelector.LENS_FACING_FRONT
                    } else {
                        CameraSelector.LENS_FACING_BACK
                    }
                }
            )
        }

        // Full-screen Gallery Overlay
        if (showGallery) {
            GalleryScreen(
                items = galleryItems,
                onClose = { showGallery = false },
                onDeleteItem = { item ->
                    scope.launch {
                        if (MediaRepository.deleteMedia(context, item.uri)) {
                            refreshGallery()
                        }
                    }
                }
            )
        }

        // iOS-styled Camera Settings Sheet
        if (showSettings) {
            CameraSettingsSheet(
                settings = settings,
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
