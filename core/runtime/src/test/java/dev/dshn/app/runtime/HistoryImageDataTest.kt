package dev.dshn.app.runtime

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HistoryImageDataTest {
    private fun live(id: String) = UiImageAttachment(id = id, mimeType = "image/png", base64Data = "AAAA")

    private fun history(id: String) = UiImageAttachment(
        id = id,
        mimeType = "image/png",
        base64Data = "",
        attachmentRef = """{"attachmentId":"sha256:$id"}"""
    )

    @Test
    fun picturesThatAlreadyHaveDataPassThroughWithoutReading() = runBlocking {
        val img = live("a")
        val out = fillHistoryImageData(listOf(img)) { fail("read a picture that already has data"); null }
        assertSame(img, out.single())
    }

    @Test
    fun historyPicturesAreReadAndEncoded() = runBlocking {
        var askedFor: String? = null
        val out = fillHistoryImageData(listOf(history("b"))) { askedFor = it; byteArrayOf(1, 2, 3) }
        assertEquals("""{"attachmentId":"sha256:b"}""", askedFor)
        assertEquals("AQID", out.single()?.base64Data)
        assertEquals("b", out.single()?.id)
    }

    @Test
    fun unreadablePicturesBecomeNullInPlace() = runBlocking {
        val noDataNoRef = UiImageAttachment(id = "d", mimeType = "image/png", base64Data = "")
        val out = fillHistoryImageData(listOf(live("a"), history("c"), noDataNoRef)) { null }
        assertEquals(3, out.size)
        assertEquals("a", out[0]?.id)
        assertNull(out[1])
        assertNull(out[2])
    }

    @Test
    fun readingAndEncodingRunOffTheCallingThread() = runBlocking {
        val caller = Thread.currentThread()
        var readOn: Thread? = null
        fillHistoryImageData(listOf(history("e"))) { readOn = Thread.currentThread(); byteArrayOf(0) }
        val worker = readOn
        assertNotNull(worker)
        assertNotSame(caller, worker)
        assertTrue(worker!!.name, worker.name.startsWith("DefaultDispatcher-worker"))
    }
}
