package com.pixelcamera.iosstyle.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelcamera.iosstyle.data.PortraitLighting
import com.pixelcamera.iosstyle.ui.theme.CameraColors
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private val F_STOPS = listOf(1.4f, 1.8f, 2.0f, 2.8f, 4.0f, 5.6f, 8.0f, 11.0f, 16.0f)

/**
 * Matches the "Next-gen portraits with Focus and Depth Control" screenshot:
 * Iconic hexagonal/circular lighting selector wheel + optional Depth Control f-stop ruler.
 */
@Composable
fun PortraitControlDeck(
    selectedLighting: PortraitLighting,
    isDepthSliderVisible: Boolean,
    apertureFStop: Float,
    isHardwareBokehActive: Boolean,
    onSelectLighting: (PortraitLighting) -> Unit,
    onApertureChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Optional Depth Control f-stop slider ruler
        AnimatedVisibility(
            visible = isDepthSliderVisible,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            DepthControlSlider(
                apertureFStop = apertureFStop,
                onApertureChange = onApertureChange,
                modifier = Modifier.padding(bottom = 10.dp)
            )
        }

        // Apple-style Lighting Wheel
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(28.dp))
                .background(Color(0x99161618))
                .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(28.dp))
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            PortraitLighting.entries.forEach { lighting ->
                val isSelected = lighting == selectedLighting
                Box(
                    modifier = Modifier
                        .size(if (isSelected) 48.dp else 38.dp)
                        .clip(CircleShape)
                        .background(
                            if (isSelected) Brush.radialGradient(
                                listOf(Color(0x55FFFFFF), Color(0x28FFFFFF))
                            ) else Brush.radialGradient(
                                listOf(Color(0x22FFFFFF), Color(0x0DFFFFFF))
                            )
                        )
                        .border(
                            width = if (isSelected) 1.4.dp else 0.5.dp,
                            color = if (isSelected) CameraColors.AppleYellow else Color(0x28FFFFFF),
                            shape = CircleShape
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { onSelectLighting(lighting) },
                    contentAlignment = Alignment.Center
                ) {
                    PortraitLightingGlyph(
                        lighting = lighting,
                        selected = isSelected,
                        modifier = Modifier.size(if (isSelected) 28.dp else 21.dp)
                    )
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = selectedLighting.displayName.uppercase(),
                color = CameraColors.AppleYellow,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(4.dp))
                    .background(Color(0x33FFD60A))
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            ) {
                Text(
                    text = if (isHardwareBokehActive) "HW + AI BOKEH" else "AI BOKEH",
                    color = CameraColors.AppleYellow,
                    fontSize = 8.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

@Composable
private fun DepthControlSlider(
    apertureFStop: Float,
    onApertureChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val blurPercent = (((14f - apertureFStop) / 12.6f) * 100f).toInt().coerceIn(0, 100)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xCC141416))
            .border(0.7.dp, Color(0x40FFD60A), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "BACKGROUND BLUR",
                color = CameraColors.WhiteMuted,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.8.sp
            )
            Text(
                text = "f/${String.format("%.1f", apertureFStop)} · $blurPercent%",
                color = CameraColors.AppleYellow,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = when {
                    blurPercent >= 75 -> "STRONG"
                    blurPercent >= 40 -> "NATURAL"
                    blurPercent > 0 -> "SUBTLE"
                    else -> "OFF"
                },
                color = CameraColors.WhiteSubtle,
                fontSize = 9.sp,
                fontWeight = FontWeight.Medium
            )
        }

        // Ruler tick marks above slider
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(14.dp)
                .padding(horizontal = 6.dp)
        ) {
            val count = 25
            val step = size.width / (count - 1)
            for (i in 0 until count) {
                val major = i % 3 == 0
                val x = i * step
                val h = if (major) size.height else size.height * 0.52f
                drawLine(
                    color = if (major) Color.White.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.3f),
                    start = Offset(x, size.height - h),
                    end = Offset(x, size.height),
                    strokeWidth = if (major) 2f else 1.2f,
                    cap = StrokeCap.Round
                )
            }
        }

        Slider(
            value = F_STOPS.indexOfFirst { it >= apertureFStop }.takeIf { it >= 0 }?.toFloat() ?: 2f,
            onValueChange = { idx ->
                val clamped = idx.toInt().coerceIn(0, F_STOPS.lastIndex)
                onApertureChange(F_STOPS[clamped])
            },
            valueRange = 0f..F_STOPS.lastIndex.toFloat(),
            steps = F_STOPS.size - 2,
            colors = SliderDefaults.colors(
                thumbColor = CameraColors.AppleYellow,
                activeTrackColor = CameraColors.AppleYellow,
                inactiveTrackColor = Color.White.copy(alpha = 0.25f)
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

/**
 * Geometric lighting cube / hexagon icons inspired directly by Apple's Camera Portrait Lighting UI.
 */
@Composable
private fun PortraitLightingGlyph(
    lighting: PortraitLighting,
    selected: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val cx = size.width / 2f
        val cy = size.height / 2f
        val r = size.minDimension * 0.44f
        val tint = if (selected) Color.White else Color.White.copy(alpha = 0.8f)

        val hexPath = Path().apply {
            for (i in 0..5) {
                val angle = (PI / 3.0) * i - PI / 2.0
                val x = cx + (r * cos(angle)).toFloat()
                val y = cy + (r * sin(angle)).toFloat()
                if (i == 0) moveTo(x, y) else lineTo(x, y)
            }
            close()
        }

        when (lighting) {
            PortraitLighting.NATURAL -> {
                drawPath(hexPath, color = tint, style = Stroke(width = 2.2f))
                drawCircle(color = tint, radius = r * 0.22f, center = Offset(cx, cy))
            }
            PortraitLighting.STUDIO -> {
                // Iconic 3D shaded hexagon cube matching the screenshot center glyph!
                drawPath(hexPath, color = tint.copy(alpha = 0.25f))
                drawPath(hexPath, color = tint, style = Stroke(width = 2.4f))
                val inner = Path().apply {
                    moveTo(cx, cy)
                    lineTo(cx, cy + r)
                    moveTo(cx, cy)
                    lineTo(cx - r * 0.866f, cy - r * 0.5f)
                    moveTo(cx, cy)
                    lineTo(cx + r * 0.866f, cy - r * 0.5f)
                }
                drawPath(inner, color = tint, style = Stroke(width = 2f))
                drawCircle(color = Color.White, radius = r * 0.16f, center = Offset(cx, cy - r * 0.35f))
            }
            PortraitLighting.CONTOUR -> {
                drawPath(hexPath, color = tint, style = Stroke(width = 2.2f))
                val leftHalf = Path().apply {
                    moveTo(cx, cy - r)
                    lineTo(cx - r * 0.866f, cy - r * 0.5f)
                    lineTo(cx - r * 0.866f, cy + r * 0.5f)
                    lineTo(cx, cy + r)
                    close()
                }
                drawPath(leftHalf, color = tint.copy(alpha = 0.72f))
            }
            PortraitLighting.STAGE -> {
                drawCircle(color = Color.Black, radius = r)
                drawCircle(color = tint, radius = r, style = Stroke(width = 2.2f))
                drawCircle(color = tint, radius = r * 0.45f)
            }
            PortraitLighting.STAGE_MONO -> {
                drawCircle(color = Color.Black, radius = r)
                drawCircle(color = tint, radius = r, style = Stroke(width = 2.2f))
                drawCircle(color = Color(0xFFBDBDBD), radius = r * 0.52f)
                drawCircle(color = Color.Black, radius = r * 0.52f, style = Stroke(width = 1.5f))
            }
            PortraitLighting.HIGH_KEY_MONO -> {
                drawCircle(color = Color.White, radius = r)
                drawCircle(color = Color(0xFF424242), radius = r * 0.42f, style = Stroke(width = 2.4f))
            }
        }
    }
}
