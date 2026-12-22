package com.lumiere.camera.camera.device

import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CameraMetadata
import android.hardware.camera2.params.DynamicRangeProfiles
import android.media.MediaRecorder
import android.os.Build
import android.util.Range
import android.util.Size
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * Runtime Camera2 hardware capability probe.
 * Discovers logical & physical cameras (0.5x ultrawide, 1x main, 3x periscope telephoto, front),
 * RAW/DNG support, manual sensor bounds, OIS/EIS, 10-bit HDR video, and supported FPS tiers.
 * Tuned for Motorola Signature 5G while working cleanly on Pixel, Samsung, and other Android devices.
 */
class CameraCapabilityProbe(private val context: Context) {

    private val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
    val deviceProfile: DeviceProfile = DeviceProfile.detect()

    data class ProbeResult(
        val rearLenses: List<CameraLensSpec>,
        val frontLens: CameraLensSpec?,
        val diagnostics: DeviceDiagnostics
    )

    fun probe(): ProbeResult {
        val ids = runCatching { cameraManager.cameraIdList }.getOrDefault(emptyArray())
        val logicalRear = mutableListOf<RawCameraInfo>()
        val physicalRear = mutableListOf<RawCameraInfo>()
        var frontInfo: RawCameraInfo? = null

        for (id in ids) {
            val chars = runCatching { cameraManager.getCameraCharacteristics(id) }.getOrNull() ?: continue
            val facing = chars.get(CameraCharacteristics.LENS_FACING) ?: continue
            val info = readCameraInfo(id, null, chars)

            if (facing == CameraCharacteristics.LENS_FACING_FRONT) {
                if (frontInfo == null || info.megapixels > frontInfo.megapixels) {
                    frontInfo = info
                }
            } else if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                logicalRear.add(info)
                val physicalIds = runCatching { chars.physicalCameraIds }.getOrDefault(emptySet())
                for (physId in physicalIds) {
                    val physChars = runCatching { cameraManager.getCameraCharacteristics(physId) }.getOrNull() ?: continue
                    physicalRear.add(readCameraInfo(id, physId, physChars))
                }
            }
        }

        // Choose best logical rear camera (prefer multi-camera with widest zoom range & FULL/LEVEL_3).
        val primaryLogical = logicalRear.maxByOrNull {
            val multiBonus = if (it.isLogicalMultiCamera) 1000 else 0
            val levelBonus = levelScore(it.hardwareLevel) * 100
            val rawBonus = if (it.supportsRaw) 50 else 0
            multiBonus + levelBonus + rawBonus + it.megapixels
        }

        val rearLenses = buildRearLensList(primaryLogical, logicalRear, physicalRear)
        val frontLens = frontInfo?.let { buildFrontLens(it) }

        val mainSpec = rearLenses.firstOrNull { it.role == LensRole.WIDE } ?: rearLenses.firstOrNull()
        val maxVideo = rearLenses.flatMap { it.supportedVideoQualities }
            .distinct()
            .sortedByDescending { it.width.toLong() * it.height.toLong() * it.fps.toLong() }
            .firstOrNull()

        val lensSummaries = buildList {
            rearLenses.forEach {
                val rawTag = if (it.supportsRaw) " • RAW" else ""
                val oisTag = if (it.hasOis) " • OIS" else ""
                add("${it.role.shortLabel}: ${it.sensorName} (${it.equiv35mm}mm f/${"%.1f".format(it.aperture)}$oisTag$rawTag)")
            }
            frontLens?.let {
                val afTag = if (it.hasAutofocus) " • AF" else ""
                add("Front: ${it.sensorName} (${it.megapixels}MP f/${"%.1f".format(it.aperture)}$afTag)")
            }
        }

