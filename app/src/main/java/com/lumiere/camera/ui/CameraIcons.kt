package com.lumiere.camera.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.lumiere.camera.camera.device.FlashMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

val CameraYellow = Color(0xFFFFD60A)
val CameraRed = Color(0xFFFF3B30)
val GlassPillBg = Color(0x991C1C1E)
val GlassPillBorder = Color(0x33FFFFFF)

@Composable
fun FlashIcon(mode: FlashMode, modifier: Modifier = Modifier, size: Dp = 20.dp) {
    val tint = when (mode) {
        FlashMode.ON -> CameraYellow
        FlashMode.AUTO -> CameraYellow
        FlashMode.OFF -> Color.White.copy(alpha = 0.85f)
    }
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val bolt = Path().apply {
            moveTo(w * 0.58f, h * 0.08f)
            lineTo(w * 0.24f, h * 0.54f)
            lineTo(w * 0.50f, h * 0.54f)
            lineTo(w * 0.42f, h * 0.92f)
            lineTo(w * 0.76f, h * 0.44f)
            lineTo(w * 0.50f, h * 0.44f)
            close()
        }
        if (mode == FlashMode.OFF) {
            drawPath(bolt, tint, style = Stroke(width = 1.6.dp.toPx(), join = StrokeJoin.Round))
            drawLine(
                color = tint,
                start = Offset(w * 0.16f, h * 0.16f),
                end = Offset(w * 0.84f, h * 0.84f),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        } else {
            drawPath(bolt, tint)
        }
    }
}

@Composable
fun FlipCameraIcon(tint: Color = Color.White, size: Dp = 24.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        // Top arc
        drawArc(
            color = tint,
            startAngle = 205f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(w * 0.15f, h * 0.18f),
            size = Size(w * 0.70f, h * 0.64f),
            style = stroke
        )
        // Bottom arc
        drawArc(
            color = tint,
            startAngle = 25f,
            sweepAngle = 130f,
            useCenter = false,
            topLeft = Offset(w * 0.15f, h * 0.18f),
            size = Size(w * 0.70f, h * 0.64f),
            style = stroke
        )
        // Top arrow head
        drawLine(tint, Offset(w * 0.74f, h * 0.24f), Offset(w * 0.82f, h * 0.36f), 1.8.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.68f, h * 0.36f), Offset(w * 0.82f, h * 0.36f), 1.8.dp.toPx(), StrokeCap.Round)
        // Bottom arrow head
        drawLine(tint, Offset(w * 0.26f, h * 0.76f), Offset(w * 0.18f, h * 0.64f), 1.8.dp.toPx(), StrokeCap.Round)
        drawLine(tint, Offset(w * 0.32f, h * 0.64f), Offset(w * 0.18f, h * 0.64f), 1.8.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun SunIcon(tint: Color = CameraYellow, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val r = this.size.minDimension * 0.22f
        drawCircle(tint, radius = r, center = c)
        val inner = this.size.minDimension * 0.33f
        val outer = this.size.minDimension * 0.48f
        for (i in 0 until 8) {
            val angle = i * (PI / 4.0)
            drawLine(
                color = tint,
                start = Offset(c.x + (cos(angle) * inner).toFloat(), c.y + (sin(angle) * inner).toFloat()),
                end = Offset(c.x + (cos(angle) * outer).toFloat(), c.y + (sin(angle) * outer).toFloat()),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun StylesIcon(active: Boolean, size: Dp = 20.dp) {
    val tint = if (active) CameraYellow else Color.White.copy(alpha = 0.9f)
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = Stroke(width = 1.6.dp.toPx())
        // Three overlapping photographic style cards
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.14f, h * 0.24f),
            size = Size(w * 0.56f, h * 0.58f),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = stroke
        )
        drawRoundRect(
            color = tint.copy(alpha = 0.65f),
            topLeft = Offset(w * 0.28f, h * 0.16f),
            size = Size(w * 0.56f, h * 0.58f),
            cornerRadius = CornerRadius(3.dp.toPx()),
            style = stroke
        )
    }
}

@Composable
fun MoonIcon(active: Boolean, size: Dp = 16.dp) {
    val tint = if (active) CameraYellow else Color.White.copy(alpha = 0.85f)
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val path = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(w * 0.18f, h * 0.14f, w * 0.88f, h * 0.86f))
        }
        val cutout = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(w * 0.36f, h * 0.06f, w * 0.98f, h * 0.72f))
        }
        val crescent = Path().apply {
            op(path, cutout, androidx.compose.ui.graphics.PathOperation.Difference)
        }
        drawPath(crescent, tint)
    }
}

