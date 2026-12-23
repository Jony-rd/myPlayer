package one.only.player.feature.player.state

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Constraints
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.listen
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import one.only.player.core.common.Logger
import one.only.player.core.model.VideoContentScale
import one.only.player.core.model.VideoHorizontalPosition
import one.only.player.core.model.next
import one.only.player.feature.player.extensions.copy
import one.only.player.feature.player.extensions.next
import one.only.player.feature.player.extensions.videoZoom

@UnstableApi
@Composable
fun rememberVideoZoomAndContentScaleState(
    player: Player,
    initialContentScale: VideoContentScale,
    initialHorizontalPosition: VideoHorizontalPosition = VideoHorizontalPosition.CENTER,
    isZoomGestureEnabled: Boolean,
    isPanGestureEnabled: Boolean,
    onEvent: (VideoZoomEvent) -> Unit = {},
): VideoZoomAndContentScaleState {
    val coroutineScope = rememberCoroutineScope()
    val videoZoomAndContentScaleState = remember {
        VideoZoomAndContentScaleState(
            player = player,
            initialContentScale = initialContentScale,
            initialHorizontalPosition = initialHorizontalPosition,
            isZoomGestureEnabled = isZoomGestureEnabled,
            isPanGestureEnabled = isPanGestureEnabled,
            onEvent = onEvent,
            coroutineScope = coroutineScope,
        )
    }
    LaunchedEffect(player) { videoZoomAndContentScaleState.observe() }
    LaunchedEffect(initialContentScale) {
        videoZoomAndContentScaleState.updateContentScaleFromPreferences(initialContentScale)
    }
    LaunchedEffect(initialHorizontalPosition) {
        videoZoomAndContentScaleState.updateHorizontalPositionFromPreferences(initialHorizontalPosition)
    }
    LaunchedEffect(isZoomGestureEnabled, isPanGestureEnabled) {
        videoZoomAndContentScaleState.updateGestureSettings(
            isZoomGestureEnabled = isZoomGestureEnabled,
            isPanGestureEnabled = isPanGestureEnabled,
        )
    }
    return videoZoomAndContentScaleState
}

