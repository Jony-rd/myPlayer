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
import one.only.player.core.model.PlayerPreferences

private const val SOFT_AMBIENCE_MAX_SIZE = 48
private const val SOFT_AMBIENCE_BLUR_RADIUS = 2
private const val SOFT_AMBIENCE_BLUR_PASSES = 2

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
    val postBlurDp: Float,
    val fallbackBlurDp: Float,
    val fallbackDimAlpha: Float,
)

internal fun AmbienceModeStyle.tuning(): AmbienceStyleTuning = when (this) {
    AmbienceModeStyle.INSTANT_VIVID -> AmbienceStyleTuning(
        captureIntervalMs = 33L, // ~30 fps zero-delay instant reaction
        pausedCaptureIntervalMs = 500L,
        nearBlackConfirmCount = 1,
        useSmoothCrossfade = false,
        saturation = 1.62f,
        glowBoost = 0.88f,
        blackFloor = 0.032f,
        edgeGlowBoost = 0.12f,
        outerFade = 0.50f,
        edgeDepthScale = 0.085f,
        spreadScale = 0.085f,
        postBlurDp = 28f,
        fallbackBlurDp = 52f,
        fallbackDimAlpha = 0.35f,
    )
    AmbienceModeStyle.INSTANT_BALANCED -> AmbienceStyleTuning(
        captureIntervalMs = 33L, // ~30 fps zero-delay instant reaction
        pausedCaptureIntervalMs = 600L,
        nearBlackConfirmCount = 1,
        useSmoothCrossfade = false,
        saturation = 1.35f,
        glowBoost = 0.72f,
        blackFloor = 0.045f,
        edgeGlowBoost = 0.10f,
        outerFade = 0.40f,
        edgeDepthScale = 0.078f,
        spreadScale = 0.095f,
        postBlurDp = 34f,
        fallbackBlurDp = 58f,
        fallbackDimAlpha = 0.45f,
    )
    AmbienceModeStyle.SMOOTH_CINEMA -> AmbienceStyleTuning(
        captureIntervalMs = 110L,
        pausedCaptureIntervalMs = 800L,
        nearBlackConfirmCount = 3,
        useSmoothCrossfade = true,
        saturation = 1.22f,
        glowBoost = 0.62f,
        blackFloor = 0.055f,
        edgeGlowBoost = 0.08f,
        outerFade = 0.32f,
        edgeDepthScale = 0.072f,
        spreadScale = 0.105f,
        postBlurDp = 40f,
        fallbackBlurDp = 64f,
        fallbackDimAlpha = 0.55f,
    )
}

/**
 * Downscales and runs a fast 2-pass separable box blur on the captured video frame before
 * edge-outward projection. This melts sharp lamps / LED tube lights into smooth Gaussian clouds
 * so the projected ambient glow has ZERO duplicate ribbons, branches, or ghost lines.
 */
internal fun createSoftAmbienceBitmap(source: Bitmap): Bitmap? {
    if (source.isRecycled || source.width <= 1 || source.height <= 1) return null
    return runCatching {
        val maxDim = maxOf(source.width, source.height).toFloat()
        val scale = (SOFT_AMBIENCE_MAX_SIZE.toFloat() / maxDim).coerceAtMost(1f)
        val width = (source.width * scale).toInt().coerceAtLeast(2)
        val height = (source.height * scale).toInt().coerceAtLeast(2)
        val scaled = Bitmap.createScaledBitmap(source, width, height, true)
        val pixels = IntArray(width * height)
        val temp = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        repeat(SOFT_AMBIENCE_BLUR_PASSES) {
            boxBlurHorizontal(pixels, temp, width, height, SOFT_AMBIENCE_BLUR_RADIUS)
            boxBlurVertical(temp, pixels, width, height, SOFT_AMBIENCE_BLUR_RADIUS)
        }
        val blurred = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        blurred.setPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== source && !scaled.isRecycled) {
            scaled.recycle()
        }
        blurred
    }.getOrNull()
}

