package one.only.player.core.ui.designsystem

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import android.graphics.Color as AndroidColor

val DefaultCrystalGlassTint = Color(0xFF1A1D24)
val DefaultCrystalGlassAccent = Color(0xFF8BE9FF)

/** Live video-tinted glass color supplied by the player screen (defaults to dark neutral glass elsewhere). */
val LocalCrystalGlassTint = compositionLocalOf { DefaultCrystalGlassTint }

/** Luminous accent matching the current video palette (used for the active crystal-glass seekbar fill). */
val LocalCrystalGlassAccent = compositionLocalOf { DefaultCrystalGlassAccent }

/** User-adjustable glass clarity: 0.0 = frosted / richly tinted, 1.0 = ultra-clear crystal glass. */
val LocalCrystalGlassClarity = compositionLocalOf { 0.55f }

/**
 * Shared crystal-clear raised glass surface matching the Continue Watching button and adaptive
 * video-tinted frosted controls: translucent video-tinted body, soft top-down specular sheen,
 * crisp vertical white glass rim, and subtle drop shadow.
 */
fun Modifier.crystalGlass(
    shape: Shape,
    tintColor: Color = Color.Black,
    tintAlpha: Float = 0.36f,
    highlightAlpha: Float = 0.22f,
    rimTopAlpha: Float = 0.66f,
    rimBottomAlpha: Float = 0.18f,
    borderWidth: Dp = 1.dp,
    elevation: Dp = 8.dp,
    clarity: Float = 0.55f,
): Modifier {
    val frostFactor = 1f - clarity.coerceIn(0f, 1f)
    val tintScale = 0.14f + frostFactor * 1.45f
    val highlightScale = 0.45f + frostFactor * 0.90f
    val scaledTint = (tintAlpha * tintScale).coerceIn(0.04f, 0.88f)
    val scaledHighlight = (highlightAlpha * highlightScale).coerceIn(0.06f, 0.48f)
    val topSheen = lerp(Color.White, tintColor, 0.22f).copy(alpha = scaledHighlight)
    val midGlass = tintColor.copy(alpha = (scaledTint * 0.78f).coerceIn(0.03f, 0.84f))
    val bottomGlass = lerp(tintColor, Color.Black, 0.25f).copy(alpha = scaledTint)
    return this
        .shadow(elevation = elevation, shape = shape, clip = false)
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(topSheen, midGlass, bottomGlass),
            ),
        )
        .border(
            width = borderWidth,
            brush = Brush.verticalGradient(
                colors = listOf(
                    Color.White.copy(alpha = rimTopAlpha),
                    Color.White.copy(alpha = rimBottomAlpha),
                ),
            ),
            shape = shape,
        )
}

/**
 * Samples a tiny 8x6 grid across a video frame (<0.05 ms) and computes a rich, readable
 * (glassTint, glassAccent) pair so buttons and the seekbar subtly absorb the video's colors.
 */
fun extractAdaptiveGlassPalette(bitmap: Bitmap): Pair<Color, Color> {
    if (bitmap.isRecycled || bitmap.width <= 0 || bitmap.height <= 0) {
        return DefaultCrystalGlassTint to DefaultCrystalGlassAccent
    }
    val w = bitmap.width
    val h = bitmap.height
    var sumR = 0.0
    var sumG = 0.0
    var sumB = 0.0
    var count = 0
    val cols = 8
    val rows = 6
    for (ry in 0 until rows) {
        val y = ((ry + 0.5f) / rows * h).toInt().coerceIn(0, h - 1)
        for (rx in 0 until cols) {
            val x = ((rx + 0.5f) / cols * w).toInt().coerceIn(0, w - 1)
            val px = runCatching { bitmap.getPixel(x, y) }.getOrNull() ?: continue
            sumR += AndroidColor.red(px)
            sumG += AndroidColor.green(px)
            sumB += AndroidColor.blue(px)
            count++
        }
    }
    if (count == 0) return DefaultCrystalGlassTint to DefaultCrystalGlassAccent

    val avgR = (sumR / count).toInt().coerceIn(0, 255)
    val avgG = (sumG / count).toInt().coerceIn(0, 255)
    val avgB = (sumB / count).toInt().coerceIn(0, 255)

    val hsv = FloatArray(3)
    AndroidColor.RGBToHSV(avgR, avgG, avgB, hsv)
    val rawSat = hsv[1]
    val rawVal = hsv[2]

    // Keep very dark/monochrome frames tasteful slate glass rather than harsh black or neon noise
    val tintHsv = floatArrayOf(
        hsv[0],
        if (rawSat < 0.08f) rawSat * 0.6f else (rawSat * 1.15f).coerceIn(0.18f, 0.58f),
        rawVal.coerceIn(0.24f, 0.44f),
    )
    val accentHsv = floatArrayOf(
        hsv[0],
        if (rawSat < 0.08f) 0.12f else (rawSat * 1.05f).coerceIn(0.32f, 0.72f),
        0.96f,
    )
    return Color(AndroidColor.HSVToColor(tintHsv)) to Color(AndroidColor.HSVToColor(accentHsv))
}
