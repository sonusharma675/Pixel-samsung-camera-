package com.lumiere.camera.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lumiere.camera.camera.device.CameraMode
import com.lumiere.camera.camera.device.FlashMode
import com.lumiere.camera.gl.CameraPreviewView
import kotlinx.coroutines.delay

@Composable
fun CameraScreen(viewModel: CameraViewModel) {
    val state by viewModel.uiState.collectAsState()
    val haptic = LocalHapticFeedback.current
    var previewViewRef by remember { mutableStateOf<CameraPreviewView?>(null) }
    var flipRotation by remember { mutableFloatStateOf(0f) }
    var shutterFlashAlpha by remember { mutableFloatStateOf(0f) }

    // Brief tactile shutter blackout flash on capture
    LaunchedEffect(state.shutterFlashTick) {
        if (state.shutterFlashTick > 0L) {
            shutterFlashAlpha = 0.65f
            delay(85L)
            shutterFlashAlpha = 0f
        }
    }

    // Push live Photographic Style, Portrait preview & mirror updates straight to GLES shader
    LaunchedEffect(state.resolvedStyleParams, state.deviceProfile.skinProtectionStrength) {
        previewViewRef?.updateStyle(state.resolvedStyleParams, state.deviceProfile.skinProtectionStrength)
    }
    LaunchedEffect(state.mode, state.portraitFStop, state.focusPoint) {
        val fp = state.focusPoint ?: Pair(0.5f, 0.45f)
        previewViewRef?.updatePortraitPreview(state.mode == CameraMode.PORTRAIT, state.portraitFStop, fp.first, fp.second)
    }
    LaunchedEffect(state.isFrontCamera, state.settings.mirrorFrontCamera) {
        previewViewRef?.updateMirror(state.isFrontCamera && state.settings.mirrorFrontCamera)
    }
    LaunchedEffect(state.streamWidthPortrait, state.streamHeightPortrait) {
        previewViewRef?.updateStreamAspect(state.streamWidthPortrait, state.streamHeightPortrait)
    }

    DisposableEffect(Unit) {
        onDispose { previewViewRef?.releaseSurface() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            // --- TOP COMPACT CONTROL BAR ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp)
                    .padding(horizontal = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Flash toggle
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { viewModel.cycleFlashMode() }
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                ) {
                    FlashIcon(state.flashMode, size = 19.dp)
                    if (state.flashMode == FlashMode.AUTO) {
                        Spacer(Modifier.width(2.dp))
                        Text("A", color = CameraYellow, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                }

                // Dynamic center badge (Recording Timer / Night Mode suggestion / Video quality)
                when {
                    state.isRecording -> {
                        val m = state.recordingSeconds / 60
                        val s = state.recordingSeconds % 60
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(CameraRed)
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "%02d:%02d".format(m, s),
                                color = Color.White,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp
                            )
                        }
                    }
                    state.mode == CameraMode.VIDEO -> {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = state.videoQuality.label,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(GlassPillBg)
                                    .border(0.6.dp, GlassPillBorder, CircleShape)
                                    .clickable { viewModel.cycleVideoQuality() }
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                            if (state.activeLens?.supportsHdr10BitVideo == true) {
                                Text(
                                    text = "HDR",
                                    color = if (state.hdr10BitEnabled) Color.Black else Color.White.copy(alpha = 0.7f),
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(4.dp))
                                        .background(if (state.hdr10BitEnabled) CameraYellow else GlassPillBg)
                                        .clickable { viewModel.toggleHdr10BitVideo() }
                                        .padding(horizontal = 6.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }
                    state.mode == CameraMode.NIGHT || state.isNightSuggested -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (state.mode == CameraMode.NIGHT) CameraYellow.copy(alpha = 0.22f) else GlassPillBg)
                                .border(0.7.dp, if (state.mode == CameraMode.NIGHT) CameraYellow else GlassPillBorder, CircleShape)
                                .clickable {
                                    if (state.mode != CameraMode.NIGHT) viewModel.selectMode(CameraMode.NIGHT)
                                }
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            MoonIcon(active = true, size = 14.dp)
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "${state.nightFrameEstimate}f",
                                color = CameraYellow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    else -> {
                        // Subtle device badge
                        Text(
                            text = if (state.styleConfig.isCustomized) state.styleConfig.preset.shortLabel.uppercase()
                            else "SMART HDR",
                            color = if (state.styleConfig.isCustomized) CameraYellow else Color.White.copy(alpha = 0.55f),
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        )
                    }
                }

                // Right cluster: Aspect Ratio pill + Styles + Settings gear + Quick drawer
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (state.mode != CameraMode.VIDEO) {
                        Text(
                            text = state.aspectRatio.label,
                            color = if (state.aspectRatio.label != "4:3") CameraYellow else Color.White,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(GlassPillBg)
                                .border(0.6.dp, GlassPillBorder, CircleShape)
                                .clickable { viewModel.cycleAspectRatio() }
                                .padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { viewModel.toggleStylesSheet() }
                            .padding(5.dp)
                    ) {
                        StylesIcon(active = state.showStylesSheet || state.styleConfig.isCustomized, size = 18.dp)
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { viewModel.setSettingsSheetVisible(true) }
                            .padding(5.dp)
                    ) {
                        SettingsIcon(tint = if (state.showSettingsSheet) CameraYellow else Color.White, size = 19.dp)
                    }
                    Box(
                        modifier = Modifier
                            .size(26.dp)
                            .clip(CircleShape)
                            .background(Color(0x662C2C2E))
                            .clickable { viewModel.toggleDrawer() },
                        contentAlignment = Alignment.Center
                    ) {
                        ChevronIcon(expanded = state.showDrawer, size = 15.dp)
                    }
                }
            }

            // --- COLLAPSIBLE QUICK SETTINGS DRAWER ---
            AnimatedVisibility(visible = state.showDrawer) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xE60A0A0C))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    DrawerChip(state.aspectRatio.label, state.aspectRatio.label != "4:3") { viewModel.cycleAspectRatio() }
                    DrawerChip(if (state.timerOption.seconds == 0) "Timer" else state.timerOption.label, state.timerOption.seconds > 0) { viewModel.cycleTimer() }
                    Box(modifier = Modifier.clickable { viewModel.toggleGrid() }.padding(6.dp)) {
                        GridIcon(active = state.showGrid, size = 18.dp)
                    }
                    DrawerChip("Level", state.showLevel) { viewModel.toggleLevel() }
                    Box(modifier = Modifier.clickable { viewModel.setSettingsSheetVisible(true) }.padding(6.dp)) {
                        SettingsIcon(tint = CameraYellow, size = 18.dp)
                    }
                    Box(modifier = Modifier.clickable { viewModel.setDeviceSheetVisible(true) }.padding(6.dp)) {
                        InfoIcon(tint = Color.White, size = 18.dp)
                    }
                }
            }

            // --- VIEWFINDER ---
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                val frameRatio = if (state.mode == CameraMode.VIDEO) 9f / 16f else {
                    1f / state.aspectRatio.portraitAspectRatio()
                }
                val density = LocalDensity.current
                val availW = maxWidth
                val availH = maxHeight
                val fitW: androidx.compose.ui.unit.Dp
                val fitH: androidx.compose.ui.unit.Dp
                if (availW / availH > frameRatio) {
                    fitH = availH
                    fitW = availH * frameRatio
                } else {
                    fitW = availW
                    fitH = availW / frameRatio
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .size(width = fitW, height = fitH)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color.Black)
                        .pointerInput(state.mode) {
                            detectTransformGestures { _, _, zoom, _ ->
                                if (zoom != 1f) viewModel.onPinchZoom(zoom)
                            }
                        }
                        .pointerInput(Unit) {
                            detectTapGestures(
                                onTap = { offset ->
                                    val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                    val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                    viewModel.onTapFocus(nx, ny)
                                },
                                onLongPress = { offset ->
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    val nx = (offset.x / size.width).coerceIn(0f, 1f)
                                    val ny = (offset.y / size.height).coerceIn(0f, 1f)
                                    viewModel.onLongPressAeAfLock(nx, ny)
                                }
                            )
                        }
                ) {
                    val widthPx = with(density) { maxWidth.toPx() }
                    val heightPx = with(density) { maxHeight.toPx() }

                    AndroidView(
                        factory = { ctx ->
                            CameraPreviewView(
                                context = ctx,
                                onSurfaceReady = { surface -> viewModel.onPreviewSurfaceReady(surface) },
                                onFrameHistogramSample = { bins ->
                                    if (state.mode == CameraMode.PRO) viewModel.onHistogramBins(bins)
                                }
                            ).also { previewViewRef = it }
                        },
                        modifier = Modifier.fillMaxSize()
                    )

                    // Rule-of-thirds grid & horizon level
                    ViewfinderOverlays(
                        showGrid = state.showGrid,
                        showLevel = state.showLevel,
                        rollDegrees = state.rollDegrees,
                        isLevel = state.isLevel
                    )

                    // Pro live histogram
                    if (state.mode == CameraMode.PRO) {
                        LiveHistogram(
                            bins = state.histogramBins,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(10.dp)
                        )
                    }

                    // Live Tap-to-Focus + EV Sun Slider
                    val fp = state.focusPoint
                    if (state.focusReticleVisible && fp != null) {
                        val evSpan = (state.evRange.upper - state.evRange.lower).coerceAtLeast(1)
                        val evFrac = (state.evIndex - state.evRange.lower).toFloat() / evSpan
                        FocusReticleOverlay(
                            point = fp,
                            containerWidthPx = widthPx,
                            containerHeightPx = heightPx,
                            evFraction = evFrac,
                            aeAfLocked = state.aeAfLocked,
                            onEvDragDelta = { delta -> viewModel.onEvDragDelta(delta) }
                        )
                    }

                    // Multi-frame Night / HDR processing status pill
                    if (state.captureProgressTotal > 0) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 12.dp)
                                .clip(CircleShape)
                                .background(Color(0xCC000000))
                                .border(0.8.dp, CameraYellow.copy(alpha = 0.7f), CircleShape)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = state.captureProgressLabel,
                                color = CameraYellow,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = "${state.captureProgressCurrent}/${state.captureProgressTotal}",
                                color = Color.White,
                                fontSize = 11.sp
                            )
                        }
                    }

                    // Timer countdown display
                    if (state.timerCountdown > 0) {
                        Text(
                            text = "${state.timerCountdown}",
                            color = Color.White,
                            fontSize = 84.sp,
                            fontWeight = FontWeight.Light,
                            modifier = Modifier.align(Alignment.Center)
                        )
                    }

                    // Shutter capture flash overlay
                    if (shutterFlashAlpha > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .alpha(shutterFlashAlpha)
                                .background(Color.Black)
                        )
                    }

                    // Bottom floating controls inside viewfinder: Lens zoom pill
                    if (!state.isFrontCamera && !state.showStylesSheet) {
                        LensZoomSelector(
                            lenses = state.rearLenses,
                            activeLens = state.activeLens,
                            currentZoom = state.zoomRatio,
                            onSelectLens = { viewModel.selectLens(it) },
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 14.dp)
                        )
                    }

                    // Photographic Styles drawer docked inside bottom of viewfinder
                    androidx.compose.animation.AnimatedVisibility(
                        visible = state.showStylesSheet,
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                        PhotographicStylesDrawer(
                            config = state.styleConfig,
                            onSelectPreset = { viewModel.selectStylePreset(it) },
                            onToneChange = { viewModel.updateStyleTone(it) },
                            onWarmthChange = { viewModel.updateStyleWarmth(it) },
                            onReset = { viewModel.resetStyle() }
                        )
                    }
                }
            }

            // --- CONTEXT STRIP (Portrait aperture OR Pro manual controls) ---
            when (state.mode) {
                CameraMode.PORTRAIT -> PortraitApertureStrip(
                    fStop = state.portraitFStop,
                    onFStopChange = { viewModel.updatePortraitFStop(it) }
                )
                CameraMode.PRO -> ProControlsStrip(
                    lens = state.activeLens,
                    settings = state.manualSettings,
                    liveIso = state.liveIso,
                    liveShutterNs = state.liveShutterNs,
                    onIsoChange = { viewModel.updateManualIso(it) },
                    onShutterChange = { viewModel.updateManualShutter(it) },
                    onWbChange = { viewModel.updateManualWb(it) },
                    onFocusChange = { viewModel.updateManualFocus(it) },
                    onToggleRaw = { viewModel.toggleRawCapture() }
                )
                else -> Spacer(Modifier.height(6.dp))
            }

            // --- MODE CAROUSEL (NIGHT · VIDEO · PHOTO · PORTRAIT · PRO) ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                CameraMode.entries.forEach { mode ->
                    val selected = state.mode == mode
                    Text(
                        text = mode.label,
                        color = if (selected) CameraYellow else Color.White.copy(alpha = 0.62f),
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        letterSpacing = 0.9.sp,
                        modifier = Modifier
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                viewModel.selectMode(mode)
                            }
                            .padding(horizontal = 11.dp, vertical = 4.dp)
                    )
                }
            }

            // --- BOTTOM SHUTTER DECK ---
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 32.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Gallery Thumbnail / Video Pause button
                if (state.isRecording) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(CircleShape)
                            .background(Color(0xFF2C2C2E))
                            .border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape)
                            .clickable { viewModel.togglePauseRecording() },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = if (state.isRecordingPaused) "▶" else "❚❚",
                            color = Color.White,
                            fontSize = 14.sp
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(Color(0xFF1C1C1E))
                            .border(1.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(8.dp))
                            .clickable { if (state.galleryItems.isNotEmpty()) viewModel.setGalleryVisible(true) },
                        contentAlignment = Alignment.Center
                    ) {
                        val thumb = state.latestThumbnail
                        if (thumb != null) {
                            Image(
                                bitmap = thumb.asImageBitmap(),
                                contentDescription = "Latest photo",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }

                // Iconic Shutter Button
                ShutterButton(
                    mode = state.mode,
                    isRecording = state.isRecording,
                    progressCurrent = state.captureProgressCurrent,
                    progressTotal = state.captureProgressTotal,
                    onClick = { viewModel.onShutterPressed() }
                )

                // Flip Rear/Front Camera button
                Box(
                    modifier = Modifier
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF242426))
                        .clickable(enabled = !state.isRecording && state.frontLens != null) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            flipRotation += 180f
                            viewModel.toggleCameraFacing()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(modifier = Modifier.rotate(flipRotation)) {
                        FlipCameraIcon(size = 24.dp)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
        }

        // Error toast banner
        val err = state.activeError
        if (err != null) {
            LaunchedEffect(err) {
                delay(3500L)
                viewModel.dismissError()
            }
            Text(
                text = err,
                color = Color.White,
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 60.dp, start = 20.dp, end = 20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xDD8E1B16))
                    .clickable { viewModel.dismissError() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }

        // Full-screen Gallery Viewer
        if (state.showGalleryViewer) {
            GalleryViewerOverlay(
                items = state.galleryItems,
                mediaSaver = viewModel.mediaSaver,
                onClose = { viewModel.setGalleryVisible(false) },
                onDelete = { viewModel.deleteMedia(it) }
            )
        }

        // Full Camera Settings Sheet
        if (state.showSettingsSheet) {
            CameraSettingsSheet(
                settings = state.settings,
                supportedVideoQualities = state.activeLens?.supportedVideoQualities.orEmpty(),
                selectedVideoQuality = state.videoQuality,
                hdr10BitSupported = state.activeLens?.supportsHdr10BitVideo == true,
                hdr10BitEnabled = state.hdr10BitEnabled,
                deviceName = state.deviceProfile.displayName,
                onAspectRatioChange = { viewModel.setAspectRatio(it) },
                onMirrorFrontChange = { viewModel.setMirrorFrontCamera(it) },
                onSmartHdrChange = { viewModel.setSmartHdrEnabled(it) },
                onHighDetailChange = { viewModel.setHighDetailCapture(it) },
                onJpegQualityChange = { viewModel.setJpegQuality(it) },
                onSharpnessChange = { viewModel.setSharpnessProfile(it) },
                onTimerChange = { viewModel.setTimerOption(it) },
                onGridChange = { viewModel.setGridEnabled(it) },
                onLevelChange = { viewModel.setLevelEnabled(it) },
                onVideoQualityChange = { viewModel.setVideoQuality(it) },
                onHdr10BitChange = { viewModel.setHdr10BitVideo(it) },
                onVideoStabilizationChange = { viewModel.setVideoStabilization(it) },
                onOpenDiagnostics = { viewModel.setDeviceSheetVisible(true) },
                onResetSettings = { viewModel.resetAllSettings() },
                onDismiss = { viewModel.setSettingsSheetVisible(false) }
            )
        }

        // Device Diagnostics & Compatibility Sheet
        if (state.showDeviceSheet) {
            DeviceDiagnosticsSheet(
                diagnostics = state.diagnostics,
                onDismiss = { viewModel.setDeviceSheetVisible(false) }
            )
        }
    }
}

@Composable
private fun DrawerChip(label: String, active: Boolean, onClick: () -> Unit) {
    Text(
        text = label,
        color = if (active) Color.Black else Color.White,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .clip(CircleShape)
            .background(if (active) CameraYellow else Color(0xFF2C2C2E))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 5.dp)
    )
}
