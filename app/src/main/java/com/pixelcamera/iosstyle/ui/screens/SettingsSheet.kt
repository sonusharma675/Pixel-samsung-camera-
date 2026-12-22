package com.pixelcamera.iosstyle.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixelcamera.iosstyle.R
import com.pixelcamera.iosstyle.data.AspectRatioMode
import com.pixelcamera.iosstyle.data.CameraSettings
import com.pixelcamera.iosstyle.data.SensorProfile
import com.pixelcamera.iosstyle.data.VideoResolution
import com.pixelcamera.iosstyle.ui.theme.CameraColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CameraSettingsSheet(
    settings: CameraSettings,
    sensorProfile: SensorProfile,
    onUpdate: ((CameraSettings) -> CameraSettings) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF141416),
        contentColor = Color.White
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            // App header with custom glass-lens icon preview
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(bottom = 18.dp)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.app_icon_preview),
                    contentDescription = "Camera Icon",
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(
                        text = "Camera",
                        color = Color.White,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "v1.1.0 · Saves to DCIM/${settings.saveFolderName}",
                        color = CameraColors.WhiteMuted,
                        fontSize = 12.sp
                    )
                }
            }

            // Detected Camera2 Sensor Hardware Card
            SettingsSectionLabel("ACTIVE SENSOR HARDWARE")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1E1E22))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = sensorProfile.activeCameraLabel,
                    color = CameraColors.AppleYellow,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
                val resText = when {
                    sensorProfile.highResMp > sensorProfile.standardMp ->
                        "Max: ${String.format("%.1f", sensorProfile.highResMp)} MP (${sensorProfile.highResWidth}×${sensorProfile.highResHeight})"
                    sensorProfile.standardMp > 0f ->
                        "Max: ${String.format("%.1f", sensorProfile.standardMp)} MP (${sensorProfile.maxJpegWidth}×${sensorProfile.maxJpegHeight})"
                    else -> "Max available ISP resolution"
                }
                Text(text = resText, color = Color.White, fontSize = 12.sp)
                val optical = buildString {
                    sensorProfile.aperture?.let { append("f/${String.format("%.1f", it)}  ·  ") }
                    append(if (sensorProfile.hasOis) "OIS ON" else "EIS")
                    append("  ·  ${sensorProfile.physicalLensCount} lens${if (sensorProfile.physicalLensCount > 1) "es" else ""}")
                    append("  ·  HW ${String.format("%.1f", sensorProfile.hardwareMinZoom)}–${String.format("%.0f", sensorProfile.hardwareMaxZoom)}× (100× Super)")
                }
                Text(text = optical, color = CameraColors.WhiteMuted, fontSize = 11.sp)
            }

            Spacer(Modifier.height(16.dp))

            SettingsSectionLabel("GOOGLE PHOTOS")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1E1E22))
            ) {
                ToggleRow("Open Thumbnail in Google Photos", settings.openInGooglePhotos) { v ->
                    onUpdate { it.copy(openInGooglePhotos = v) }
                }
                SettingsDivider()
                ToggleRow("Auto-open After Capture", settings.autoOpenAfterCapture) { v ->
                    onUpdate { it.copy(autoOpenAfterCapture = v) }
                }
            }

            Spacer(Modifier.height(16.dp))

            SettingsSectionLabel("PRO QUALITY & SHARPNESS")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1E1E22))
            ) {
                ToggleRow("Max Resolution / 50MP Mode", settings.highRes50MpMode) { v ->
                    onUpdate { it.copy(highRes50MpMode = v) }
                }
                SettingsDivider()
                ToggleRow("Detail Sharpening (Unsharp Mask)", settings.detailSharpening) { v ->
                    onUpdate { it.copy(detailSharpening = v) }
                }
            }

            Spacer(Modifier.height(16.dp))

            SettingsSectionLabel("COMPOSITION")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1E1E22))
            ) {
                ToggleRow("Grid (Rule of Thirds)", settings.showGrid) { v ->
                    onUpdate { it.copy(showGrid = v) }
                }
                SettingsDivider()
                ToggleRow("Horizon Level", settings.showLevel) { v ->
                    onUpdate { it.copy(showLevel = v) }
                }
                SettingsDivider()
                ToggleRow("Mirror Front Camera", settings.mirrorFrontCamera) { v ->
                    onUpdate { it.copy(mirrorFrontCamera = v) }
                }
            }

            Spacer(Modifier.height(16.dp))

            SettingsSectionLabel("CAPTURE")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF1E1E22))
            ) {
                ToggleRow("Shutter Sound", settings.shutterSound) { v ->
                    onUpdate { it.copy(shutterSound = v) }
                }
                SettingsDivider()
                ChoiceRow(
                    title = "Default Aspect Ratio",
                    value = settings.defaultAspectRatio.label
                ) {
                    val values = AspectRatioMode.entries
                    val next = values[(values.indexOf(settings.defaultAspectRatio) + 1) % values.size]
                    onUpdate { it.copy(defaultAspectRatio = next) }
                }
                SettingsDivider()
                ChoiceRow(
                    title = "Record Video",
                    value = "${settings.videoResolution.label} · ${settings.videoResolution.fpsLabel} fps"
                ) {
                    val values = VideoResolution.entries
                    val next = values[(values.indexOf(settings.videoResolution) + 1) % values.size]
                    onUpdate { it.copy(videoResolution = next) }
                }
            }
        }
    }
}

@Composable
private fun SettingsSectionLabel(label: String) {
    Text(
        text = label,
        color = CameraColors.WhiteSubtle,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        letterSpacing = 0.8.sp,
        modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(color = Color(0x1FFFFFFF), modifier = Modifier.padding(horizontal = 16.dp))
}

@Composable
private fun ToggleRow(title: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onToggle(!checked) }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f))
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = CameraColors.AppleYellow,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFF3A3A3C)
            )
        )
    }
}

@Composable
private fun ChoiceRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(text = title, color = Color.White, fontSize = 14.sp)
        Text(
            text = value,
            color = CameraColors.AppleYellow,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
