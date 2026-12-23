package one.only.player.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class VideoHorizontalPosition {
    CENTER,
    LEFT,
    RIGHT,
}

fun VideoHorizontalPosition.next(): VideoHorizontalPosition = when (this) {
    VideoHorizontalPosition.CENTER -> VideoHorizontalPosition.LEFT
    VideoHorizontalPosition.LEFT -> VideoHorizontalPosition.RIGHT
    VideoHorizontalPosition.RIGHT -> VideoHorizontalPosition.CENTER
}
