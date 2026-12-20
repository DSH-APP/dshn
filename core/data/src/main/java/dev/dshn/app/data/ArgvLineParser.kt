package dev.dshn.app.data

/**
 * Splits a shell-style argument string into tokens while preserving single-quoted and
 * double-quoted segments (and backslash escapes outside single quotes).
 * Used by Device Lab custom ADB/Root command inputs and custom ACP agent args fields.
 */
fun parseArgvLine(raw: String): List<String> {
    val out = mutableListOf<String>()
    val buf = StringBuilder()
    var tokenStarted = false
    var inSingle = false
    var inDouble = false
    var i = 0
    while (i < raw.length) {
        val c = raw[i]
        when {
            inSingle -> {
                if (c == '\'') {
                    inSingle = false
                } else {
                    buf.append(c)
                }
            }
            inDouble -> {
                if (c == '"') {
                    inDouble = false
                } else if (c == '\\' && i + 1 < raw.length) {
                    buf.append(raw[i + 1])
                    i++
                } else {
                    buf.append(c)
                }
            }
            c == '\'' -> {
                inSingle = true
                tokenStarted = true
            }
            c == '"' -> {
                inDouble = true
                tokenStarted = true
            }
            c == '\\' && i + 1 < raw.length -> {
                tokenStarted = true
                buf.append(raw[i + 1])
                i++
            }
            c.isWhitespace() -> {
                if (tokenStarted) {
                    out.add(buf.toString())
                    buf.setLength(0)
                    tokenStarted = false
                }
            }
            else -> {
                tokenStarted = true
                buf.append(c)
            }
        }
        i++
    }
    if (tokenStarted) {
        out.add(buf.toString())
    }
    return out
}

/**
 * Inverse of [parseArgvLine] for editing fields: wraps any argument containing whitespace,
 * quotes, or backslashes (or empty strings) in double quotes with minimal escaping.
 */
fun formatArgvLine(args: List<String>): String = args.joinToString(" ") { arg ->
    val needsQuote = arg.isEmpty() || arg.any { it.isWhitespace() || it == '"' || it == '\'' || it == '\\' }
    if (!needsQuote) {
        arg
    } else {
        buildString {
            append('"')
            for (c in arg) {
                if (c == '"' || c == '\\') append('\\')
                append(c)
            }
            append('"')
        }
    }
}
