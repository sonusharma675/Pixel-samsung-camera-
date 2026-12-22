package com.lumiere.camera.processing

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Computational photography engine:
 * - Multi-frame Smart HDR exposure fusion (Mertens well-exposedness + local contrast)
 * - Multi-frame Night Mode alignment (coarse SAD translation registration + ghost-rejecting temporal stack + chroma denoise)
 * - iPhone-style Photographic Styles & tone mapping with natural skin-tone protection
 * - Edge-aware Portrait Bokeh engine with optical specular bloom & f/1.4..f/16 aperture control
 * - Subtle luminance unsharp masking (natural texture, zero oversharpening halos)
 */
object ImageProcessor {

    /**
     * Applies Smart HDR tone mapping + Photographic Style + subtle natural sharpening
     * in parallel across CPU cores (ideal for Snapdragon 8 Gen 5).
     */
    suspend fun applyPhotographicStyle(
        source: Bitmap,
        params: StyleShaderParams,
        skinProtection: Float = 0.85f,
        sharpenStrength: Float = 0.22f
    ): Bitmap = coroutineScope {
        val w = source.width
        val h = source.height
        val pixels = IntArray(w * h)
        source.getPixels(pixels, 0, w, 0, 0, w, h)

        val outPixels = IntArray(w * h)
        val chunkCount = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val rowsPerChunk = (h + chunkCount - 1) / chunkCount

        (0 until chunkCount).map { chunk ->
            async(Dispatchers.Default) {
                val yStart = chunk * rowsPerChunk
                val yEnd = min(h, yStart + rowsPerChunk)
                for (y in yStart until yEnd) {
                    val rowOffset = y * w
                    for (x in 0 until w) {
                        val c = pixels[rowOffset + x]
                        val r = ((c shr 16) and 0xFF) / 255f
                        val g = ((c shr 8) and 0xFF) / 255f
                        val b = (c and 0xFF) / 255f
                        val (tr, tg, tb) = ColorPipelineMath.transformPixel(r, g, b, params, skinProtection)
                        outPixels[rowOffset + x] = Color.rgb(
                            (tr * 255f).roundToInt().coerceIn(0, 255),
                            (tg * 255f).roundToInt().coerceIn(0, 255),
                            (tb * 255f).roundToInt().coerceIn(0, 255)
                        )
                    }
                }
            }
        }.awaitAll()

        if (sharpenStrength > 0.01f) {
            applySubtleUnsharpMask(outPixels, w, h, sharpenStrength)
        }

        Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Multi-frame Smart HDR exposure fusion.
     * Combines bracketed frames (-2EV, 0EV, +1.5EV) using Mertens well-exposedness weights
     * after fast alignment to the reference (middle) frame.
     */
    suspend fun fuseSmartHdrFrames(
        frames: List<Bitmap>,
        params: StyleShaderParams,
        skinProtection: Float = 0.88f,
        sharpenStrength: Float = 0.24f
    ): Bitmap = coroutineScope {
        require(frames.isNotEmpty()) { "At least one frame is required for HDR fusion" }
        val ref = frames[frames.size / 2]
        if (frames.size == 1) {
            return@coroutineScope applyPhotographicStyle(ref, params, skinProtection, sharpenStrength)
        }

        val w = ref.width
        val h = ref.height
        val size = w * h

        val refPixels = IntArray(size)
        ref.getPixels(refPixels, 0, w, 0, 0, w, h)

        val validFrameData = mutableListOf<Pair<IntArray, Pair<Int, Int>>>()
        validFrameData.add(Pair(refPixels, Pair(0, 0)))

        for (bmp in frames) {
            if (bmp === ref) continue
            val scaled = if (bmp.width == w && bmp.height == h) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
            val px = IntArray(size)
            scaled.getPixels(px, 0, w, 0, 0, w, h)
            val alignment = estimateTranslationShift(refPixels, px, w, h, maxShift = 24)
            // Keep only crisply aligned frames; skip frames with severe handheld shake/motion blur
            if (alignment.meanErrorPerChannel < 46f) {
                validFrameData.add(Pair(px, Pair(alignment.dx, alignment.dy)))
            }
        }

        if (validFrameData.size == 1) {
            return@coroutineScope applyPhotographicStyle(ref, params, skinProtection, sharpenStrength)
        }

        val fused = IntArray(size)
        val chunks = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val rowsPerChunk = (h + chunks - 1) / chunks

        (0 until chunks).map { chunk ->
            async(Dispatchers.Default) {
                val yStart = chunk * rowsPerChunk
                val yEnd = min(h, yStart + rowsPerChunk)
                for (y in yStart until yEnd) {
                    val rowOff = y * w
                    for (x in 0 until w) {
                        var sumR = 0f
                        var sumG = 0f
                        var sumB = 0f
                        var sumW = 0f

                        for ((px, shift) in validFrameData) {
                            val sx = (x + shift.first).coerceIn(0, w - 1)
                            val sy = (y + shift.second).coerceIn(0, h - 1)
                            val c = px[sy * w + sx]
                            val r = ((c shr 16) and 0xFF) / 255f
                            val g = ((c shr 8) and 0xFF) / 255f
                            val b = (c and 0xFF) / 255f
                            val lum = ColorPipelineMath.luma(r, g, b)
                            val sat = max(r, max(g, b)) - min(r, min(g, b))
                            val weight = ColorPipelineMath.exposureWeight(lum, sigma = 0.24f) * (0.88f + sat * 0.30f)
                            sumR += r * weight
                            sumG += g * weight
                            sumB += b * weight
                            sumW += weight
                        }

                        val invW = if (sumW > 1e-5f) 1f / sumW else 1f
                        val (tr, tg, tb) = ColorPipelineMath.transformPixel(
                            sumR * invW,
                            sumG * invW,
                            sumB * invW,
                            params,
                            skinProtection
                        )
                        fused[rowOff + x] = Color.rgb(
                            (tr * 255f).roundToInt().coerceIn(0, 255),
                            (tg * 255f).roundToInt().coerceIn(0, 255),
                            (tb * 255f).roundToInt().coerceIn(0, 255)
                        )
                    }
                }
            }
        }.awaitAll()

        if (sharpenStrength > 0.01f) {
            applySubtleUnsharpMask(fused, w, h, sharpenStrength)
        }
        Bitmap.createBitmap(fused, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Multi-frame Night Mode stacking:
     * - Aligns handheld burst frames via SAD block registration
     * - Rejects moving objects / motion ghosts using luma deviation weighting
     * - Boosts low-light shadows cleanly with chroma denoising before tone mapping
     */
    suspend fun fuseNightModeFrames(
        frames: List<Bitmap>,
        params: StyleShaderParams,
        skinProtection: Float = 0.88f,
        sharpenStrength: Float = 0.28f
    ): Bitmap = coroutineScope {
        require(frames.isNotEmpty()) { "At least one frame is required for Night Mode" }
        val ref = frames[0]
        val w = ref.width
        val h = ref.height
        val size = w * h

        val refPixels = IntArray(size)
        ref.getPixels(refPixels, 0, w, 0, 0, w, h)

        val alignedFrames = mutableListOf<Pair<IntArray, Pair<Int, Int>>>()
        alignedFrames.add(Pair(refPixels, Pair(0, 0)))
        for (idx in 1 until frames.size) {
            val bmp = frames[idx]
            val scaled = if (bmp.width == w && bmp.height == h) bmp else Bitmap.createScaledBitmap(bmp, w, h, true)
            val px = IntArray(size)
            scaled.getPixels(px, 0, w, 0, 0, w, h)
            val alignment = estimateTranslationShift(refPixels, px, w, h, maxShift = 28)
            if (alignment.meanErrorPerChannel < 40f) {
                alignedFrames.add(Pair(px, Pair(alignment.dx, alignment.dy)))
            }
        }

        // Measure average scene luma to adapt shadow gain gently
        var lumaSum = 0.0
        var sampleCount = 0
        val step = max(1, size / 8000)
        var idx = 0
        while (idx < size) {
            val c = refPixels[idx]
            lumaSum += (0.2126 * ((c shr 16) and 0xFF) + 0.7152 * ((c shr 8) and 0xFF) + 0.0722 * (c and 0xFF))
            sampleCount++
            idx += step
        }
        val avgLuma = if (sampleCount > 0) (lumaSum / sampleCount).toFloat() / 255f else 0.25f
        val nightLift = ((0.28f - avgLuma) * 0.85f).coerceIn(0.04f, 0.20f)
        val nightParams = params.copy(
            shadowLift = (params.shadowLift + nightLift).coerceIn(0.08f, 0.26f),
            highlightRolloff = (params.highlightRolloff + 0.08f).coerceIn(0.16f, 0.42f)
        )

        val stacked = IntArray(size)
        val chunks = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val rowsPerChunk = (h + chunks - 1) / chunks

        (0 until chunks).map { chunk ->
            async(Dispatchers.Default) {
                val yStart = chunk * rowsPerChunk
                val yEnd = min(h, yStart + rowsPerChunk)
                for (y in yStart until yEnd) {
                    val rowOff = y * w
                    for (x in 0 until w) {
                        val refC = refPixels[rowOff + x]
                        val refLum = ColorPipelineMath.luma(
                            ((refC shr 16) and 0xFF) / 255f,
                            ((refC shr 8) and 0xFF) / 255f,
                            (refC and 0xFF) / 255f
                        )
                        var sumR = 0f
                        var sumG = 0f
                        var sumB = 0f
                        var sumW = 0f
                        for ((px, shift) in alignedFrames) {
                            val sx = (x + shift.first).coerceIn(0, w - 1)
                            val sy = (y + shift.second).coerceIn(0, h - 1)
                            val c = px[sy * w + sx]
                            val r = ((c shr 16) and 0xFF) / 255f
                            val g = ((c shr 8) and 0xFF) / 255f
                            val b = (c and 0xFF) / 255f
                            val lum = ColorPipelineMath.luma(r, g, b)
                            // Ghost rejection: penalize deviations from reference frame
                            val diff = abs(lum - refLum)
                            val ghostW = exp(-(diff * diff) / (2f * 0.11f * 0.11f))
                            sumR += r * ghostW
                            sumG += g * ghostW
                            sumB += b * ghostW
                            sumW += ghostW
                        }
                        val invW = if (sumW > 1e-5f) 1f / sumW else 1f
                        val (tr, tg, tb) = ColorPipelineMath.transformPixel(
                            sumR * invW, sumG * invW, sumB * invW, nightParams, skinProtection
                        )
                        stacked[rowOff + x] = Color.rgb(
                            (tr * 255f).roundToInt().coerceIn(0, 255),
                            (tg * 255f).roundToInt().coerceIn(0, 255),
                            (tb * 255f).roundToInt().coerceIn(0, 255)
                        )
                    }
                }
            }
        }.awaitAll()

        applyEdgePreservingChromaDenoise(stacked, w, h)
        if (sharpenStrength > 0.01f) {
            applySubtleUnsharpMask(stacked, w, h, sharpenStrength)
        }
        Bitmap.createBitmap(stacked, w, h, Bitmap.Config.ARGB_8888)
    }

    /**
     * Optical Portrait Mode Bokeh engine:
     * Combines detected face rectangles (or focus center fallback) with a soft skin-tone/luminance
     * aware alpha matte, variable-radius bokeh blur controlled by virtual aperture f/1.4..f/16,
     * and subtle specular highlight bloom in the blurred background.
     */
    suspend fun applyPortraitBokeh(
        source: Bitmap,
        faceRectsNormalized: List<RectF>,
        focusPointNormalized: Pair<Float, Float>,
        fStop: Float,
        params: StyleShaderParams,
        skinProtection: Float = 0.88f,
        sharpenStrength: Float = 0.18f
    ): Bitmap = coroutineScope {
        val styled = applyPhotographicStyle(source, params, skinProtection, sharpenStrength)
        val w = styled.width
        val h = styled.height

        // Virtual aperture maps f/1.4 (lush creamy DSLR bokeh) -> f/16 (nearly all sharp)
        val bokehStrength = ((16f - fStop.coerceIn(1.4f, 16f)) / 14.6f).coerceIn(0f, 1f)
        if (bokehStrength < 0.04f) return@coroutineScope styled

        // Resolution-independent downscale (maxEdge = 480) ensures identical rich bokeh on 12MP & 50MP photos
        val maxEdge = max(w, h).toFloat()
        val downScale = (480f / maxEdge).coerceIn(0.06f, 0.5f)
        val bw = (w * downScale).roundToInt().coerceAtLeast(120)
        val bh = (h * downScale).roundToInt().coerceAtLeast(120)
        val small = Bitmap.createScaledBitmap(styled, bw, bh, true)
        val smallPx = IntArray(bw * bh)
        small.getPixels(smallPx, 0, bw, 0, 0, bw, bh)

        // Boost bright background lights into creamy optical bokeh highlights
        for (i in smallPx.indices) {
            val c = smallPx[i]
            val r = (c shr 16) and 0xFF
            val g = (c shr 8) and 0xFF
            val b = c and 0xFF
            val lum = (0.2126f * r + 0.7152f * g + 0.0722f * b) / 255f
            if (lum > 0.72f) {
                val boost = 1f + (lum - 0.72f) * 1.15f * bokehStrength
                smallPx[i] = Color.rgb(
                    (r * boost).roundToInt().coerceIn(0, 255),
                    (g * boost).roundToInt().coerceIn(0, 255),
                    (b * boost).roundToInt().coerceIn(0, 255)
                )
            }
        }

        // 3-pass separable box blur closely matches circular Gaussian DSLR bokeh
        val radius = (4 + (bokehStrength * 14f).roundToInt()).coerceIn(4, 18)
        val tmp = IntArray(bw * bh)
        boxBlurHorizontal(smallPx, tmp, bw, bh, radius)
        boxBlurVertical(tmp, smallPx, bw, bh, radius)
        boxBlurHorizontal(smallPx, tmp, bw, bh, (radius * 0.85f).roundToInt().coerceAtLeast(3))
        boxBlurVertical(tmp, smallPx, bw, bh, (radius * 0.85f).roundToInt().coerceAtLeast(3))
        boxBlurHorizontal(smallPx, tmp, bw, bh, (radius * 0.70f).roundToInt().coerceAtLeast(2))
        boxBlurVertical(tmp, smallPx, bw, bh, (radius * 0.70f).roundToInt().coerceAtLeast(2))

        val blurredSmall = Bitmap.createBitmap(smallPx, bw, bh, Bitmap.Config.ARGB_8888)
        val blurred = Bitmap.createScaledBitmap(blurredSmall, w, h, true)
        if (small !== styled) small.recycle()
        blurredSmall.recycle()

        val sharpPx = IntArray(w * h)
        val blurPx = IntArray(w * h)
        styled.getPixels(sharpPx, 0, w, 0, 0, w, h)
        blurred.getPixels(blurPx, 0, w, 0, 0, w, h)
        blurred.recycle()

        // Tight natural subject matte so 65-75% of the background visibly blurs
        val subjectEllipses = if (faceRectsNormalized.isNotEmpty()) {
            faceRectsNormalized.flatMap { rect ->
                val cx = rect.centerX()
                val cy = rect.centerY()
                val rx = (rect.width() * 0.72f).coerceIn(0.11f, 0.28f)
                val ry = (rect.height() * 0.90f).coerceIn(0.13f, 0.34f)
                listOf(
                    floatArrayOf(cx, cy, rx, ry),
                    floatArrayOf(cx, (cy + rect.height() * 1.25f).coerceAtMost(0.98f), (rx * 1.45f).coerceAtMost(0.36f), (ry * 1.30f).coerceAtMost(0.42f))
                )
            }
        } else {
            val fx = focusPointNormalized.first.coerceIn(0.15f, 0.85f)
            val fy = focusPointNormalized.second.coerceIn(0.15f, 0.85f)
            listOf(
                floatArrayOf(fx, fy, 0.19f, 0.24f),
                floatArrayOf(fx, (fy + 0.28f).coerceAtMost(0.98f), 0.26f, 0.28f)
            )
        }

        val outPx = IntArray(w * h)
        val chunks = Runtime.getRuntime().availableProcessors().coerceIn(2, 8)
        val rowsPerChunk = (h + chunks - 1) / chunks

        (0 until chunks).map { chunk ->
            async(Dispatchers.Default) {
                val yStart = chunk * rowsPerChunk
                val yEnd = min(h, yStart + rowsPerChunk)
                for (y in yStart until yEnd) {
                    val ny = y.toFloat() / h
                    val rowOff = y * w
                    for (x in 0 until w) {
                        val nx = x.toFloat() / w
                        var sharpMask = 0f
                        for (e in subjectEllipses) {
                            val dx = (nx - e[0]) / e[2]
                            val dy = (ny - e[1]) / e[3]
                            val d = hypot(dx.toDouble(), dy.toDouble()).toFloat()
                            val m = when {
                                d <= 0.60f -> 1f
                                d >= 1.15f -> 0f
                                else -> {
                                    val t = (d - 0.60f) / 0.55f
                                    1f - (t * t * (3f - 2f * t))
                                }
                            }
                            if (m > sharpMask) sharpMask = m
                        }

                        val sc = sharpPx[rowOff + x]
                        if (sharpMask in 0.10f..0.90f) {
                            val skin = ColorPipelineMath.skinToneWeight(
                                ((sc shr 16) and 0xFF) / 255f,
                                ((sc shr 8) and 0xFF) / 255f,
                                (sc and 0xFF) / 255f
                            )
                            sharpMask = (sharpMask + skin * 0.30f).coerceIn(0f, 1f)
                        }

                        val bc = blurPx[rowOff + x]
                        val blurW = (1f - sharpMask) * bokehStrength
                        val keepW = 1f - blurW
                        val r = (((sc shr 16) and 0xFF) * keepW + ((bc shr 16) and 0xFF) * blurW).roundToInt().coerceIn(0, 255)
                        val g = (((sc shr 8) and 0xFF) * keepW + ((bc shr 8) and 0xFF) * blurW).roundToInt().coerceIn(0, 255)
                        val b = ((sc and 0xFF) * keepW + (bc and 0xFF) * blurW).roundToInt().coerceIn(0, 255)
                        outPx[rowOff + x] = Color.rgb(r, g, b)
                    }
                }
            }
        }.awaitAll()

        styled.recycle()
        Bitmap.createBitmap(outPx, w, h, Bitmap.Config.ARGB_8888)
    }

    /** Compute a compact 48-bin RGB + Luminance histogram for the Pro mode viewfinder overlay. */
    fun computeHistogram(bitmap: Bitmap, bins: Int = 48): FloatArray {
        val result = FloatArray(bins)
        val w = bitmap.width
        val h = bitmap.height
        val stepX = max(1, w / 48)
        val stepY = max(1, h / 36)
        var maxVal = 1f
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val c = bitmap.getPixel(x, y)
                val lum = (0.2126f * ((c shr 16) and 0xFF) + 0.7152f * ((c shr 8) and 0xFF) + 0.0722f * (c and 0xFF))
                val bin = ((lum / 256f) * bins).toInt().coerceIn(0, bins - 1)
                result[bin] += 1f
                if (result[bin] > maxVal) maxVal = result[bin]
                x += stepX
            }
            y += stepY
        }
        for (i in result.indices) result[i] /= maxVal
        return result
    }

    private data class AlignmentResult(val dx: Int, val dy: Int, val meanErrorPerChannel: Float)

    private fun estimateTranslationShift(
        refPx: IntArray,
        targetPx: IntArray,
        w: Int,
        h: Int,
        maxShift: Int
    ): AlignmentResult {
        val xStart = w / 5
        val xEnd = (w * 4) / 5
        val yStart = h / 5
        val yEnd = (h * 4) / 5
        val stepX = max(4, (xEnd - xStart) / 30)
        val stepY = max(4, (yEnd - yStart) / 30)

        fun computeSad(dx: Int, dy: Int): Pair<Long, Int> {
            var sad = 0L
            var count = 0
            var y = yStart
            while (y < yEnd) {
                val sy = (y + dy).coerceIn(0, h - 1)
                val rowRef = y * w
                val rowTgt = sy * w
                var x = xStart
                while (x < xEnd) {
                    val sx = (x + dx).coerceIn(0, w - 1)
                    val rc = refPx[rowRef + x]
                    val tc = targetPx[rowTgt + sx]
                    val rLum = ((rc shr 16) and 0xFF) + ((rc shr 8) and 0xFF) + (rc and 0xFF)
                    val tLum = ((tc shr 16) and 0xFF) + ((tc shr 8) and 0xFF) + (tc and 0xFF)
                    sad += abs(rLum - tLum)
                    count++
                    x += stepX
                }
                y += stepY
            }
            return Pair(sad, count.coerceAtLeast(1))
        }

        // Level 1: Coarse search (step 4)
        var bestDx = 0
        var bestDy = 0
        var bestSad = Long.MAX_VALUE
        var samples = 1
        for (dy in -maxShift..maxShift step 4) {
            for (dx in -maxShift..maxShift step 4) {
                val (sad, cnt) = computeSad(dx, dy)
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                    samples = cnt
                }
            }
        }
        // Level 2: Medium refinement (step 2)
        val cDx = bestDx
        val cDy = bestDy
        for (dy in (cDy - 2)..(cDy + 2) step 2) {
            for (dx in (cDx - 2)..(cDx + 2) step 2) {
                val (sad, cnt) = computeSad(dx, dy)
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                    samples = cnt
                }
            }
        }
        // Level 3: Exact 1-pixel refinement
        val mDx = bestDx
        val mDy = bestDy
        for (dy in (mDy - 1)..(mDy + 1)) {
            for (dx in (mDx - 1)..(mDx + 1)) {
                val (sad, cnt) = computeSad(dx, dy)
                if (sad < bestSad) {
                    bestSad = sad
                    bestDx = dx
                    bestDy = dy
                    samples = cnt
                }
            }
        }
        val meanErrPerChannel = (bestSad.toFloat() / (samples * 3f))
        return AlignmentResult(bestDx, bestDy, meanErrPerChannel)
    }

    private fun applyEdgePreservingChromaDenoise(pixels: IntArray, w: Int, h: Int) {
        val copy = pixels.copyOf()
        for (y in 1 until h - 1) {
            val rowOff = y * w
            for (x in 1 until w - 1) {
                val c = copy[rowOff + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val lum = (r * 3 + g * 6 + b) / 10
                val n1 = copy[rowOff + x - 1]
                val n2 = copy[rowOff + x + 1]
                val n3 = copy[rowOff - w + x]
                val n4 = copy[rowOff + w + x]
                val avgR = (((n1 shr 16) and 0xFF) + ((n2 shr 16) and 0xFF) + ((n3 shr 16) and 0xFF) + ((n4 shr 16) and 0xFF) + r) / 5
                val avgG = (((n1 shr 8) and 0xFF) + ((n2 shr 8) and 0xFF) + ((n3 shr 8) and 0xFF) + ((n4 shr 8) and 0xFF) + g) / 5
                val avgB = ((n1 and 0xFF) + (n2 and 0xFF) + (n3 and 0xFF) + (n4 and 0xFF) + b) / 5
                val avgLum = (avgR * 3 + avgG * 6 + avgB) / 10
                if (abs(avgLum - lum) < 18) {
                    val delta = lum - avgLum
                    pixels[rowOff + x] = Color.rgb(
                        (avgR + delta).coerceIn(0, 255),
                        (avgG + delta).coerceIn(0, 255),
                        (avgB + delta).coerceIn(0, 255)
                    )
                }
            }
        }
    }

    /**
     * Weighted 3x3 Gaussian luminance-only unsharp mask.
     * Crisp micro-contrast on eyes/hair/text without purple/green color fringing or noise halos.
     */
    private fun applySubtleUnsharpMask(pixels: IntArray, w: Int, h: Int, strength: Float) {
        val copy = pixels.copyOf()
        for (y in 1 until h - 1) {
            val rowOff = y * w
            val rowUp = rowOff - w
            val rowDn = rowOff + w
            for (x in 1 until w - 1) {
                val c = copy[rowOff + x]
                val r = (c shr 16) and 0xFF
                val g = (c shr 8) and 0xFF
                val b = c and 0xFF
                val yC = (r * 54 + g * 183 + b * 19) shr 8

                val yL = (((copy[rowOff + x - 1] shr 16) and 0xFF) * 54 + ((copy[rowOff + x - 1] shr 8) and 0xFF) * 183 + (copy[rowOff + x - 1] and 0xFF) * 19) shr 8
                val yR = (((copy[rowOff + x + 1] shr 16) and 0xFF) * 54 + ((copy[rowOff + x + 1] shr 8) and 0xFF) * 183 + (copy[rowOff + x + 1] and 0xFF) * 19) shr 8
                val yU = (((copy[rowUp + x] shr 16) and 0xFF) * 54 + ((copy[rowUp + x] shr 8) and 0xFF) * 183 + (copy[rowUp + x] and 0xFF) * 19) shr 8
                val yD = (((copy[rowDn + x] shr 16) and 0xFF) * 54 + ((copy[rowDn + x] shr 8) and 0xFF) * 183 + (copy[rowDn + x] and 0xFF) * 19) shr 8
                val yUL = (((copy[rowUp + x - 1] shr 16) and 0xFF) * 54 + ((copy[rowUp + x - 1] shr 8) and 0xFF) * 183 + (copy[rowUp + x - 1] and 0xFF) * 19) shr 8
                val yUR = (((copy[rowUp + x + 1] shr 16) and 0xFF) * 54 + ((copy[rowUp + x + 1] shr 8) and 0xFF) * 183 + (copy[rowUp + x + 1] and 0xFF) * 19) shr 8
                val yDL = (((copy[rowDn + x - 1] shr 16) and 0xFF) * 54 + ((copy[rowDn + x - 1] shr 8) and 0xFF) * 183 + (copy[rowDn + x - 1] and 0xFF) * 19) shr 8
                val yDR = (((copy[rowDn + x + 1] shr 16) and 0xFF) * 54 + ((copy[rowDn + x + 1] shr 8) and 0xFF) * 183 + (copy[rowDn + x + 1] and 0xFF) * 19) shr 8

                val yBlur = (yC * 4 + (yL + yR + yU + yD) * 2 + (yUL + yUR + yDL + yDR)) shr 4
                val diff = yC - yBlur
                // Noise coring gate keeps flat skies & shadows clean
                if (abs(diff) > 3) {
                    val delta = (diff * strength).roundToInt().coerceIn(-22, 22)
                    pixels[rowOff + x] = Color.rgb(
                        (r + delta).coerceIn(0, 255),
                        (g + delta).coerceIn(0, 255),
                        (b + delta).coerceIn(0, 255)
                    )
                }
            }
        }
    }

    private fun boxBlurHorizontal(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val div = radius * 2 + 1
        for (y in 0 until h) {
            val rowOff = y * w
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val c = src[rowOff + i.coerceIn(0, w - 1)]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (x in 0 until w) {
                dst[rowOff + x] = Color.rgb(rSum / div, gSum / div, bSum / div)
                val outC = src[rowOff + (x - radius).coerceIn(0, w - 1)]
                val inC = src[rowOff + (x + radius + 1).coerceIn(0, w - 1)]
                rSum += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                gSum += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                bSum += (inC and 0xFF) - (outC and 0xFF)
            }
        }
    }

    private fun boxBlurVertical(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int) {
        val div = radius * 2 + 1
        for (x in 0 until w) {
            var rSum = 0
            var gSum = 0
            var bSum = 0
            for (i in -radius..radius) {
                val c = src[i.coerceIn(0, h - 1) * w + x]
                rSum += (c shr 16) and 0xFF
                gSum += (c shr 8) and 0xFF
                bSum += c and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = Color.rgb(rSum / div, gSum / div, bSum / div)
                val outC = src[(y - radius).coerceIn(0, h - 1) * w + x]
                val inC = src[(y + radius + 1).coerceIn(0, h - 1) * w + x]
                rSum += ((inC shr 16) and 0xFF) - ((outC shr 16) and 0xFF)
                gSum += ((inC shr 8) and 0xFF) - ((outC shr 8) and 0xFF)
                bSum += (inC and 0xFF) - (outC and 0xFF)
            }
        }
    }
}
