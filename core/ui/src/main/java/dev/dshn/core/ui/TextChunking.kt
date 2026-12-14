package dev.dshn.core.ui

/**
 * Splits arbitrarily long text (such as 50k+ char reasoning traces or large tool logs) into
 * bounded chunks so no single Compose [androidx.compose.material3.Text] node can exceed
 * Compose's packed `Constraints` max finite height (~262,142 px) or stall the UI thread.
 *
 * Splits prefer paragraph boundaries (`\n\n`), then line breaks (`\n`), then whitespace, and
 * never split UTF-16 surrogate pairs.
 */
fun chunkTextForCompose(text: String, maxChunkChars: Int = 1_600): List<String> {
    require(maxChunkChars >= 64) { "maxChunkChars must be >= 64" }
    if (text.isEmpty()) return emptyList()
    if (text.length <= maxChunkChars) return listOf(text)

    val chunks = ArrayList<String>((text.length / maxChunkChars) + 2)
    val len = text.length
    var start = 0
    while (start < len) {
        val remaining = len - start
        if (remaining <= maxChunkChars) {
            chunks.add(text.substring(start, len))
            break
        }
        val limit = start + maxChunkChars
        val minPreferred = start + (maxChunkChars / 2)

        var cut = findLastBreak(text, minPreferred, limit, "\n\n")
        if (cut < 0) cut = findLastChar(text, minPreferred, limit, '\n')
        if (cut < 0) cut = findLastWhitespace(text, minPreferred, limit)
        if (cut <= start) cut = limit

        // Never split in the middle of a UTF-16 surrogate pair.
        if (cut in (start + 1) until len && Character.isHighSurrogate(text[cut - 1]) && Character.isLowSurrogate(text[cut])) {
            cut -= 1
            if (cut <= start) cut = (start + 2).coerceAtMost(len)
        }

        val segment = text.substring(start, cut).trimEnd('\r', '\n')
        if (segment.isNotEmpty()) {
            chunks.add(segment)
        }
        start = cut
        while (start < len && (text[start] == '\n' || text[start] == '\r')) {
            start++
        }
    }
    return if (chunks.isEmpty()) listOf(text) else chunks
}

private fun findLastBreak(text: String, minIndex: Int, maxIndex: Int, delim: String): Int {
    val searchStart = (maxIndex - delim.length).coerceAtLeast(minIndex)
    val idx = text.lastIndexOf(delim, startIndex = searchStart)
    return if (idx >= minIndex) idx else -1
}

private fun findLastChar(text: String, minIndex: Int, maxIndex: Int, target: Char): Int {
    for (i in (maxIndex - 1) downTo minIndex) {
        if (text[i] == target) return i
    }
    return -1
}

private fun findLastWhitespace(text: String, minIndex: Int, maxIndex: Int): Int {
    for (i in (maxIndex - 1) downTo minIndex) {
        if (text[i].isWhitespace()) return i + 1
    }
    return -1
}
