package com.pixelcamera.iosstyle.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.WbSunny
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelcamera.iosstyle.data.FocusPointState
import com.pixelcamera.iosstyle.data.PanoramaState
import com.pixelcamera.iosstyle.data.PortraitLighting
import com.pixelcamera.iosstyle.ui.theme.CameraColors
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun RuleOfThirdsGrid(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val lineColor = Color.White.copy(alpha = 0.28f)
        val stroke = 1f
        // Vertical lines
        drawLine(lineColor, Offset(w / 3f, 0f), Offset(w / 3f, h), strokeWidth = stroke)
        drawLine(lineColor, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), strokeWidth = stroke)
        // Horizontal lines
        drawLine(lineColor, Offset(0f, h / 3f), Offset(w, h / 3f), strokeWidth = stroke)
        drawLine(lineColor, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), strokeWidth = stroke)
    }
}

@Composable
fun HorizonLevelIndicator(rollDegrees: Float, modifier: Modifier = Modifier) {
    val isLevel = abs(rollDegrees) < 1.6f
    val clampedRoll = rollDegrees.coerceIn(-25f, 25f)
    val visible = abs(clampedRoll) < 22f
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(),
        exit = fadeOut(),
        modifier = modifier
    ) {
        Canvas(
            modifier = Modifier
                .width(120.dp)
                .height(16.dp)
        ) {
            val cy = size.height / 2f
            val cx = size.width / 2f
            val tickColor = if (isLevel) CameraColors.AppleYellow else Color.White.copy(alpha = 0.55f)
            // Outer fixed guide ticks
            drawLine(tickColor, Offset(0f, cy), Offset(18f, cy), strokeWidth = 2f, cap = StrokeCap.Round)
            drawLine(tickColor, Offset(size.width - 18f, cy), Offset(size.width, cy), strokeWidth = 2f, cap = StrokeCap.Round)
            // Center tilt line
            val rad = Math.toRadians(clampedRoll.toDouble())
            val halfLen = 28f
            val dx = (kotlin.math.cos(rad) * halfLen).toFloat()
            val dy = (kotlin.math.sin(rad) * halfLen).toFloat()
            drawLine(
                color = if (isLevel) CameraColors.AppleYellow else Color.White,
                start = Offset(cx - dx, cy - dy),
                end = Offset(cx + dx, cy + dy),
                strokeWidth = if (isLevel) 3f else 2f,
                cap = StrokeCap.Round
            )
        }
    }
}

/**
 * Yellow corner-bracket focus reticle + "STUDIO LIGHT" badge matching Apple's Portrait screenshot.
 */
@Composable
fun PortraitSubjectReticle(
    lighting: PortraitLighting,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(modifier = Modifier.size(168.dp)) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val c = CameraColors.AppleYellow.copy(alpha = 0.85f)
                val corner = 26.dp.toPx()
                val sw = 1.6.dp.toPx()
                val w = size.width
                val h = size.height
                // Top-left
                drawLine(c, Offset(0f, 0f), Offset(corner, 0f), sw, StrokeCap.Round)
                drawLine(c, Offset(0f, 0f), Offset(0f, corner), sw, StrokeCap.Round)
                // Top-right
                drawLine(c, Offset(w, 0f), Offset(w - corner, 0f), sw, StrokeCap.Round)
                drawLine(c, Offset(w, 0f), Offset(w, corner), sw, StrokeCap.Round)
                // Bottom-left
                drawLine(c, Offset(0f, h), Offset(corner, h), sw, StrokeCap.Round)
                drawLine(c, Offset(0f, h), Offset(0f, h - corner), sw, StrokeCap.Round)
                // Bottom-right
                drawLine(c, Offset(w, h), Offset(w - corner, h), sw, StrokeCap.Round)
                drawLine(c, Offset(w, h), Offset(w, h - corner), sw, StrokeCap.Round)
            }
        }
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(CameraColors.AppleYellow)
                .padding(horizontal = 8.dp, vertical = 3.dp)
        ) {
            Text(
                text = lighting.badgeLabel,
                color = CameraColors.Black,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
        }
    }
}

/**
 * Live Portrait Lighting backdrop/vignette simulation right on top of the camera preview.
 */
@Composable
fun PortraitLightingPreviewOverlay(
    lighting: PortraitLighting,
    focusX: Float,
    focusY: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.fillMaxSize()) {
        val cx = size.width * focusX.coerceIn(0.2f, 0.8f)
        val cy = size.height * focusY.coerceIn(0.2f, 0.8f)
        val radius = kotlin.math.min(size.width, size.height) * 0.56f
        when (lighting) {
            PortraitLighting.NATURAL -> Unit
            PortraitLighting.STUDIO -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(0x28FFF9EE), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = radius * 1.1f
                    )
                )
            }
            PortraitLighting.CONTOUR -> {
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(Color.Transparent, Color(0x80000000)),
                        center = Offset(cx, cy),
                        radius = radius * 1.18f
                    )
                )
            }
            PortraitLighting.STAGE, PortraitLighting.STAGE_MONO -> {
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to Color.Transparent,
                        0.48f to Color.Transparent,
                        0.82f to Color(0xEC000000),
                        1.0f to Color.Black,
                        center = Offset(cx, cy),
                        radius = radius * 0.94f
                    )
                )
            }
            PortraitLighting.HIGH_KEY_MONO -> {
                drawRect(
                    brush = Brush.radialGradient(
                        0.0f to Color.Transparent,
                        0.50f to Color.Transparent,
                        0.86f to Color(0xE0FFFFFF),
                        1.0f to Color.White,
                        center = Offset(cx, cy),
                        radius = radius * 1.05f
                    )
                )
            }
        }
    }
}

