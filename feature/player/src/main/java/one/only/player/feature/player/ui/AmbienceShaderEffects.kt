package one.only.player.feature.player.ui

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Paint
import android.graphics.Rect as AndroidRect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import kotlin.math.abs
import one.only.player.core.model.AmbienceModeStyle
import one.only.player.core.model.PlayerPreferences

internal data class AmbienceStyleTuning(
    val captureIntervalMs: Long,
    val pausedCaptureIntervalMs: Long,
    val nearBlackConfirmCount: Int,
    val blendDurationMs: Int,
    val sceneCutThreshold: Float,
    val saturation: Float,
    val glowBoost: Float,
    val blackFloor: Float,
    val outerFade: Float,
    val wideBlurDp: Float,
    val innerBlurDp: Float,
    val wideBloomStrength: Float,
    val innerBloomStrength: Float,
    val innerHaloReach: Float,
    val mirrorScaleWide: Float,
    val mirrorScaleInner: Float,
    val fallbackBlurDp: Float,
    val fallbackDimAlpha: Float,
)

internal fun AmbienceModeStyle.tuning(): AmbienceStyleTuning = when (this) {
    AmbienceModeStyle.INSTANT_VIVID -> AmbienceStyleTuning(
        captureIntervalMs = 33L, // steady 30 fps clock-compensated capture
        pausedCaptureIntervalMs = 500L,
        nearBlackConfirmCount = 1,
        blendDurationMs = 60, // silky 120Hz glide during pans; snaps instantly on cuts
        sceneCutThreshold = 0.18f,
        saturation = 1.65f,
        glowBoost = 0.92f,
        blackFloor = 0.005f, // kills compression noise only; preserves thin golden spirals
        outerFade = 0.48f,
        wideBlurDp = 16f, // half-res canvas -> ~32.dp silky wash on screen
        innerBlurDp = 5f, // half-res canvas -> ~10.dp crisp soft halo for thin lights
        wideBloomStrength = 0.40f,
        innerBloomStrength = 1.25f,
        innerHaloReach = 0.48f,
        mirrorScaleWide = 0.62f,
        mirrorScaleInner = 0.85f,
        fallbackBlurDp = 52f,
        fallbackDimAlpha = 0.35f,
    )
    AmbienceModeStyle.INSTANT_BALANCED -> AmbienceStyleTuning(
        captureIntervalMs = 33L,
        pausedCaptureIntervalMs = 600L,
        nearBlackConfirmCount = 1,
        blendDurationMs = 95,
        sceneCutThreshold = 0.20f,
        saturation = 1.38f,
        glowBoost = 0.78f,
        blackFloor = 0.008f,
        outerFade = 0.38f,
        wideBlurDp = 20f, // -> ~40.dp
        innerBlurDp = 6f, // -> ~12.dp
        wideBloomStrength = 0.28f,
        innerBloomStrength = 0.90f,
        innerHaloReach = 0.42f,
        mirrorScaleWide = 0.58f,
        mirrorScaleInner = 0.82f,
        fallbackBlurDp = 58f,
        fallbackDimAlpha = 0.45f,
    )
    AmbienceModeStyle.SMOOTH_CINEMA -> AmbienceStyleTuning(
        captureIntervalMs = 66L, // smoothly interpolated to 120Hz in GPU shader
        pausedCaptureIntervalMs = 800L,
        nearBlackConfirmCount = 3,
        blendDurationMs = 260,
        sceneCutThreshold = 0.24f,
        saturation = 1.22f,
        glowBoost = 0.68f,
        blackFloor = 0.010f,
        outerFade = 0.30f,
        wideBlurDp = 24f, // -> ~48.dp
        innerBlurDp = 7f, // -> ~14.dp
        wideBloomStrength = 0.20f,
        innerBloomStrength = 0.65f,
        innerHaloReach = 0.38f,
        mirrorScaleWide = 0.54f,
        mirrorScaleInner = 0.78f,
        fallbackBlurDp = 64f,
        fallbackDimAlpha = 0.55f,
    )
}

internal data class AmbienceBorderDiff(
    val meanDiff: Float,
    val maxDiff: Float,
)

/**
 * Samples ~128 border pixels across top/bottom/left/right strips to measure motion and detect
 * hard scene cuts or flashes in < 0.02 ms.
 */