        val diagnostics = DeviceDiagnostics(
            displayName = deviceProfile.displayName,
            manufacturer = Build.MANUFACTURER ?: "Unknown",
            model = Build.MODEL ?: "Unknown",
            androidVersion = Build.VERSION.RELEASE ?: "Unknown",
            apiLevel = Build.VERSION.SDK_INT,
            chipset = deviceProfile.chipsetHint,
            profileMatched = deviceProfile.id,
            cameraCount = ids.size,
            mainHardwareLevel = mainSpec?.hardwareLevel ?: "UNKNOWN",
            rawSupported = rearLenses.any { it.supportsRaw },
            manualSensorSupported = rearLenses.any { it.supportsManualSensor },
            oisSupported = rearLenses.any { it.hasOis },
            hdr10BitVideoSupported = rearLenses.any { it.supportsHdr10BitVideo },
            maxVideoLabel = maxVideo?.label ?: "1080p · 30",
            lensSummaries = lensSummaries
        )

        return ProbeResult(rearLenses = rearLenses, frontLens = frontLens, diagnostics = diagnostics)
    }

    private fun buildRearLensList(
        primaryLogical: RawCameraInfo?,
        logicalRear: List<RawCameraInfo>,
        physicalRear: List<RawCameraInfo>
    ): List<CameraLensSpec> {
        val candidates = (physicalRear + logicalRear.filter { !it.isLogicalMultiCamera })
            .distinctBy { it.physicalCameraId ?: it.cameraId }

        val mainCandidate = candidates.minByOrNull { abs(it.equiv35mm - 24) } ?: primaryLogical
            ?: return emptyList()

        val ultraWideCandidate = candidates.filter { it.equiv35mm in 10..19 && it.key != mainCandidate.key }
            .minByOrNull { abs(it.equiv35mm - 12) }

        val teleCandidate = candidates.filter { it.equiv35mm >= 48 && it.key != mainCandidate.key }
            .minByOrNull { abs(it.equiv35mm - 71) }

        val useLogicalZoom = primaryLogical != null && primaryLogical.isLogicalMultiCamera
        val maxZoom = maxOf(
            primaryLogical?.maxZoomRatio ?: mainCandidate.maxZoomRatio,
            if (deviceProfile == DeviceProfile.MOTOROLA_SIGNATURE_5G) 100f else 10f
        ).coerceAtMost(deviceProfile.targetMaxZoom.coerceAtLeast(mainCandidate.maxZoomRatio))

        val isMotoSig = deviceProfile == DeviceProfile.MOTOROLA_SIGNATURE_5G

        val lenses = mutableListOf<CameraLensSpec>()

        // 0.5x Ultra-wide
        if (ultraWideCandidate != null) {
            lenses.add(
                toLensSpec(
                    role = LensRole.ULTRA_WIDE,
                    info = ultraWideCandidate,
                    fallbackCameraId = primaryLogical?.cameraId ?: ultraWideCandidate.cameraId,
                    sensorName = if (isMotoSig) "50MP Ultra-Wide Macro" else "Ultra-Wide",
                    useZoomRatio = useLogicalZoom && ultraWideCandidate.physicalCameraId != null &&
                        (primaryLogical?.minZoomRatio ?: 1f) <= 0.6f,
                    zoomRatio = ultraWideCandidate.equiv35mm.toFloat() / mainCandidate.equiv35mm.coerceAtLeast(18),
                    maxZoomRatio = maxZoom
                )
            )
        } else if (useLogicalZoom && (primaryLogical?.minZoomRatio ?: 1f) <= 0.65f) {
            lenses.add(
                toLensSpec(
                    role = LensRole.ULTRA_WIDE,
                    info = primaryLogical!!,
                    fallbackCameraId = primaryLogical.cameraId,
                    sensorName = if (isMotoSig) "50MP Ultra-Wide Macro" else "Ultra-Wide",
                    useZoomRatio = true,
                    zoomRatio = primaryLogical.minZoomRatio.coerceIn(0.5f, 0.6f),
                    maxZoomRatio = maxZoom
                ).copy(equiv35mm = 12, aperture = if (isMotoSig) 2.0f else primaryLogical.aperture)
            )
        }

        // 1x Main
        lenses.add(
            toLensSpec(
                role = LensRole.WIDE,
                info = mainCandidate,
                fallbackCameraId = primaryLogical?.cameraId ?: mainCandidate.cameraId,
                sensorName = if (isMotoSig) "Sony LYT-828" else "Main Wide",
                useZoomRatio = useLogicalZoom,
                zoomRatio = 1.0f,
                maxZoomRatio = maxZoom
            ).let {
                if (isMotoSig) it.copy(megapixels = maxOf(it.megapixels, 50)) else it
            }
        )

        // 2x Lossless optical-quality sensor crop from Main (48mm equiv, iPhone-style)
        lenses.add(
            toLensSpec(
                role = LensRole.TWO_X,
                info = mainCandidate,
                fallbackCameraId = primaryLogical?.cameraId ?: mainCandidate.cameraId,
                sensorName = if (isMotoSig) "LYT-828 (2x Crop)" else "Main (2x Crop)",
                useZoomRatio = true,
                zoomRatio = 2.0f,
                maxZoomRatio = maxZoom
            ).copy(equiv35mm = mainCandidate.equiv35mm * 2)
        )

        // 3x Periscope Telephoto
        if (teleCandidate != null) {
            val teleRatio = (teleCandidate.equiv35mm.toFloat() / mainCandidate.equiv35mm.coerceAtLeast(18))
                .coerceIn(2.5f, 5.0f)
            lenses.add(
                toLensSpec(
                    role = LensRole.TELE_3X,
                    info = teleCandidate,
                    fallbackCameraId = primaryLogical?.cameraId ?: teleCandidate.cameraId,
                    sensorName = if (isMotoSig) "Sony LYT-600 Periscope" else "Telephoto",
                    useZoomRatio = useLogicalZoom && teleCandidate.physicalCameraId != null,
                    zoomRatio = teleRatio,
                    maxZoomRatio = maxZoom
                )
            )
            // 6x High-res crop on telephoto
            lenses.add(
                toLensSpec(
                    role = LensRole.TELE_6X,
                    info = teleCandidate,
                    fallbackCameraId = primaryLogical?.cameraId ?: teleCandidate.cameraId,
                    sensorName = if (isMotoSig) "LYT-600 (6x Crop)" else "Telephoto (6x Crop)",
                    useZoomRatio = true,
                    zoomRatio = (teleRatio * 2f).coerceAtMost(maxZoom),
                    maxZoomRatio = maxZoom
                ).copy(equiv35mm = teleCandidate.equiv35mm * 2)
            )
        } else if (maxZoom >= 3.0f) {
            lenses.add(
                toLensSpec(
                    role = LensRole.TELE_3X,
                    info = primaryLogical ?: mainCandidate,
                    fallbackCameraId = primaryLogical?.cameraId ?: mainCandidate.cameraId,
                    sensorName = if (isMotoSig) "Sony LYT-600 Periscope" else "3x Zoom",
                    useZoomRatio = true,
                    zoomRatio = 3.0f,
                    maxZoomRatio = maxZoom
                ).copy(equiv35mm = 71, aperture = if (isMotoSig) 2.4f else mainCandidate.aperture)
            )
        }

        return lenses.sortedBy { it.role.targetZoomRatio }
    }

    private fun buildFrontLens(info: RawCameraInfo): CameraLensSpec {
        val isMotoSig = deviceProfile == DeviceProfile.MOTOROLA_SIGNATURE_5G
        return toLensSpec(
            role = LensRole.FRONT,
            info = info,
            fallbackCameraId = info.cameraId,
            sensorName = if (isMotoSig) "Sony LYT-500 AF" else "Front Selfie",
            useZoomRatio = false,
            zoomRatio = 1.0f,
            maxZoomRatio = info.maxZoomRatio
        ).copy(isFront = true)
    }

    private fun toLensSpec(
        role: LensRole,
        info: RawCameraInfo,
        fallbackCameraId: String,
        sensorName: String,
        useZoomRatio: Boolean,
        zoomRatio: Float,
        maxZoomRatio: Float
    ): CameraLensSpec {
        val activeCameraId = if (useZoomRatio) fallbackCameraId else info.cameraId
        return CameraLensSpec(
            role = role,
            cameraId = activeCameraId,
            physicalCameraId = if (!useZoomRatio) info.physicalCameraId else null,
            isFront = false,
            focalLengthMm = info.focalLengthMm,
            equiv35mm = info.equiv35mm,
            aperture = info.aperture,
            sensorName = sensorName,
            megapixels = info.megapixels,
            hasOis = info.hasOis,
            hasAutofocus = info.hasAutofocus,
            useZoomRatio = useZoomRatio,
            zoomRatio = zoomRatio,
            supportsRaw = info.supportsRaw,
            supportsManualSensor = info.supportsManualSensor,
            isoMin = info.isoMin,
            isoMax = info.isoMax,
            exposureMinNs = info.exposureMinNs,
            exposureMaxNs = info.exposureMaxNs,
            minFocusDistance = info.minFocusDistance,
            hardwareLevel = info.hardwareLevel,
            supportedVideoQualities = info.supportedVideoQualities,
            supportsHdr10BitVideo = info.supportsHdr10BitVideo,
            maxZoomRatio = maxZoomRatio
        )
    }

    private fun readCameraInfo(
        logicalId: String,
        physicalId: String?,
        chars: CameraCharacteristics
    ): RawCameraInfo {
        val focalLengths = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
        val focalLength = focalLengths?.firstOrNull() ?: 4.7f
        val sensorSize = chars.get(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)
        val equiv35 = if (sensorSize != null && sensorSize.width > 0f && sensorSize.height > 0f) {
            val diag = hypot(sensorSize.width.toDouble(), sensorSize.height.toDouble())
            ((43.2666 * focalLength) / diag).roundToInt().coerceIn(8, 300)
        } else {
            24
        }

        val aperture = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_APERTURES)?.firstOrNull() ?: 1.8f
        val pixelArray = chars.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
        val mp = if (pixelArray != null) {
            ((pixelArray.width.toLong() * pixelArray.height.toLong()) / 1_000_000L).toInt().coerceAtLeast(1)
        } else {
            12
        }

        val capabilities = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES) ?: IntArray(0)
        val isMulti = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA)
        val supportsRaw = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_RAW)
        val supportsManual = capabilities.contains(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR)

        val oisModes = chars.get(CameraCharacteristics.LENS_INFO_AVAILABLE_OPTICAL_STABILIZATION) ?: IntArray(0)
        val hasOis = oisModes.contains(CameraMetadata.LENS_OPTICAL_STABILIZATION_MODE_ON)

        val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES) ?: IntArray(0)
        val hasAf = afModes.any {
            it == CameraMetadata.CONTROL_AF_MODE_CONTINUOUS_PICTURE ||
                it == CameraMetadata.CONTROL_AF_MODE_AUTO
        }

        val isoRange: Range<Int>? = chars.get(CameraCharacteristics.SENSOR_INFO_SENSITIVITY_RANGE)
        val expRange: Range<Long>? = chars.get(CameraCharacteristics.SENSOR_INFO_EXPOSURE_TIME_RANGE)
        val minFocus = chars.get(CameraCharacteristics.LENS_INFO_MINIMUM_FOCUS_DISTANCE) ?: 0f

        val hwLevel = when (chars.get(CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL)) {
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_3 -> "LEVEL_3"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_FULL -> "FULL"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_LIMITED -> "LIMITED"
            CameraCharacteristics.INFO_SUPPORTED_HARDWARE_LEVEL_EXTERNAL -> "EXTERNAL"
            else -> "LEGACY"
        }

        val zoomRange = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            chars.get(CameraCharacteristics.CONTROL_ZOOM_RATIO_RANGE)
        } else {
            null
        }
        val legacyMaxZoom = chars.get(CameraCharacteristics.SCALER_AVAILABLE_MAX_DIGITAL_ZOOM) ?: 1f

        val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
        val videoSizes = runCatching { map?.getOutputSizes(MediaRecorder::class.java) }
            .getOrNull()?.filterNotNull()?.toTypedArray().orEmpty()
        val videoQualities = buildSupportedVideoQualities(map, videoSizes)

        val hdr10Bit = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val profiles = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_DYNAMIC_RANGE_PROFILES)
                ?.supportedProfiles ?: emptySet()
            profiles.contains(DynamicRangeProfiles.HLG10) || profiles.contains(DynamicRangeProfiles.HDR10)
        } else {
            false
        }

        return RawCameraInfo(
            cameraId = logicalId,
            physicalCameraId = physicalId,
            focalLengthMm = focalLength,
            equiv35mm = equiv35,
            aperture = aperture,
            megapixels = mp,
            isLogicalMultiCamera = isMulti,
            supportsRaw = supportsRaw && map?.getOutputSizes(ImageFormat.RAW_SENSOR)?.isNotEmpty() == true,
            supportsManualSensor = supportsManual,
            hasOis = hasOis,
            hasAutofocus = hasAf,
            isoMin = isoRange?.lower ?: 100,
            isoMax = isoRange?.upper ?: 3200,
            exposureMinNs = expRange?.lower ?: 100_000L,
            exposureMaxNs = (expRange?.upper ?: 30_000_000_000L).coerceAtMost(30_000_000_000L),
            minFocusDistance = minFocus,
            hardwareLevel = hwLevel,
            minZoomRatio = zoomRange?.lower ?: 1.0f,
            maxZoomRatio = maxOf(zoomRange?.upper ?: 1.0f, legacyMaxZoom),
            supportedVideoQualities = videoQualities,
            supportsHdr10BitVideo = hdr10Bit
        )
    }

    private fun buildSupportedVideoQualities(
        map: android.hardware.camera2.params.StreamConfigurationMap?,
        videoSizes: Array<out Size>
    ): List<VideoQuality> {
        if (map == null || videoSizes.isEmpty()) return listOf(VideoQuality.FHD_1080_30)
        val highSpeedSizes = runCatching { map.highSpeedVideoSizes }.getOrNull().orEmpty()
        val result = mutableListOf<VideoQuality>()

        for (quality in VideoQuality.entries) {
            val target = Size(quality.width, quality.height)
            val hasStandardSize = videoSizes.any { it.width == target.width && it.height == target.height }
            val minDurationNs = if (hasStandardSize) {
                runCatching { map.getOutputMinFrameDuration(MediaRecorder::class.java, target) }.getOrDefault(0L)
            } else {
                0L
            }
            val maxFpsFromDuration = if (minDurationNs > 0L) (1_000_000_000.0 / minDurationNs).roundToInt() else 30

            val supported = when {
                quality.fps <= 60 -> hasStandardSize && (quality.fps <= maxFpsFromDuration || (quality.fps == 60 && minDurationNs == 0L))
                else -> {
                    val hsRanges = if (highSpeedSizes.any { it.width == target.width && it.height == target.height }) {
                        runCatching { map.getHighSpeedVideoFpsRangesFor(target) }.getOrNull().orEmpty()
                    } else {
                        emptyArray()
                    }
                    hsRanges.any { it.upper >= quality.fps } || (hasStandardSize && maxFpsFromDuration >= quality.fps)
                }
            }
            if (supported) result.add(quality)
        }
        return if (result.isEmpty()) listOf(VideoQuality.FHD_1080_30) else result
    }

    private fun levelScore(level: String): Int = when (level) {
        "LEVEL_3" -> 4
        "FULL" -> 3
        "LIMITED" -> 2
        "EXTERNAL" -> 1
        else -> 0
    }

    private data class RawCameraInfo(
        val cameraId: String,
        val physicalCameraId: String?,
        val focalLengthMm: Float,
        val equiv35mm: Int,
        val aperture: Float,
        val megapixels: Int,
        val isLogicalMultiCamera: Boolean,
        val supportsRaw: Boolean,
        val supportsManualSensor: Boolean,
        val hasOis: Boolean,
        val hasAutofocus: Boolean,
        val isoMin: Int,
        val isoMax: Int,
        val exposureMinNs: Long,
        val exposureMaxNs: Long,
        val minFocusDistance: Float,
        val hardwareLevel: String,
        val minZoomRatio: Float,
        val maxZoomRatio: Float,
        val supportedVideoQualities: List<VideoQuality>,
        val supportsHdr10BitVideo: Boolean
    ) {
        val key: String get() = physicalCameraId ?: cameraId
    }
}