@Composable
fun GridIcon(active: Boolean, size: Dp = 18.dp) {
    val tint = if (active) CameraYellow else Color.White.copy(alpha = 0.85f)
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val sw = 1.4.dp.toPx()
        drawRoundRect(tint, cornerRadius = CornerRadius(2.dp.toPx()), style = Stroke(sw))
        drawLine(tint, Offset(w / 3f, 0f), Offset(w / 3f, h), sw)
        drawLine(tint, Offset(w * 2f / 3f, 0f), Offset(w * 2f / 3f, h), sw)
        drawLine(tint, Offset(0f, h / 3f), Offset(w, h / 3f), sw)
        drawLine(tint, Offset(0f, h * 2f / 3f), Offset(w, h * 2f / 3f), sw)
    }
}

@Composable
fun InfoIcon(tint: Color = Color.White, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val r = this.size.minDimension * 0.44f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        drawCircle(tint, r, c, style = Stroke(1.5.dp.toPx()))
        drawCircle(tint, 1.4.dp.toPx(), Offset(c.x, c.y - r * 0.38f))
        drawLine(tint, Offset(c.x, c.y - r * 0.05f), Offset(c.x, c.y + r * 0.46f), 1.6.dp.toPx(), StrokeCap.Round)
    }
}

@Composable
fun ChevronIcon(expanded: Boolean, tint: Color = Color.White, size: Dp = 18.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val yMid = if (expanded) h * 0.62f else h * 0.38f
        val yTip = if (expanded) h * 0.34f else h * 0.66f
        val path = Path().apply {
            moveTo(w * 0.22f, yMid)
            lineTo(w * 0.50f, yTip)
            lineTo(w * 0.78f, yMid)
        }
        drawPath(path, tint, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun SettingsIcon(tint: Color = Color.White, size: Dp = 20.dp) {
    Canvas(modifier = Modifier.size(size)) {
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        val rBase = this.size.minDimension * 0.34f
        val rTooth = this.size.minDimension * 0.46f
        val rHole = this.size.minDimension * 0.16f
        val gear = Path()
        val teeth = 8
        for (i in 0 until teeth) {
            val a0 = (i * 2.0 * PI) / teeth - 0.18
            val a1 = (i * 2.0 * PI) / teeth - 0.10
            val a2 = (i * 2.0 * PI) / teeth + 0.10
            val a3 = (i * 2.0 * PI) / teeth + 0.18
            val p0 = Offset(c.x + (cos(a0) * rBase).toFloat(), c.y + (sin(a0) * rBase).toFloat())
            val p1 = Offset(c.x + (cos(a1) * rTooth).toFloat(), c.y + (sin(a1) * rTooth).toFloat())
            val p2 = Offset(c.x + (cos(a2) * rTooth).toFloat(), c.y + (sin(a2) * rTooth).toFloat())
            val p3 = Offset(c.x + (cos(a3) * rBase).toFloat(), c.y + (sin(a3) * rBase).toFloat())
            if (i == 0) gear.moveTo(p0.x, p0.y) else gear.lineTo(p0.x, p0.y)
            gear.lineTo(p1.x, p1.y)
            gear.lineTo(p2.x, p2.y)
            gear.lineTo(p3.x, p3.y)
        }
        gear.close()
        val hole = Path().apply {
            addOval(androidx.compose.ui.geometry.Rect(c.x - rHole, c.y - rHole, c.x + rHole, c.y + rHole))
        }
        val finalGear = Path().apply {
            op(gear, hole, androidx.compose.ui.graphics.PathOperation.Difference)
        }
        drawPath(finalGear, tint)
    }
}
