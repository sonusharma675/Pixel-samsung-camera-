package com.pixelcamera.iosstyle.ui.components

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.decode.VideoFrameDecoder
import coil.request.ImageRequest
import com.pixelcamera.iosstyle.data.CameraMode
import com.pixelcamera.iosstyle.data.MediaItem
import com.pixelcamera.iosstyle.ui.theme.CameraColors
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun ZoomPillSelector(
    presets: List<Float>,
    currentZoom: Float,
    minZoom: Float,
    maxZoom: Float = 100f,
    showSlider: Boolean,
    onToggleSlider: () -> Unit,
    onSelectZoom: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (showSlider) {
            // Smooth logarithmic slider from minZoom (e.g. 0.5x) up to 100x Super Zoom
            val minLog = kotlin.math.ln(minZoom.coerceAtLeast(0.5f).toDouble()).toFloat()
            val maxLog = kotlin.math.ln(maxZoom.coerceAtLeast(2f).toDouble()).toFloat()
            val currentLog = kotlin.math.ln(currentZoom.coerceIn(minZoom, maxZoom).toDouble()).toFloat()
            val sliderVal = ((currentLog - minLog) / (maxLog - minLog).coerceAtLeast(0.01f)).coerceIn(0f, 1f)

            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xC8141416))
                    .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(16.dp))
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = if (currentZoom >= 10f) "${currentZoom.roundToInt()}× SUPER ZOOM"
                    else "${String.format("%.1f", currentZoom)}×",
                    color = CameraColors.AppleYellow,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp
                )
                androidx.compose.material3.Slider(
                    value = sliderVal,
                    onValueChange = { t ->
                        val next = kotlin.math.exp((minLog + t * (maxLog - minLog)).toDouble()).toFloat()
                        onSelectZoom(next.coerceIn(minZoom, maxZoom))
                    },
                    valueRange = 0f..1f,
                    colors = androidx.compose.material3.SliderDefaults.colors(
                        thumbColor = CameraColors.AppleYellow,
                        activeTrackColor = CameraColors.AppleYellow,
                        inactiveTrackColor = Color.White.copy(alpha = 0.28f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        LazyRow(
            modifier = Modifier
                .clip(RoundedCornerShape(22.dp))
                .background(Color(0x9E141416))
                .border(0.6.dp, Color(0x33FFFFFF), RoundedCornerShape(22.dp))
                .padding(horizontal = 5.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            items(presets.size) { idx ->
                val preset = presets[idx]
                val nextPreset = presets.getOrNull(idx + 1)
                val isSelected = when {
                    preset == presets.last() -> currentZoom >= preset * 0.85f
                    nextPreset != null -> currentZoom >= preset * 0.85f && currentZoom < (preset + nextPreset) / 2f
                    else -> abs(currentZoom - preset) < 0.25f
                }
                val label = when {
                    isSelected -> {
                        if (currentZoom >= 10f) "${currentZoom.roundToInt()}×"
                        else {
                            val rounded = (currentZoom * 10f).roundToInt() / 10f
                            if (rounded == rounded.toInt().toFloat()) "${rounded.toInt()}×" else "${rounded}×"
                        }
                    }
                    preset < 1f -> String.format("%.1f", preset).removePrefix("0")
                    else -> preset.toInt().toString()
                }
                val size by animateDpAsState(
                    targetValue = if (isSelected) 40.dp else 32.dp,
                    animationSpec = spring(stiffness = 500f),
                    label = "zoomSize"
                )
                Box(
                    modifier = Modifier
                        .size(size)
                        .clip(CircleShape)
                        .background(if (isSelected) Color(0xCC2C2C2E) else Color.Transparent)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            if (isSelected) {
                                onToggleSlider()
                            } else {
                                onSelectZoom(preset)
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        color = if (isSelected) CameraColors.AppleYellow else CameraColors.White,
                        fontSize = if (preset >= 100f) 9.sp else if (isSelected) 11.sp else 10.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
fun CameraBottomDeck(
    mode: CameraMode,
    availableModes: List<CameraMode>,
    latestMedia: MediaItem?,
    isRecording: Boolean,
    isPanoramaCapturing: Boolean,
    flipRotationDeg: Float,
    onSelectMode: (CameraMode) -> Unit,
    onShutterClick: () -> Unit,
    onOpenGallery: () -> Unit,
    onFlipCamera: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Color.Black.copy(alpha = 0.88f))
            .padding(top = 10.dp, bottom = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Mode Carousel with Apple Yellow active capsule pill
        val listState = rememberLazyListState()
        LaunchedEffect(mode) {
            val idx = availableModes.indexOf(mode).coerceAtLeast(0)
            listState.animateScrollToItem((idx - 1).coerceAtLeast(0))
        }

        if (!isRecording && !isPanoramaCapturing) {
            LazyRow(
                state = listState,
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items(availableModes) { item ->
                    val active = item == mode
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(16.dp))
                            .background(if (active) Color(0x333A3A3C) else Color.Transparent)
                            .border(
                                width = if (active) 0.7.dp else 0.dp,
                                color = if (active) Color(0x40FFD60A) else Color.Transparent,
                                shape = RoundedCornerShape(16.dp)
                            )
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) { onSelectMode(item) }
                            .padding(horizontal = 14.dp, vertical = 6.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = item.label,
                            color = if (active) CameraColors.AppleYellow else CameraColors.WhiteMuted,
                            fontSize = 12.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.SemiBold,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }
        } else {
            Spacer(Modifier.height(28.dp))
        }

        Spacer(Modifier.height(14.dp))

        // Shutter Row: Gallery Thumbnail | Shutter Button | Camera Flip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Left: Circular Gallery Thumbnail
            GalleryThumbnailButton(
                latestMedia = latestMedia,
                enabled = !isRecording && !isPanoramaCapturing,
                onClick = onOpenGallery
            )

            // Center: Iconic Apple Shutter Button
            AppleShutterButton(
                mode = mode,
                isRecording = isRecording,
                isPanoramaCapturing = isPanoramaCapturing,
                onClick = onShutterClick
            )

            // Right: Circular frosted Camera Flip Button
            val animRotation by animateFloatAsState(
                targetValue = flipRotationDeg,
                animationSpec = spring(dampingRatio = 0.7f, stiffness = 260f),
                label = "flipRotation"
            )
            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(CircleShape)
                    .background(Color(0xB8242426))
                    .border(0.7.dp, CameraColors.GlassBorder, CircleShape)
                    .clickable(
                        enabled = !isRecording && !isPanoramaCapturing,
                        onClick = onFlipCamera
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Cameraswitch,
                    contentDescription = "Switch Camera",
                    tint = CameraColors.White,
                    modifier = Modifier
                        .size(25.dp)
                        .rotate(animRotation)
                )
            }
        }
    }
}

@Composable
private fun GalleryThumbnailButton(
    latestMedia: MediaItem?,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .size(52.dp)
            .clip(CircleShape)
            .background(Color(0xFF1C1C1E))
            .border(1.5.dp, Color(0x66FFFFFF), CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (latestMedia != null) {
            val req = remember(latestMedia.uri) {
                ImageRequest.Builder(context)
                    .data(latestMedia.uri)
                    .decoderFactory(VideoFrameDecoder.Factory())
                    .crossfade(true)
                    .build()
            }
            AsyncImage(
                model = req,
                contentDescription = "Open Gallery",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            if (latestMedia.isVideo) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color(0xAA000000)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        } else {
            Icon(
                imageVector = Icons.Rounded.PhotoLibrary,
                contentDescription = "Gallery",
                tint = CameraColors.WhiteMuted,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun AppleShutterButton(
    mode: CameraMode,
    isRecording: Boolean,
    isPanoramaCapturing: Boolean,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.91f else 1f,
        animationSpec = spring(stiffness = 600f),
        label = "shutterScale"
    )
    val innerSize by animateDpAsState(
        targetValue = when {
            isRecording -> 30.dp
            isPanoramaCapturing -> 30.dp
            pressed -> 58.dp
            else -> 64.dp
        },
        animationSpec = spring(stiffness = 500f),
        label = "innerSize"
    )
    val innerCorner by animateDpAsState(
        targetValue = if (isRecording || isPanoramaCapturing) 8.dp else 36.dp,
        animationSpec = spring(stiffness = 500f),
        label = "innerCorner"
    )
    val innerColor = when {
        mode == CameraMode.VIDEO -> CameraColors.RecordRed
        isPanoramaCapturing -> CameraColors.AppleYellow
        else -> CameraColors.White
    }

    Box(
        modifier = Modifier
            .size(78.dp)
            .scale(scale)
            .clip(CircleShape)
            .border(3.5.dp, Color.White, CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(innerSize)
                .clip(RoundedCornerShape(innerCorner))
                .background(innerColor)
        )
    }
}
