package dev.dshn.app.runtime

import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.security.MessageDigest
import java.util.zip.GZIPOutputStream

/**
 * Pure-Kotlin streaming POSIX USTAR / PAX `.tar.gz` writer, companion to [TarGzExtractor].
 *
 * Security & portability invariants:
 * - Emits POSIX PAX (`'x'`) extended headers whenever paths or symlink targets exceed 100 bytes
 *   or contain non-ASCII UTF-8 (e.g. CJK filenames), so round-trip fidelity with [TarGzExtractor]
 *   and GNU/BSD `tar` is preserved.
 * - Never follows symlinks when walking directories; archives only safe relative symlinks whose
 *   resolved path stays inside the archive root, and skips external/dangling symlinks, sockets,
 *   and device nodes.
 * - Supports explicit entry filtering so secret files (API keys, `.credentials.yaml`, etc.) and
 *   runtime locks are never written to exported archives.
 */
object TarGzArchiver {

    data class ArchiveStats(
        val entriesWritten: Int,
        val filesWritten: Int,
        val symlinksWritten: Int,
        val rawBytesRead: Long,
        val compressedBytesWritten: Long,
        val sha256Hex: String
    )

    data class ExtraBytesEntry(
        val archivePath: String,
        val content: ByteArray,
        val mode: Int = 0x1A4, // 0644
        val mtimeSeconds: Long = System.currentTimeMillis() / 1000L
    )

    private const val TAR_BLOCK = 512
    private const val MAX_USTAR_NAME = 100
    private const val MAX_OCTAL_SIZE = 0x1FFFFFFFFL // 8 GiB - 1

    /**
     * Archives [extraEntries] (if any) followed by the directory tree rooted at [sourceDir]
     * under [rootPrefixInArchive] (e.g. `"dsh-data"` or `""`) into [outputStream] as `.tar.gz`.
     *
     * [shouldInclude] receives `(relativePathInsideSourceDir, file)` with forward slashes and
     * returning `false` prunes that file or entire subdirectory.
     */
    fun archiveDirectory(
        sourceDir: File,
        outputStream: OutputStream,
        rootPrefixInArchive: String = "",
        extraEntries: List<ExtraBytesEntry> = emptyList(),
        shouldInclude: (relPath: String, file: File) -> Boolean = { _, _ -> true },
        onProgress: ((filesWritten: Int, rawBytesRead: Long) -> Unit)? = null
    ): ArchiveStats {
        val digestOut = CountingDigestOutputStream(BufferedOutputStream(outputStream, 64 * 1024))
        var entriesWritten = 0
        var filesWritten = 0
        var symlinksWritten = 0
        var rawBytesRead = 0L
        val ioBuf = ByteArray(64 * 1024)
        val cleanPrefix = rootPrefixInArchive.trim('/').replace('\\', '/')

        digestOut.use { counted ->
            GZIPOutputStream(counted, 64 * 1024).use { gz ->
                for (extra in extraEntries) {
                    val cleanPath = sanitizeArchivePath(extra.archivePath)
                    if (cleanPath.isEmpty()) continue
                    writeRegularBytes(gz, cleanPath, extra.content, extra.mode, extra.mtimeSeconds)
                    entriesWritten++
                    filesWritten++
                    rawBytesRead += extra.content.size
                    onProgress?.invoke(filesWritten, rawBytesRead)
                }

                if (sourceDir.exists() && sourceDir.isDirectory) {
                    val canonicalRoot = sourceDir.canonicalFile
                    if (cleanPrefix.isNotEmpty()) {
                        writeDirectoryHeader(gz, "$cleanPrefix/", 0x1ED, sourceDir.lastModified() / 1000L)
                        entriesWritten++
                    }

                    fun walk(dir: File, relDir: String) {
                        val children = dir.listFiles()?.sortedBy { it.name } ?: return
                        for (child in children) {
                            val rel = if (relDir.isEmpty()) child.name else "$relDir/${child.name}"
                            if (!shouldInclude(rel, child)) continue
                            val archivePath = if (cleanPrefix.isEmpty()) rel else "$cleanPrefix/$rel"
                            val pathObj: Path = child.toPath()

                            if (Files.isSymbolicLink(pathObj)) {
                                val target = runCatching { Files.readSymbolicLink(pathObj).toString() }.getOrNull()
                                    ?: continue
                                if (isSafeRelativeSymlink(canonicalRoot, child.parentFile ?: canonicalRoot, target)) {
                                    writeSymlinkHeader(
                                        gz,
                                        archivePath,
                                        target.replace('\\', '/'),
                                        mtimeSeconds = child.lastModified() / 1000L
                                    )
                                    entriesWritten++
                                    symlinksWritten++
                                }
                                continue
                            }

                            if (Files.isDirectory(pathObj, LinkOption.NOFOLLOW_LINKS)) {
                                writeDirectoryHeader(
                                    gz,
                                    "$archivePath/",
                                    mode = resolveMode(child, isDir = true),
                                    mtimeSeconds = child.lastModified() / 1000L
                                )
                                entriesWritten++
                                walk(child, rel)
                            } else if (Files.isRegularFile(pathObj, LinkOption.NOFOLLOW_LINKS)) {
                                val size = child.length()
                                val mtime = child.lastModified() / 1000L
                                val mode = resolveMode(child, isDir = false)
                                writeHeaderWithOptionalPax(
                                    gz = gz,
                                    archivePath = archivePath,
                                    typeFlag = '0',
                                    size = size,
                                    mode = mode,
                                    mtimeSeconds = mtime,
                                    linkName = ""
                                )
                                var copied = 0L
                                child.inputStream().use { input ->
                                    while (copied < size) {
                                        val toRead = minOf(ioBuf.size.toLong(), size - copied).toInt()
                                        val n = input.read(ioBuf, 0, toRead)
                                        if (n <= 0) break
                                        gz.write(ioBuf, 0, n)
                                        copied += n
                                    }
                                }
                                // If file shrank mid-copy, zero-pad remaining declared size so tar framing stays valid.
                                if (copied < size) {
                                    var rem = size - copied
                                    val zeros = ByteArray(minOf(rem, 8192L).toInt())
                                    while (rem > 0) {
                                        val chunk = minOf(rem, zeros.size.toLong()).toInt()
                                        gz.write(zeros, 0, chunk)
                                        rem -= chunk
                                    }
                                }
                                writePadding(gz, size)
                                entriesWritten++
                                filesWritten++
                                rawBytesRead += copied
                                onProgress?.invoke(filesWritten, rawBytesRead)
                            }
                        }
                    }

                    walk(sourceDir, "")
                }

                // Standard two 512-byte zero blocks marking end-of-archive
                gz.write(ByteArray(TAR_BLOCK * 2))
                gz.finish()
            }
            counted.flush()
        }

        return ArchiveStats(
            entriesWritten = entriesWritten,
            filesWritten = filesWritten,
            symlinksWritten = symlinksWritten,
            rawBytesRead = rawBytesRead,
            compressedBytesWritten = digestOut.bytesWritten,
            sha256Hex = digestOut.digestHex()
        )
    }

