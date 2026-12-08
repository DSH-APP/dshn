package dev.dshn.app.acp

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.Base64

class AttachmentImageRefsTest {
    private val json = Json
    private val id = "sha256:" + "0123456789abcdef".repeat(4)

    private fun ref(extra: String = "") =
        """{"attachmentId":"$id","mediaType":"image/png","bytes":1234,"width":64,"height":32$extra}"""

    @Test
    fun keepsOnlyTheFieldsReadImageChecks() {
        val n = AttachmentImageRefs.parse(ref(""","name":"cat.png","originalDimensions":{"width":4000,"height":3000}"""))
        assertNotNull(n)
        assertEquals(setOf("attachmentId", "mediaType", "bytes", "width", "height", "name"), n!!.keys)
        assertEquals(id, n["attachmentId"]!!.jsonPrimitive.content)
        assertEquals("cat.png", n["name"]!!.jsonPrimitive.content)
        // Normalizing an already normalized reference is stable, so it can serve as a cache key.
        assertEquals(n, AttachmentImageRefs.parse(n.toString()))
    }

    @Test
    fun rejectsMalformedReferences() {
        val bad = listOf(
            ref().replace(id, "sha256:" + "A".repeat(64)),
            ref().replace(id, "sha256:../../../etc/passwd"),
            ref().replace(id, "md5:" + "a".repeat(32)),
            ref().replace("image/png", "image/svg+xml"),
            ref().replace("\"bytes\":1234", "\"bytes\":0"),
            ref().replace("\"bytes\":1234", "\"bytes\":\"1234\""),
            ref().replace("\"bytes\":1234", "\"bytes\":${17L * 1024 * 1024}"),
            ref().replace("\"width\":64", "\"width\":1.5"),
            ref().replace("\"height\":32,", "").replace(",\"height\":32", ""),
            "[]",
            "not json"
        )
        for (raw in bad) {
            assertNull(raw, AttachmentImageRefs.parse(raw))
        }
        assertNull(AttachmentImageRefs.normalize(null))
    }

    @Test
    fun decodesBridgeImagePayload() {
        val bytes = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3)
        val b64 = Base64.getEncoder().encodeToString(bytes)
        val ok = """{"ok":true,"mediaType":"image/png","bytes":${bytes.size},"base64":"$b64"}"""
        assertArrayEquals(bytes, AttachmentImageRefs.decodeImagePayload(ok))
    }

    @Test
    fun rejectsFailedOrInconsistentPayloads() {
        val b64 = Base64.getEncoder().encodeToString(byteArrayOf(1, 2, 3))
        assertNull(AttachmentImageRefs.decodeImagePayload("""{"ok":false,"code":"ATTACHMENT_NOT_FOUND"}"""))
        assertNull(AttachmentImageRefs.decodeImagePayload("""{"ok":true,"bytes":4,"base64":"$b64"}"""))
        assertNull(AttachmentImageRefs.decodeImagePayload("""{"ok":true,"base64":"%%%"}"""))
        assertNull(AttachmentImageRefs.decodeImagePayload("""{"ok":true,"base64":""}"""))
        assertNull(AttachmentImageRefs.decodeImagePayload("""{"ok":"true","base64":"$b64"}"""))
        assertNull(AttachmentImageRefs.decodeImagePayload("garbage"))
        val parsed = json.parseToJsonElement("""{"ok":true,"base64":"$b64"}""").jsonObject
        assertEquals(3, AttachmentImageRefs.decodeImagePayload(parsed.toString())!!.size)
    }
}
