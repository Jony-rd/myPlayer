package one.only.player.core.ui.designsystem

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

private fun buildVideoPositionIcon(name: String, innerRectPath: String): ImageVector = ImageVector.Builder(
    name = name,
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
    autoMirror = false,
).apply {
    addPath(
        pathData = PathParser().parsePathString(
            "M4,5 L20,5 Q21,5 21,6 L21,18 Q21,19 20,19 L4,19 Q3,19 3,18 L3,6 Q3,5 4,5 Z",
        ).toNodes(),
        pathFillType = PathFillType.NonZero,
        fill = null,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
    addPath(
        pathData = PathParser().parsePathString(innerRectPath).toNodes(),
        pathFillType = PathFillType.NonZero,
        fill = SolidColor(Color.Black),
        stroke = null,
    )
}.build()

internal val VideoPositionLeftIcon: ImageVector by lazy {
    buildVideoPositionIcon(
        name = "AppIcons.VideoPositionLeft",
        innerRectPath = "M5.5,8 L11.5,8 Q12.5,8 12.5,9 L12.5,15 Q12.5,16 11.5,16 L5.5,16 Q4.5,16 4.5,15 L4.5,9 Q4.5,8 5.5,8 Z",
    )
}

internal val VideoPositionCenterIcon: ImageVector by lazy {
    buildVideoPositionIcon(
        name = "AppIcons.VideoPositionCenter",
        innerRectPath = "M9,8 L15,8 Q16,8 16,9 L16,15 Q16,16 15,16 L9,16 Q8,16 8,15 L8,9 Q8,8 9,8 Z",
    )
}

internal val VideoPositionRightIcon: ImageVector by lazy {
    buildVideoPositionIcon(
        name = "AppIcons.VideoPositionRight",
        innerRectPath = "M12.5,8 L18.5,8 Q19.5,8 19.5,9 L19.5,15 Q19.5,16 18.5,16 L12.5,16 Q11.5,16 11.5,15 L11.5,9 Q11.5,8 12.5,8 Z",
    )
}
