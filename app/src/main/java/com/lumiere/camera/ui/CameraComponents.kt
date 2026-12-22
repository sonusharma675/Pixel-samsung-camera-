package com.lumiere.camera.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumiere.camera.camera.device.CameraLensSpec
import com.lumiere.camera.camera.device.CameraMode
import com.lumiere.camera.camera.device.ManualSettings
import com.lumiere.camera.camera.device.WhiteBalancePreset
import com.lumiere.camera.processing.ColorPipelineMath
import com.lumiere.camera.processing.PhotographicStyleConfig
import com.lumiere.camera.processing.PhotographicStylePreset
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Iconic concentric iPhone shutter button:
 * - Photo / Portrait / Pro: crisp white inner circle inside outer white ring
 * - Night Mode: golden progress ring showing live multi-frame stacking progress
 * - Video Mode: crimson red circle that morphs smoothly into a rounded square while recording
 */
@Composable
fun ShutterButton(
    mode: CameraMode,
    isRecording: Boolean,
    progressCurrent: Int,
    progressTotal: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    var pressed by remember { mutableStateOf(false) }

    val innerSize by animateDpAsState(
        targetValue = when {
            isRecording -> 28.dp
            pressed -> 54.dp
            else -> 60.dp
        },
        animationSpec = spring(stiffness = 650f),
        label = "shutterSize"
    )
    val cornerRadius by animateDpAsState(
        targetValue = if (isRecording) 7.dp else 30.dp,
        animationSpec = spring(stiffness = 500f),
        label = "shutterCorner"
    )
    val innerColor by animateColorAsState(
        targetValue = when {
            mode == CameraMode.VIDEO -> CameraRed
            mode == CameraMode.NIGHT && progressTotal > 0 -> CameraYellow
            else -> Color.White
        },
        animationSpec = tween(180),
        label = "shutterColor"
    )
    val progressFraction = if (progressTotal > 0) (progressCurrent.toFloat() / progressTotal).coerceIn(0f, 1f) else 0f
    val animatedProgress by animateFloatAsState(targetValue = progressFraction, label = "nightProg")

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(78.dp)
            .pointerInput(mode, isRecording) {
                detectTapGestures(
                    onPress = {
                        pressed = true
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        val released = tryAwaitRelease()
                        pressed = false
                        if (released) onClick()
                    }
                )
            }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val strokeW = 3.5.dp.toPx()
            drawCircle(
                color = if (progressTotal > 0) Color.White.copy(alpha = 0.25f) else Color.White,
                radius = size.minDimension / 2f - strokeW / 2f,
                style = Stroke(width = strokeW)
            )
            if (progressTotal > 0) {
                drawArc(
                    color = CameraYellow,
                    startAngle = -90f,
                    sweepAngle = animatedProgress * 360f,
                    useCenter = false,
                    topLeft = Offset(strokeW / 2f, strokeW / 2f),
                    size = Size(size.width - strokeW, size.height - strokeW),
                    style = Stroke(width = strokeW, cap = StrokeCap.Round)
                )
            }
        }
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(cornerRadius))
                .background(innerColor)
        )
    }
}

/**
 * Floating iPhone-style lens selector pill: 0.5 · 1x · 2 · 3x · 6
 */