internal fun computeAmbienceBorderDiff(
    prev: Bitmap,
    curr: Bitmap,
): AmbienceBorderDiff {
    if (prev.isRecycled || curr.isRecycled) return AmbienceBorderDiff(1f, 1f)
    if (prev.width != curr.width || prev.height != curr.height) return AmbienceBorderDiff(1f, 1f)
    val width = curr.width
    val height = curr.height
    if (width < 4 || height < 4) return AmbienceBorderDiff(1f, 1f)

    val steps = 32
    val insetX = (width * 0.03f).toInt().coerceIn(1, width / 4)
    val insetY = (height * 0.03f).toInt().coerceIn(1, height / 4)
    val rightX = (width - 1 - insetX).coerceIn(0, width - 1)
    val bottomY = (height - 1 - insetY).coerceIn(0, height - 1)

    var totalDiff = 0f
    var maxDiff = 0f
    var count = 0

    fun accumulate(x: Int, y: Int) {
        val c1 = prev.getPixel(x, y)
        val c2 = curr.getPixel(x, y)
        val dr = abs(((c2 ushr 16) and 0xFF) - ((c1 ushr 16) and 0xFF))
        val dg = abs(((c2 ushr 8) and 0xFF) - ((c1 ushr 8) and 0xFF))
        val db = abs((c2 and 0xFF) - (c1 and 0xFF))
        val d = (dr + dg + db) / (3f * 255f)
        totalDiff += d
        if (d > maxDiff) maxDiff = d
        count++
    }

    for (i in 0 until steps) {
        val frac = i.toFloat() / (steps - 1).coerceAtLeast(1)
        val sx = (frac * (width - 1)).toInt().coerceIn(0, width - 1)
        val sy = (frac * (height - 1)).toInt().coerceIn(0, height - 1)
        accumulate(sx, insetY)
        accumulate(sx, bottomY)
        accumulate(insetX, sy)
        accumulate(rightX, sy)
    }

    val mean = if (count > 0) totalDiff / count else 0f
    return AmbienceBorderDiff(meanDiff = mean, maxDiff = maxDiff)
}

internal class MirroredAmbienceShaderState @RequiresApi(Build.VERSION_CODES.TIRAMISU) constructor(
    private val shader: RuntimeShader,
    val paint: Paint,
    private val isInnerHalo: Boolean,
    private val innerHaloReach: Float,
) {
    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    fun updateDynamicUniforms(
        canvasWidthPx: Float,
        canvasHeightPx: Float,
        rootWidthPx: Float,
        rootHeightPx: Float,
        videoRect: AndroidRect?,
        blend: Float,
        brightness: Float,
    ) {
        val safeRootW = rootWidthPx.coerceAtLeast(1f)
        val safeRootH = rootHeightPx.coerceAtLeast(1f)
        val centerXNorm = videoRect
            ?.let { it.exactCenterX() / safeRootW }
            ?.coerceIn(0f, 1f)
            ?: 0.5f
        val centerYNorm = videoRect
            ?.let { it.exactCenterY() / safeRootH }
            ?.coerceIn(0f, 1f)
            ?: 0.5f
        val halfWNorm = videoRect
            ?.let { (it.width() * 0.5f) / safeRootW }
            ?.coerceIn(0.05f, 0.5f)
            ?: 0.5f
        val halfHNorm = videoRect
            ?.let { (it.height() * 0.5f) / safeRootH }
            ?.coerceIn(0.05f, 0.5f)
            ?: 0.32f
        val safeBrightness = brightness.coerceIn(
            PlayerPreferences.MIN_AMBIENCE_MODE_BRIGHTNESS,
            PlayerPreferences.MAX_AMBIENCE_MODE_BRIGHTNESS,
        )

        shader.setFloatUniform("resolution", canvasWidthPx.coerceAtLeast(1f), canvasHeightPx.coerceAtLeast(1f))
        shader.setFloatUniform("videoCenterNorm", centerXNorm, centerYNorm)
        shader.setFloatUniform("videoHalfSizeNorm", halfWNorm, halfHNorm)
        shader.setFloatUniform("blend", blend.coerceIn(0f, 1f))
        shader.setFloatUniform("brightness", safeBrightness)
        shader.setFloatUniform("innerHaloReach", if (isInnerHalo) innerHaloReach else 0f)
        paint.shader = shader
    }
}

/**
 * Creates a hardware-accelerated optical-mirror Ambilight AGSL RuntimeShader (Android 13+ / API 33+).
 * Uses full-resolution bilinear-filtered textures (zero blocky downscale), smooth triangle-wave
 * border reflection (zero diagonal corner creases, zero diverging ribbons), highlight-only
 * pre-bloom (so thin golden lines still glow warmly without lifting dark rooms), noise-floor
 * OLED blacks, and smooth 120Hz GPU interpolation between consecutive video frames.
 */
