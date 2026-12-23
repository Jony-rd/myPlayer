package one.only.player.feature.player.ui

import android.graphics.Rect as AndroidRect
import android.graphics.RenderEffect as AndroidRenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.asComposeRenderEffect
import one.only.player.core.model.AmbienceModeStyle

internal data class AmbienceStyleTuning(
    val captureIntervalMs: Long,
    val pausedCaptureIntervalMs: Long,
    val nearBlackConfirmCount: Int,
    val useSmoothCrossfade: Boolean,
    val saturation: Float,
    val glowBoost: Float,
    val blackFloor: Float,
    val edgeGlowBoost: Float,
    val outerFade: Float,
    val blurRadiusPx: Float,
    val fallbackBlurDp: Float,
    val fallbackDimAlpha: Float,
)

internal fun AmbienceModeStyle.tuning(): AmbienceStyleTuning = when (this) {
    AmbienceModeStyle.INSTANT_VIVID -> AmbienceStyleTuning(
        captureIntervalMs = 33L, // ~30 fps zero-delay instant reaction
        pausedCaptureIntervalMs = 500L,
        nearBlackConfirmCount = 1,
        useSmoothCrossfade = false,
        saturation = 1.95f,
        glowBoost = 1.52f,
        blackFloor = 0.03f,
        edgeGlowBoost = 0.62f,
        outerFade = 0.56f,
        blurRadiusPx = 56f,
        fallbackBlurDp = 52f,
        fallbackDimAlpha = 0.14f,
    )
    AmbienceModeStyle.INSTANT_BALANCED -> AmbienceStyleTuning(
        captureIntervalMs = 33L, // ~30 fps zero-delay instant reaction
        pausedCaptureIntervalMs = 600L,
        nearBlackConfirmCount = 1,
        useSmoothCrossfade = false,
        saturation = 1.40f,
        glowBoost = 1.15f,
        blackFloor = 0.045f,
        edgeGlowBoost = 0.34f,
        outerFade = 0.40f,
        blurRadiusPx = 62f,
        fallbackBlurDp = 58f,
        fallbackDimAlpha = 0.24f,
    )
    AmbienceModeStyle.SMOOTH_CINEMA -> AmbienceStyleTuning(
        captureIntervalMs = 110L,
        pausedCaptureIntervalMs = 800L,
        nearBlackConfirmCount = 3,
        useSmoothCrossfade = true,
        saturation = 1.22f,
        glowBoost = 0.96f,
        blackFloor = 0.055f,
        edgeGlowBoost = 0.22f,
        outerFade = 0.30f,
        blurRadiusPx = 70f,
        fallbackBlurDp = 64f,
        fallbackDimAlpha = 0.32f,
    )
}

/**
 * Builds the GPU-accelerated overkill Ambient Mode RenderEffect on Android 13+ (API 33+):
 *   1. Wide silky Gaussian blur preserves every distinct color from the entire video frame.
 *   2. Custom AGSL shader runs 12-tap golden-angle bloom, adaptive full-spectrum saturation
 *      boost, Rec.709 pure-OLED black-floor toe curve, shifted video-edge halo (tracks
 *      Left / Center / Right position!), HDR-like soft highlight roll-off, and anti-banding
 *      triangular dithering for 12-bit AMOLED smoothness.
 * Falls back cleanly to a boosted ColorFilter + Compose blur on Android 11–12.
 */
internal fun createAmbienceRenderEffect(
    style: AmbienceModeStyle,
    rootWidthPx: Float,
    rootHeightPx: Float,
    videoRect: AndroidRect?,
): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    if (rootWidthPx <= 1f || rootHeightPx <= 1f) return null
    val tuning = style.tuning()
    return runCatching {
        val centerXNorm = videoRect
            ?.let { it.exactCenterX() / rootWidthPx }
            ?.coerceIn(0f, 1f)
            ?: 0.5f
        val centerYNorm = videoRect
            ?.let { it.exactCenterY() / rootHeightPx }
            ?.coerceIn(0f, 1f)
            ?: 0.5f
        val halfWNorm = videoRect
            ?.let { (it.width() * 0.5f) / rootWidthPx }
            ?.coerceIn(0.05f, 0.5f)
            ?: 0.5f
        val halfHNorm = videoRect
            ?.let { (it.height() * 0.5f) / rootHeightPx }
            ?.coerceIn(0.05f, 0.5f)
            ?: 0.32f

        val shader = RuntimeShader(OVERKILL_AMBIENCE_AGSL).apply {
            setFloatUniform("resolution", rootWidthPx, rootHeightPx)
            setFloatUniform("videoCenterNorm", centerXNorm, centerYNorm)
            setFloatUniform("videoHalfSizeNorm", halfWNorm, halfHNorm)
            setFloatUniform("saturation", tuning.saturation)
            setFloatUniform("glowBoost", tuning.glowBoost)
            setFloatUniform("blackFloor", tuning.blackFloor)
            setFloatUniform("edgeGlowBoost", tuning.edgeGlowBoost)
            setFloatUniform("outerFade", tuning.outerFade)
        }
        val blurEffect = AndroidRenderEffect.createBlurEffect(
            tuning.blurRadiusPx,
            tuning.blurRadiusPx,
            Shader.TileMode.CLAMP,
        )
        val shaderEffect = AndroidRenderEffect.createRuntimeShaderEffect(shader, "content")
        AndroidRenderEffect.createChainEffect(shaderEffect, blurEffect).asComposeRenderEffect()
    }.getOrNull()
}

