package com.lumiere.camera.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lumiere.camera.camera.device.CapturedMedia
import com.lumiere.camera.camera.device.DeviceDiagnostics
import com.lumiere.camera.camera.engine.MediaSaver

/**
 * Full-screen iOS-inspired photo & video review viewer with EXIF badge, Share, and Delete.
 */
@Composable
fun GalleryViewerOverlay(
    items: List<CapturedMedia>,
    mediaSaver: MediaSaver,
    onClose: () -> Unit,
    onDelete: (CapturedMedia) -> Unit
) {
    val context = LocalContext.current
    var index by remember { mutableIntStateOf(0) }
    val safeIndex = index.coerceIn(0, (items.size - 1).coerceAtLeast(0))
    val current = items.getOrNull(safeIndex)
    var bitmap by remember(current?.uriString) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(current?.uriString) {
        bitmap = if (current != null && !current.isRawDng) {
            mediaSaver.decodePreview(current.uriString, 1600)
        } else {
            null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .safeDrawingPadding()
    ) {
        if (current == null) {
            Text(
                "No captures yet",
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.Center)
            )
        } else {
            // Preview area
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 76.dp),
                contentAlignment = Alignment.Center
            ) {
                val bmp = bitmap
                when {
                    bmp != null -> {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = current.displayName,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    current.isRawDng -> {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("RAW / DNG", color = CameraYellow, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(6.dp))
                            Text(current.displayName, color = Color.White.copy(alpha = 0.7f), fontSize = 12.sp)
                            Spacer(Modifier.height(8.dp))
                            Text("Open in Lightroom / Snapseed to develop", color = Color.White.copy(alpha = 0.5f), fontSize = 11.sp)
                        }
                    }
                }
                if (current.isVideo) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(Color(0xBB000000))
                            .border(1.dp, Color.White.copy(alpha = 0.6f), CircleShape)
                            .clickable {
                                val intent = Intent(Intent.ACTION_VIEW).apply {
                                    setDataAndType(Uri.parse(current.uriString), "video/mp4")
                                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                }
                                runCatching { context.startActivity(intent) }
                            }
                            .padding(horizontal = 20.dp, vertical = 10.dp)
                    ) {
                        Text("▶  Play Video", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "✕ Close",
                    color = Color.White,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(GlassPillBg)
                        .clickable(onClick = onClose)
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
                Text(
                    "${safeIndex + 1} / ${items.size}",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Text(
                    "Share",
                    color = CameraYellow,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(GlassPillBg)
                        .clickable {
                            val mime = when {
                                current.isVideo -> "video/mp4"
                                current.isRawDng -> "image/x-adobe-dng"
                                else -> "image/jpeg"
                            }
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = mime
                                putExtra(Intent.EXTRA_STREAM, Uri.parse(current.uriString))
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Share capture")) }
                        }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                )
            }

            // Bottom metadata + navigation + delete
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .background(Color(0xCC000000))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (current.metadataSummary.isNotBlank()) {
                    Text(
                        current.metadataSummary,
                        color = Color.White.copy(alpha = 0.82f),
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(8.dp))
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "‹ Prev",
                        color = if (safeIndex < items.lastIndex) Color.White else Color.White.copy(alpha = 0.25f),
                        fontSize = 13.sp,
                        modifier = Modifier.clickable(enabled = safeIndex < items.lastIndex) { index = safeIndex + 1 }
                    )
                    Text(
                        "Delete",
                        color = CameraRed,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable { onDelete(current) }
                    )
                    Text(
                        "Next ›",
                        color = if (safeIndex > 0) Color.White else Color.White.copy(alpha = 0.25f),
                        fontSize = 13.sp,
                        modifier = Modifier.clickable(enabled = safeIndex > 0) { index = safeIndex - 1 }
                    )
                }
            }
        }
    }
}

/**
 * Hardware Compatibility & Camera2 Diagnostics Sheet.
 * Confirms Motorola Signature 5G profile tuning, physical lenses, RAW/DNG, OIS, 10-bit HDR & Video FPS.
 */
@Composable
fun DeviceDiagnosticsSheet(
    diagnostics: DeviceDiagnostics?,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xBB000000))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.BottomCenter
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .background(Color(0xFF141416))
                .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp))
                .clickable(enabled = false) {}
                .padding(horizontal = 20.dp, vertical = 18.dp)
                .verticalScroll(rememberScrollState())
        ) {
            Box(
                modifier = Modifier
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.25f))
                    .align(Alignment.CenterHorizontally)
            )
            Spacer(Modifier.height(14.dp))
            Text("Device Compatibility & Camera2", color = CameraYellow, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp)
            Spacer(Modifier.height(4.dp))
            Text(
                diagnostics?.displayName ?: "Detecting device...",
                color = Color.White,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (diagnostics != null) {
                Text(
                    "${diagnostics.manufacturer} ${diagnostics.model} · Android ${diagnostics.androidVersion} (API ${diagnostics.apiLevel}) · ${diagnostics.chipset}",
                    color = Color.White.copy(alpha = 0.65f),
                    fontSize = 12.sp
                )
                Spacer(Modifier.height(14.dp))
                DiagRow("Camera2 Hardware Level", diagnostics.mainHardwareLevel)
                DiagRow("Detected Camera IDs", "${diagnostics.cameraCount}")
                DiagRow("RAW / DNG Capture", if (diagnostics.rawSupported) "Supported" else "Unavailable", diagnostics.rawSupported)
                DiagRow("Manual Sensor Controls", if (diagnostics.manualSensorSupported) "Supported" else "Limited", diagnostics.manualSensorSupported)
                DiagRow("Optical Stabilization (OIS)", if (diagnostics.oisSupported) "Supported" else "EIS Only", diagnostics.oisSupported)
                DiagRow("10-bit HLG HDR Video", if (diagnostics.hdr10BitVideoSupported) "Supported" else "8-bit SDR", diagnostics.hdr10BitVideoSupported)
                DiagRow("Max Video Profile", diagnostics.maxVideoLabel)
                Spacer(Modifier.height(12.dp))
                Text("Detected Lenses", color = CameraYellow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                diagnostics.lensSummaries.forEach { summary ->
                    Text(
                        "• $summary",
                        color = Color.White.copy(alpha = 0.85f),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(CircleShape)
                    .background(CameraYellow)
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 11.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("Done", color = Color.Black, fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DiagRow(label: String, value: String, highlight: Boolean = true) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label, color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
        Text(
            value,
            color = if (highlight) Color.White else Color.White.copy(alpha = 0.5f),
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