@Composable
fun LensZoomSelector(
    lenses: List<CameraLensSpec>,
    activeLens: CameraLensSpec?,
    currentZoom: Float,
    onSelectLens: (CameraLensSpec) -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    if (lenses.isEmpty()) return

    Row(
        modifier = modifier
            .clip(CircleShape)
            .background(Color(0x80000000))
            .border(0.6.dp, GlassPillBorder, CircleShape)
            .padding(horizontal = 4.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        lenses.forEach { lens ->
            val isSelected = abs(currentZoom - lens.zoomRatio) < 0.28f ||
                (activeLens?.role == lens.role && abs(currentZoom - lens.zoomRatio) < 0.45f)
            val displayText = if (isSelected) {
                if (currentZoom < 0.95f) "${"%.1f".format(currentZoom)}x"
                else if (abs(currentZoom - currentZoom.roundToInt()) < 0.1f) "${currentZoom.roundToInt()}x"
                else "${"%.1f".format(currentZoom)}x"
            } else {
                lens.role.displayZoom
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(if (isSelected) 38.dp else 32.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) Color(0xCC2C2C2E) else Color.Transparent)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onSelectLens(lens)
                    }
            ) {
                Text(
                    text = displayText,
                    color = if (isSelected) CameraYellow else Color.White,
                    fontSize = if (isSelected) 12.sp else 11.sp,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * Viewfinder rule-of-thirds grid + horizon bubble level indicator.
 */
@Composable
fun ViewfinderOverlays(
    showGrid: Boolean,
    showLevel: Boolean,
    rollDegrees: Float,
    isLevel: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        if (showGrid) {
            val gridColor = Color.White.copy(alpha = 0.24f)
            val stroke = 0.6.dp.toPx()
            drawLine(gridColor, Offset(w / 3f, 0f), Offset(w / 3f, h), stroke)
            drawLine(gridColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), stroke)
            drawLine(gridColor, Offset(0f, h / 3f), Offset(w, h / 3f), stroke)
            drawLine(gridColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), stroke)
        }

        if (showLevel && abs(rollDegrees) < 16f) {
            val cy = h / 2f
            val cx = w / 2f
            val wingLen = 28.dp.toPx()
            val gap = 14.dp.toPx()
            val color = if (isLevel) CameraYellow else Color.White.copy(alpha = 0.65f)
            // Fixed center reference ticks
            drawLine(Color.White.copy(alpha = 0.35f), Offset(cx - gap - wingLen, cy), Offset(cx - gap - 6.dp.toPx(), cy), 1.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.35f), Offset(cx + gap + 6.dp.toPx(), cy), Offset(cx + gap + wingLen, cy), 1.dp.toPx())
            // Tilting level bar
            rotate(degrees = -rollDegrees, pivot = Offset(cx, cy)) {
                val barHalf = if (isLevel) gap + wingLen else gap + 12.dp.toPx()
                drawLine(color, Offset(cx - barHalf, cy), Offset(cx + barHalf, cy), 1.4.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/**
 * Animated iPhone tap-to-focus yellow reticle + vertical drag sun exposure slider.
 */
@Composable
fun FocusReticleOverlay(
    point: Pair<Float, Float>,
    containerWidthPx: Float,
    containerHeightPx: Float,
    evFraction: Float,
    aeAfLocked: Boolean,
    onEvDragDelta: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val sizeDp = 74.dp
    val xPx = (point.first * containerWidthPx).roundToInt()
    val yPx = (point.second * containerHeightPx).roundToInt()

    Box(
        modifier = modifier
            .offset { IntOffset(xPx - 37.dp.roundToPx(), yPx - 37.dp.roundToPx()) }
            .pointerInput(Unit) {
                detectVerticalDragGestures { _, dragAmount ->
                    onEvDragDelta(-dragAmount / 240f)
                }
            }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(sizeDp)
                    .border(1.2.dp, CameraYellow, RoundedCornerShape(2.dp))
            ) {
                // Small crosshair ticks like iOS camera
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val t = 5.dp.toPx()
                    val mX = size.width / 2f
                    val mY = size.height / 2f
                    drawLine(CameraYellow, Offset(mX, 0f), Offset(mX, t), 1.2.dp.toPx())
                    drawLine(CameraYellow, Offset(mX, size.height - t), Offset(mX, size.height), 1.2.dp.toPx())
                    drawLine(CameraYellow, Offset(0f, mY), Offset(t, mY), 1.2.dp.toPx())
                    drawLine(CameraYellow, Offset(size.width - t, mY), Offset(size.width, mY), 1.2.dp.toPx())
                }
            }
            Spacer(Modifier.width(8.dp))
            // Vertical EV sun slider
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(92.dp),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    drawLine(
                        color = CameraYellow.copy(alpha = 0.55f),
                        start = Offset(size.width / 2f, 4.dp.toPx()),
                        end = Offset(size.width / 2f, size.height - 4.dp.toPx()),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                val sunOffset = ((0.5f - evFraction.coerceIn(0f, 1f)) * 72f).roundToInt()
                Box(modifier = Modifier.offset { IntOffset(0, sunOffset.dp.roundToPx()) }) {
                    SunIcon(CameraYellow, size = 18.dp)
                }
            }
        }
        if (aeAfLocked) {
            Text(
                text = "AE/AF LOCK",
                color = Color.Black,
                fontSize = 9.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (-20).dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(CameraYellow)
                    .padding(horizontal = 5.dp, vertical = 2.dp)
            )
        }
    }
}

/**
 * Compact live luminance histogram overlay for Pro mode.
 */
@Composable
fun LiveHistogram(bins: FloatArray, modifier: Modifier = Modifier) {
    Canvas(
        modifier = modifier
            .width(84.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0x88000000))
            .border(0.5.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(6.dp))
            .padding(4.dp)
    ) {
        if (bins.isEmpty()) return@Canvas
        val barW = size.width / bins.size.toFloat()
        bins.forEachIndexed { idx, value ->
            val barH = (value * size.height).coerceAtLeast(1f)
            drawRect(
                color = Color.White.copy(alpha = 0.78f),
                topLeft = Offset(idx * barW, size.height - barH),
                size = Size(barW * 0.85f, barH)
            )
        }
    }
}

/**
 * iPhone Photographic Styles compact drawer (Standard, Rich, Vibrant, Warm, Cool + Tone/Warmth).
 */
@Composable
fun PhotographicStylesDrawer(
    config: PhotographicStyleConfig,
    onSelectPreset: (PhotographicStylePreset) -> Unit,
    onToneChange: (Int) -> Unit,
    onWarmthChange: (Int) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color(0x00000000), Color(0xE6000000), Color(0xFA000000))))
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("PHOTOGRAPHIC STYLES", color = CameraYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp)
            if (config.isCustomized) {
                Text(
                    "Reset",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 11.sp,
                    modifier = Modifier.clickable { onReset() }
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PhotographicStylePreset.entries.forEach { preset ->
                val selected = config.preset == preset
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) CameraYellow.copy(alpha = 0.22f) else GlassPillBg)
                        .border(0.8.dp, if (selected) CameraYellow else GlassPillBorder, CircleShape)
                        .clickable { onSelectPreset(preset) }
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(Color(preset.swatchColorHex))
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        preset.label,
                        color = if (selected) CameraYellow else Color.White,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        StyleSliderRow("Tone", config.tone, onToneChange)
        StyleSliderRow("Warmth", config.warmth, onWarmthChange)
    }
}

