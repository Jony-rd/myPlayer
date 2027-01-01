package one.only.player.feature.player.ui.controls

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import one.only.player.core.model.PlayerControl
import one.only.player.core.ui.R
import one.only.player.core.ui.designsystem.AppIcons
import one.only.player.core.ui.designsystem.LocalCrystalGlassAccent
import one.only.player.core.ui.designsystem.LocalCrystalGlassClarity
import one.only.player.core.ui.designsystem.LocalCrystalGlassTint
import one.only.player.core.ui.designsystem.crystalGlass
import one.only.player.feature.player.LocalControlsVisibilityState
import one.only.player.feature.player.extensions.formatted
import one.only.player.feature.player.extensions.noRippleClickable
import one.only.player.feature.player.state.MediaPresentationState
import one.only.player.feature.player.state.durationFormatted
import one.only.player.feature.player.ui.MenuRoute
import one.only.player.feature.player.ui.PlayerControlBinding
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun ControlsBottomModernView(
    modifier: Modifier = Modifier,
    mediaPresentationState: MediaPresentationState,
    pendingSeekPosition: Long?,
    previewBitmap: Bitmap? = null,
    onPreviewSeek: (Long) -> Unit = {},
    showSkipIntro: Boolean = false,
    skipIntroLabel: String? = null,
    onSkipIntroClick: (() -> Unit)? = null,
    bottomRightControls: List<PlayerControl>,
    bindings: Map<PlayerControl, PlayerControlBinding>,
    maxVisibleControls: Int,
    onOpenPanel: (MenuRoute) -> Unit,
    onSeek: (Long) -> Unit,
    onSeekEnd: () -> Unit,
) {
    val systemBarsPadding = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    val controlsVisibilityState = LocalControlsVisibilityState.current
    val glassTint = LocalCrystalGlassTint.current
    val glassAccent = LocalCrystalGlassAccent.current
    val glassClarity = LocalCrystalGlassClarity.current
    val displayedPosition = pendingSeekPosition ?: mediaPresentationState.position
    val displayedPendingPosition = (mediaPresentationState.duration - displayedPosition).coerceAtLeast(0L)
    var isScrubbingSeekbar by remember { mutableStateOf(false) }
    var scrubPositionMs by remember { mutableStateOf(displayedPosition) }
    var shouldShowPendingPosition by rememberSaveable { mutableStateOf(false) }
    val positionText = when (shouldShowPendingPosition) {
        true -> "-${displayedPendingPosition.milliseconds.formatted()}"
        false -> displayedPosition.milliseconds.formatted()
    }

    Column(
        modifier = modifier
            .padding(systemBarsPadding)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        // Floating Seek Preview Popup (slides smoothly above the seekbar while dragging)
        AnimatedVisibility(
            visible = isScrubbingSeekbar && mediaPresentationState.duration > 0L,
            enter = fadeIn(tween(110)),
            exit = fadeOut(tween(140)),
        ) {
            SeekPreviewPopup(
                previewPositionMs = scrubPositionMs,
                currentPositionMs = mediaPresentationState.position,
                durationMs = mediaPresentationState.duration,
                bitmap = previewBitmap,
                glassTint = glassTint,
                glassClarity = glassClarity,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp),
            )
        }

        // Frosted time pill (left) + smart Skip Intro pill (right), sitting directly above the glass seekbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier
                    .crystalGlass(
                        shape = CircleShape,
                        tintColor = glassTint,
                    clarity = glassClarity,
                        tintAlpha = 0.44f,
                        highlightAlpha = 0.22f,
                        rimTopAlpha = 0.65f,
                        rimBottomAlpha = 0.18f,
                        elevation = 6.dp,
                    )
                    .noRippleClickable {
                        shouldShowPendingPosition = !shouldShowPendingPosition
                    }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                MiuixText(
                    text = positionText,
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    maxLines = 1,
                )
                MiuixText(
                    text = "/",
                    style = MiuixTheme.textStyles.footnote1,
                    color = Color.White.copy(alpha = 0.50f),
                    maxLines = 1,
                )
                MiuixText(
                    text = mediaPresentationState.durationFormatted,
                    style = MiuixTheme.textStyles.footnote1,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                )
            }

            AnimatedVisibility(
                visible = showSkipIntro && onSkipIntroClick != null && !isScrubbingSeekbar,
                enter = fadeIn(tween(140)),
                exit = fadeOut(tween(140)),
            ) {
                Row(
                    modifier = Modifier
                        .crystalGlass(
                            shape = CircleShape,
                            tintColor = glassTint,
                    clarity = glassClarity,
                            tintAlpha = 0.48f,
                            highlightAlpha = 0.28f,
                            rimTopAlpha = 0.76f,
                            rimBottomAlpha = 0.22f,
                            elevation = 8.dp,
                        )
                        .clickable {
                            controlsVisibilityState?.showControls()
                            onSkipIntroClick?.invoke()
                        }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .testTag("btn_skip_intro"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    MiuixText(
                        text = skipIntroLabel ?: stringResource(R.string.skip_intro),
                        style = MiuixTheme.textStyles.footnote1,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                    )
                    MiuixIcon(
                        imageVector = AppIcons.SkipNext,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        // Sleek crystal-glass seekbar with live video-tinted glowing progress fill & glossy thumb
        ModernGlassSeekbar(
            modifier = Modifier.padding(
                playerProgressHorizontalPadding(
                    containerHorizontalPadding = 10.dp,
                    trackEdgeInset = 9.dp,
                ),
            ),
            position = (if (isScrubbingSeekbar) scrubPositionMs else displayedPosition).toFloat(),
            duration = mediaPresentationState.duration.toFloat(),
            glassTint = glassTint,
            glassAccent = glassAccent,
            glassClarity = glassClarity,
            isScrubbing = isScrubbingSeekbar,
            onSeek = { newPos ->
                val posMs = newPos.toLong().coerceIn(0L, mediaPresentationState.duration.coerceAtLeast(0L))
                isScrubbingSeekbar = true
                scrubPositionMs = posMs
                controlsVisibilityState?.showControls()
                onPreviewSeek(posMs)
                onSeek(posMs)
            },
            onSeekFinished = {
                isScrubbingSeekbar = false
                onSeekEnd()
            },
        )

        // Bottom row: clean corner crystal-glass controls on the right
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.End,
        ) {
            Spacer(modifier = Modifier.weight(1f))
            PlayerCornerControls(
                controls = bottomRightControls,
                bindings = bindings,
                maxVisibleControls = maxVisibleControls,
                onOpenPanel = onOpenPanel,
            )
        }
    }
}

@Composable
private fun SeekPreviewPopup(
    previewPositionMs: Long,
    currentPositionMs: Long,
    durationMs: Long,
    bitmap: Bitmap?,
    glassTint: Color,
    glassClarity: Float,
    modifier: Modifier = Modifier,
) {
    val cardWidth = if (bitmap != null && !bitmap.isRecycled) 158.dp else 106.dp
    val cardShape = RoundedCornerShape(14.dp)
    val fraction = if (durationMs > 0L) {
        (previewPositionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val deltaMs = previewPositionMs - currentPositionMs
    val deltaText = when {
        abs(deltaMs) < 1_000L -> null
        deltaMs > 0L -> "+${deltaMs.milliseconds.formatted()}"
        else -> "-${abs(deltaMs).milliseconds.formatted()}"
    }

    BoxWithConstraints(modifier = modifier) {
        val density = LocalDensity.current
        val maxWidthPx = with(density) { maxWidth.toPx() }
        val cardWidthPx = with(density) { cardWidth.toPx() }
        val maxOffsetPx = (maxWidthPx - cardWidthPx).coerceAtLeast(0f)
        val targetOffsetPx = (maxWidthPx * fraction - cardWidthPx * 0.5f)
            .coerceIn(0f, maxOffsetPx)

        Column(
            modifier = Modifier
                .width(cardWidth)
                .offset { IntOffset(x = targetOffsetPx.roundToInt(), y = 0) }
                .crystalGlass(
                    shape = cardShape,
                    tintColor = glassTint,
                    clarity = glassClarity,
                    tintAlpha = 0.56f,
                    highlightAlpha = 0.24f,
                    rimTopAlpha = 0.74f,
                    rimBottomAlpha = 0.24f,
                    borderWidth = 1.25.dp,
                    elevation = 12.dp,
                )
                .padding(4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (bitmap != null && !bitmap.isRecycled) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(86.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.Black),
                ) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
            ) {
                MiuixText(
                    text = previewPositionMs.milliseconds.formatted(),
                    style = MiuixTheme.textStyles.footnote1,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                )
                if (deltaText != null) {
                    MiuixText(
                        text = deltaText,
                        style = MiuixTheme.textStyles.footnote2,
                        color = Color.White.copy(alpha = 0.72f),
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ModernGlassSeekbar(
    modifier: Modifier = Modifier,
    position: Float,
    duration: Float,
    glassTint: Color,
    glassAccent: Color,
    glassClarity: Float,
    isScrubbing: Boolean,
    onSeek: (Float) -> Unit,
    onSeekFinished: () -> Unit,
) {
    val valueRange = 0f..duration.coerceAtLeast(0f)
    val sliderState = remember(valueRange) { SliderState(trackRange = valueRange) }
    sliderState.value = position.coerceIn(valueRange)
    val progressFraction = if (duration > 0f) (sliderState.value / duration).coerceIn(0f, 1f) else 0f
    val trackHeight = if (isScrubbing) 9.dp else 7.dp
    val thumbSize = if (isScrubbing) 20.dp else 16.dp
    val activeStart = lerp(glassAccent, Color.White, 0.25f)
    val activeEnd = lerp(glassAccent, Color.White, 0.55f)

    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Slider(
            state = sliderState,
            modifier = modifier
                .fillMaxWidth()
                .testTag("seekbar_modern"),
            onValueChange = onSeek,
            onValueChangeFinished = onSeekFinished,
            thumb = {
                Box(
                    modifier = Modifier
                        .size(thumbSize)
                        .shadow(elevation = 6.dp, shape = CircleShape, clip = false)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White,
                                    lerp(glassAccent, Color.White, 0.65f),
                                ),
                            ),
                        )
                        .border(
                            width = 1.5.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White,
                                    Color.White.copy(alpha = 0.55f),
                                ),
                            ),
                            shape = CircleShape,
                        ),
                )
            },
            track = {
                // Frosted crystal-glass capsule track with video-tinted fill & crisp specular rim
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(trackHeight)
                        .clip(CircleShape)
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = (0.10f + (1f - glassClarity.coerceIn(0f, 1f)) * 0.28f)),
                                    glassTint.copy(alpha = (0.08f + (1f - glassClarity.coerceIn(0f, 1f)) * 0.56f)),
                                    Color.Black.copy(alpha = (0.08f + (1f - glassClarity.coerceIn(0f, 1f)) * 0.46f)),
                                ),
                            ),
                        )
                        .border(
                            width = 0.75.dp,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.56f),
                                    Color.White.copy(alpha = 0.16f),
                                ),
                            ),
                            shape = CircleShape,
                        ),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    if (progressFraction > 0.001f) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(progressFraction)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(
                                    brush = Brush.horizontalGradient(
                                        colors = listOf(
                                            activeStart.copy(alpha = 0.90f),
                                            activeEnd,
                                        ),
                                    ),
                                ),
                        )
                    }
                }
            },
        )
    }
}
