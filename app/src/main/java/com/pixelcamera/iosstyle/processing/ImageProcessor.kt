package com.pixelcamera.iosstyle.processing

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.pixelcamera.iosstyle.data.AspectRatioMode
import com.pixelcamera.iosstyle.data.CameraMode
import com.pixelcamera.iosstyle.data.MediaRepository
import com.pixelcamera.iosstyle.data.PortraitLighting
import com.pixelcamera.iosstyle.data.StyleAdjustment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

object ImageProcessor {

    /**
     * Builds an Android ColorMatrix matching the selected Photographic Style & 2D pad position
     * plus optional Portrait Lighting color treatment. Used for both live viewfinder & JPEG export.
     */
    fun buildColorMatrix(
        style: StyleAdjustment,
        portraitMode: Boolean = false,
        lighting: PortraitLighting = PortraitLighting.NATURAL
    ): ColorMatrix {
        val matrix = ColorMatrix()

        val effTone = style.effectiveTone()       // -1 .. +1
        val effColor = style.effectiveColor()     // -1 .. +1
        val preset = style.preset

        // 1. Saturation
        val saturation = when {
            preset.isMonochrome -> 0f
            portraitMode && (lighting == PortraitLighting.STAGE_MONO || lighting == PortraitLighting.HIGH_KEY_MONO) -> 0f
            else -> (1f + effColor * 0.65f).coerceIn(0f, 1.85f)
        }
        val satMatrix = ColorMatrix().apply { setSaturation(saturation) }
        matrix.postConcat(satMatrix)

        // 2. Contrast & Tone lift/crush
        val lightingContrast = if (portraitMode) {
            when (lighting) {
                PortraitLighting.NATURAL -> 0f
                PortraitLighting.STUDIO -> 0.08f
                PortraitLighting.CONTOUR -> 0.22f
                PortraitLighting.STAGE -> 0.30f
                PortraitLighting.STAGE_MONO -> 0.42f
                PortraitLighting.HIGH_KEY_MONO -> 0.20f
            }
        } else 0f

        val lightingBrightness = if (portraitMode) {
            when (lighting) {
                PortraitLighting.NATURAL -> 0f
                PortraitLighting.STUDIO -> 10f
                PortraitLighting.CONTOUR -> -4f
                PortraitLighting.STAGE -> -8f
                PortraitLighting.STAGE_MONO -> -10f
                PortraitLighting.HIGH_KEY_MONO -> 28f
            }
        } else 0f

        val contrast = (1f + preset.contrastBoost - effTone * 0.14f + lightingContrast).coerceIn(0.75f, 1.75f)
        val translate = (-0.5f * contrast + 0.5f) * 255f + effTone * 38f + lightingBrightness

        val warmR = 1f + preset.warmth * 0.10f + preset.tintMagenta * 0.05f
        val warmG = 1f + preset.warmth * 0.02f - preset.tintMagenta * 0.04f
        val warmB = 1f - preset.warmth * 0.12f + preset.tintMagenta * 0.06f

        val toneMatrix = ColorMatrix(
            floatArrayOf(
                contrast * warmR, 0f, 0f, 0f, translate,
                0f, contrast * warmG, 0f, 0f, translate,
                0f, 0f, contrast * warmB, 0f, translate,
                0f, 0f, 0f, 1f, 0f
            )
        )
        matrix.postConcat(toneMatrix)
        return matrix
    }

