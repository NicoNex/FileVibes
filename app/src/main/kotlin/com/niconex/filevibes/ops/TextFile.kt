package com.niconex.filevibes.ops

import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/** A text and how its file spells it, so that saving changes only what was typed. */
class TextFile private constructor(val text: String, private val charset: Charset, private val crlf: Boolean) {
    /** @throws CharacterCodingException if the file's encoding, neither UTF-8 nor UTF-16, lacks something in [now]. */
    fun bytes(now: String): ByteArray {
        val out = if (crlf) now.replace("\r\n", "\n").replace("\n", "\r\n") else now
        // Turning the file to UTF-8 instead would garble one that is UTF-8 already but for a stray byte.
        if (charset == Charsets.ISO_8859_1 && out.any { it > '\u00ff' }) throw CharacterCodingException()
        return out.toByteArray(charset)
    }

    companion object {
        private fun marked(bytes: ByteArray) = when {
            bytes.size < 2 -> null
            bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte() -> Charsets.UTF_16LE
            bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte() -> Charsets.UTF_16BE
            else -> null
        }

        /** Whether a file that starts with [head] holds text, whatever its name says. */
        fun isText(head: ByteArray) = marked(head) != null || head.none { it == 0.toByte() } &&
            head.count { it in 1..31 && it.toInt().toChar() !in "\t\n\r\u000c\u001b" } * 100 <= head.size

        /** Anything can be read as text, and saved again without harm to what wasn't touched. */
        fun read(bytes: ByteArray): TextFile {
            var charset = marked(bytes) ?: Charsets.UTF_8
            val text = try {
                charset.newDecoder().decode(ByteBuffer.wrap(bytes)).toString()
            } catch (_: CharacterCodingException) {
                // Has a character for every byte, so nothing is lost on the way back.
                charset = Charsets.ISO_8859_1
                String(bytes, charset)
            }
            val crlf = text.contains("\r\n") && Regex("(?<!\r)\n|\r(?!\n)").find(text) == null
            return TextFile(if (crlf) text.replace("\r\n", "\n") else text, charset, crlf)
        }
    }
}

/** Characters to a tab. */
const val TAB = 4

/** Where each line of [text] starts. */
fun lineStarts(text: String): IntArray {
    val starts = IntArray(text.count { it == '\n' } + 1)
    for (i in 1 until starts.size) starts[i] = text.indexOf('\n', starts[i - 1]) + 1
    return starts
}

/** These line starts after [added] took the place of the [gone] characters at [at]: far cheaper than counting again. */
fun IntArray.edited(at: Int, gone: Int, added: CharSequence): IntArray {
    fun upTo(offset: Int) = binarySearch(offset).let { if (it < 0) -it - 1 else it + 1 }
    val before = upTo(at)
    val after = upTo(at + gone)
    val new = added.indices.filter { added[it] == '\n' }
    return IntArray(before + new.size + size - after) {
        when {
            it < before -> this[it]
            it < before + new.size -> at + new[it - before] + 1
            else -> this[it - before - new.size + after] + added.length - gone
        }
    }
}

/** How many characters wide [text] is between [from] and [to]. */
fun columns(text: CharSequence, from: Int, to: Int) = to - from + (TAB - 1) * (from until to).count { text[it] == '\t' }
