package com.lumiere.camera.camera.engine

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.DngCreator
import android.media.Image
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.lumiere.camera.camera.device.CameraLensSpec
import com.lumiere.camera.camera.device.CapturedMedia
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Scoped-storage MediaStore writer (Android 10–16 safe, zero legacy storage permissions).
 * Saves high-quality JPEG, RAW/DNG, and MP4 video into DCIM/LumiereCamera with full EXIF metadata.
 */
class MediaSaver(private val context: Context) {

    private val resolver = context.contentResolver
    private val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.US)

    suspend fun saveJpeg(
        bitmap: Bitmap,
        lens: CameraLensSpec,
        iso: Int?,
        exposureTimeNs: Long?,
        orientationDegrees: Int,
        modeTag: String,
        styleName: String,
        jpegQuality: Int = 98
    ): CapturedMedia? = withContext(Dispatchers.IO) {
        val timestamp = System.currentTimeMillis()
        val displayName = "IMG_${dateFormat.format(Date(timestamp))}_$modeTag.jpg"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/LumiereCamera")
            put(MediaStore.Images.Media.DATE_TAKEN, timestamp)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            val jpegBytes = ByteArrayOutputStream().use { out ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, jpegQuality.coerceIn(85, 100), out)
                out.toByteArray()
            }

            resolver.openOutputStream(uri)?.use { it.write(jpegBytes) }
                ?: return@withContext null

            // Write rich EXIF tags (make, model, focal length, aperture, ISO, shutter)
            runCatching {
                resolver.openFileDescriptor(uri, "rw")?.use { pfd ->
                    val exif = ExifInterface(pfd.fileDescriptor)
                    exif.setAttribute(ExifInterface.TAG_MAKE, Build.MANUFACTURER)
                    exif.setAttribute(ExifInterface.TAG_MODEL, Build.MODEL)
                    exif.setAttribute(ExifInterface.TAG_SOFTWARE, "Lumière Camera · $modeTag · $styleName")
                    exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH, "${(lens.focalLengthMm * 100).toInt()}/100")
                    exif.setAttribute(ExifInterface.TAG_FOCAL_LENGTH_IN_35MM_FILM, lens.equiv35mm.toString())
                    exif.setAttribute(ExifInterface.TAG_F_NUMBER, "%.1f".format(Locale.US, lens.aperture))
                    iso?.let { exif.setAttribute(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, it.toString()) }
                    exposureTimeNs?.let {
                        val sec = it / 1_000_000_000.0
                        exif.setAttribute(ExifInterface.TAG_EXPOSURE_TIME, "%.6f".format(Locale.US, sec))
                    }
                    exif.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
                    exif.saveAttributes()
                }
            }

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)

            val summary = buildString {
                append("${lens.role.shortLabel} · ${lens.equiv35mm}mm · f/${"%.1f".format(lens.aperture)}")
                iso?.let { append(" · ISO $it") }
                exposureTimeNs?.let {
                    append(" · ${com.lumiere.camera.processing.ColorPipelineMath.formatShutterSpeed(it)}")
                }
                append(" · $styleName")
            }

            CapturedMedia(
                uriString = uri.toString(),
                displayName = displayName,
                isVideo = false,
                timestampMs = timestamp,
                metadataSummary = summary
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    suspend fun saveRawDng(
        image: Image,
        characteristics: CameraCharacteristics,
        captureResult: CaptureResult,
        orientationDegrees: Int
    ): CapturedMedia? = withContext(Dispatchers.IO) {
        val timestamp = System.currentTimeMillis()
        val displayName = "RAW_${dateFormat.format(Date(timestamp))}.dng"

        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/x-adobe-dng")
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/LumiereCamera")
            put(MediaStore.Images.Media.DATE_TAKEN, timestamp)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }

        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
        try {
            DngCreator(characteristics, captureResult).use { creator ->
                val exifOrient = when (orientationDegrees) {
                    90 -> ExifInterface.ORIENTATION_ROTATE_90
                    180 -> ExifInterface.ORIENTATION_ROTATE_180
                    270 -> ExifInterface.ORIENTATION_ROTATE_270
                    else -> ExifInterface.ORIENTATION_NORMAL
                }
                creator.setOrientation(exifOrient)
                resolver.openOutputStream(uri)?.use { out ->
                    creator.writeImage(out, image)
                } ?: return@withContext null
            }

            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)

            CapturedMedia(
                uriString = uri.toString(),
                displayName = displayName,
                isVideo = false,
                timestampMs = timestamp,
                isRawDng = true,
                metadataSummary = "RAW 12/14-bit DNG · ${Build.MODEL}"
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            null
        }
    }

    fun createPendingVideoFile(): File {
        val dir = File(context.cacheDir, "videos").apply { mkdirs() }
        return File(dir, "VID_${dateFormat.format(Date())}.mp4")
    }

    suspend fun publishVideoToGallery(tempFile: File, qualityLabel: String): CapturedMedia? =
        withContext(Dispatchers.IO) {
            if (!tempFile.exists() || tempFile.length() == 0L) return@withContext null
            val timestamp = System.currentTimeMillis()
            val displayName = tempFile.name

            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_DCIM}/LumiereCamera")
                put(MediaStore.Video.Media.DATE_TAKEN, timestamp)
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }

            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext null
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    tempFile.inputStream().use { input -> input.copyTo(out) }
                } ?: return@withContext null
                values.clear()
                values.put(MediaStore.Video.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                tempFile.delete()
                CapturedMedia(
                    uriString = uri.toString(),
                    displayName = displayName,
                    isVideo = true,
                    timestampMs = timestamp,
                    metadataSummary = "Video · $qualityLabel · ${Build.MODEL}"
                )
            } catch (e: Exception) {
                runCatching { resolver.delete(uri, null, null) }
                null
            }
        }

    suspend fun loadLatestMedia(): List<CapturedMedia> = withContext(Dispatchers.IO) {
        val items = mutableListOf<CapturedMedia>()
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.Images.Media.MIME_TYPE
        )
        runCatching {
            resolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                "${MediaStore.Images.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("%LumiereCamera%"),
                "${MediaStore.Images.Media.DATE_TAKEN} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATE_TAKEN)
                val mimeCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.MIME_TYPE)
                var count = 0
                while (cursor.moveToNext() && count < 30) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "Photo"
                    val date = cursor.getLong(dateCol)
                    val mime = cursor.getString(mimeCol) ?: ""
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    items.add(
                        CapturedMedia(
                            uriString = uri.toString(),
                            displayName = name,
                            isVideo = false,
                            timestampMs = date,
                            isRawDng = mime.contains("dng", ignoreCase = true)
                        )
                    )
                    count++
                }
            }
        }

        val vProjection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DATE_TAKEN
        )
        runCatching {
            resolver.query(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI,
                vProjection,
                "${MediaStore.Video.Media.RELATIVE_PATH} LIKE ?",
                arrayOf("%LumiereCamera%"),
                "${MediaStore.Video.Media.DATE_TAKEN} DESC"
            )?.use { cursor ->
                val idCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
                val nameCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
                val dateCol = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DATE_TAKEN)
                var count = 0
                while (cursor.moveToNext() && count < 15) {
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: "Video"
                    val date = cursor.getLong(dateCol)
                    val uri = ContentUris.withAppendedId(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, id)
                    items.add(
                        CapturedMedia(
                            uriString = uri.toString(),
                            displayName = name,
                            isVideo = true,
                            timestampMs = date
                        )
                    )
                    count++
                }
            }
        }
        items.sortedByDescending { it.timestampMs }
    }

    suspend fun decodeThumbnail(uriString: String, targetSize: Int = 256): Bitmap? =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriString)
            runCatching {
                resolver.loadThumbnail(uri, android.util.Size(targetSize, targetSize), null)
            }.getOrElse {
                runCatching {
                    resolver.openInputStream(uri)?.use { stream ->
                        val bytes = stream.readBytes()
                        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                        var sample = 1
                        while (bounds.outWidth / sample > targetSize * 2 && bounds.outHeight / sample > targetSize * 2) {
                            sample *= 2
                        }
                        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                    }
                }.getOrNull()
            }
        }

    suspend fun decodePreview(uriString: String, maxEdge: Int = 1600): Bitmap? =
        withContext(Dispatchers.IO) {
            val uri = Uri.parse(uriString)
            runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    val bytes = stream.readBytes()
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > maxEdge) {
                        sample *= 2
                    }
                    BitmapFactory.decodeByteArray(
                        bytes,
                        0,
                        bytes.size,
                        BitmapFactory.Options().apply { inSampleSize = sample }
                    )
                }
            }.getOrNull()
        }

    suspend fun deleteMedia(uriString: String): Boolean = withContext(Dispatchers.IO) {
        runCatching { resolver.delete(Uri.parse(uriString), null, null) > 0 }.getOrDefault(false)
    }

    fun decodeAndRotateJpegBytes(
        bytes: ByteArray,
        orientationDegrees: Int,
        mirrorHorizontal: Boolean = false,
        targetAspectWidthToHeight: Float? = null
    ): Bitmap? {
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: return null
        val exifOrientation = runCatching {
            ExifInterface(ByteArrayInputStream(bytes)).getAttributeInt(
                ExifInterface.TAG_ORIENTATION,
                ExifInterface.ORIENTATION_UNDEFINED
            )
        }.getOrDefault(ExifInterface.ORIENTATION_UNDEFINED)

        val matrix = android.graphics.Matrix()
        when (exifOrientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> if (orientationDegrees != 0) matrix.postRotate(orientationDegrees.toFloat())
        }
        if (mirrorHorizontal) {
            matrix.postScale(-1f, 1f)
        }

        val oriented = if (!matrix.isIdentity) {
            val out = Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, matrix, true)
            if (out !== raw) raw.recycle()
            out
        } else {
            raw
        }

        if (targetAspectWidthToHeight == null || targetAspectWidthToHeight <= 0f) return oriented

        // Preserve portrait vs landscape orientation when matching chosen ratio (4:3, 16:9, 1:1)
        val isPortrait = oriented.height >= oriented.width
        val desiredRatio = if (isPortrait) 1f / targetAspectWidthToHeight else targetAspectWidthToHeight
        val currentRatio = oriented.width.toFloat() / oriented.height.toFloat()
        if (kotlin.math.abs(currentRatio - desiredRatio) < 0.025f) return oriented

        val cropW: Int
        val cropH: Int
        if (currentRatio > desiredRatio) {
            cropH = oriented.height
            cropW = (cropH * desiredRatio).toInt().coerceIn(1, oriented.width)
        } else {
            cropW = oriented.width
            cropH = (cropW / desiredRatio).toInt().coerceIn(1, oriented.height)
        }
        val left = (oriented.width - cropW) / 2
        val top = (oriented.height - cropH) / 2
        val cropped = Bitmap.createBitmap(oriented, left, top, cropW, cropH)
        if (cropped !== oriented) oriented.recycle()
        return cropped
    }
}