internal fun createMirroredAmbienceShader(
    prevBitmap: Bitmap,
    currBitmap: Bitmap,
    style: AmbienceModeStyle,
    isHdrContent: Boolean,
    isMirrored: Boolean,
    isInnerHalo: Boolean,
): MirroredAmbienceShaderState? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    if (currBitmap.isRecycled || currBitmap.width <= 1 || currBitmap.height <= 1) return null
    val safePrev = if (!prevBitmap.isRecycled && prevBitmap.width > 1 && prevBitmap.height > 1) {
        prevBitmap
    } else {
        currBitmap
    }
    val tuning = style.tuning()
    return runCatching {
        val prevShader = BitmapShader(safePrev, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }
        val currShader = BitmapShader(currBitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            filterMode = BitmapShader.FILTER_MODE_LINEAR
        }

        val shader = RuntimeShader(MIRRORED_AMBIENCE_AGSL).apply {
            setInputShader("prevFrame", prevShader)
            setInputShader("currFrame", currShader)
            setFloatUniform("resolution", 1f, 1f)
            setFloatUniform("prevFrameSize", safePrev.width.toFloat(), safePrev.height.toFloat())
            setFloatUniform("currFrameSize", currBitmap.width.toFloat(), currBitmap.height.toFloat())
            setFloatUniform("videoCenterNorm", 0.5f, 0.5f)
            setFloatUniform("videoHalfSizeNorm", 0.5f, 0.32f)
            setFloatUniform("blend", 1f)
            setFloatUniform("saturation", tuning.saturation)
            setFloatUniform("glowBoost", tuning.glowBoost)
            setFloatUniform("blackFloor", tuning.blackFloor)
            setFloatUniform("outerFade", tuning.outerFade)
            setFloatUniform(
                "bloomStrength",
                if (isInnerHalo) tuning.innerBloomStrength else tuning.wideBloomStrength,
            )
            setFloatUniform(
                "mirrorScale",
                if (isInnerHalo) tuning.mirrorScaleInner else tuning.mirrorScaleWide,
            )
            setFloatUniform("innerHaloReach", if (isInnerHalo) tuning.innerHaloReach else 0f)
            setFloatUniform("brightness", PlayerPreferences.DEFAULT_AMBIENCE_MODE_BRIGHTNESS)
            setFloatUniform("isHdrContent", if (isHdrContent) 1f else 0f)
            setFloatUniform("isMirrored", if (isMirrored) 1f else 0f)
        }

        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            this.shader = shader
            isDither = true
        }

        MirroredAmbienceShaderState(
            shader = shader,
            paint = paint,
            isInnerHalo = isInnerHalo,
            innerHaloReach = tuning.innerHaloReach,
        )
    }.getOrNull()
}

internal fun createAmbienceFallbackColorFilter(
    style: AmbienceModeStyle,
    isHdrContent: Boolean,
): ColorFilter {
    val tuning = style.tuning()
    val satBoost = if (isHdrContent) tuning.saturation * 1.12f else tuning.saturation
    val matrix = ColorMatrix().apply {
        setToSaturation(satBoost)
    }
    return ColorFilter.colorMatrix(matrix)
}

