package one.only.player.feature.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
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
    val edgeDepthScale: Float,
    val spreadScale: Float,
    val fallbackBlurDp: Float,
    val fallbackDimAlpha: Float,
)

internal fun AmbienceModeStyle.tuning(): AmbienceStyleTuning = when (this) {
    AmbienceModeStyle.INSTANT_VIVID -> AmbienceStyleTuning(
        captureIntervalMs = 33L, // ~30 fps zero-delay instant reaction
        pausedCaptureIntervalMs = 500L,
        nearBlackConfirmCount = 1,
        useSmoothCrossfade = false,
        saturation = 1.98f,
        glowBoost = 1.56f,
        blackFloor = 0.028f,
        edgeGlowBoost = 0.68f,
        outerFade = 0.58f,
        edgeDepthScale = 0.095f,
        spreadScale = 0.16f,
        fallbackBlurDp = 52f,
        fallbackDimAlpha = 0.14f,
    )
    AmbienceModeStyle.INSTANT_BALANCED -> AmbienceStyleTuning(
        captureIntervalMs = 33L, // ~30 fps zero-delay instant reaction
        pausedCaptureIntervalMs = 600L,
        nearBlackConfirmCount = 1,
        useSmoothCrossfade = false,
        saturation = 1.44f,
        glowBoost = 1.18f,
        blackFloor = 0.042f,
        edgeGlowBoost = 0.36f,
        outerFade = 0.42f,
        edgeDepthScale = 0.085f,
        spreadScale = 0.14f,
        fallbackBlurDp = 58f,
        fallbackDimAlpha = 0.24f,
    )
    AmbienceModeStyle.SMOOTH_CINEMA -> AmbienceStyleTuning(
        captureIntervalMs = 110L,
        pausedCaptureIntervalMs = 800L,
        nearBlackConfirmCount = 3,
        useSmoothCrossfade = true,
        saturation = 1.26f,
        glowBoost = 0.98f,
        blackFloor = 0.052f,
        edgeGlowBoost = 0.24f,
        outerFade = 0.32f,
        edgeDepthScale = 0.080f,
        spreadScale = 0.18f,
        fallbackBlurDp = 64f,
        fallbackDimAlpha = 0.32f,
    )
}

/**
 * Builds a Paint backed by a TRUE edge-outward Ambilight AGSL RuntimeShader (Android 13+ / API 33+):
 *   - Samples STRICTLY along the nearest video border (left/right/top/bottom edge strips) and
 *     projects those exact colors outward into the black bars — zero middle-of-frame color bleed!
 *   - Tracks real shifted video bounds (Left / Center / Right position, pinch zoom, 90°/270° rotation,
 *     and horizontal mirror state).
 *   - Adaptive full-spectrum saturation boost + HDR10/HDR10+/HLG/Dolby Vision tone-mapped lift so
 *     HDR videos glow just as richly and brightly as SDR without looking dim or washed out.
 *   - Pure OLED black-floor toe curve + HDR-like soft highlight roll-off + triangular micro-dither
 *     to eliminate gradient banding on 12-bit AMOLED panels.
 */