    private fun resolveMode(file: File, isDir: Boolean): Int {
        if (isDir) return 0x1ED // 0755
        return if (file.canExecute()) 0x1ED else 0x1A4 // 0755 or 0644
    }

    private fun isSafeRelativeSymlink(canonicalRoot: File, parentDir: File, rawTarget: String): Boolean {
        val target = rawTarget.replace('\\', '/')
        if (target.isEmpty() || target.startsWith("/") || target.indexOf('\u0000') >= 0) return false
        val normalized = runCatching {
            parentDir.toPath().resolve(target).normalize().toFile().canonicalFile
        }.getOrNull() ?: return false
        val rootPath = canonicalRoot.path
        val candPath = normalized.path
        return candPath == rootPath || candPath.startsWith(rootPath + File.separator)
    }

    private fun sanitizeArchivePath(raw: String): String =
        raw.replace('\\', '/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." && it != ".." && it.indexOf('\u0000') < 0 }
            .joinToString("/")

    private fun writeRegularBytes(
        gz: OutputStream,
        archivePath: String,
        content: ByteArray,
        mode: Int,
        mtimeSeconds: Long
    ) {
        writeHeaderWithOptionalPax(
            gz = gz,
            archivePath = archivePath,
            typeFlag = '0',
            size = content.size.toLong(),
            mode = mode,
            mtimeSeconds = mtimeSeconds,
            linkName = ""
        )
        gz.write(content)
        writePadding(gz, content.size.toLong())
    }

    private fun writeDirectoryHeader(gz: OutputStream, archivePath: String, mode: Int, mtimeSeconds: Long) {
        writeHeaderWithOptionalPax(
            gz = gz,
            archivePath = archivePath,
            typeFlag = '5',
            size = 0L,
            mode = mode,
            mtimeSeconds = mtimeSeconds,
            linkName = ""
        )
    }

    private fun writeSymlinkHeader(gz: OutputStream, archivePath: String, target: String, mtimeSeconds: Long) {
        writeHeaderWithOptionalPax(
            gz = gz,
            archivePath = archivePath,
            typeFlag = '2',
            size = 0L,
            mode = 0x1FF, // 0777
            mtimeSeconds = mtimeSeconds,
            linkName = target
        )
    }

    private fun writeHeaderWithOptionalPax(
        gz: OutputStream,
        archivePath: String,
        typeFlag: Char,
        size: Long,
        mode: Int,
        mtimeSeconds: Long,
        linkName: String
    ) {
        val pathBytes = archivePath.toByteArray(Charsets.UTF_8)
        val linkBytes = linkName.toByteArray(Charsets.UTF_8)
        val needsPaxPath = pathBytes.size > MAX_USTAR_NAME || !isPureAscii(archivePath)
        val needsPaxLink = linkBytes.size > MAX_USTAR_NAME || !isPureAscii(linkName)
        val needsPaxSize = size > MAX_OCTAL_SIZE

        if (needsPaxPath || needsPaxLink || needsPaxSize) {
            val paxPayload = ByteArrayOutputStream()
            if (needsPaxPath) paxPayload.write(formatPaxRecord("path", archivePath))
            if (needsPaxLink) paxPayload.write(formatPaxRecord("linkpath", linkName))
            if (needsPaxSize) paxPayload.write(formatPaxRecord("size", size.toString()))
            val paxBytes = paxPayload.toByteArray()
            val paxName = "PaxHeader/${toAsciiTruncated(archivePath.substringAfterLast('/'), 80)}"
            writeUstarHeader(
                gz = gz,
                name = paxName,
                typeFlag = 'x',
                size = paxBytes.size.toLong(),
                mode = 0x1A4,
                mtimeSeconds = mtimeSeconds,
                linkName = ""
            )
            gz.write(paxBytes)
            writePadding(gz, paxBytes.size.toLong())
        }

        writeUstarHeader(
            gz = gz,
            name = toAsciiTruncated(archivePath, MAX_USTAR_NAME),
            typeFlag = typeFlag,
            size = if (needsPaxSize) 0L else size,
            mode = mode,
            mtimeSeconds = mtimeSeconds,
            linkName = toAsciiTruncated(linkName, MAX_USTAR_NAME)
        )
    }

    private fun writeUstarHeader(
        gz: OutputStream,
        name: String,
        typeFlag: Char,
        size: Long,
        mode: Int,
        mtimeSeconds: Long,
        linkName: String
    ) {
        val h = ByteArray(TAR_BLOCK)
        putAsciiBytes(h, 0, MAX_USTAR_NAME, name)
        putOctal(h, 100, 8, (mode and 0x1FF).toLong())
        putOctal(h, 108, 8, 0L) // uid
        putOctal(h, 116, 8, 0L) // gid
        putOctal(h, 124, 12, size.coerceAtLeast(0L))
        putOctal(h, 136, 12, mtimeSeconds.coerceAtLeast(0L))
        for (i in 148 until 156) h[i] = ' '.code.toByte()
        h[156] = typeFlag.code.toByte()
        putAsciiBytes(h, 157, MAX_USTAR_NAME, linkName)
        "ustar\u000000".toByteArray(Charsets.US_ASCII).copyInto(h, 257)
        putAsciiBytes(h, 265, 32, "root")
        putAsciiBytes(h, 297, 32, "root")

        var checksum = 0
        for (b in h) checksum += (b.toInt() and 0xFF)
        val chkStr = checksum.toString(8).padStart(6, '0')
        chkStr.toByteArray(Charsets.US_ASCII).copyInto(h, 148)
        h[154] = 0
        h[155] = ' '.code.toByte()

        gz.write(h)
    }

    private fun writePadding(gz: OutputStream, dataSize: Long) {
        val rem = (dataSize % TAR_BLOCK).toInt()
        if (rem != 0) {
            gz.write(ByteArray(TAR_BLOCK - rem))
        }
    }

    internal fun formatPaxRecord(key: String, value: String): ByteArray {
        val tail = " $key=$value\n".toByteArray(Charsets.UTF_8)
        var totalLen = tail.size + 1
        while (true) {
            val prefixLen = totalLen.toString().length
            val computed = prefixLen + tail.size
            if (computed == totalLen) break
            totalLen = computed
        }
        val prefix = totalLen.toString().toByteArray(Charsets.US_ASCII)
        return prefix + tail
    }

    private fun isPureAscii(s: String): Boolean {
        for (c in s) {
            if (c.code < 0x20 || c.code > 0x7E) return false
        }
        return true
    }

    private fun toAsciiTruncated(raw: String, maxBytes: Int): String {
        val sb = StringBuilder(minOf(raw.length, maxBytes))
        for (c in raw) {
            if (sb.length >= maxBytes) break
            sb.append(if (c.code in 0x20..0x7E) c else '_')
        }
        return sb.toString().ifEmpty { "entry" }
    }

    private fun putAsciiBytes(buf: ByteArray, offset: Int, maxLen: Int, value: String) {
        val bytes = value.toByteArray(Charsets.US_ASCII)
        val count = minOf(bytes.size, maxLen)
        bytes.copyInto(buf, offset, 0, count)
    }

    private fun putOctal(buf: ByteArray, offset: Int, width: Int, value: Long) {
        val digits = width - 1
        val oct = value.toString(8).padStart(digits, '0').takeLast(digits)
        oct.toByteArray(Charsets.US_ASCII).copyInto(buf, offset)
        buf[offset + digits] = 0
    }

    private class CountingDigestOutputStream(private val delegate: OutputStream) : OutputStream() {
        private val md = MessageDigest.getInstance("SHA-256")
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            md.update(b.toByte())
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            md.update(b, off, len)
            bytesWritten += len
        }

        override fun flush() = delegate.flush()

        override fun close() = delegate.close()

        fun digestHex(): String = md.digest().joinToString("") { "%02x".format(it) }
    }
}