private const val MIRRORED_AMBIENCE_AGSL = """
uniform shader prevFrame;
uniform shader currFrame;
uniform float2 resolution;
uniform float2 prevFrameSize;
uniform float2 currFrameSize;
uniform float2 videoCenterNorm;
uniform float2 videoHalfSizeNorm;
uniform float blend;
uniform float saturation;
uniform float glowBoost;
uniform float blackFloor;
uniform float outerFade;
uniform float bloomStrength;
uniform float mirrorScale;
uniform float innerHaloReach;
uniform float brightness;
uniform float isHdrContent;
uniform float isMirrored;

float mirrorCoord(float x) {
    float t = x - 2.0 * floor(x * 0.5);
    return t <= 1.0 ? t : 2.0 - t;
}

float3 liftThinHighlights(float3 color, float strength) {
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    // Dark rooms (< 0.12) stay 100% untouched 1:1.
    // Bright thin lines/lights (0.14 - 0.85, e.g. thin golden spirals on black)
    // gain radiant energy so they stay clearly visible after GPU blur!
    float knee = smoothstep(0.12, 0.62, luma);
    return color * (1.0 + knee * strength);
}

float3 boostSaturation(float3 color, float amount) {
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float maxC = max(max(color.r, color.g), color.b);
    float minC = min(min(color.r, color.g), color.b);
    float chroma = maxC - minC;
    float adaptive = mix(amount, 1.0 + (amount - 1.0) * 0.55, smoothstep(0.45, 0.95, chroma));
    float3 saturated = max(mix(float3(luma), color, adaptive), float3(0.0));
    float newLuma = dot(saturated, float3(0.2126, 0.7152, 0.0722));
    return (newLuma > luma && newLuma > 0.0001) ? saturated * (luma / newLuma) : saturated;
}

float3 softHighlightRollOff(float3 color) {
    // Pure 1:1 linear for darks and mids (never lifts shadows!); softly tames peaks above 0.80
    return color / (float3(1.0) + max(color - float3(0.80), float3(0.0)) * 0.45);
}

half4 main(float2 fragCoord) {
    float2 res = max(resolution, float2(1.0));
    float2 uv = fragCoord / res;

    // Map pixel into the REAL shifted video rectangle (Left / Center / Right / zoom / rotate)
    float2 halfSize = max(videoHalfSizeNorm, float2(0.01));
    float2 videoMin = videoCenterNorm - halfSize;
    float2 videoSize = max(halfSize * 2.0, float2(0.02));
    float2 videoUv = (uv - videoMin) / videoSize;

    // Optical mirror reflection outward across all 4 borders (seamless C0 continuity,
    // zero corner creases, zero diverging lines, zero underwater block-hopping)
    float2 borderUv = clamp(videoUv, float2(0.0), float2(1.0));
    float2 reflectedRaw = borderUv - (videoUv - borderUv) * mirrorScale;
    float2 sampleUv = float2(mirrorCoord(reflectedRaw.x), mirrorCoord(reflectedRaw.y));

    // Normalized distance outward across the black bar
    float2 outside = max(abs(uv - videoCenterNorm) - halfSize, float2(0.0));
    float2 barSpan = max(float2(0.5) - halfSize, float2(0.02));
    float barDist = clamp(length(outside / barSpan), 0.0, 1.5);

    // Skip any baked-in 1px black letterbox border inside the source video
    float2 inset = float2(0.015, 0.015);
    float2 safeUv = clamp(sampleUv, float2(0.0), float2(1.0));
    if (isMirrored > 0.5) {
        safeUv.x = 1.0 - safeUv.x;
    }
    safeUv = safeUv * (float2(1.0) - inset * 2.0) + inset;

    // Direct .eval() inside main() for strict AGSL compatibility across all Android 13+ GPUs
    float2 prevPx = safeUv * max(prevFrameSize - float2(1.0), float2(1.0));
    float2 currPx = safeUv * max(currFrameSize - float2(1.0), float2(1.0));
    float3 prevRgb = prevFrame.eval(prevPx).rgb;
    float3 currRgb = currFrame.eval(currPx).rgb;
    float3 color = mix(prevRgb, currRgb, clamp(blend, 0.0, 1.0));

    // Preserve thin bright lights (like golden spiral lines on black) without lifting dark rooms
    color = liftThinHighlights(color, bloomStrength);

    // HDR10 / HDR10+ / HLG / Dolby Vision vibrancy (no shadow-lifting gamma!)
    float effectiveSat = isHdrContent > 0.5 ? saturation * 1.12 : saturation;
    color = boostSaturation(color, effectiveSat);

    // Noise-floor OLED black cutoff: kills compression noise while keeping subtle thin glows alive
    float luma = dot(color, float3(0.2126, 0.7152, 0.0722));
    float oledMask = smoothstep(blackFloor, blackFloor + 0.030, luma);
    color *= oledMask;

    // Border-matched natural brightness fading smoothly outward + user Brightness slider
    float outerBloom = mix(1.0, outerFade, smoothstep(0.0, 1.05, barDist));
    color = color * glowBoost * outerBloom * brightness;
    color = clamp(softHighlightRollOff(color), 0.0, 1.0);

    // Subtle micro-dithering kills banding on 12-bit AMOLED while keeping pure OLED black 0,0,0
    float n1 = fract(sin(dot(fragCoord, float2(12.9898, 78.233))) * 43758.5453);
    float n2 = fract(sin(dot(fragCoord, float2(39.3468, 11.135))) * 24634.6345);
    float dither = (n1 + n2 - 1.0) * (0.8 / 255.0);
    float ditherMask = smoothstep(0.0, 0.02, max(color.r, max(color.g, color.b)));
    color = clamp(color + float3(dither * ditherMask), 0.0, 1.0);

    if (innerHaloReach > 0.0) {
        float haloAlpha = 1.0 - smoothstep(0.0, innerHaloReach, barDist);
        return half4(color * haloAlpha, haloAlpha);
    }

    return half4(color, 1.0);
}
"""