@Stable
class VideoZoomAndContentScaleState(
    private val player: Player,
    initialContentScale: VideoContentScale,
    initialHorizontalPosition: VideoHorizontalPosition = VideoHorizontalPosition.CENTER,
    isZoomGestureEnabled: Boolean = true,
    isPanGestureEnabled: Boolean = true,
    private val onEvent: (VideoZoomEvent) -> Unit,
    private val coroutineScope: CoroutineScope,
) {
    companion object Companion {
        private const val TAG = "VideoZoomAndContentScaleState"
        private const val MIN_ZOOM = 0.25f
        private const val MAX_ZOOM = 4f
        private const val CONTENT_SCALE_INDICATOR_DURATION_MS = 1000L
    }

    var videoContentScale: VideoContentScale by mutableStateOf(initialContentScale)
        private set
    var horizontalPosition: VideoHorizontalPosition by mutableStateOf(initialHorizontalPosition)
        private set
    var zoom: Float by mutableFloatStateOf(1f)
        private set
    var offset: Offset by mutableStateOf(Offset.Zero)
        private set
    var isZooming: Boolean by mutableStateOf(false)
        private set
    var shouldShowContentScaleIndicator: Boolean by mutableStateOf(false)
        private set
    var shouldShowHorizontalPositionIndicator: Boolean by mutableStateOf(false)
        private set

    private var isZoomGestureEnabled: Boolean by mutableStateOf(isZoomGestureEnabled)
    private var isPanGestureEnabled: Boolean by mutableStateOf(isPanGestureEnabled)

    val canPanHorizontally: Boolean
        get() = canPanVideo() && maxPanX() > 0f
    val canPanVertically: Boolean
        get() = canPanVideo() && maxPanY() > 0f
    val canPanZoomedVideo: Boolean
        get() = canPanHorizontally || canPanVertically

    private var containerSize: Size by mutableStateOf(Size.Zero)
    private var baseContentSize: Size by mutableStateOf(Size.Zero)
    private var pendingHorizontalAlignmentReset: Boolean = true
    private var lastObservedMediaKey: String? = null
    private var showContentScaleJob: Job? = null
    private var showHorizontalPositionJob: Job? = null

    fun onVideoContentScaleChanged(newContentScale: VideoContentScale) {
        val previousContentScale = videoContentScale
        videoContentScale = newContentScale
        zoom = 1f
        resetOffsetToHorizontalPosition(resetY = true)
        Logger.info(
            TAG,
            "Video content scale changed from=$previousContentScale to=$newContentScale",
        )
        onEvent(VideoZoomEvent.ContentScaleChanged(videoContentScale))
        updateVideoScaleMetadataAndSendEvent()
        shouldShowContentScaleIndicator()
    }

    fun updateContentScaleFromPreferences(newContentScale: VideoContentScale) {
        if (videoContentScale == newContentScale) return
        videoContentScale = newContentScale
        zoom = 1f
        resetOffsetToHorizontalPosition(resetY = true)
        updateVideoScaleMetadataAndSendEvent()
    }

    fun onVideoHorizontalPositionChanged(newPosition: VideoHorizontalPosition) {
        horizontalPosition = newPosition
        resetOffsetToHorizontalPosition(resetY = false)
        Logger.info(
            TAG,
            "Video horizontal position changed to=$newPosition",
        )
        onEvent(VideoZoomEvent.HorizontalPositionChanged(horizontalPosition))
        showHorizontalPositionIndicator()
    }

    fun switchToNextVideoHorizontalPosition() {
        onVideoHorizontalPositionChanged(horizontalPosition.next())
    }

    fun updateHorizontalPositionFromPreferences(newPosition: VideoHorizontalPosition) {
        if (horizontalPosition == newPosition) return
        horizontalPosition = newPosition
        resetOffsetToHorizontalPosition(resetY = false)
    }

    fun updateGestureSettings(
        isZoomGestureEnabled: Boolean,
        isPanGestureEnabled: Boolean,
    ) {
        this.isZoomGestureEnabled = isZoomGestureEnabled
        this.isPanGestureEnabled = isPanGestureEnabled
        if (!canPanZoomedVideo) {
            offset = Offset(
                x = if (hasHorizontalSlack()) alignedOffsetX() else 0f,
                y = 0f,
            )
        }
    }

    fun updateVideoContentLayout(
        containerSize: Size,
        baseContentSize: Size,
    ) {
        this.containerSize = containerSize
        this.baseContentSize = baseContentSize
        offset = if (pendingHorizontalAlignmentReset || hasHorizontalSlack()) {
            pendingHorizontalAlignmentReset = false
            Offset(x = alignedOffsetX(), y = offset.y).coerceInPanBounds()
        } else {
            offset.coerceInPanBounds()
        }
    }

    /**
     * Horizontal translation for subtitles so they follow the shifted video and stay centered on it
     * when horizontal black bars are present, without drifting off-screen when zoomed in.
     */
    fun subtitleTranslationX(subtitleWidthPx: Float): Float {
        if (containerSize == Size.Zero) return 0f
        val maxSubtitleShift = ((containerSize.width - subtitleWidthPx) / 2f).coerceAtLeast(0f)
        return offset.x.coerceIn(-maxSubtitleShift, maxSubtitleShift)
    }

    private fun shouldShowContentScaleIndicator() {
        showContentScaleJob?.cancel()
        shouldShowHorizontalPositionIndicator = false
        showHorizontalPositionJob?.cancel()
        shouldShowContentScaleIndicator = true
        showContentScaleJob = coroutineScope.launch {
            delay(CONTENT_SCALE_INDICATOR_DURATION_MS)
            shouldShowContentScaleIndicator = false
            showContentScaleJob = null
        }
    }

    private fun showHorizontalPositionIndicator() {
        showHorizontalPositionJob?.cancel()
        shouldShowContentScaleIndicator = false
        showContentScaleJob?.cancel()
        shouldShowHorizontalPositionIndicator = true
        showHorizontalPositionJob = coroutineScope.launch {
            delay(CONTENT_SCALE_INDICATOR_DURATION_MS)
            shouldShowHorizontalPositionIndicator = false
            showHorizontalPositionJob = null
        }
    }

    fun switchToNextVideoContentScale() {
        onVideoContentScaleChanged(videoContentScale.next())
    }

    fun onZoomPanGesture(constraints: Constraints, panChange: Offset, zoomChange: Float) {
        if (player.duration == C.TIME_UNSET) return
        if (!isZoomGestureEnabled) return
        if (containerSize == Size.Zero) {
            updateVideoContentLayout(
                containerSize = Size(
                    width = constraints.maxWidth.toFloat().coerceAtLeast(1f),
                    height = constraints.maxHeight.toFloat().coerceAtLeast(1f),
                ),
                baseContentSize = Size(
                    width = constraints.maxWidth.toFloat().coerceAtLeast(1f),
                    height = constraints.maxHeight.toFloat().coerceAtLeast(1f),
                ),
            )
        }
        isZooming = true
        zoom = (zoom * zoomChange).coerceIn(MIN_ZOOM, MAX_ZOOM)
        offset = if (isPanGestureEnabled) {
            (offset + panChange).coerceInPanBounds()
        } else {
            Offset(
                x = if (hasHorizontalSlack()) alignedOffsetX() else 0f,
                y = 0f,
            )
        }
    }

    fun onPanGesture(panChange: Offset) {
        if (player.duration == C.TIME_UNSET) return
        if (!canPanZoomedVideo) return
        isZooming = true
        offset = (offset + panChange).coerceInPanBounds()
    }

    fun onZoomPanGestureEnd() {
        isZooming = false
        offset = offset.coerceInPanBounds()
        updateVideoScaleMetadataAndSendEvent()
    }

    suspend fun observe() {
        val initialItem = player.currentMediaItem
        lastObservedMediaKey = initialItem?.playbackKey()
        zoom = initialItem?.mediaMetadata?.videoZoom ?: 1f
        resetOffsetToHorizontalPosition(resetY = true)
        player.listen { events ->
            if (events.contains(Player.EVENT_MEDIA_ITEM_TRANSITION)) {
                val currentItem = player.currentMediaItem
                val currentKey = currentItem?.playbackKey()
                if (currentKey != lastObservedMediaKey) {
                    lastObservedMediaKey = currentKey
                    zoom = currentItem?.mediaMetadata?.videoZoom ?: 1f
                    resetOffsetToHorizontalPosition(resetY = true)
                }
            } else if (events.contains(Player.EVENT_MEDIA_METADATA_CHANGED)) {
                zoom = player.currentMediaItem?.mediaMetadata?.videoZoom ?: 1f
                offset = offset.coerceInPanBounds()
            }
        }
    }

    private fun MediaItem.playbackKey(): String = localConfiguration?.uri?.toString() ?: mediaId

    private fun updateVideoScaleMetadataAndSendEvent(zoom: Float = this.zoom) {
        val currentMediaItem = player.currentMediaItem ?: return
        player.replaceMediaItem(
            player.currentMediaItemIndex,
            currentMediaItem.copy(videoZoom = zoom),
        )
        onEvent(VideoZoomEvent.ZoomChanged(currentMediaItem, zoom))
    }

    private fun resetOffsetToHorizontalPosition(resetY: Boolean) {
        val targetY = if (resetY) 0f else offset.y
        if (containerSize == Size.Zero || baseContentSize == Size.Zero) {
            pendingHorizontalAlignmentReset = true
            offset = Offset(x = 0f, y = targetY)
            return
        }
        pendingHorizontalAlignmentReset = false
        offset = Offset(x = alignedOffsetX(), y = targetY).coerceInPanBounds()
    }

    private fun hasHorizontalSlack(): Boolean =
        containerSize != Size.Zero && baseContentSize != Size.Zero &&
            baseContentSize.width * zoom <= containerSize.width

    private fun alignedOffsetX(): Float {
        if (containerSize == Size.Zero || baseContentSize == Size.Zero) return 0f
        val halfDelta = (containerSize.width - baseContentSize.width * zoom) / 2f
        return when (horizontalPosition) {
            VideoHorizontalPosition.CENTER -> 0f
            // When narrow (halfDelta >= 0), shift negative to touch left edge;
            // when zoomed wide (halfDelta < 0), shift positive (-halfDelta) to show video's left edge.
            VideoHorizontalPosition.LEFT -> -halfDelta
            VideoHorizontalPosition.RIGHT -> halfDelta
        }
    }

    private fun canPanVideo(): Boolean = isZoomGestureEnabled && isPanGestureEnabled

    private fun Offset.coerceInPanBounds(): Offset {
        val targetX = if (hasHorizontalSlack()) {
            alignedOffsetX()
        } else {
            val maxX = maxPanX()
            x.coerceIn(-maxX, maxX)
        }
        val maxY = maxPanY()
        return Offset(
            x = targetX,
            y = y.coerceIn(-maxY, maxY),
        )
    }

    private fun maxPanX(): Float = ((baseContentSize.width * zoom - containerSize.width) / 2f)
        .coerceAtLeast(0f)

    private fun maxPanY(): Float = ((baseContentSize.height * zoom - containerSize.height) / 2f)
        .coerceAtLeast(0f)
}

sealed interface VideoZoomEvent {
    data class ContentScaleChanged(val contentScale: VideoContentScale) : VideoZoomEvent
    data class HorizontalPositionChanged(val horizontalPosition: VideoHorizontalPosition) : VideoZoomEvent
    data class ZoomChanged(val mediaItem: MediaItem, val zoom: Float) : VideoZoomEvent
}
