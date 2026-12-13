package dev.dshn.app.runtime

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Base64

/**
 * Fills in [UiImageAttachment.base64Data] for pictures restored from session history, which carry only DSH's
 * attachment reference; [load] reads one reference and returns null when it cannot be read.
 *
 * Runs on [Dispatchers.Default]: the coordinator's scope is Main.immediate, and base64 of up to 4 MiB per
 * picture is too much work for the main thread. Pictures that already have data pass through unchanged; a
 * picture that cannot be read (or has neither data nor a reference) becomes null at its position.
 */
internal suspend fun fillHistoryImageData(
    images: List<UiImageAttachment>,
    load: suspend (refJson: String) -> ByteArray?
): List<UiImageAttachment?> = withContext(Dispatchers.Default) {
    images.map { img ->
        if (img.base64Data.isNotBlank()) {
            img
        } else {
            img.attachmentRef?.let { load(it) }
                ?.let { img.copy(base64Data = Base64.getEncoder().encodeToString(it)) }
        }
    }
}
