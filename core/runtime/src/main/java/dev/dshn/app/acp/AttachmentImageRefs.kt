package dev.dshn.app.acp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import java.util.Base64

/**
 * DSH stores every prompt image once under `DSH_HOME/attachments/v1` and session history keeps only the
 * durable reference `{attachmentId: "sha256:<64 hex>", mediaType, bytes, width, height, name?}`.
 * These helpers validate such a reference before it crosses the session bridge and decode the bridge's
 * `attachments.image` reply, so a reopened chat can show the real picture instead of `[Image: mime]`.
 */
object AttachmentImageRefs {
    val MEDIA_TYPES: Set<String> = setOf("image/png", "image/jpeg", "image/webp", "image/gif")

    /** DSH normalizes stored images to <= 4 MiB; anything far above that is not a normalized object. */
    const val MAX_IMAGE_BYTES: Long = 16L * 1024 * 1024

    private val ID_PATTERN = Regex("^sha256:[a-f0-9]{64}$")
    private val json = Json { ignoreUnknownKeys = true }

    /**
     * Returns the minimal reference DSH's `readImage` checks (id, type, size, dimensions, optional name),
     * or null when any field is missing or malformed.
     */
    fun normalize(raw: JsonObject?): JsonObject? {
        if (raw == null) return null
        val id = raw.stringField("attachmentId") ?: return null
        if (!ID_PATTERN.matches(id)) return null
        val mediaType = raw.stringField("mediaType") ?: return null
        if (mediaType !in MEDIA_TYPES) return null
        val bytes = raw.positiveLong("bytes") ?: return null
        if (bytes > MAX_IMAGE_BYTES) return null
        val width = raw.positiveLong("width") ?: return null
        val height = raw.positiveLong("height") ?: return null
        val name = raw.stringField("name")?.takeIf { it.isNotBlank() }
        return buildJsonObject {
            put("attachmentId", id)
            put("mediaType", mediaType)
            put("bytes", bytes)
            put("width", width)
            put("height", height)
            if (name != null) put("name", name)
        }
    }

    fun parse(refJson: String): JsonObject? =
        normalize(runCatching { json.parseToJsonElement(refJson).jsonObject }.getOrNull())

    /**
     * Decodes the bridge reply `{ok: true, mediaType, bytes, base64}`; null when the bridge reported a
     * failure or the payload does not match the size it claims.
     */
    fun decodeImagePayload(raw: String): ByteArray? {
        val obj = runCatching { json.parseToJsonElement(raw).jsonObject }.getOrNull() ?: return null
        val ok = obj["ok"] as? JsonPrimitive
        if (ok == null || ok.isString || ok.booleanOrNull != true) return null
        val b64 = obj.stringField("base64")?.takeIf { it.isNotEmpty() } ?: return null
        val data = runCatching { Base64.getDecoder().decode(b64) }.getOrNull() ?: return null
        val declared = obj.positiveLong("bytes")
        if (data.isEmpty() || (declared != null && declared != data.size.toLong())) return null
        return data
    }

    private fun JsonObject.stringField(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull

    private fun JsonObject.positiveLong(key: String): Long? {
        val p = this[key] as? JsonPrimitive ?: return null
        if (p.isString) return null
        return p.longOrNull?.takeIf { it > 0 }
    }
}
