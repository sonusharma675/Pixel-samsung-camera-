package com.lumiere.camera.processing

/**
 * iPhone-inspired Photographic Styles applied consistently across both
 * the real-time OpenGL ES 3.0 viewfinder shader and the final full-res photo pipeline.
 */
enum class PhotographicStylePreset(
    val id: String,
    val label: String,
    val shortLabel: String,
    val baseContrast: Float,
    val baseSaturation: Float,
    val baseWarmth: Float,
    val baseShadowLift: Float,
    val baseHighlightRolloff: Float,
    val baseVibrance: Float,
    val swatchColorHex: Long
) {
    STANDARD(
        id = "standard",
        label = "Standard",
        shortLabel = "Std",
        baseContrast = 1.04f,
        baseSaturation = 1.02f,
        baseWarmth = 0.025f,
        baseShadowLift = 0.12f,
        baseHighlightRolloff = 0.22f,
        baseVibrance = 0.10f,
        swatchColorHex = 0xFFE5DFD3
    ),
    RICH_CONTRAST(
        id = "rich_contrast",
        label = "Rich Contrast",
        shortLabel = "Rich",
        baseContrast = 1.18f,
        baseSaturation = 1.08f,
        baseWarmth = 0.01f,
        baseShadowLift = 0.02f,
        baseHighlightRolloff = 0.28f,
        baseVibrance = 0.14f,
        swatchColorHex = 0xFF5A524C
    ),
    VIBRANT(
        id = "vibrant",
        label = "Vibrant",
        shortLabel = "Vivid",
        baseContrast = 1.08f,
        baseSaturation = 1.18f,
        baseWarmth = 0.02f,
        baseShadowLift = 0.16f,
        baseHighlightRolloff = 0.20f,
        baseVibrance = 0.26f,
        swatchColorHex = 0xFF4CA5C8
    ),
    WARM(
        id = "warm",
        label = "Warm",
        shortLabel = "Warm",
        baseContrast = 1.05f,
        baseSaturation = 1.05f,
        baseWarmth = 0.11f,
        baseShadowLift = 0.14f,
        baseHighlightRolloff = 0.24f,
        baseVibrance = 0.12f,
        swatchColorHex = 0xFFD99A5B
    ),
    COOL(
        id = "cool",
        label = "Cool",
        shortLabel = "Cool",
        baseContrast = 1.06f,
        baseSaturation = 0.98f,
        baseWarmth = -0.08f,
        baseShadowLift = 0.15f,
        baseHighlightRolloff = 0.22f,
        baseVibrance = 0.08f,
        swatchColorHex = 0xFF83A4C4
    )
}

data class PhotographicStyleConfig(
    val preset: PhotographicStylePreset = PhotographicStylePreset.STANDARD,
    /** -100..+100 (positive = deeper shadows/richer contrast, negative = brighter/softer) */
    val tone: Int = 0,
    /** -100..+100 (positive = golden warmth, negative = crisp cool) */
    val warmth: Int = 0
) {
    val isCustomized: Boolean
        get() = preset != PhotographicStylePreset.STANDARD || tone != 0 || warmth != 0

    fun resolvedParams(deviceWarmthBias: Float = 0f, deviceShadowLift: Float = 0f, deviceHighlightRolloff: Float = 0f): StyleShaderParams {
        val toneNorm = (tone / 100f).coerceIn(-1f, 1f)
        val warmthNorm = (warmth / 100f).coerceIn(-1f, 1f)
        return StyleShaderParams(
            contrast = (preset.baseContrast + toneNorm * 0.16f).coerceIn(0.82f, 1.40f),
            saturation = (preset.baseSaturation + warmthNorm * 0.04f).coerceIn(0.75f, 1.38f),
            warmth = (preset.baseWarmth + deviceWarmthBias + warmthNorm * 0.14f).coerceIn(-0.25f, 0.30f),
            shadowLift = (preset.baseShadowLift * 0.6f + deviceShadowLift * 0.4f - toneNorm * 0.12f).coerceIn(0.0f, 0.32f),
            highlightRolloff = (preset.baseHighlightRolloff * 0.6f + deviceHighlightRolloff * 0.4f + toneNorm * 0.06f).coerceIn(0.05f, 0.45f),
            vibrance = preset.baseVibrance.coerceIn(0f, 0.45f)
        )
    }
}

data class StyleShaderParams(
    val contrast: Float,
    val saturation: Float,
    val warmth: Float,
    val shadowLift: Float,
    val highlightRolloff: Float,
    val vibrance: Float
)
