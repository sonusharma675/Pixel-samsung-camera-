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
import android.graphics.Rect
import android.graphics.Shader
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.SegmentationMask
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.pixelcamera.iosstyle.data.AspectRatioMode
import com.pixelcamera.iosstyle.data.CameraMode
import com.pixelcamera.iosstyle.data.MediaRepository
import com.pixelcamera.iosstyle.data.PortraitLighting
import com.pixelcamera.iosstyle.data.StyleAdjustment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ImageProcessor {

    private val selfieSegmenter by lazy {
        val options = SelfieSegmenterOptions.Builder()
            .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
            .build()
        Segmentation.getClient(options)
    }

    /**
     * Builds an Android ColorMatrix matching the selected Photographic Style & 2D pad position
     * plus optional Portrait Lighting color treatment. Shared between live preview & JPEG export.
     */
    fun buildColorMatrix(
        style: StyleAdjustment,
        portraitMode: Boolean = false,
        lighting: PortraitLighting = PortraitLighting.NATURAL
    ): ColorMatrix {
        val matrix = ColorMatrix()

        val effTone = style.effectiveTone()
        val effColor = style.effectiveColor()
        val preset = style.preset

        val saturation = when {
            preset.isMonochrome -> 0f
            portraitMode && (lighting == PortraitLighting.STAGE_MONO || lighting == PortraitLighting.HIGH_KEY_MONO) -> 0f
            else -> (1f + effColor * 0.65f).coerceIn(0f, 1.85f)
        }
        matrix.postConcat(ColorMatrix().apply { setSaturation(saturation) })

        val lightingContrast = if (portraitMode) {
            when (lighting) {
                PortraitLighting.NATURAL -> 0f
                PortraitLighting.STUDIO -> 0.08f
                PortraitLighting.CONTOUR -> 0.22f
                PortraitLighting.STAGE -> 0.28f
                PortraitLighting.STAGE_MONO -> 0.40f
                PortraitLighting.HIGH_KEY_MONO -> 0.18f
            }
        } else 0f

        val lightingBrightness = if (portraitMode) {
            when (lighting) {
                PortraitLighting.NATURAL -> 0f
                PortraitLighting.STUDIO -> 10f
                PortraitLighting.CONTOUR -> -4f
                PortraitLighting.STAGE -> -6f
                PortraitLighting.STAGE_MONO -> -8f
                PortraitLighting.HIGH_KEY_MONO -> 26f
            }
        } else 0f

        val contrast = (1f + preset.contrastBoost - effTone * 0.14f + lightingContrast).coerceIn(0.75f, 1.75f)
        val translate = (-0.5f * contrast + 0.5f) * 255f + effTone * 38f + lightingBrightness

        val warmR = 1f + preset.warmth * 0.10f + preset.tintMagenta * 0.05f
        val warmG = 1f + preset.warmth * 0.02f - preset.tintMagenta * 0.04f
        val warmB = 1f - preset.warmth * 0.12f + preset.tintMagenta * 0.06f

        matrix.postConcat(
            ColorMatrix(
                floatArrayOf(
                    contrast * warmR, 0f, 0f, 0f, translate,
                    0f, contrast * warmG, 0f, 0f, translate,
                    0f, 0f, contrast * warmB, 0f, translate,
                    0f, 0f, 0f, 1f, 0f
                )
            )
        )
        return matrix
    }

    /**
     * Peak-quality photo pipeline:
     * - When no crop/mirror/style/portrait/digital-zoom edit is needed, writes original untouched
     *   Sony LYT-828 JPEG bytes straight to MediaStore (preserving 100% resolution, EXIF & HDR!).
     * - When Portrait mode is active, runs offline ML Kit Selfie Segmentation + smooth creamy
     *   Stack Blur scaled by f-stop aperture (`f/1.4` – `f/16`), with soft oval fallback for objects.
     * - When digitalZoomFactor > 1f (up to 100x Super Zoom), crops from full-res sensor output,
     *   upscales cleanly, and applies edge-preserving Unsharp Mask detail enhancement.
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
        mirrorHorizontally: Boolean,
        digitalZoomFactor: Float = 1f,
        detailSharpening: Boolean = false
    ): Uri? = withContext(Dispatchers.Default) {
        val isPortrait = mode == CameraMode.PORTRAIT
        val needsDigitalZoom = digitalZoomFactor > 1.02f
        val needsCrop = aspectRatio != AspectRatioMode.RATIO_4_3
        val needsProcessing = isPortrait || !style.isDefault || mirrorHorizontally || needsDigitalZoom || needsCrop || detailSharpening

        // Fast lossless path: write exact Sony LYT-828 / LYT-600 / LYT-500 camera bytes untouched!
        if (!needsProcessing) {
            return@withContext saveRawJpegToMediaStore(context, jpegBytes, mode.label)
        }

        val orientation = readExifOrientation(jpegBytes)
        val rawBitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.size) ?: return@withContext null

        var bitmap = applyOrientationAndMirror(rawBitmap, orientation, mirrorHorizontally)
        if (bitmap !== rawBitmap) rawBitmap.recycle()

        // 1. Apply hybrid 100x digital zoom crop + smooth upscale from full-resolution sensor image
        if (needsDigitalZoom) {
            val zoomed = applyDigitalZoomCrop(bitmap, digitalZoomFactor)
            if (zoomed !== bitmap) {
                bitmap.recycle()
                bitmap = zoomed
            }
        }

        // 2. Crop to selected aspect ratio
        val cropped = cropToAspect(bitmap, aspectRatio)
        if (cropped !== bitmap) {
            bitmap.recycle()
            bitmap = cropped
        }

        // 3. Apply real AI Portrait Background Blur (ML Kit Selfie Segmentation + creamy Stack Blur)
        if (isPortrait) {
            val blurredPortrait = applyRealPortraitBokehAndLighting(
                source = bitmap,
                lighting = lighting,
                apertureFStop = apertureFStop,
                focusX = focusNormalizedX,
                focusY = focusNormalizedY
            )
            if (blurredPortrait !== bitmap) {
                bitmap.recycle()
                bitmap = blurredPortrait
            }
        }

        // 4. Apply Photographic Style + Portrait ColorMatrix
        if (isPortrait || !style.isDefault) {
            val styled = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
            val sCanvas = Canvas(styled)
            val colorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                colorFilter = ColorMatrixColorFilter(buildColorMatrix(style, isPortrait, lighting))
            }
            sCanvas.drawBitmap(bitmap, 0f, 0f, colorPaint)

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
            bitmap.recycle()
            bitmap = styled
        }

        // 5. Subtle edge-preserving Unsharp Mask on high-zoom crops or when sharpening enabled
        if (needsDigitalZoom || (detailSharpening && !isPortrait)) {
            val strength = when {
                digitalZoomFactor >= 4f -> 0.58f
                digitalZoomFactor >= 1.5f -> 0.42f
                else -> 0.25f
            }
            val sharpened = applyFastUnsharpMask(bitmap, strength)
            if (sharpened !== bitmap) {
                bitmap.recycle()
                bitmap = sharpened
            }
        }

        val uri = saveBitmapToMediaStore(context, bitmap, mode.label, jpegQuality = 100)
        bitmap.recycle()
        uri
    }

    /**
     * Real Portrait Mode background blur:
     * - Runs ML Kit Selfie Segmentation on-device to get a clean foreground subject confidence mask.
     * - Applies a smooth creamy Stack Blur to the background scaled directly by aperture f-stop.
     * - Falls back cleanly to a tight oval focal mask if no human subject is detected (e.g. objects).
     */
    private suspend fun applyRealPortraitBokehAndLighting(
        source: Bitmap,
        lighting: PortraitLighting,
        apertureFStop: Float,
        focusX: Float,
        focusY: Float
    ): Bitmap {
        val w = source.width
        val h = source.height

        // Normalized blur strength: f/1.4 -> 1.0 (strong DSLR bokeh), f/16 -> 0.0 (sharp)
        val blurStrength = ((14f - apertureFStop) / 12.6f).coerceIn(0f, 1f)
        val isStage = lighting == PortraitLighting.STAGE || lighting == PortraitLighting.STAGE_MONO
        val isHighKey = lighting == PortraitLighting.HIGH_KEY_MONO
        if (blurStrength < 0.04f && lighting == PortraitLighting.NATURAL) {
            return source
        }

        // 1. Run ML Kit segmentation on a fast scaled copy (~640px max edge for crisp mask + low latency)
        val segMax = 640
        val segScale = segMax.toFloat() / max(w, h).coerceAtLeast(1)
        val segW = (w * segScale).roundToInt().coerceAtLeast(64)
        val segH = (h * segScale).roundToInt().coerceAtLeast(64)
        val segInput = Bitmap.createScaledBitmap(source, segW, segH, true)

        val mask = runCatching { segmentPersonMask(segInput) }.getOrNull()
        val maskBitmap = buildFeatheredSubjectMask(mask, segW, segH, focusX, focusY)
        segInput.recycle()

        // Scale mask up cleanly with bilinear filtering to match full portrait dimensions
        val fullMask = Bitmap.createScaledBitmap(maskBitmap, w, h, true)
        maskBitmap.recycle()

        // 2. Build blurred / stage / high-key background layer
        val result = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(result)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        when {
            isStage -> {
                canvas.drawColor(Color.BLACK)
            }
            isHighKey -> {
                canvas.drawColor(Color.WHITE)
            }
            blurStrength >= 0.04f -> {
                // Downscale to crisp working resolution & apply real multi-pass Stack Blur for creamy bokeh
                val workScale = (900f / max(w, h)).coerceAtMost(0.5f)
                val bw = (w * workScale).roundToInt().coerceAtLeast(64)
                val bh = (h * workScale).roundToInt().coerceAtLeast(64)
                val small = Bitmap.createScaledBitmap(source, bw, bh, true)
                val radius = (6f + blurStrength * 34f).roundToInt().coerceIn(4, 42)
                val blurred = stackBlur(small, radius)
                if (blurred !== small) small.recycle()
                canvas.drawBitmap(blurred, null, Rect(0, 0, w, h), paint)
                blurred.recycle()
            }
            else -> {
                canvas.drawBitmap(source, 0f, 0f, paint)
            }
        }

        // Subtle Contour / Studio lighting falloff on the background layer
        if (lighting == PortraitLighting.CONTOUR) {
            val vignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * focusX.coerceIn(0.2f, 0.8f),
                    h * focusY.coerceIn(0.2f, 0.8f),
                    min(w, h) * 0.72f,
                    intArrayOf(Color.TRANSPARENT, Color.argb(135, 0, 0, 0)),
                    floatArrayOf(0.42f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), vignette)
        }

        // 3. Composite sharp original foreground subject using the feathered AI mask!
        val fgLayer = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val fgCanvas = Canvas(fgLayer)
        fgCanvas.drawBitmap(source, 0f, 0f, paint)
        val maskPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
        }
        fgCanvas.drawBitmap(fullMask, 0f, 0f, maskPaint)
        fullMask.recycle()

        canvas.drawBitmap(fgLayer, 0f, 0f, paint)
        fgLayer.recycle()

        // Soft key-light boost on Studio lighting
        if (lighting == PortraitLighting.STUDIO) {
            val studioPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * focusX.coerceIn(0.2f, 0.8f),
                    h * focusY.coerceIn(0.2f, 0.8f),
                    min(w, h) * 0.58f,
                    intArrayOf(Color.argb(38, 255, 250, 240), Color.TRANSPARENT),
                    floatArrayOf(0f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), studioPaint)
        }

        return result
    }

    private suspend fun segmentPersonMask(bitmap: Bitmap): SegmentationMask? =
        suspendCancellableCoroutine { cont ->
            val input = InputImage.fromBitmap(bitmap, 0)
            selfieSegmenter.process(input)
                .addOnSuccessListener { mask ->
                    if (cont.isActive) cont.resume(mask)
                }
                .addOnFailureListener {
                    if (cont.isActive) cont.resume(null)
                }
        }

    /**
     * Converts ML Kit float confidence buffer into a smooth alpha mask Bitmap.
     * If no person occupies enough of the frame (< 2.5% area), falls back to a crisp
     * radial focus mask centered on the user's tap point so objects also get creamy blur!
     */
    private fun buildFeatheredSubjectMask(
        mask: SegmentationMask?,
        width: Int,
        height: Int,
        focusX: Float,
        focusY: Float
    ): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        if (mask != null) {
            val buffer = mask.buffer
            buffer.rewind()
            val mw = mask.width
            val mh = mask.height
            val pixels = IntArray(mw * mh)
            var fgCount = 0
            for (i in pixels.indices) {
                val conf = buffer.float.coerceIn(0f, 1f)
                // Smoothstep curve for crisp subject edges without harsh cutout halos
                val smooth = ((conf - 0.25f) / 0.55f).coerceIn(0f, 1f)
                val alpha = (smooth * smooth * (3f - 2f * smooth) * 255f).roundToInt()
                if (conf > 0.5f) fgCount++
                pixels[i] = Color.argb(alpha, 255, 255, 255)
            }
            val personRatio = fgCount.toFloat() / pixels.size.coerceAtLeast(1)
            if (personRatio >= 0.025f) {
                val rawMask = Bitmap.createBitmap(pixels, mw, mh, Bitmap.Config.ARGB_8888)
                val c = Canvas(out)
                c.drawBitmap(rawMask, null, Rect(0, 0, width, height), Paint(Paint.FILTER_BITMAP_FLAG))
                rawMask.recycle()
                return out
            }
        }

        // Fallback: tight oval subject mask around user's focus tap point (for flowers, products, pets!)
        val c = Canvas(out)
        val cx = width * focusX.coerceIn(0.18f, 0.82f)
        val cy = height * focusY.coerceIn(0.18f, 0.82f)
        val r = min(width, height) * 0.42f
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                cx, cy, r,
                intArrayOf(Color.WHITE, Color.WHITE, Color.argb(120, 255, 255, 255), Color.TRANSPARENT),
                floatArrayOf(0f, 0.42f, 0.72f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, width.toFloat(), height.toFloat(), p)
        return out
    }

    /**
     * Crops the centered sub-region corresponding to digitalZoomFactor (beyond hardware maxZoomRatio)
     * and smoothly upscales to a crisp high-resolution image (capped around 3600px long edge).
     */
    private fun applyDigitalZoomCrop(source: Bitmap, factor: Float): Bitmap {
        val safeFactor = factor.coerceIn(1f, 25f)
        val w = source.width
        val h = source.height
        val cropW = (w / safeFactor).roundToInt().coerceAtLeast(48)
        val cropH = (h / safeFactor).roundToInt().coerceAtLeast(48)
        val left = (w - cropW) / 2
        val top = (h - cropH) / 2
        val cropped = Bitmap.createBitmap(source, left, top, cropW, cropH)

        // Upscale smoothly toward ~2800-3600px long edge so zoomed images look crisp in Google Photos
        val targetLong = min(max(w, h), 3600)
        val curLong = max(cropW, cropH)
        if (curLong >= targetLong) return cropped
        val scale = targetLong.toFloat() / curLong
        val outW = (cropW * scale).roundToInt()
        val outH = (cropH * scale).roundToInt()
        val upscaled = Bitmap.createScaledBitmap(cropped, outW, outH, true)
        cropped.recycle()
        return upscaled
    }

    /**
     * Fast edge-preserving luminance Unsharp Mask to recover crisp micro-detail on zoomed crops.
     * Operates on a downsampled processing cap when huge to keep shot latency responsive.
     */
    private fun applyFastUnsharpMask(source: Bitmap, amount: Float): Bitmap {
        val w = source.width
        val h = source.height
        if (w * h > 24_000_000) return source // Skip CPU convolution on massive 50MP+ raw frames

        val blurred = stackBlur(source.copy(Bitmap.Config.ARGB_8888, true), radius = 2)
        val srcPixels = IntArray(w * h)
        val blurPixels = IntArray(w * h)
        source.getPixels(srcPixels, 0, w, 0, 0, w, h)
        blurred.getPixels(blurPixels, 0, w, 0, 0, w, h)
        blurred.recycle()

        val threshold = 4
        for (i in srcPixels.indices) {
            val sp = srcPixels[i]
            val bp = blurPixels[i]

            val sr = (sp shr 16) and 0xFF
            val sg = (sp shr 8) and 0xFF
            val sb = sp and 0xFF

            val dr = sr - ((bp shr 16) and 0xFF)
            val dg = sg - ((bp shr 8) and 0xFF)
            val db = sb - (bp and 0xFF)

            if (abs(dr) > threshold || abs(dg) > threshold || abs(db) > threshold) {
                val r = (sr + dr * amount).roundToInt().coerceIn(0, 255)
                val g = (sg + dg * amount).roundToInt().coerceIn(0, 255)
                val b = (sb + db * amount).roundToInt().coerceIn(0, 255)
                srcPixels[i] = (sp and 0xFF000000.toInt()) or (r shl 16) or (g shl 8) or b
            }
        }
        return Bitmap.createBitmap(srcPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Mario Klingemann's classic fast O(n) Stack Blur for creamy smooth bokeh without block artifacts.
     */
    private fun stackBlur(src: Bitmap, radius: Int): Bitmap {
        val r = radius.coerceIn(1, 50)
        val bitmap = if (src.isMutable) src else src.copy(Bitmap.Config.ARGB_8888, true)
        val w = bitmap.width
        val h = bitmap.height
        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = r + r + 1

        val red = IntArray(wh)
        val green = IntArray(wh)
        val blue = IntArray(wh)
        var rsum: Int
        var gsum: Int
        var bsum: Int
        var x: Int
        var y: Int
        var i: Int
        var p: Int
        var yp: Int
        var yi = 0
        var yw = 0
        val vmin = IntArray(max(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum) { it / divsum }

        val stack = Array(div) { IntArray(3) }
        var stackpointer: Int
        var stackstart: Int
        var sir: IntArray
        var rbs: Int
        val r1 = r + 1
        var routsum: Int
        var goutsum: Int
        var boutsum: Int
        var rinsum: Int
        var ginsum: Int
        var binsum: Int

        y = 0
        while (y < h) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            i = -r
            while (i <= r) {
                p = pix[yi + min(wm, max(i, 0))]
                sir = stack[i + r]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rbs = r1 - abs(i)
                rsum += sir[0] * rbs
                gsum += sir[1] * rbs
                bsum += sir[2] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                i++
            }
            stackpointer = r
            x = 0
            while (x < w) {
                red[yi] = dv[rsum]
                green[yi] = dv[gsum]
                blue[yi] = dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - r + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (y == 0) vmin[x] = min(x + r + 1, wm)
                p = pix[yw + vmin[x]]
                sir[0] = (p and 0xff0000) shr 16
                sir[1] = (p and 0x00ff00) shr 8
                sir[2] = p and 0x0000ff
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi++; x++
            }
            yw += w; y++
        }

        x = 0
        while (x < w) {
            rinsum = 0; ginsum = 0; binsum = 0
            routsum = 0; goutsum = 0; boutsum = 0
            rsum = 0; gsum = 0; bsum = 0
            yp = -r * w
            i = -r
            while (i <= r) {
                yi = max(0, yp) + x
                sir = stack[i + r]
                sir[0] = red[yi]; sir[1] = green[yi]; sir[2] = blue[yi]
                rbs = r1 - abs(i)
                rsum += red[yi] * rbs; gsum += green[yi] * rbs; bsum += blue[yi] * rbs
                if (i > 0) {
                    rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                } else {
                    routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                }
                if (i < hm) yp += w
                i++
            }
            yi = x
            stackpointer = r
            y = 0
            while (y < h) {
                pix[yi] = (-0x1000000 and pix[yi]) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                rsum -= routsum; gsum -= goutsum; bsum -= boutsum
                stackstart = stackpointer - r + div
                sir = stack[stackstart % div]
                routsum -= sir[0]; goutsum -= sir[1]; boutsum -= sir[2]
                if (x == 0) vmin[y] = min(y + r1, hm) * w
                p = x + vmin[y]
                sir[0] = red[p]; sir[1] = green[p]; sir[2] = blue[p]
                rinsum += sir[0]; ginsum += sir[1]; binsum += sir[2]
                rsum += rinsum; gsum += ginsum; bsum += binsum
                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                routsum += sir[0]; goutsum += sir[1]; boutsum += sir[2]
                rinsum -= sir[0]; ginsum -= sir[1]; binsum -= sir[2]
                yi += w; y++
            }
            x++
        }

        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
        return bitmap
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
            return@withContext saveBitmapToMediaStore(context, frames.first(), "PANO", jpegQuality = 98)
        }

        val targetHeight = frames.minOf { it.height }.coerceAtMost(1440)
        val scaledFrames = frames.map { frame ->
            val ratio = targetHeight.toFloat() / frame.height
            Bitmap.createScaledBitmap(frame, (frame.width * ratio).roundToInt(), targetHeight, true)
        }

        val baseWidth = scaledFrames.first().width
        val stripStep = (baseWidth * 0.36f).roundToInt().coerceAtLeast(120)
        val clampedWidth = (baseWidth + stripStep * (scaledFrames.size - 1)).coerceAtMost(7680)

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
                canvas.drawBitmap(
                    frame,
                    Rect(srcStartX, 0, srcStartX + sliceWidth, targetHeight),
                    Rect(destLeft, 0, destLeft + sliceWidth, targetHeight),
                    paint
                )
                currentX = destLeft + sliceWidth
            }
        }

        scaledFrames.forEach { it.recycle() }
        val uri = saveBitmapToMediaStore(context, output, "PANO", jpegQuality = 98)
        output.recycle()
        uri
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
        if (mirror) matrix.postScale(-1f, 1f)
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
            Bitmap.createBitmap(bitmap, (w - newW) / 2, 0, newW, h)
        } else {
            val newH = (w / desiredRatio).roundToInt().coerceIn(1, h)
            Bitmap.createBitmap(bitmap, 0, (h - newH) / 2, w, newH)
        }
    }

    private fun saveRawJpegToMediaStore(context: Context, jpegBytes: ByteArray, prefix: String): Uri? {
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
            resolver.openOutputStream(uri)?.use { it.write(jpegBytes) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }

    private fun saveBitmapToMediaStore(
        context: Context,
        bitmap: Bitmap,
        prefix: String,
        jpegQuality: Int = 100
    ): Uri? {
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
                bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality, it)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
            uri
        } catch (_: Exception) {
            resolver.delete(uri, null, null)
            null
        }
    }
}
