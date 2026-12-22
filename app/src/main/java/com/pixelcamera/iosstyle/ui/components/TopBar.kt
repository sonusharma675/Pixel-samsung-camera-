package com.pixelcamera.iosstyle.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BlurOn
import androidx.compose.material.icons.rounded.FlashAuto
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelcamera.iosstyle.data.AspectRatioMode
import com.pixelcamera.iosstyle.data.CameraMode
import com.pixelcamera.iosstyle.data.FlashMode
import com.pixelcamera.iosstyle.data.PhotoQualityMode
import com.pixelcamera.iosstyle.data.TimerMode
import com.pixelcamera.iosstyle.data.VideoResolution
import com.pixelcamera.iosstyle.ui.theme.CameraColors

@Composable
fun CameraTopBar(
    mode: CameraMode,
    flashMode: FlashMode,
    aspectRatio: AspectRatioMode,
    timerMode: TimerMode,
    showGrid: Boolean,
    videoResolution: VideoResolution,
    photoQualityMode: PhotoQualityMode,
    highRes50MpMode: Boolean,
    isRecording: Boolean,
    recordingDurationMs: Long,
    isDrawerOpen: Boolean,
    isStylePadOpen: Boolean,
    hasActiveStyle: Boolean,
    isDepthSliderOpen: Boolean,
    apertureFStop: Float,
    onCycleFlash: () -> Unit,
    onToggleDrawer: () -> Unit,
    onToggleStylePad: () -> Unit,
    onToggleDepthSlider: () -> Unit,
    onCyclePhotoQuality: () -> Unit,
    onToggleHighRes: () -> Unit,
    onCycleVideoResolution: () -> Unit,
    onCycleAspectRatio: () -> Unit,
    onCycleTimer: () -> Unit,
    onToggleGrid: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (isRecording) {
            RecordingTimerPill(recordingDurationMs)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left cluster: Flash + Blur f/ (Portrait) OR MAX/50MP badge (Photo/Selfie)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassCircleButton(
                        onClick = onCycleFlash,
                        active = flashMode != FlashMode.OFF,
                        size = 38.dp
                    ) {
                        val icon = when (flashMode) {
                            FlashMode.OFF -> Icons.Rounded.FlashOff
                            FlashMode.AUTO -> Icons.Rounded.FlashAuto
                            FlashMode.ON -> Icons.Rounded.FlashOn
                        }
                        Icon(
                            imageVector = icon,
                            contentDescription = "Flash ${flashMode.label}",
                            tint = if (flashMode != FlashMode.OFF) CameraColors.AppleYellow else CameraColors.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    if (mode == CameraMode.PHOTO || mode == CameraMode.SELFIE) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(
                                    if (highRes50MpMode) Color(0x40FFD60A) else CameraColors.GlassPill
                                )
                                .border(
                                    0.7.dp,
                                    if (highRes50MpMode) CameraColors.AppleYellow.copy(alpha = 0.7f) else CameraColors.GlassBorder,
                                    RoundedCornerShape(17.dp)
                                )
                                .clickable(onClick = onToggleHighRes)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (highRes50MpMode) "MAX RES" else "12MP",
                                color = if (highRes50MpMode) CameraColors.AppleYellow else CameraColors.WhiteMuted,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                        }
                    }

                    if (mode == CameraMode.PORTRAIT) {
                        Box(
                            modifier = Modifier
                                .height(34.dp)
                                .clip(RoundedCornerShape(17.dp))
                                .background(
                                    if (isDepthSliderOpen) CameraColors.AppleYellow else CameraColors.GlassPill
                                )
                                .border(
                                    0.6.dp,
                                    if (isDepthSliderOpen) Color.Transparent else CameraColors.GlassBorder,
                                    RoundedCornerShape(17.dp)
                                )
                                .clickable(onClick = onToggleDepthSlider)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "BLUR f/${String.format("%.1f", apertureFStop)}",
                                color = if (isDepthSliderOpen) CameraColors.Black else CameraColors.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Center pill: Video resolution OR expandable chevron / Photo quality mode
                if (mode == CameraMode.VIDEO) {
                    Box(
                        modifier = Modifier
                            .height(34.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(CameraColors.GlassPill)
                            .border(0.6.dp, CameraColors.GlassBorder, RoundedCornerShape(17.dp))
                            .clickable(onClick = onCycleVideoResolution)
                            .padding(horizontal = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${videoResolution.label} · ${videoResolution.fpsLabel}",
                            color = CameraColors.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.6.sp
                        )
                    }
                } else {
                    GlassCircleButton(
                        onClick = onToggleDrawer,
                        active = isDrawerOpen,
                        size = 36.dp
                    ) {
                        Icon(
                            imageVector = if (isDrawerOpen) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            contentDescription = "More controls",
                            tint = CameraColors.White,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                // Right cluster: Photographic Styles pad toggle + Settings
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (mode == CameraMode.PHOTO || mode == CameraMode.SELFIE || mode == CameraMode.PORTRAIT) {
                        GlassCircleButton(
                            onClick = onToggleStylePad,
                            active = isStylePadOpen || hasActiveStyle,
                            size = 38.dp
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Palette,
                                contentDescription = "Photographic Styles",
                                tint = if (isStylePadOpen || hasActiveStyle) CameraColors.AppleYellow else CameraColors.White,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    GlassCircleButton(
                        onClick = onOpenSettings,
                        active = false,
                        size = 38.dp
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Settings,
                            contentDescription = "Settings",
                            tint = CameraColors.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Expandable iOS-style secondary control pill strip
        AnimatedVisibility(
            visible = isDrawerOpen && !isRecording,
            enter = fadeIn() + expandVertically(),
            exit = fadeOut() + shrinkVertically()
        ) {
            Row(
                modifier = Modifier
                    .padding(top = 10.dp)
                    .clip(RoundedCornerShape(24.dp))
                    .background(CameraColors.GlassDark)
                    .border(0.6.dp, CameraColors.GlassBorder, RoundedCornerShape(24.dp))
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                DrawerTextAction(
                    label = aspectRatio.label,
                    active = aspectRatio != AspectRatioMode.RATIO_4_3,
                    onClick = onCycleAspectRatio
                )
                if (mode == CameraMode.PHOTO || mode == CameraMode.SELFIE) {
                    DrawerTextAction(
                        label = photoQualityMode.shortLabel,
                        active = photoQualityMode != PhotoQualityMode.PRO_MAX,
                        onClick = onCyclePhotoQuality
                    )
                }
                DrawerIconAction(
                    icon = Icons.Rounded.Timer,
                    label = timerMode.label,
                    active = timerMode != TimerMode.OFF,
                    onClick = onCycleTimer
                )
                DrawerIconAction(
                    icon = Icons.Rounded.GridOn,
                    label = "Grid",
                    active = showGrid,
                    onClick = onToggleGrid
                )
                if (mode == CameraMode.PORTRAIT) {
                    DrawerIconAction(
                        icon = Icons.Rounded.BlurOn,
                        label = "Blur",
                        active = isDepthSliderOpen,
                        onClick = onToggleDepthSlider
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingTimerPill(durationMs: Long) {
    val totalSec = durationMs / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    Box(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(CameraColors.RecordRed)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = String.format("%02d:%02d", mins, secs),
            color = CameraColors.White,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 1.sp
        )
    }
}

@Composable
fun GlassCircleButton(
    onClick: () -> Unit,
    active: Boolean,
    size: androidx.compose.ui.unit.Dp = 40.dp,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (active) Color(0x40FFD60A) else CameraColors.GlassPill)
            .border(
                0.7.dp,
                if (active) CameraColors.AppleYellow.copy(alpha = 0.7f) else CameraColors.GlassBorder,
                CircleShape
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

@Composable
private fun DrawerTextAction(label: String, active: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Color(0x33FFD60A) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            color = if (active) CameraColors.AppleYellow else CameraColors.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

@Composable
private fun DrawerIconAction(
    icon: ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) Color(0x33FFD60A) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) CameraColors.AppleYellow else CameraColors.WhiteMuted,
            modifier = Modifier.size(16.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text = label,
            color = if (active) CameraColors.AppleYellow else CameraColors.WhiteMuted,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium
        )
    }
}