    /**
     * Decodes raw JPEG bytes, applies EXIF orientation & optional front-camera mirror,
     * crops to selected aspect ratio, applies Photographic Style + Portrait bokeh/lighting,
     * and saves directly into MediaStore DCIM/AppleStyleCamera.
     */
    suspend fun processAndSavePhoto(
        context: Context,
        jpegBytes: ByteArray,
        mode: CameraMode,
        aspectRatio: AspectRatioMode,
        style: StyleAdjustment,
        lighting: PortraitLighting,
        apertureFStop: Float,
        focusNormalizedX: Float,
        focusNormalizedY: Float,
        mirrorHorizontally: Boolean
    ): Uri? = withContext(Dispatchers.Default) {
        val orientation = readExifOrientation(jpegBytes)
        val rawBitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return@withContext null

        var bitmap = applyOrientationAndMirror(rawBitmap, orientation, mirrorHorizontally)
        if (bitmap !== rawBitmap) rawBitmap.recycle()

        // Crop to selected aspect ratio (matching what user framed in viewfinder)
        val cropped = cropToAspect(bitmap, aspectRatio)
        if (cropped !== bitmap) {
            bitmap.recycle()
            bitmap = cropped
        }

        val isPortrait = mode == CameraMode.PORTRAIT
        val needsProcessing = isPortrait || !style.isDefault

        if (needsProcessing) {
            val processed = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(processed)

            // Apply Portrait depth bokeh blur if in Portrait mode and aperture is wide enough
            if (isPortrait && apertureFStop < 11f &&
                lighting != PortraitLighting.STAGE &&
                lighting != PortraitLighting.STAGE_MONO
            ) {
                val blurAmount = ((11f - apertureFStop) / 9.6f).coerceIn(0f, 1f)
                val blurred = fastDownscaleBlur(bitmap, (6 + blurAmount * 14).roundToInt())

                // Draw sharp base first, then composite blurred periphery via radial gradient mask
                val paint = Paint(Paint.ANTI_ALIAS_FLAG)
                canvas.drawBitmap(bitmap, 0f, 0f, paint)

                val cx = bitmap.width * focusNormalizedX.coerceIn(0.15f, 0.85f)
                val cy = bitmap.height * focusNormalizedY.coerceIn(0.15f, 0.85f)
                val radius = min(bitmap.width, bitmap.height) * (0.42f + (1f - blurAmount) * 0.22f)

                val maskBitmap = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
                val maskCanvas = Canvas(maskBitmap)
                maskCanvas.drawBitmap(blurred, null, android.graphics.Rect(0, 0, bitmap.width, bitmap.height), paint)

                val erasePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_OUT)
                    shader = RadialGradient(
                        cx, cy, radius,
                        intArrayOf(Color.BLACK, Color.BLACK, Color.TRANSPARENT),
                        floatArrayOf(0f, 0.45f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                maskCanvas.drawRect(0f, 0f, bitmap.width.toFloat(), bitmap.height.toFloat(), erasePaint)
                canvas.drawBitmap(maskBitmap, 0f, 0f, paint)
                maskBitmap.recycle()
                blurred.recycle()
            } else {
                canvas.drawBitmap(bitmap, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG))
            }

            // Apply Portrait Lighting vignette / stage backdrop
            if (isPortrait) {
                applyPortraitLightingOverlay(canvas, processed.width, processed.height, lighting, focusNormalizedX, focusNormalizedY)
            }

            // Apply Photographic Style + Portrait ColorMatrix in one pass
            val styled = Bitmap.createBitmap(processed.width, processed.height, Bitmap.Config.ARGB_8888)
            val sCanvas = Canvas(styled)
            val colorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(buildColorMatrix(style, isPortrait, lighting))
            }
            sCanvas.drawBitmap(processed, 0f, 0f, colorPaint)

            // Subtle warm/cool vignette for Dramatic / Amber / Rose Gold feel
            if (abs(style.preset.contrastBoost) > 0.15f) {
                val vigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = RadialGradient(
                        styled.width / 2f, styled.height / 2f,
                        styled.height * 0.72f,
                        intArrayOf(Color.TRANSPARENT, Color.argb(65, 0, 0, 0)),
                        floatArrayOf(0.55f, 1f),
                        Shader.TileMode.CLAMP
                    )
                }
                sCanvas.drawRect(0f, 0f, styled.width.toFloat(), styled.height.toFloat(), vigPaint)
            }