internal fun createAmbienceFallbackColorFilter(style: AmbienceModeStyle): ColorFilter {
    val tuning = style.tuning()
    val matrix = ColorMatrix().apply {
        setToSaturation(tuning.saturation)
    }
    return ColorFilter.colorMatrix(matrix)
}

private const val OVERKILL_AMBIENCE_AGSL = """
uniform shader content;
uniform float2 resolution;
uniform float2 videoCenterNorm;
uniform float2 videoHalfSizeNorm;
uniform float saturation;
uniform float glowBoost;
uniform float blackFloor;
uniform float edgeGlowBoost;
uniform float outerFade;

float3 boostSaturation(float3 color, float amount) {
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float maxC = max(max(color.r, color.g), color.b);
    float minC = min(min(color.r, color.g), color.b);
    float chroma = maxC - minC;
    // Push muted colors up powerfully while keeping already-vivid hues clean and rich
    float adaptive = mix(amount, 1.0 + (amount - 1.0) * 0.55, smoothstep(0.45, 0.95, chroma));
    return max(mix(float3(luma), color, adaptive), float3(0.0));
}

float3 softHighlightRollOff(float3 color) {
    // Film-like knee keeps neon, lasers, and explosions intense without clipping flat white
    return (color / (float3(1.0) + color * 0.28)) * 1.18;
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0));
    float2 uv = fragCoord / res;
    float minDim = min(res.x, res.y);

    // 12-tap golden-angle dual-ring bloom pulls EVERY distinct color from across the frame
    float3 accum = float3(0.0);
    float totalWeight = 0.0;
    float goldenAngle = 2.39996323;
    for (int i = 0; i < 12; i++) {
        float fi = float(i);
        float t = (fi + 0.5) / 12.0;
        float radius = mix(0.02, 0.14, sqrt(t)) * minDim;
        float angle = fi * goldenAngle;
        float2 offset = float2(cos(angle), sin(angle)) * radius;
        float2 samplePos = clamp(fragCoord + offset, float2(0.0), res - float2(1.0));
        float3 s = content.eval(samplePos).rgb;
        float w = 1.0 - t * 0.35;
        accum += s * w;
        totalWeight += w;
    }
    float3 color = accum / max(totalWeight, 0.0001);

    // Distance from the REAL shifted video rectangle (supports Left / Center / Right position!)
    float2 halfSize = max(videoHalfSizeNorm, float2(0.01));
    float2 rel = abs(uv - videoCenterNorm);
    float2 outside = max(rel - halfSize, float2(0.0));
    float2 barSpan = max(float2(0.5) - halfSize, float2(0.02));
    float edgeDist = clamp(length(outside / barSpan), 0.0, 1.5);

    // Adaptive full-spectrum color boost (zero desaturation!)
    color = boostSaturation(color, saturation);

    // True OLED black-floor toe curve: dark scenes melt cleanly into pure 0,0,0 black
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float oledMask = smoothstep(blackFloor, blackFloor + 0.14, luma);
    color *= oledMask;

    // Electric edge-hugging halo radiating directly out of the video edges + outer fade
    float innerHalo = exp(-edgeDist * 1.40) * edgeGlowBoost;
    float outerBloom = mix(1.0, outerFade, smoothstep(0.0, 1.15, edgeDist));
    color = color * (glowBoost * outerBloom + innerHalo);

    color = clamp(softHighlightRollOff(color), 0.0, 1.0);

    // Triangular screen-space micro-dithering kills banding on 12-bit AMOLED dark gradients
    float n1 = fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453);
    float n2 = fract(sin(dot(fragCoord, float2(39.3468, 11.135))) * 24634.6345);
    float dither = (n1 + n2 - 1.0) * (1.2 / 255.0);
    color = clamp(color + float3(dither), 0.0, 1.0);

    return half4(color, 1.0);
}
"""
