package com.pixelcamera.iosstyle.camera

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Build
import android.util.Size
import com.pixelcamera.iosstyle.data.SensorProfile

/**
 * Inspects real Camera2 hardware characteristics so we can drive Motorola Signature
 * (50MP Sony LYT-828 main, 50MP UW, 50MP Sony LYT-600 3x periscope, 50MP Sony LYT-500 front)
 * and other Pixel/Samsung sensors at peak resolution, OIS, and zoom range.
 */
object CameraHardwareInfo {

    fun isMotorolaSignatureDevice(): Boolean {
        val model = "${Build.MANUFACTURER} ${Build.MODEL} ${Build.DEVICE}".lowercase()
        return model.contains("signature") || (model.contains("motorola") && model.contains("lyt"))
    }

    fun inspectCamera(
        context: Context,
        cameraId: String,
        lensFacing: Int,
        supportsHdrExt: Boolean,
        supportsNightExt: Boolean,
        supportsBokehExt: Boolean
    ): SensorProfile {
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val isMotoSig = isMotorolaSignatureDevice()
        val deviceName = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

        return runCatching {
            val chars = manager.getCameraCharacteristics(cameraId)
            val streamMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            val stdSizes = streamMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
            val maxStd = stdSizes.maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(0, 0)

            var maxHighRes = Size(0, 0)
            var hasUltraHighRes = false
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
                hasUltraHighRes = caps.contains(
                    CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR
                )
                val maxMap = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION)
                val hrSizes = maxMap?.getOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
                val legacyHr = streamMap?.getHighResolutionOutputSizes(ImageFormat.JPEG)?.toList().orEmpty()
                maxHighRes = (hrSizes + legacyHr).maxByOrNull { it.width.toLong() * it.height.toLong() } ?: Size(0, 0)
            }

            val apertures = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)
            val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
            val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
            val hasOis = oisModes.contains(CameraCharacteristics.LENS_OPTICAL_STABILIZATION_MODE_ON)

            val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
            } else null
            val minZ = zoomRange?.lower ?: 1f
            val maxZ = zoomRange?.upper ?: (chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 8f)

            val physicalIds = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                chars.physicalCameraIds
            } else emptySet()

            val activeLabel = when {
                isMotoSig && lensFacing == CameraCharacteristics.LENS_FACING_BACK -> "Sony LYTIA 828 · Main"
                isMotoSig && lensFacing == CameraCharacteristics.LENS_FACING_FRONT -> "Sony LYTIA 500 · Selfie"
                lensFacing == CameraCharacteristics.LENS_FACING_FRONT -> "Front Sensor"
                else -> "Main Sensor"
            }

            SensorProfile(
                deviceName = deviceName,
                activeCameraLabel = activeLabel,
                maxJpegWidth = maxStd.width,
                maxJpegHeight = maxStd.height,
                highResWidth = maxHighRes.width,
                highResHeight = maxHighRes.height,
                aperture = apertures?.firstOrNull(),
                focalLengthMm = focalLengths?.firstOrNull(),
                hardwareMinZoom = minZ,
                hardwareMaxZoom = maxZ,
                hasOis = hasOis,
                hasUltraHighRes = hasUltraHighRes,
                physicalLensCount = physicalIds.size.coerceAtLeast(1),
                supportsHdrExtension = supportsHdrExt,
                supportsNightExtension = supportsNightExt,
                supportsBokehExtension = supportsBokehExt,
                isMotorolaSignature = isMotoSig
            )
        }.getOrElse {
            SensorProfile(deviceName = deviceName, isMotorolaSignature = isMotoSig)
        }
    }

    /**
     * Checks whether the rear logical camera exposes a telephoto optical lens (e.g. 3x LYT-600 on Motorola Signature).
     */
    fun getPhysicalFocalLengths(context: Context, logicalCameraId: String): List<Pair<String, Float>> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return emptyList()
        val manager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        return runCatching {
            val logicalChars = manager.getCameraCharacteristics(logicalCameraId)
            logicalChars.physicalCameraIds.mapNotNull { pid ->
                val pChars = manager.getCameraCharacteristics(pid)
                val fl = pChars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)?.firstOrNull()
                if (fl != null) pid to fl else null
            }.sortedBy { it.second }
        }.getOrDefault(emptyList())
    }
}
