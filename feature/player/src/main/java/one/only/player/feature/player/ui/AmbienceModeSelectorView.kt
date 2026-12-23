package one.only.player.feature.player.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import one.only.player.core.model.AmbienceModeStyle
import one.only.player.core.ui.R
import one.only.player.feature.player.ui.panel.PanelOptionList
import one.only.player.feature.player.ui.panel.PanelOptionRow

@Composable
internal fun AmbienceModeSelectorContent(
    isEnabled: Boolean,
    selectedStyle: AmbienceModeStyle,
    onSelectOff: () -> Unit,
    onSelectStyle: (AmbienceModeStyle) -> Unit,
    onDismiss: () -> Unit,
) {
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
    }
}
