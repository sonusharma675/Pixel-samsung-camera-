package com.lumiere.camera.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumiere.camera.BuildConfig
import com.lumiere.camera.camera.device.AspectRatioOption
import com.lumiere.camera.camera.device.CameraSettings
import com.lumiere.camera.camera.device.HdrModeOption
import com.lumiere.camera.camera.device.JpegQualityOption
import com.lumiere.camera.camera.device.SharpnessProfile
import com.lumiere.camera.camera.device.TimerOption
import com.lumiere.camera.camera.device.VideoQuality

/**
 * Full iPhone-style Camera Settings overlay sheet with persisted options.
 */
@Composable
fun CameraSettingsSheet(
    settings: CameraSettings,
    supportedVideoQualities: List<VideoQuality>,
    selectedVideoQuality: VideoQuality,
    hdr10BitSupported: Boolean,
    hdr10BitEnabled: Boolean,
    deviceName: String,
    onAspectRatioChange: (AspectRatioOption) -> Unit,
    onMirrorFrontChange: (Boolean) -> Unit,
    onHdrModeChange: (HdrModeOption) -> Unit,
    onHighDetailChange: (Boolean) -> Unit,
    onJpegQualityChange: (JpegQualityOption) -> Unit,
    onSharpnessChange: (SharpnessProfile) -> Unit,
    onTimerChange: (TimerOption) -> Unit,
    onGridChange: (Boolean) -> Unit,
    onLevelChange: (Boolean) -> Unit,
    onVideoQualityChange: (VideoQuality) -> Unit,
    onHdr10BitChange: (Boolean) -> Unit,
    onVideoStabilizationChange: (Boolean) -> Unit,
    onOpenDiagnostics: () -> Unit,
    onResetSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xDD000000))
            .safeDrawingPadding()
            .clickable(onClick = onDismiss)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(top = 36.dp)
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Color(0xFF101012))
                .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clickable(enabled = false) {}
        ) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text("Camera Settings", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text("$deviceName · v${BuildConfig.VERSION_NAME}", color = CameraYellow, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                }
                Text(
                    "Done",
                    color = Color.Black,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(CameraYellow)
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 16.dp, vertical = 7.dp)
                )
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // PHOTO QUALITY
                SettingsSection("PHOTO QUALITY") {
                    SettingsSegmentedRow(
                        label = "Aspect Ratio",
                        options = AspectRatioOption.entries.map { it.label },
                        selectedIndex = AspectRatioOption.entries.indexOf(settings.aspectRatio),
                        onSelect = { onAspectRatioChange(AspectRatioOption.entries[it]) }
                    )
                    SettingsDivider()
                    SettingsSegmentedRow(
                        label = "HDR Mode",
                        options = HdrModeOption.entries.map { it.label },
                        selectedIndex = HdrModeOption.entries.indexOf(settings.hdrMode),
                        onSelect = { onHdrModeChange(HdrModeOption.entries[it]) }
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "High Detail (Max MP)",
                        subtitle = "Shoot full sensor resolution instead of fast 12–16 MP",
                        checked = settings.highDetailCapture,
                        onCheckedChange = onHighDetailChange
                    )
                    SettingsDivider()
                    SettingsSegmentedRow(
                        label = "JPEG Quality",
                        options = JpegQualityOption.entries.map { it.label },
                        selectedIndex = JpegQualityOption.entries.indexOf(settings.jpegQuality),
                        onSelect = { onJpegQualityChange(JpegQualityOption.entries[it]) }
                    )
                    SettingsDivider()
                    SettingsSegmentedRow(
                        label = "Sharpness",
                        options = SharpnessProfile.entries.map { it.label },
                        selectedIndex = SharpnessProfile.entries.indexOf(settings.sharpnessProfile),
                        onSelect = { onSharpnessChange(SharpnessProfile.entries[it]) }
                    )
                }

                // COMPOSITION & SELFIE
                SettingsSection("COMPOSITION & SELFIE") {
                    SettingsToggleRow(
                        title = "Mirror Front Camera",
                        subtitle = "Save selfies flipped left-to-right matching the preview",
                        checked = settings.mirrorFrontCamera,
                        onCheckedChange = onMirrorFrontChange
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "Rule of Thirds Grid",
                        subtitle = "Show 3×3 alignment lines in viewfinder",
                        checked = settings.showGrid,
                        onCheckedChange = onGridChange
                    )
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "Horizon Level",
                        subtitle = "Show tilt indicator bar when shooting level",
                        checked = settings.showLevel,
                        onCheckedChange = onLevelChange
                    )
                    SettingsDivider()
                    SettingsSegmentedRow(
                        label = "Shutter Timer",
                        options = TimerOption.entries.map { it.label },
                        selectedIndex = TimerOption.entries.indexOf(settings.timerOption),
                        onSelect = { onTimerChange(TimerOption.entries[it]) }
                    )
                }

                // VIDEO
                SettingsSection("VIDEO") {
                    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                        Text("Video Resolution & FPS", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                        Spacer(Modifier.height(8.dp))
                        val opts = supportedVideoQualities.ifEmpty { listOf(VideoQuality.FHD_1080_30) }
                        opts.chunked(3).forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                rowItems.forEach { q ->
                                    val selected = q == selectedVideoQuality
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(if (selected) CameraYellow else Color(0xFF28282C))
                                            .clickable { onVideoQualityChange(q) }
                                            .padding(vertical = 8.dp)
                                    ) {
                                        Text(
                                            q.label,
                                            color = if (selected) Color.Black else Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                                repeat(3 - rowItems.size) { Spacer(Modifier.weight(1f)) }
                            }
                        }
                    }
                    SettingsDivider()
                    SettingsToggleRow(
                        title = "OIS + EIS Stabilization",
                        subtitle = "Smooth handheld video recording",
                        checked = settings.videoStabilizationEnabled,
                        onCheckedChange = onVideoStabilizationChange
                    )
                    if (hdr10BitSupported) {
                        SettingsDivider()
                        SettingsToggleRow(
                            title = "10-bit HLG HDR Video",
                            subtitle = "Wide dynamic range HEVC recording",
                            checked = hdr10BitEnabled,
                            onCheckedChange = onHdr10BitChange
                        )
                    }
                }

                // DEVICE & SYSTEM
                SettingsSection("SYSTEM") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onOpenDiagnostics)
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text("Camera2 Diagnostics", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text("Inspect sensors, RAW/DNG, OIS & hardware level", color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
                        }
                        Text("›", color = CameraYellow, fontSize = 22.sp, fontWeight = FontWeight.Light)
                    }
                    SettingsDivider()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(onClick = onResetSettings)
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Text("Reset All Settings", color = CameraRed, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun SettingsSection(title: String, content: @Composable () -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            title,
            color = Color.White.copy(alpha = 0.5f),
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.9.sp,
            modifier = Modifier.padding(start = 8.dp, bottom = 6.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF1C1C1F))
                .padding(horizontal = 14.dp)
        ) {
            content()
        }
    }
}

@Composable
private fun SettingsDivider() {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(0.6.dp)
            .background(Color.White.copy(alpha = 0.08f))
    )
}

@Composable
private fun SettingsToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(subtitle, color = Color.White.copy(alpha = 0.55f), fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = CameraYellow,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFF3A3A3C)
            )
        )
    }
}

@Composable
private fun SettingsSegmentedRow(
    label: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(Color(0xFF28282C))
                .padding(2.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            options.forEachIndexed { idx, opt ->
                val selected = idx == selectedIndex
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(if (selected) CameraYellow else Color.Transparent)
                        .clickable { onSelect(idx) }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        opt,
                        color = if (selected) Color.Black else Color.White,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                    )
                }
            }
        }
    }
}