internal fun createEdgeOutwardAmbiencePaint(
    bitmap: Bitmap,
    style: AmbienceModeStyle,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    videoRect: AndroidRect?,
    isHdrContent: Boolean,
    isMirrored: Boolean,
): Paint? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    if (bitmap.isRecycled || bitmap.width <= 1 || bitmap.height <= 1) return null
    if (canvasWidthPx <= 1f || canvasHeightPx <= 1f) return null
    val tuning = style.tuning()
    return runCatching {
        val centerXNorm = videoRect
            ?.let { it.exactCenterX() / canvasWidthPx }
            ?.coerceIn(0f, 1f)
            ?: 0.5f
        val centerYNorm = videoRect
            ?.let { it.exactCenterY() / canvasHeightPx }
            ?.coerceIn(0f, 1f)
            ?: 0.5f
        val halfWNorm = videoRect
            ?.let { (it.width() * 0.5f) / canvasWidthPx }
            ?.coerceIn(0.05f, 0.5f)
            ?: 0.5f
        val halfHNorm = videoRect
            ?.let { (it.height() * 0.5f) / canvasHeightPx }
            ?.coerceIn(0.05f, 0.5f)
            ?: 0.32f

        val bitmapShader = BitmapShader(
            bitmap,
            Shader.TileMode.CLAMP,
            Shader.TileMode.CLAMP,
        ).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }

        val shader = RuntimeShader(EDGE_OUTWARD_AMBIENCE_AGSL).apply {
            setInputShader("frame", bitmapShader)
            setFloatUniform("resolution", canvasWidthPx, canvasHeightPx)
            setFloatUniform("frameSize", bitmap.width.toFloat(), bitmap.height.toFloat())
            setFloatUniform("videoCenterNorm", centerXNorm, centerYNorm)
            setFloatUniform("videoHalfSizeNorm", halfWNorm, halfHNorm)
            setFloatUniform("saturation", tuning.saturation)
            setFloatUniform("glowBoost", tuning.glowBoost)
            setFloatUniform("blackFloor", tuning.blackFloor)
            setFloatUniform("edgeGlowBoost", tuning.edgeGlowBoost)
            setFloatUniform("outerFade", tuning.outerFade)
            setFloatUniform("edgeDepthScale", tuning.edgeDepthScale)
            setFloatUniform("spreadScale", tuning.spreadScale)
            setFloatUniform("isHdrContent", if (isHdrContent) 1f else 0f)
            setFloatUniform("isMirrored", if (isMirrored) 1f else 0f)
        }

        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
            isDither = true
        }
    }.getOrNull()
}

internal fun createAmbienceFallbackColorFilter(
    style: AmbienceModeStyle,
    isHdrContent: Boolean,
): ColorFilter {
    val tuning = style.tuning()
    val satBoost = if (isHdrContent) tuning.saturation * 1.18f else tuning.saturation
    val matrix = ColorMatrix().apply {
        setToSaturation(satBoost)
    }
    return ColorFilter.colorMatrix(matrix)
}

