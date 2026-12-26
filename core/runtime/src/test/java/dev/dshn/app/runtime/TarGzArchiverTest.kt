package dev.dshn.app.runtime

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest

class TarGzArchiverTest {

    @Rule
    @JvmField
    val tmp = TemporaryFolder()

    @Test
    fun archivesAndExtractsRoundTripIncludingLongAndUtf8PathsAndFilter() {
        val src = tmp.newFolder("src")
        File(src, "normal.txt").writeText("hello dshn\n", Charsets.UTF_8)
        File(src, "中文目录/对话记录-测试.md").apply {
            parentFile!!.mkdirs()
            writeText("# 中文内容\n你好世界", Charsets.UTF_8)
        }
        val longRel = "deep/${"segment_".repeat(16)}long_file_name.json"
        File(src, longRel).apply {
            parentFile!!.mkdirs()
            writeText("""{"ok":true}""", Charsets.UTF_8)
        }
        File(src, "api_key").writeText("sk-should-be-excluded")
        File(src, "nested/.credentials.yaml").apply {
            parentFile!!.mkdirs()
            writeText("DEEPSEEK_API_KEY: secret")
        }

        val out = ByteArrayOutputStream()
        val stats = TarGzArchiver.archiveDirectory(
            sourceDir = src,
            outputStream = out,
            rootPrefixInArchive = "dsh-data",
            extraEntries = listOf(
                TarGzArchiver.ExtraBytesEntry(
                    archivePath = "backup.meta.json",
                    content = """{"formatVersion":1}""".toByteArray(Charsets.UTF_8)
                )
            ),
            shouldInclude = { rel, _ -> !DshnStorageManager.isExcludedFromDshBackup(rel) }
        )

        val tgzBytes = out.toByteArray()
        assertEquals(tgzBytes.size.toLong(), stats.compressedBytesWritten)
        val expectedSha = MessageDigest.getInstance("SHA-256")
            .digest(tgzBytes)
            .joinToString("") { "%02x".format(it) }
        assertEquals(expectedSha, stats.sha256Hex)

        val dst = tmp.newFolder("dst")
        val extractStats = TarGzExtractor.extract(
            gzipStream = ByteArrayInputStream(tgzBytes),
            destDir = dst,
            expectedSha256 = stats.sha256Hex
        )
        assertEquals(expectedSha, extractStats.sha256Hex)
        assertEquals("""{"formatVersion":1}""", File(dst, "backup.meta.json").readText(Charsets.UTF_8))
        assertEquals("hello dshn\n", File(dst, "dsh-data/normal.txt").readText(Charsets.UTF_8))
        assertEquals("# 中文内容\n你好世界", File(dst, "dsh-data/中文目录/对话记录-测试.md").readText(Charsets.UTF_8))
        assertEquals("""{"ok":true}""", File(dst, "dsh-data/$longRel").readText(Charsets.UTF_8))
        assertFalse(File(dst, "dsh-data/api_key").exists())
        assertFalse(File(dst, "dsh-data/nested/.credentials.yaml").exists())
        assertTrue(stats.filesWritten >= 4)
    }

    @Test
    fun formatPaxRecordComputesExactLengthPrefix() {
        val rec = String(TarGzArchiver.formatPaxRecord("path", "a/b/c.txt"), Charsets.UTF_8)
        val declaredLen = rec.substringBefore(' ').toInt()
        assertEquals(rec.toByteArray(Charsets.UTF_8).size, declaredLen)
        assertTrue(rec.endsWith(" path=a/b/c.txt\n"))

        val utf8Rec = TarGzArchiver.formatPaxRecord("path", "中文/路径.md")
        val utf8Str = String(utf8Rec, Charsets.UTF_8)
        assertEquals(utf8Rec.size, utf8Str.substringBefore(' ').toInt())
    }
}
