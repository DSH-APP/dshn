package dev.dshn.feature.chat

import android.graphics.BitmapFactory
import android.util.Base64
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.dshn.app.runtime.UiImageAttachment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** Reads the bytes of a picture restored from session history (a DSH attachment reference); null on failure. */
fun interface HistoryImageLoader {
    suspend fun load(attachmentRef: String): ByteArray?
}

/** Provided by the chat screen; without it history pictures show the "unavailable" tile. */
internal val LocalHistoryImageLoader = staticCompositionLocalOf<HistoryImageLoader?> { null }

internal sealed interface ThumbnailState {
    data object Loading : ThumbnailState
    data class Ready(val bitmap: ImageBitmap) : ThumbnailState
    data object Failed : ThumbnailState
}

/**
 * Attachment thumbnails decoded off the main thread at display size instead of the full (<= 1920px,
 * up to ~4.7 MB base64) upload, and cached so scrolling a chat does not re-decode every image each
 * time its bubble re-enters composition. Pictures restored from history have no inline data: their
 * bytes come from DSH's attachment store through [HistoryImageLoader].
 */
internal object AttachmentThumbnails {
    private val cache = object : LruCache<String, ImageBitmap>(24 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    /** A history picture is up to ~4 MiB plus its base64 copy in transit, so fetch at most two at once. */
    private val historyLoads = Semaphore(2)

    /**
     * History pictures are keyed by their reference (it carries the content hash), because their
     * message-position ids repeat across sessions.
     */
    fun key(img: UiImageAttachment, targetPx: Int): String {
        val ref = img.attachmentRef
        return if (img.base64Data.isEmpty() && ref != null) {
            "ref:$ref@$targetPx"
        } else {
            "${img.id}#${img.base64Data.length}@$targetPx"
        }
    }

    fun cached(img: UiImageAttachment, targetPx: Int): ImageBitmap? = cache.get(key(img, targetPx))

    suspend fun load(img: UiImageAttachment, targetPx: Int, loader: HistoryImageLoader?): ImageBitmap? {
        val key = key(img, targetPx)
        cache.get(key)?.let { return it }
        val ref = img.attachmentRef
        val raw = if (img.base64Data.isEmpty() && ref != null) {
            if (loader == null) return null
            historyLoads.withPermit { loader.load(ref) } ?: return null
        } else {
            withContext(Dispatchers.Default) {
                runCatching { Base64.decode(img.base64Data, Base64.DEFAULT) }.getOrNull()
            } ?: return null
        }
        return withContext(Dispatchers.Default) { decodeSampled(raw, targetPx) }?.also { cache.put(key, it) }
    }

    private fun decodeSampled(raw: ByteArray, targetPx: Int): ImageBitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, bounds) // returns null by design; read out* fields
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val opts = BitmapFactory.Options().apply {
            inSampleSize = thumbnailSampleSize(bounds.outWidth, bounds.outHeight, targetPx)
        }
        BitmapFactory.decodeByteArray(raw, 0, raw.size, opts)?.asImageBitmap()
    }.getOrNull()
}

/**
 * Largest power-of-two sample whose result still covers [targetPx] on the shorter edge, because the
 * thumbnails are center-cropped squares.
 */
internal fun thumbnailSampleSize(width: Int, height: Int, targetPx: Int): Int {
    val shortest = minOf(width, height)
    if (targetPx <= 0) return 1
    var sample = 1
    while (shortest / (sample * 2) >= targetPx) sample *= 2
    return sample
}

@Composable
internal fun rememberAttachmentThumbnailState(img: UiImageAttachment, targetPx: Int): ThumbnailState {
    val loader = LocalHistoryImageLoader.current
    val initial = AttachmentThumbnails.cached(img, targetPx)?.let { ThumbnailState.Ready(it) } ?: ThumbnailState.Loading
    val state = produceState(initial, img.id, img.base64Data.length, img.attachmentRef, targetPx) {
        if (value !is ThumbnailState.Ready) {
            value = AttachmentThumbnails.load(img, targetPx, loader)?.let { ThumbnailState.Ready(it) }
                ?: ThumbnailState.Failed
        }
    }
    return state.value
}

@Composable
internal fun rememberAttachmentThumbnail(img: UiImageAttachment, targetPx: Int): ImageBitmap? =
    (rememberAttachmentThumbnailState(img, targetPx) as? ThumbnailState.Ready)?.bitmap