            processed.recycle()
            bitmap.recycle()
            bitmap = styled
        }

        val uri = saveBitmapToMediaStore(context, bitmap, mode.label)
        bitmap.recycle()
        uri
    }

    /**
     * Stitches multiple captured horizontal strips into a smooth wide panorama JPEG.
     */
    suspend fun stitchAndSavePanorama(
        context: Context,
        frames: List<Bitmap>
    ): Uri? = withContext(Dispatchers.Default) {
        if (frames.isEmpty()) return@withContext null
        if (frames.size == 1) {
            return@withContext saveBitmapToMediaStore(context, frames.first(), "PANO")
        }

        val targetHeight = frames.minOf { it.height }.coerceAtMost(1440)
        val scaledFrames = frames.map { frame ->
            val ratio = targetHeight.toFloat() / frame.height
            Bitmap.createScaledBitmap(frame, (frame.width * ratio).roundToInt(), targetHeight, true)
        }

        // Take central overlapping vertical strip from each subsequent frame with soft alpha blend
        val baseWidth = scaledFrames.first().width
        val stripStep = (baseWidth * 0.36f).roundToInt().coerceAtLeast(120)
        val totalWidth = baseWidth + stripStep * (scaledFrames.size - 1)
        val clampedWidth = totalWidth.coerceAtMost(7680)

        val output = Bitmap.createBitmap(clampedWidth, targetHeight, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        canvas.drawBitmap(scaledFrames.first(), 0f, 0f, paint)
        var currentX = baseWidth - (baseWidth - stripStep)

        for (i in 1 until scaledFrames.size) {
            val frame = scaledFrames[i]
            val srcStartX = (frame.width * 0.32f).roundToInt()
            val srcEndX = (srcStartX + stripStep).coerceAtMost(frame.width)
            val destLeft = (currentX - 40).coerceAtLeast(0)
            if (destLeft >= clampedWidth) break

            val sliceWidth = (srcEndX - srcStartX).coerceAtMost(clampedWidth - destLeft)
            if (sliceWidth > 0) {
                val srcRect = android.graphics.Rect(srcStartX, 0, srcStartX + sliceWidth, targetHeight)
                val dstRect = android.graphics.Rect(destLeft, 0, destLeft + sliceWidth, targetHeight)
                canvas.drawBitmap(frame, srcRect, dstRect, paint)
                currentX = destLeft + sliceWidth
            }
        }

        scaledFrames.forEach { it.recycle() }
        val uri = saveBitmapToMediaStore(context, output, "PANO")
        output.recycle()
        uri
    }

    private fun applyPortraitLightingOverlay(
        canvas: Canvas,
        width: Int,
        height: Int,
        lighting: PortraitLighting,
        focusX: Float,
        focusY: Float
    ) {
        val cx = width * focusX.coerceIn(0.2f, 0.8f)
        val cy = height * focusY.coerceIn(0.2f, 0.8f)
        val radius = min(width, height) * 0.52f

        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        when (lighting) {
            PortraitLighting.NATURAL -> Unit
            PortraitLighting.STUDIO -> {
                // Soft bright key light centered on subject
                paint.shader = RadialGradient(
                    cx, cy, radius * 1.15f,
                    intArrayOf(Color.argb(38, 255, 250, 240), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
            PortraitLighting.CONTOUR -> {
                // Dramatic edge falloff sculpting subject
                paint.shader = RadialGradient(
                    cx, cy, radius * 1.25f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(120, 0, 0, 0)),
                    floatArrayOf(0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
            PortraitLighting.STAGE, PortraitLighting.STAGE_MONO -> {
                // Pure black circular stage spotlight mask
                paint.shader = RadialGradient(
                    cx, cy, radius * 0.96f,
                    intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(245, 0, 0, 0), Color.BLACK),
                    floatArrayOf(0f, 0.48f, 0.82f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
            PortraitLighting.HIGH_KEY_MONO -> {
                // Clean pure white studio backdrop fade
                paint.shader = RadialGradient(
                    cx, cy, radius * 1.05f,
                    intArrayOf(Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(235, 255, 255, 255), Color.WHITE),
                    floatArrayOf(0f, 0.52f, 0.86f, 1f),
                    Shader.TileMode.CLAMP
                )
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), paint)
            }
        }
    }

    private fun fastDownscaleBlur(src: Bitmap, factor: Int): Bitmap {
        val safeFactor = factor.coerceIn(4, 24)
        val w = (src.width / safeFactor).coerceAtLeast(16)
        val h = (src.height / safeFactor).coerceAtLeast(16)
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        return Bitmap.createScaledBitmap(small, src.width / 2, src.height / 2, true).also {
            small.recycle()
        }
    }

    private fun readExifOrientation(bytes: ByteArray): Int = runCatching {
        ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL
        )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

    private fun applyOrientationAndMirror(bitmap: Bitmap, orientation: Int, mirror: Boolean): Bitmap {
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
        }
        if (mirror) {
            matrix.postScale(-1f, 1f)
        }
        if (matrix.isIdentity) return bitmap
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }

    private fun cropToAspect(bitmap: Bitmap, aspect: AspectRatioMode): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val targetPortrait = h >= w
        val desiredRatio = if (targetPortrait) aspect.ratio else (1f / aspect.ratio)
        val currentRatio = w.toFloat() / h.toFloat()
        if (abs(currentRatio - desiredRatio) < 0.03f) return bitmap

        return if (currentRatio > desiredRatio) {
            val newW = (h * desiredRatio).roundToInt().coerceIn(1, w)
            val left = (w - newW) / 2
            Bitmap.createBitmap(bitmap, left, 0, newW, h)
        } else {
            val newH = (w / desiredRatio).roundToInt().coerceIn(1, h)
            val top = (h - newH) / 2
            Bitmap.createBitmap(bitmap, 0, top, w, newH)
        }
    }

    private fun saveBitmapToMediaStore(context: Context, bitmap: Bitmap, prefix: String): Uri? {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val filename = "IMG_${prefix}_${stamp}.jpg"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, filename)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(
                    MediaStore.Images.Media.RELATIVE_PATH,
                    "${Environment.DIRECTORY_DCIM}/${MediaRepository.ALBUM_FOLDER}"
                )
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
        }

        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
        return try {
            val stream: OutputStream? = resolver.openOutputStream(uri)
            stream?.use {
                bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }
}