private fun boxBlurHorizontal(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val kernelSize = radius * 2 + 1
    val lastX = width - 1
    for (y in 0 until height) {
        val rowOffset = y * width
        var sumR = 0
        var sumG = 0
        var sumB = 0
        for (dx in -radius..radius) {
            val c = src[rowOffset + dx.coerceIn(0, lastX)]
            sumR += (c ushr 16) and 0xFF
            sumG += (c ushr 8) and 0xFF
            sumB += c and 0xFF
        }
        for (x in 0 until width) {
            dst[rowOffset + x] = (0xFF shl 24) or
                ((sumR / kernelSize) shl 16) or
                ((sumG / kernelSize) shl 8) or
                (sumB / kernelSize)
            val removeC = src[rowOffset + (x - radius).coerceIn(0, lastX)]
            val addC = src[rowOffset + (x + radius + 1).coerceIn(0, lastX)]
            sumR += ((addC ushr 16) and 0xFF) - ((removeC ushr 16) and 0xFF)
            sumG += ((addC ushr 8) and 0xFF) - ((removeC ushr 8) and 0xFF)
            sumB += (addC and 0xFF) - (removeC and 0xFF)
        }
    }
}

private fun boxBlurVertical(
    src: IntArray,
    dst: IntArray,
    width: Int,
    height: Int,
    radius: Int,
) {
    val kernelSize = radius * 2 + 1
    val lastY = height - 1
    for (x in 0 until width) {
        var sumR = 0
        var sumG = 0
        var sumB = 0
        for (dy in -radius..radius) {
            val c = src[dy.coerceIn(0, lastY) * width + x]
            sumR += (c ushr 16) and 0xFF
            sumG += (c ushr 8) and 0xFF
            sumB += c and 0xFF
        }
        for (y in 0 until height) {
            dst[y * width + x] = (0xFF shl 24) or
                ((sumR / kernelSize) shl 16) or
                ((sumG / kernelSize) shl 8) or
                (sumB / kernelSize)
            val removeC = src[(y - radius).coerceIn(0, lastY) * width + x]
            val addC = src[(y + radius + 1).coerceIn(0, lastY) * width + x]
            sumR += ((addC ushr 16) and 0xFF) - ((removeC ushr 16) and 0xFF)
            sumG += ((addC ushr 8) and 0xFF) - ((removeC ushr 8) and 0xFF)
            sumB += (addC and 0xFF) - (removeC and 0xFF)
        }
    }
}

/**
 * Builds a Paint backed by a smooth edge-outward Ambilight AGSL RuntimeShader (Android 13+ / API 33+):
 *   - Samples a pre-blurred soft frame along the nearest video border using an axis-aligned
 *     Gaussian kernel (no rotating tangent vector, so zero branching arcs and zero corner creases).
 *   - Tracks real shifted video bounds (Left / Center / Right position, pinch zoom, 90°/270° rotation,
 *     and horizontal mirror state).
 *   - Matches video brightness naturally at 100% (luminance-preserving saturation boost and NO
 *     shadow-lifting gamma curve on dark or HDR/Dolby Vision scenes).
 *   - User-controllable brightness multiplier scales the ambient glow live from 15% to 150%.
 */
internal fun createEdgeOutwardAmbiencePaint(
    bitmap: Bitmap,
    style: AmbienceModeStyle,
    canvasWidthPx: Float,
    canvasHeightPx: Float,
    videoRect: AndroidRect?,
    isHdrContent: Boolean,
    isMirrored: Boolean,
    brightness: Float,
): Paint? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    if (bitmap.isRecycled || bitmap.width <= 1 || bitmap.height <= 1) return null
    if (canvasWidthPx <= 1f || canvasHeightPx <= 1f) return null
    val tuning = style.tuning()
    val safeBrightness = brightness.coerceIn(
        PlayerPreferences.MIN_AMBIENCE_MODE_BRIGHTNESS,
        PlayerPreferences.MAX_AMBIENCE_MODE_BRIGHTNESS,
    )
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
            setFloatUniform("brightness", safeBrightness)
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
    val satBoost = if (isHdrContent) tuning.saturation * 1.10f else tuning.saturation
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
uniform float brightness;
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
    float adaptive = mix(amount, 1.0 + (amount - 1.0) * 0.55, smoothstep(0.45, 0.95, chroma));
    float3 saturated = max(mix(float3(luma), color, adaptive), float3(0.0));
    // Re-normalize luminance if clipping pushed it higher so dark scenes never glow brighter
    float newLuma = dot(saturated, float3(0.2126, 0.7152, 0.0722));
    return (newLuma > luma && newLuma > 0.0001) ? saturated * (luma / newLuma) : saturated;
}

