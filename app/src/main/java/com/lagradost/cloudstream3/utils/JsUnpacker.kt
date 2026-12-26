package com.lagradost.cloudstream3.utils

/**
 * Unpacks Dean Edwards "packer" JavaScript, the obfuscation many video
 * hosts wrap their player config in:
 * `eval(function(p,a,c,k,e,d){...}('payload',radix,count,'words'.split('|'),0,{}))`
 * Written from the format itself; returns null when the input is not
 * packed or cannot be decoded.
 */
class JsUnpacker(private val packed: String) {

    fun unpack(): String? {
        val args = parseArgs(packed) ?: return null
        val (payload, radix, count, words) = args
        if (radix !in 2..62 || count < 0) return null
        val dictionary = HashMap<String, String>()
        for (index in 0 until count) {
            val key = encode(index, radix)
            dictionary[key] = words.getOrNull(index)?.takeIf { it.isNotEmpty() } ?: key
        }
        return TOKEN.replace(payload) { match ->
            dictionary[match.value] ?: match.value
        }
    }

    private data class Args(
        val payload: String,
        val radix: Int,
        val count: Int,
        val words: List<String>,
    )

    private fun parseArgs(text: String): Args? {
        // The argument list is the last (...) group: ('...',radix,count,'...'.split('|'),...)
        val start = text.lastIndexOf("}(")
        if (start < 0) return null
        var i = start + 2
        fun skipSpace() {
            while (i < text.length && text[i].isWhitespace()) i++
        }
        fun readString(): String? {
            skipSpace()
            if (i >= text.length || (text[i] != '\'' && text[i] != '"')) return null
            val quote = text[i++]
            val out = StringBuilder()
            while (i < text.length) {
                val c = text[i++]
                when {
                    c == '\\' && i < text.length -> {
                        val next = text[i++]
                        out.append(
                            when (next) {
                                'n' -> '\n'
                                't' -> '\t'
                                'r' -> '\r'
                                else -> next
                            }
                        )
                    }
                    c == quote -> return out.toString()
                    else -> out.append(c)
                }
            }
            return null
        }
        fun readInt(): Int? {
            skipSpace()
            val begin = i
            while (i < text.length && text[i].isDigit()) i++
            if (begin == i) return null
            return text.substring(begin, i).toIntOrNull()
        }
        fun expect(c: Char): Boolean {
            skipSpace()
            if (i < text.length && text[i] == c) {
                i++
                return true
            }
            return false
        }
        val payload = readString() ?: return null
        if (!expect(',')) return null
        val radix = readInt() ?: return null
        if (!expect(',')) return null
        val count = readInt() ?: return null
        if (!expect(',')) return null
        val wordsText = readString() ?: return null
        return Args(payload, radix, count, wordsText.split('|'))
    }

    private fun encode(value: Int, radix: Int): String {
        if (value == 0) return "0"
        val digits = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        var remaining = value
        val out = StringBuilder()
        while (remaining > 0) {
            out.append(digits[remaining % radix])
            remaining /= radix
        }
        return out.reverse().toString()
    }

    private companion object {
        val TOKEN = Regex("""\b[0-9a-zA-Z_]+\b""")
    }
}