@Composable
fun TapFocusReticle(
    focusPoint: FocusPointState,
    exposureValue: Float,
    onExposureChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val boxSizePx = 190
    val scale by animateFloatAsState(
        targetValue = 1f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 400f),
        label = "focusScale"
    )
    Box(
        modifier = modifier.offset {
            IntOffset(
                x = (focusPoint.screenOffset.x - boxSizePx / 2f).roundToInt(),
                y = (focusPoint.screenOffset.y - boxSizePx / 2f).roundToInt()
            )
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(modifier = Modifier.size(72.dp)) {
                val c = CameraColors.AppleYellow
                val s = size.width * scale
                drawRect(
                    color = c,
                    topLeft = Offset((size.width - s) / 2f, (size.height - s) / 2f),
                    size = Size(s, s),
                    style = Stroke(width = 3f)
                )
                // Midpoint tick marks matching iOS focus square
                drawLine(c, Offset(size.width / 2f, 0f), Offset(size.width / 2f, 10f), 3f)
                drawLine(c, Offset(size.width / 2f, size.height - 10f), Offset(size.width / 2f, size.height), 3f)
                drawLine(c, Offset(0f, size.height / 2f), Offset(10f, size.height / 2f), 3f)
                drawLine(c, Offset(size.width - 10f, size.height / 2f), Offset(size.width, size.height / 2f), 3f)
            }
            Spacer(Modifier.width(8.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color(0x66000000))
                    .padding(horizontal = 4.dp, vertical = 6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.WbSunny,
                    contentDescription = "Exposure",
                    tint = CameraColors.AppleYellow,
                    modifier = Modifier.size(16.dp)
                )
                Slider(
                    value = exposureValue,
                    onValueChange = onExposureChange,
                    valueRange = -1f..1f,
                    colors = SliderDefaults.colors(
                        thumbColor = CameraColors.AppleYellow,
                        activeTrackColor = CameraColors.AppleYellow,
                        inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                    ),
                    modifier = Modifier.width(68.dp)
                )
            }
        }
    }
}

@Composable
fun PanoramaGuideOverlay(
    state: PanoramaState,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = state.statusMessage,
            color = CameraColors.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0x88000000))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
        Spacer(Modifier.height(10.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(62.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color(0x99000000))
                .border(0.8.dp, Color(0x55FFFFFF), RoundedCornerShape(10.dp))
        ) {
            // Center yellow horizon track
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.CenterStart)
                    .background(CameraColors.AppleYellow.copy(alpha = 0.55f))
            )
            // Progress fill
            Box(
                modifier = Modifier
                    .fillMaxWidth(state.progress.coerceIn(0.05f, 1f))
                    .height(62.dp)
                    .background(CameraColors.AppleYellow.copy(alpha = if (state.isCapturing) 0.25f else 0.08f))
            )
            Row(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .padding(start = (state.progress * 210f).dp.coerceAtMost(240.dp) + 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(CameraColors.AppleYellow),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                        contentDescription = null,
                        tint = CameraColors.Black,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun SuperZoomRadarMinimap(
    currentZoom: Float,
    modifier: Modifier = Modifier
) {
    val boxFraction = (1f / currentZoom.coerceAtLeast(1f)).coerceIn(0.08f, 0.45f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(0xAA0A0A0C))
            .border(0.8.dp, Color(0x55FFFFFF), RoundedCornerShape(10.dp))
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(width = 72.dp, height = 54.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(Color(0xFF1C1C20))
                .border(0.5.dp, Color(0x44FFFFFF), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val bw = (size.width * boxFraction).coerceAtLeast(8f)
                val bh = (size.height * boxFraction).coerceAtLeast(6f)
                drawRect(
                    color = CameraColors.AppleYellow,
                    topLeft = Offset((size.width - bw) / 2f, (size.height - bh) / 2f),
                    size = Size(bw, bh),
                    style = Stroke(width = 2.2f)
                )
            }
        }
        Spacer(Modifier.height(3.dp))
        Text(
            text = "${currentZoom.roundToInt()}× SUPER ZOOM",
            color = CameraColors.AppleYellow,
            fontSize = 8.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 0.4.sp
        )
    }
}

@Composable
fun CaptureProcessingPill(label: String, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xCC121214))
            .border(0.7.dp, CameraColors.AppleYellow.copy(alpha = 0.65f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = CameraColors.AppleYellow,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.4.sp
        )
    }
}

@Composable
fun CountdownOverlay(secondsRemaining: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .size(104.dp)
            .clip(RoundedCornerShape(52.dp))
            .background(Color(0xAA000000))
            .border(1.5.dp, CameraColors.AppleYellow, RoundedCornerShape(52.dp)),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = secondsRemaining.toString(),
            color = CameraColors.AppleYellow,
            fontSize = 48.sp,
            fontWeight = FontWeight.Bold
        )
    }
}
