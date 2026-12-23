package one.only.player.feature.player.extensions

import androidx.compose.ui.graphics.vector.ImageVector
import one.only.player.core.model.VideoHorizontalPosition
import one.only.player.core.ui.R
import one.only.player.core.ui.designsystem.AppIcons

fun VideoHorizontalPosition.nameRes(): Int = when (this) {
    VideoHorizontalPosition.LEFT -> R.string.video_position_left
    VideoHorizontalPosition.CENTER -> R.string.video_position_center
    VideoHorizontalPosition.RIGHT -> R.string.video_position_right
}

fun VideoHorizontalPosition.icon(): ImageVector = when (this) {
    VideoHorizontalPosition.LEFT -> AppIcons.VideoPositionLeft
    VideoHorizontalPosition.CENTER -> AppIcons.VideoPositionCenter
    VideoHorizontalPosition.RIGHT -> AppIcons.VideoPositionRight
}