private const val EDGE_OUTWARD_AMBIENCE_AGSL = """
uniform shader frame;
uniform float2 resolution;
uniform float2 frameSize;
uniform float2 videoCenterNorm;
uniform float2 videoHalfSizeNorm;
uniform float saturation;
uniform float glowBoost;
uniform float blackFloor;
uniform float edgeGlowBoost;
uniform float outerFade;
uniform float edgeDepthScale;
uniform float spreadScale;
uniform float isHdrContent;
uniform float isMirrored;

float3 sampleFrame(float2 uv) {
    float2 safeUv = clamp(uv, float2(0.0), float2(1.0));
    if (isMirrored > 0.5) {
        safeUv.x = 1.0 - safeUv.x;
    }
    float2 px = safeUv * max(frameSize - float2(1.0), float2(1.0));
    return frame.eval(px).rgb;
}

float3 boostSaturation(float3 color, float amount) {
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float maxC = max(max(color.r, color.g), color.b);
    float minC = min(min(color.r, color.g), color.b);
    float chroma = maxC - minC;
    // Push muted colors strongly while protecting vivid hues from clipping
    float adaptive = mix(amount, 1.0 + (amount - 1.0) * 0.58, smoothstep(0.45, 0.95, chroma));
    return max(mix(float3(luma), color, adaptive), float3(0.0));
}

float3 softHighlightRollOff(float3 color) {
    // Film-like highlight knee keeps explosions/neon intense without blowing out flat white
    return (color / (float3(1.0) + color * 0.28)) * 1.18;
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0));
    float2 uv = fragCoord / res;

    // Map screen pixel into the REAL shifted video rectangle (Left / Center / Right / zoom / rotate)
    float2 halfSize = max(videoHalfSizeNorm, float2(0.01));
    float2 videoMin = videoCenterNorm - halfSize;
    float2 videoSize = max(halfSize * 2.0, float2(0.02));
    float2 videoUv = (uv - videoMin) / videoSize;

    // Clamp directly onto the exact nearest pixel along the video border (TRUE edge-outward projection!)
    float2 borderUv = clamp(videoUv, float2(0.0), float2(1.0));
    float2 edgeVec = borderUv - videoUv;
    float rawDist = length(edgeVec);
    float2 inward = rawDist > 0.0001 ? edgeVec / rawDist : float2(0.0, 0.0);
    float2 tangent = float2(-inward.y, inward.x);

    // Normalized distance across the black bar for light spread & outer fade
    float2 outside = max(abs(uv - videoCenterNorm) - halfSize, float2(0.0));
    float2 barSpan = max(float2(0.5) - halfSize, float2(0.02));
    float barDist = clamp(length(outside / barSpan), 0.0, 1.5);

    // Light spreads smoothly wider along the LED edge strip as it travels outward into the bar
    float tangentSpread = mix(0.028, spreadScale, smoothstep(0.0, 1.0, barDist));

    // 18-tap true edge-strip kernel: 3 shallow inward depths x 5 tangent offsets + 3 deep center taps.
    // Strictly samples the video border (0.5% - 10% depth) — ZERO middle-of-frame bleed!
    float3 accum = float3(0.0);
    float totalW = 0.0;

    for (int d = 0; d < 3; d++) {
        float depthFrac = d == 0 ? 0.14 : (d == 1 ? 0.48 : 1.0);
        float depth = max(0.006, depthFrac * edgeDepthScale);
        float depthW = d == 0 ? 0.46 : (d == 1 ? 0.34 : 0.20);
        float2 rowCenter = borderUv + inward * depth;
        for (int t = -2; t <= 2; t++) {
            float tf = float(t);
            float tW = exp(-(tf * tf) * 0.45);
            float w = depthW * tW;
            accum += sampleFrame(rowCenter + tangent * (tf * tangentSpread)) * w;
            totalW += w;
        }
    }
    // Slight wide border reinforcement so rapid flashes feel full and seamless
    float wideSpread = tangentSpread * 1.95;
    accum += sampleFrame(borderUv + inward * (edgeDepthScale * 0.65) - tangent * wideSpread) * 0.10;
    accum += sampleFrame(borderUv + inward * (edgeDepthScale * 0.65) + tangent * wideSpread) * 0.10;
    accum += sampleFrame(borderUv + inward * (edgeDepthScale * 1.25)) * 0.12;
    totalW += 0.32;

    float3 color = accum / max(totalW, 0.0001);

    // HDR10 / HDR10+ / HLG / Dolby Vision adaptive tone-mapped lift so HDR glows just as vividly as SDR
    float effectiveSat = saturation;
    float effectiveBlackFloor = blackFloor;
    if (isHdrContent > 0.5) {
        color = pow(max(color, float3(0.0)), float3(0.78));
        color *= 1.16;
        effectiveSat = saturation * 1.18;
        effectiveBlackFloor = blackFloor * 0.85;
    }

    // Full-spectrum adaptive color vibrancy boost
    color = boostSaturation(color, effectiveSat);

    // Pure OLED black-floor toe curve: dark/night scenes melt cleanly into true 0,0,0 black
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float oledMask = smoothstep(effectiveBlackFloor, effectiveBlackFloor + 0.14, luma);
    color *= oledMask;

    // Strong edge-hugging radiance shooting straight out from the video border + smooth outer falloff
    float innerHalo = exp(-barDist * 1.35) * edgeGlowBoost;
    float outerBloom = mix(1.0, outerFade, smoothstep(0.0, 1.15, barDist));
    color = color * (glowBoost * outerBloom + innerHalo);

    color = clamp(softHighlightRollOff(color), 0.0, 1.0);

    // Triangular screen-space micro-dithering kills banding on 12-bit AMOLED gradients
    float n1 = fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453);
    float n2 = fract(sin(dot(fragCoord, float2(39.3468, 11.135))) * 24634.6345);
    float dither = (n1 + n2 - 1.0) * (1.2 / 255.0);
    color = clamp(color + float3(dither), 0.0, 1.0);

    return half4(color, 1.0);
}
"""