@Composable
private fun StyleSliderRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, modifier = Modifier.width(56.dp))
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.roundToInt()) },
            valueRange = -100f..100f,
            colors = SliderDefaults.colors(
                thumbColor = CameraYellow,
                activeTrackColor = CameraYellow,
                inactiveTrackColor = Color.White.copy(alpha = 0.22f)
            ),
            modifier = Modifier.weight(1f).height(26.dp)
        )
        Text(
            if (value > 0) "+$value" else "$value",
            color = if (value != 0) CameraYellow else Color.White.copy(alpha = 0.6f),
            fontSize = 11.sp,
            modifier = Modifier.width(36.dp)
        )
    }
}

/**
 * Portrait Mode virtual aperture control strip (f/1.4 to f/16).
 */
@Composable
fun PortraitApertureStrip(
    fStop: Float,
    onFStopChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp)
            .clip(CircleShape)
            .background(GlassPillBg)
            .border(0.6.dp, GlassPillBorder, CircleShape)
            .padding(horizontal = 14.dp, vertical = 4.dp)
    ) {
        Text(
            text = "ƒ/${"%.1f".format(fStop)}",
            color = CameraYellow,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(46.dp)
        )
        Slider(
            value = fStop,
            onValueChange = onFStopChange,
            valueRange = 1.4f..16f,
            colors = SliderDefaults.colors(
                thumbColor = CameraYellow,
                activeTrackColor = CameraYellow,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
            ),
            modifier = Modifier.weight(1f).height(26.dp)
        )
        Text("BOKEH", color = Color.White.copy(alpha = 0.65f), fontSize = 10.sp, letterSpacing = 0.8.sp)
    }
}

/**
 * Pro Mode manual parameter strip: ISO · Shutter · WB · MF · RAW
 */
