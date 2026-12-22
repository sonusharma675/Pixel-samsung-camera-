package com.pixelcamera.iosstyle.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelcamera.iosstyle.data.PhotographicStylePreset
import com.pixelcamera.iosstyle.data.StyleAdjustment
import com.pixelcamera.iosstyle.ui.theme.CameraColors
import kotlin.math.roundToInt

/**
 * Directly inspired by Apple's "Customize your look using Photographic Styles" panel:
 * Horizontal style preset selector + interactive 2D dot-matrix Tone × Color pad + Reset button.
 */
@Composable
fun PhotographicStylesPanel(
    adjustment: StyleAdjustment,
    onSelectPreset: (PhotographicStylePreset) -> Unit,
    onPadChange: (tone: Float, color: Float) -> Unit,
    onReset: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .background(Color(0xD90E0E10))
            .border(0.6.dp, Color(0x2EFFFFFF), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
            .padding(top = 12.dp, bottom = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Preset name + live readouts + reset arrow
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(
                    text = adjustment.preset.name.uppercase(),
                    color = CameraColors.AppleYellow,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.sp
                )
                val toneNum = (adjustment.tone * 100).roundToInt()
                val colorNum = (adjustment.color * 100).roundToInt()
                Text(
                    text = "TONE ${if (toneNum > 0) "+$toneNum" else "$toneNum"}   ·   COLOR ${if (colorNum > 0) "+$colorNum" else "$colorNum"}",
                    color = CameraColors.WhiteMuted,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Medium,
                    letterSpacing = 0.5.sp
                )
            }

            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Color(0x33FFFFFF))
                    .clickable(onClick = onReset),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Reset Style",
                    tint = if (adjustment.isDefault) CameraColors.WhiteSubtle else CameraColors.White,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        Spacer(Modifier.height(10.dp))

        // Horizontal preset strip
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(PhotographicStylePreset.ALL) { preset ->
                val selected = preset.id == adjustment.preset.id
                val swatchColor = when {
                    preset.isMonochrome -> Color(0xFF9E9E9E)
                    preset.warmth > 0.35f -> Color(0xFFFFB74D)
                    preset.warmth > 0.15f -> Color(0xFFF48FB1)
                    preset.warmth < -0.15f -> Color(0xFF90CAF9)
                    preset.defaultColor > 0.3f -> Color(0xFFFFD54F)
                    preset.contrastBoost > 0.25f -> Color(0xFF616161)
                    else -> Color(0xFFE0E0E0)
                }
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(if (selected) Color(0x38FFD60A) else Color(0x26FFFFFF))
                        .border(
                            0.7.dp,
                            if (selected) CameraColors.AppleYellow else Color.Transparent,
                            RoundedCornerShape(16.dp)
                        )
                        .clickable { onSelectPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(CircleShape)
                            .background(swatchColor)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = preset.name,
                        color = if (selected) CameraColors.AppleYellow else CameraColors.White,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        // Interactive 2D dot-matrix pad (exact Apple Photographic Styles control feel!)
        ToneColorDotPad(
            tone = adjustment.tone,
            color = adjustment.color,
            preset = adjustment.preset,
            onPadChange = onPadChange
        )
    }
}

@Composable
private fun ToneColorDotPad(
    tone: Float,
    color: Float,
    preset: PhotographicStylePreset,
    onPadChange: (tone: Float, color: Float) -> Unit
) {
    val glowTint = when {
        preset.isMonochrome -> Color(0xFFE0E0E0)
        preset.warmth > 0.3f -> Color(0xFFFFC163)
        preset.tintMagenta > 0.1f -> Color(0xFFFF9EC4)
        preset.warmth < -0.15f -> Color(0xFF8CD5FF)
        else -> Color(0xFFFFF3CC)
    }

    Box(
        modifier = Modifier
            .size(164.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(Color(0xFF1A1A1D))
            .border(0.8.dp, Color(0x40FFFFFF), RoundedCornerShape(22.dp))
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val normX = ((offset.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                    val normY = (1f - (offset.y / size.height) * 2f).coerceIn(-1f, 1f)
                    onPadChange(normY, normX)
                }
            }
            .pointerInput(Unit) {
                detectDragGestures { change, _ ->
                    change.consume()
                    val pos = change.position
                    val normX = ((pos.x / size.width) * 2f - 1f).coerceIn(-1f, 1f)
                    val normY = (1f - (pos.y / size.height) * 2f).coerceIn(-1f, 1f)
                    onPadChange(normY, normX)
                }
            }
    ) {
        Canvas(modifier = Modifier.matchParentSize()) {
            val w = size.width
            val h = size.height

            val thumbX = ((color + 1f) / 2f) * w
            val thumbY = ((1f - tone) / 2f) * h
            val thumbCenter = Offset(thumbX, thumbY)

            // Radiant glowing backdrop spotlight moving with the orb
            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(
                        glowTint.copy(alpha = 0.55f),
                        glowTint.copy(alpha = 0.16f),
                        Color.Transparent
                    ),
                    center = thumbCenter,
                    radius = w * 0.62f
                )
            )

            // Dot-matrix grid (11 × 11 glowing white dots)
            val cols = 11
            val rows = 11
            val pad = 16.dp.toPx()
            val stepX = (w - pad * 2f) / (cols - 1)
            val stepY = (h - pad * 2f) / (rows - 1)

            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    val x = pad + c * stepX
                    val y = pad + r * stepY
                    val dx = x - thumbX
                    val dy = y - thumbY
                    val dist = kotlin.math.sqrt(dx * dx + dy * dy)
                    val highlight = (1f - dist / (w * 0.42f)).coerceIn(0f, 1f)
                    val isCenterCross = r == rows / 2 && c == cols / 2
                    drawCircle(
                        color = if (isCenterCross) {
                            Color.White.copy(alpha = 0.65f)
                        } else {
                            Color.White.copy(alpha = 0.18f + highlight * 0.58f)
                        },
                        radius = (if (isCenterCross) 2.2.dp else 1.5.dp).toPx() + highlight * 1.1.dp.toPx(),
                        center = Offset(x, y)
                    )
                }
            }

            // Draggable bright white glowing orb
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color.White, Color.White.copy(alpha = 0.85f), glowTint.copy(alpha = 0.35f)),
                    center = thumbCenter,
                    radius = 18.dp.toPx()
                ),
                radius = 18.dp.toPx(),
                center = thumbCenter
            )
            drawCircle(
                color = Color.White,
                radius = 9.5.dp.toPx(),
                center = thumbCenter
            )
        }
    }
}