float3 softHighlightRollOff(float3 color) {
    // Pure 1:1 linear for darks and mids (never lifts shadows!); gently tames peaks above 0.75
    return color / (float3(1.0) + max(color - float3(0.75), float3(0.0)) * 0.45);
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0));
    float2 uv = fragCoord / res;

    // Map screen pixel into the REAL shifted video rectangle (Left / Center / Right / zoom / rotate)
    float2 halfSize = max(videoHalfSizeNorm, float2(0.01));
    float2 videoMin = videoCenterNorm - halfSize;
    float2 videoSize = max(halfSize * 2.0, float2(0.02));
    float2 videoUv = (uv - videoMin) / videoSize;

    // Smoothly project every outside pixel onto the nearest point of the video border
    float2 borderUv = clamp(videoUv, float2(0.0), float2(1.0));
    float2 edgeVec = borderUv - videoUv;
    float rawDist = length(edgeVec);
    float2 inward = rawDist > 0.0001 ? edgeVec / rawDist : float2(0.0, 0.0);

    // Normalized distance outward across the black bar for gentle spread & falloff
    float2 outside = max(abs(uv - videoCenterNorm) - halfSize, float2(0.0));
    float2 barSpan = max(float2(0.5) - halfSize, float2(0.02));
    float barDist = clamp(length(outside / barSpan), 0.0, 1.5);

    // Slightly deeper border sample as distance increases keeps the glow smooth and cohesive
    float inwardDepth = mix(0.025, edgeDepthScale, smoothstep(0.0, 1.0, barDist));
    float2 sampleCenter = borderUv + inward * inwardDepth;

    // Smooth axis-aligned 9-tap Gaussian kernel over the pre-blurred texture.
    // No rotating tangent vector -> ZERO branching arcs and ZERO diagonal corner creases.
    float spread = mix(0.022, spreadScale, smoothstep(0.0, 1.0, barDist));
    float3 color = float3(0.0);
    color += sampleFrame(sampleCenter) * 0.20;
    color += sampleFrame(sampleCenter + float2( spread,  0.0)) * 0.12;
    color += sampleFrame(sampleCenter + float2(-spread,  0.0)) * 0.12;
    color += sampleFrame(sampleCenter + float2( 0.0,  spread)) * 0.12;
    color += sampleFrame(sampleCenter + float2( 0.0, -spread)) * 0.12;
    color += sampleFrame(sampleCenter + float2( spread,  spread)) * 0.08;
    color += sampleFrame(sampleCenter + float2(-spread,  spread)) * 0.08;
    color += sampleFrame(sampleCenter + float2( spread, -spread)) * 0.08;
    color += sampleFrame(sampleCenter + float2(-spread, -spread)) * 0.08;

    // Keep HDR10 / HDR10+ / HLG / Dolby Vision colors rich without lifting dark shadow brightness
    float effectiveSat = isHdrContent > 0.5 ? saturation * 1.10 : saturation;
    color = boostSaturation(color, effectiveSat);

    // Pure OLED black-floor toe curve: dark/night scenes melt cleanly into true 0,0,0 black
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float oledMask = smoothstep(blackFloor, blackFloor + 0.12, luma);
    color *= oledMask;

    // Natural border-matched brightness fading gently outward, scaled by user Brightness slider
    float innerHalo = exp(-barDist * 1.8) * edgeGlowBoost;
    float outerBloom = mix(1.0, outerFade, smoothstep(0.0, 1.05, barDist));
    color = color * (glowBoost * outerBloom + innerHalo) * brightness;

    color = clamp(softHighlightRollOff(color), 0.0, 1.0);

    // Triangular screen-space micro-dithering kills banding on 12-bit AMOLED gradients
    float n1 = fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453);
    float n2 = fract(sin(dot(fragCoord, float2(39.3468, 11.135))) * 24634.6345);
    float dither = (n1 + n2 - 1.0) * (1.2 / 255.0);
    color = clamp(color + float3(dither), 0.0, 1.0);

    return half4(color, 1.0);
}
"""
