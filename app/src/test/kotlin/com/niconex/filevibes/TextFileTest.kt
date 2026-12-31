package com.niconex.filevibes

import com.niconex.filevibes.ops.TextFile
import com.niconex.filevibes.ops.columns
import com.niconex.filevibes.ops.edited
import com.niconex.filevibes.ops.lineStarts
import java.nio.charset.CharacterCodingException
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TextFileTest {
    private fun same(bytes: ByteArray) = TextFile.read(bytes).let { assertArrayEquals(bytes, it.bytes(it.text)) }

    @Test fun `an untouched file is saved byte for byte`() {
        same("Host nas\n\tUser me\n".toByteArray())
        same("a\r\nb\r\n".toByteArray())
        same("a\r\nb\nc\rd".toByteArray())
        same("a\r\r\nb\r\n".toByteArray())
        same("perch\u00e9".toByteArray(Charsets.ISO_8859_1))
        same(byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "ciao\r\n".toByteArray(Charsets.UTF_16LE))
        same(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x41))
        same(byteArrayOf(0xFF.toByte(), 0xFE.toByte(), 0x00, 0xD8.toByte(), 0x41, 0x00))
        same(ByteArray(0))
        same(ByteArray(1024) { it.toByte() })
    }

    @Test fun `new lines are spelled like the others`() =
        assertEquals("a\r\nb\r\nc", TextFile.read("a\r\nb".toByteArray()).bytes("a\nb\nc").decodeToString())

    @Test fun `what an old encoding lacks is refused`() {
        val old = TextFile.read(byteArrayOf(0xE9.toByte()))
        assertEquals("\u00e9", old.text)
        assertThrows(CharacterCodingException::class.java) { old.bytes("\u00e9\u20ac") }
    }

    @Test fun `binaries are told apart`() {
        assertFalse(TextFile.isText(byteArrayOf(0x7F, 0x45, 0x4C, 0x46, 2, 1, 1, 0)))
        assertTrue(TextFile.isText("\u001b[31mred".toByteArray()))
    }

    @Test fun `line starts follow every edit`() {
        val random = Random(1)
        var text = "a\nbc\n\nd"
        var starts = lineStarts(text)
        repeat(2000) {
            val at = random.nextInt(text.length + 1)
            val gone = random.nextInt(minOf(5, text.length - at) + 1)
            val added = String(CharArray(random.nextInt(5)) { "x\n".random(random) })
            text = text.replaceRange(at, at + gone, added)
            starts = starts.edited(at, gone, added)
            assertArrayEquals(lineStarts(text), starts)
        }
        assertEquals(11, columns("\n\tab\tc", 1, 6))
    }
}
