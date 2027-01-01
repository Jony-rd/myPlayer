package one.only.player.feature.player.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import one.only.player.core.model.AmbienceModeStyle
import one.only.player.core.model.PlayerPreferences
import one.only.player.core.ui.R
import one.only.player.feature.player.ui.panel.PanelOptionList
import one.only.player.feature.player.ui.panel.PanelOptionRow
import one.only.player.feature.player.ui.panel.PanelSlider
import one.only.player.feature.player.ui.panel.rememberPlayerPanelTokens
import top.yukonga.miuix.kmp.basic.Icon as MiuixIcon
import top.yukonga.miuix.kmp.basic.Text as MiuixText
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun AmbienceModeSelectorContent(
    isEnabled: Boolean,
    selectedStyle: AmbienceModeStyle,
    brightness: Float,
    glassClarity: Float,
    onSelectOff: () -> Unit,
    onSelectStyle: (AmbienceModeStyle) -> Unit,
    onBrightnessChange: (Float) -> Unit,
    onResetBrightness: () -> Unit,
    onGlassClarityChange: (Float) -> Unit,
    onResetGlassClarity: () -> Unit,
    onDismiss: () -> Unit,
) {
    val tokens = rememberPlayerPanelTokens()
    val hapticFeedback = LocalHapticFeedback.current
    val safeBrightness = brightness.coerceIn(
        PlayerPreferences.MIN_AMBIENCE_MODE_BRIGHTNESS,
        PlayerPreferences.MAX_AMBIENCE_MODE_BRIGHTNESS,
    )
    val brightnessPercent = (safeBrightness * 100f).roundToInt()
    val safeClarity = glassClarity.coerceIn(
        PlayerPreferences.MIN_CRYSTAL_GLASS_CLARITY,
        PlayerPreferences.MAX_CRYSTAL_GLASS_CLARITY,
    )
    val clarityPercent = (safeClarity * 100f).roundToInt()

    PanelOptionList(
        modifier = Modifier
            .testTag("panel_ambience_mode")
            .verticalScroll(rememberScrollState())
            .padding(bottom = 24.dp)
            .padding(horizontal = 16.dp)
            .selectableGroup(),
    ) {
        PanelOptionRow(
            isSelected = !isEnabled,
            text = stringResource(R.string.off),
            testTag = "btn_ambience_mode_off",
            onClick = {
                onSelectOff()
                onDismiss()
            },
        )
        AmbienceModeStyle.entries.forEach { style ->
            val (labelRes, testTag) = when (style) {
                AmbienceModeStyle.INSTANT_VIVID -> R.string.ambience_style_instant_vivid to "btn_ambience_mode_vivid"
                AmbienceModeStyle.INSTANT_BALANCED -> R.string.ambience_style_instant_balanced to "btn_ambience_mode_balanced"
                AmbienceModeStyle.SMOOTH_CINEMA -> R.string.ambience_style_smooth_cinema to "btn_ambience_mode_cinema"
            }
            PanelOptionRow(
                isSelected = isEnabled && selectedStyle == style,
                text = stringResource(labelRes),
                testTag = testTag,
                onClick = {
                    onSelectStyle(style)
                    onDismiss()
                },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, start = 4.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiuixText(
                    text = stringResource(R.string.ambience_brightness),
                    style = MiuixTheme.textStyles.body2,
                    color = tokens.contentColor,
                )
                MiuixText(
                    text = "$brightnessPercent%",
                    style = MiuixTheme.textStyles.body2,
                    color = tokens.secondaryContentColor,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PanelSlider(
                    value = safeBrightness,
                    valueRange = PlayerPreferences.MIN_AMBIENCE_MODE_BRIGHTNESS..PlayerPreferences.MAX_AMBIENCE_MODE_BRIGHTNESS,
                    onValueChange = { rawValue ->
                        val snapped = ((rawValue * 20f).roundToInt() / 20f).coerceIn(
                            PlayerPreferences.MIN_AMBIENCE_MODE_BRIGHTNESS,
                            PlayerPreferences.MAX_AMBIENCE_MODE_BRIGHTNESS,
                        )
                        if (snapped != safeBrightness) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onBrightnessChange(snapped)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slider_ambience_brightness"),
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(tokens.itemColor)
                        .clickable(onClick = onResetBrightness)
                        .testTag("btn_ambience_brightness_reset"),
                    contentAlignment = Alignment.Center,
                ) {
                    MiuixIcon(
                        painter = painterResource(R.drawable.ic_reset),
                        contentDescription = stringResource(R.string.ambience_brightness_reset),
                        tint = tokens.contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, start = 4.dp, end = 4.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                MiuixText(
                    text = stringResource(R.string.glass_clarity),
                    style = MiuixTheme.textStyles.body2,
                    color = tokens.contentColor,
                )
                MiuixText(
                    text = "$clarityPercent%",
                    style = MiuixTheme.textStyles.body2,
                    color = tokens.secondaryContentColor,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                PanelSlider(
                    value = safeClarity,
                    valueRange = PlayerPreferences.MIN_CRYSTAL_GLASS_CLARITY..PlayerPreferences.MAX_CRYSTAL_GLASS_CLARITY,
                    onValueChange = { rawValue ->
                        val snapped = ((rawValue * 20f).roundToInt() / 20f).coerceIn(
                            PlayerPreferences.MIN_CRYSTAL_GLASS_CLARITY,
                            PlayerPreferences.MAX_CRYSTAL_GLASS_CLARITY,
                        )
                        if (snapped != safeClarity) {
                            hapticFeedback.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onGlassClarityChange(snapped)
                        }
                    },
                    modifier = Modifier
                        .weight(1f)
                        .testTag("slider_glass_clarity"),
                )
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(tokens.itemColor)
                        .clickable(onClick = onResetGlassClarity)
                        .testTag("btn_glass_clarity_reset"),
                    contentAlignment = Alignment.Center,
                ) {
                    MiuixIcon(
                        painter = painterResource(R.drawable.ic_reset),
                        contentDescription = stringResource(R.string.glass_clarity_reset),
                        tint = tokens.contentColor,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}