@Composable
fun ProControlsStrip(
    lens: CameraLensSpec?,
    settings: ManualSettings,
    liveIso: Int,
    liveShutterNs: Long,
    onIsoChange: (Int?) -> Unit,
    onShutterChange: (Long?) -> Unit,
    onWbChange: (WhiteBalancePreset) -> Unit,
    onFocusChange: (Float?) -> Unit,
    onToggleRaw: () -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableStateOf("ISO") }
    val isoChoices = remember(lens) {
        val min = lens?.isoMin ?: 100
        val max = lens?.isoMax ?: 3200
        listOf(50, 100, 200, 400, 800, 1600, 3200, 6400).filter { it in min..max }
    }
    val shutterChoices = remember {
        listOf(
            1_000_000_000L / 4000L,
            1_000_000_000L / 1000L,
            1_000_000_000L / 500L,
            1_000_000_000L / 250L,
            1_000_000_000L / 120L,
            1_000_000_000L / 60L,
            1_000_000_000L / 30L,
            1_000_000_000L / 15L,
            1_000_000_000L / 4L,
            1_000_000_000L
        )
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color(0xCC000000))
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        // Active parameter picker row
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when (activeTab) {
                "ISO" -> {
                    ProChoiceChip("AUTO", settings.isoAuto) { onIsoChange(null) }
                    isoChoices.forEach { v ->
                        ProChoiceChip("$v", !settings.isoAuto && settings.iso == v) { onIsoChange(v) }
                    }
                }
                "S" -> {
                    ProChoiceChip("AUTO", settings.shutterAuto) { onShutterChange(null) }
                    shutterChoices.forEach { ns ->
                        ProChoiceChip(
                            ColorPipelineMath.formatShutterSpeed(ns),
                            !settings.shutterAuto && settings.shutterSpeedNs == ns
                        ) { onShutterChange(ns) }
                    }
                }
                "WB" -> {
                    WhiteBalancePreset.entries.forEach { wb ->
                        ProChoiceChip(wb.label, settings.whiteBalancePreset == wb) { onWbChange(wb) }
                    }
                }
                "MF" -> {
                    val maxD = lens?.minFocusDistance?.coerceAtLeast(1f) ?: 10f
                    ProChoiceChip("AF", settings.focusAuto) { onFocusChange(null) }
                    listOf(0f to "∞", 0.2f to "5m", 0.5f to "2m", 1.0f to "1m", maxD * 0.5f to "Close", maxD to "Macro")
                        .forEach { (dist, label) ->
                            ProChoiceChip(label, !settings.focusAuto && abs(settings.focusDistance - dist) < 0.08f) {
                                onFocusChange(dist)
                            }
                        }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        // Tab selector row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ProTab("ISO", if (settings.isoAuto) "A($liveIso)" else "${settings.iso}", activeTab == "ISO") { activeTab = "ISO" }
            ProTab("S", if (settings.shutterAuto) ColorPipelineMath.formatShutterSpeed(liveShutterNs) else ColorPipelineMath.formatShutterSpeed(settings.shutterSpeedNs), activeTab == "S") { activeTab = "S" }
            ProTab("WB", settings.whiteBalancePreset.label, activeTab == "WB") { activeTab = "WB" }
            ProTab("MF", if (settings.focusAuto) "AF" else "MAN", activeTab == "MF") { activeTab = "MF" }
            // RAW/DNG pill toggle
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(if (settings.captureRaw) CameraYellow else Color.Transparent)
                    .border(1.dp, if (lens?.supportsRaw == true) CameraYellow else Color.White.copy(alpha = 0.25f), RoundedCornerShape(4.dp))
                    .clickable { onToggleRaw() }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                Text(
                    "RAW",
                    color = if (settings.captureRaw) Color.Black else if (lens?.supportsRaw == true) CameraYellow else Color.White.copy(alpha = 0.4f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun ProTab(title: String, value: String, selected: Boolean, onClick: () -> Unit) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        Text(title, color = if (selected) CameraYellow else Color.White.copy(alpha = 0.55f), fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = if (selected) CameraYellow else Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun ProChoiceChip(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) CameraYellow else Color(0xFF2C2C2E))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    ) {
        Text(
            label,
            color = if (selected) Color.Black else Color.White,
            fontSize = 11.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
