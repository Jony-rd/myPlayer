package one.only.player.feature.player.state

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlin.math.abs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val THUMB_BUCKET_MS = 2_000L
private const val THUMB_MAX_WIDTH = 224
private const val THUMB_MAX_HEIGHT = 126
private const val THUMB_CACHE_MAX_ENTRIES = 360 // ~20 MB in RGB_565 on 12 GB RAM device
private const val PREWARM_FRAME_COUNT = 24

/**
 * High-speed local video thumbnail cache for the floating seek preview popup.
 * Uses OPTION_CLOSEST_SYNC keyframe extraction on Dispatchers.IO with a conflated request
 * channel so dragging the seekbar stays silky smooth at 120 Hz without stalling playback.
 * Safely skips remote HTTP/HTTPS streams so websites never receive extra requests.
 */
internal class SeekPreviewThumbnailManager(
    context: Context,
    private val mediaUri: Uri?,
    private val durationMs: Long,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val requests = Channel<Long>(Channel.CONFLATED)
    private val cache = LruCache<Long, Bitmap>(THUMB_CACHE_MAX_ENTRIES)
    private val retrieverLock = Any()
    private var retriever: MediaMetadataRetriever? = null
    @Volatile
    private var isReleased = false

    val isSupported: Boolean = mediaUri != null && mediaUri.isLocalPreviewSource() && durationMs > 0L

    var previewBitmap by mutableStateOf<Bitmap?>(null)
        private set

    init {
        if (isSupported && mediaUri != null) {
            scope.launch {
                openRetriever(mediaUri)
                // Pre-warm evenly spaced keyframes across the movie so the very first drag is instant
                val stepMs = (durationMs / PREWARM_FRAME_COUNT).coerceAtLeast(THUMB_BUCKET_MS)
                var ts = stepMs / 2L
                while (ts < durationMs && !isReleased) {
                    val bucket = bucketFor(ts)
                    if (cache.get(bucket) == null) {
                        extractAndCache(bucket)
                    }
                    ts += stepMs
                }
            }
            scope.launch {
                for (requestedMs in requests) {
                    if (isReleased) break
                    val bucket = bucketFor(requestedMs)
                    val cached = cache.get(bucket)
                    val bitmap = cached ?: extractAndCache(bucket)
                    if (bitmap != null && !bitmap.isRecycled && !isReleased) {
                        withContext(Dispatchers.Main) {
                            previewBitmap = bitmap
                        }
                    }
                }
            }
        }
    }

    fun requestThumbnail(positionMs: Long) {
        if (!isSupported || isReleased) return
        val clamped = positionMs.coerceIn(0L, durationMs.coerceAtLeast(0L))
        val targetBucket = bucketFor(clamped)
        // Immediately show the closest cached thumbnail for zero-blank-flash scrubbing
        findClosestCached(targetBucket)?.let { closest ->
            if (!closest.isRecycled) previewBitmap = closest
        }
        requests.trySend(clamped)
    }

    fun release() {
        isReleased = true
        requests.close()
        scope.cancel()
        synchronized(retrieverLock) {
            runCatching { retriever?.release() }
            retriever = null
        }
        cache.evictAll()
        previewBitmap = null
    }

    private fun openRetriever(uri: Uri) {
        synchronized(retrieverLock) {
            if (isReleased || retriever != null) return
            runCatching {
                MediaMetadataRetriever().apply {
                    setDataSource(appContext, uri)
                }
            }.onSuccess { instance ->
                retriever = instance
            }
        }
    }

    private fun extractAndCache(bucketMs: Long): Bitmap? {
        val raw = synchronized(retrieverLock) {
            if (isReleased) return null
            val activeRetriever = retriever ?: return null
            runCatching {
                activeRetriever.getFrameAtTime(
                    bucketMs * 1_000L,
                    MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                )
            }.getOrNull()
        } ?: return null

        val scaled = scaleToRgb565(raw)
        if (scaled !== raw && !raw.isRecycled) {
            raw.recycle()
        }
        if (scaled != null && !scaled.isRecycled) {
            cache.put(bucketMs, scaled)
        }
        return scaled
    }

    private fun scaleToRgb565(source: Bitmap): Bitmap? {
        return runCatching {
            val w = source.width.coerceAtLeast(1)
            val h = source.height.coerceAtLeast(1)
            val scale = minOf(
                THUMB_MAX_WIDTH.toFloat() / w.toFloat(),
                THUMB_MAX_HEIGHT.toFloat() / h.toFloat(),
                1f,
            )
            val targetW = (w * scale).toInt().coerceAtLeast(16)
            val targetH = (h * scale).toInt().coerceAtLeast(9)
            val resized = Bitmap.createScaledBitmap(source, targetW, targetH, true)
            val compact = if (resized.config == Bitmap.Config.RGB_565) {
                resized
            } else {
                resized.copy(Bitmap.Config.RGB_565, false).also {
                    if (resized !== source && !resized.isRecycled) resized.recycle()
                }
            }
            compact
        }.getOrNull()
    }

    private fun findClosestCached(targetBucketMs: Long): Bitmap? {
        val snapshot = cache.snapshot()
        if (snapshot.isEmpty()) return null
        var bestBitmap: Bitmap? = null
        var bestDistance = Long.MAX_VALUE
        for ((bucket, bitmap) in snapshot) {
            if (bitmap.isRecycled) continue
            val dist = abs(bucket - targetBucketMs)
            if (dist < bestDistance) {
                bestDistance = dist
                bestBitmap = bitmap
            }
        }
        return bestBitmap
    }

    private fun bucketFor(positionMs: Long): Long =
        ((positionMs / THUMB_BUCKET_MS) * THUMB_BUCKET_MS).coerceAtLeast(0L)
}

private fun Uri.isLocalPreviewSource(): Boolean {
    val normalizedScheme = scheme?.lowercase()
    return normalizedScheme == null ||
        normalizedScheme == "file" ||
        normalizedScheme == "content"
}

@Composable
internal fun rememberSeekPreviewThumbnailManager(
    mediaUri: Uri?,
    durationMs: Long,
): SeekPreviewThumbnailManager {
    val context = LocalContext.current
    val manager = remember(mediaUri, durationMs) {
        SeekPreviewThumbnailManager(
            context = context,
            mediaUri = mediaUri,
            durationMs = durationMs,
        )
    }
    DisposableEffect(manager) {
        onDispose { manager.release() }
    }
    return manager
}
