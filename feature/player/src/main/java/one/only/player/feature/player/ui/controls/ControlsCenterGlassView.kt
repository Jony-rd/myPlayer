package one.only.player.feature.player.ui.controls

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import one.only.player.core.ui.R
import one.only.player.core.ui.designsystem.AppIcons
import one.only.player.core.ui.designsystem.LocalCrystalGlassClarity
import one.only.player.core.ui.designsystem.LocalCrystalGlassTint
import one.only.player.core.ui.designsystem.crystalGlass
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText

/**
 * Centered 5-button crystal-glass transport cluster matching modern frosted players:
 * Previous  |  -10s  |  Play / Pause  |  +10s  |  Next
 * Every circle softly absorbs the live video color from LocalCrystalGlassTint.
 */
@Composable
internal fun ControlsCenterGlassView(
    isPlaying: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPreviousClick: () -> Unit,
    onRewind10Click: () -> Unit,
    onPlayPauseClick: () -> Unit,
    onForward10Click: () -> Unit,
    onNextClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val glassTint = LocalCrystalGlassTint.current
    val glassClarity = LocalCrystalGlassClarity.current

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .crystalGlass(
                    shape = CircleShape,
                    tintColor = glassTint,
                clarity = glassClarity,
                    tintAlpha = if (hasPrevious) 0.44f else 0.24f,
                    highlightAlpha = if (hasPrevious) 0.24f else 0.10f,
                    rimTopAlpha = if (hasPrevious) 0.68f else 0.30f,
                    rimBottomAlpha = 0.18f,
                    elevation = 6.dp,
                )
                .clickable(enabled = hasPrevious, onClick = onPreviousClick)
                .testTag("btn_previous_center"),
            contentAlignment = Alignment.Center,
        ) {
            MiuixIcon(
                modifier = Modifier.size(22.dp),
                imageVector = AppIcons.SkipPrevious,
                contentDescription = stringResource(R.string.player_controls_previous),
                tint = if (hasPrevious) Color.White else Color.White.copy(alpha = 0.38f),
            )
        }

        SeekTenGlassButton(
            isForward = false,
            glassTint = glassTint,
            glassClarity = glassClarity,
            label = stringResource(R.string.player_seek_back_10),
            onClick = onRewind10Click,
            modifier = Modifier.testTag("btn_rewind_10_center"),
        )

        Box(
            modifier = Modifier
                .size(64.dp)
                .crystalGlass(
                    shape = CircleShape,
                    tintColor = glassTint,
                    clarity = glassClarity,
                    tintAlpha = 0.50f,
                    highlightAlpha = 0.30f,
                    rimTopAlpha = 0.80f,
                    rimBottomAlpha = 0.24f,
                    borderWidth = 1.25.dp,
                    elevation = 10.dp,
                )
                .clickable(onClick = onPlayPauseClick)
                .testTag("btn_play_pause_center"),
            contentAlignment = Alignment.Center,
        ) {
            Crossfade(
                targetState = isPlaying,
                animationSpec = tween(durationMillis = 120),
                label = "center_play_pause_icon",
            ) { playing ->
                MiuixIcon(
                    modifier = Modifier.size(32.dp),
                    imageVector = if (playing) AppIcons.Pause else AppIcons.Play,
                    contentDescription = stringResource(R.string.player_controls_play_pause),
                    tint = Color.White,
                )
            }
        }

        SeekTenGlassButton(
            isForward = true,
            glassTint = glassTint,
            glassClarity = glassClarity,
            label = stringResource(R.string.player_seek_forward_10),
            onClick = onForward10Click,
            modifier = Modifier.testTag("btn_forward_10_center"),
        )

        Box(
            modifier = Modifier
                .size(44.dp)
                .crystalGlass(
                    shape = CircleShape,
                    tintColor = glassTint,
                    clarity = glassClarity,
                    tintAlpha = if (hasNext) 0.44f else 0.24f,
                    highlightAlpha = if (hasNext) 0.24f else 0.10f,
                    rimTopAlpha = if (hasNext) 0.68f else 0.30f,
                    rimBottomAlpha = 0.18f,
                    elevation = 6.dp,
                )
                .clickable(enabled = hasNext, onClick = onNextClick)
                .testTag("btn_next_center"),
            contentAlignment = Alignment.Center,
        ) {
            MiuixIcon(
                modifier = Modifier.size(22.dp),
                imageVector = AppIcons.SkipNext,
                contentDescription = stringResource(R.string.player_controls_next),
                tint = if (hasNext) Color.White else Color.White.copy(alpha = 0.38f),
            )
        }
    }
}

@Composable
private fun SeekTenGlassButton(
    isForward: Boolean,
    glassTint: Color,
    glassClarity: Float,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .size(46.dp)
            .crystalGlass(
                shape = CircleShape,
                tintColor = glassTint,
                clarity = glassClarity,
                tintAlpha = 0.44f,
                highlightAlpha = 0.24f,
                rimTopAlpha = 0.68f,
                rimBottomAlpha = 0.18f,
                elevation = 6.dp,
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(26.dp)) {
            val strokePx = 1.8.dp.toPx()
            val radius = (minOf(size.width, size.height) - strokePx * 2f - 4.dp.toPx()) / 2f
            val cx = size.width / 2f
            val cy = size.height / 2f + 1.dp.toPx()
            val topLeft = Offset(cx - radius, cy - radius)
            val arcSize = Size(radius * 2f, radius * 2f)

            val startDeg = if (isForward) -52f else -128f
            val sweepDeg = if (isForward) 292f else -292f
            drawArc(
                color = Color.White,
                startAngle = startDeg,
                sweepAngle = sweepDeg,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )

            // Arrowhead placed mathematically at the upper arc endpoint pointing toward the top gap
            val tipRad = (startDeg * PI / 180.0).toFloat()
            val tipX = cx + radius * cos(tipRad)
            val tipY = cy + radius * sin(tipRad)
            // Tangent direction pointing backward into the gap along the arc
            val dir = if (isForward) -1f else 1f
            val tanX = -sin(tipRad) * dir
            val tanY = cos(tipRad) * dir
            val arrowLen = 4.2.dp.toPx()
            val wingSpread = 2.8.dp.toPx()
            // Normal pointing outward from center
            val nX = cos(tipRad)
            val nY = sin(tipRad)
            val head = Path().apply {
                moveTo(tipX + tanX * arrowLen + nX * wingSpread, tipY + tanY * arrowLen + nY * wingSpread)
                lineTo(tipX, tipY)
                lineTo(tipX + tanX * arrowLen - nX * wingSpread, tipY + tanY * arrowLen - nY * wingSpread)
            }
            drawPath(
                path = head,
                color = Color.White,
                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
        }
        MiuixText(
            text = "10",
            color = Color.White,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}
