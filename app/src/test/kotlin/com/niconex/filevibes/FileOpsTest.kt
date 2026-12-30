package com.niconex.filevibes

import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.LocalFs
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.ops.Archives
import com.niconex.filevibes.ops.FileOps
import com.niconex.filevibes.ops.IntoItself
import com.niconex.filevibes.ops.Meter
import com.niconex.filevibes.ops.OnConflict
import com.niconex.filevibes.ops.Trash
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files

class FileOpsTest {
    @get:Rule val tmp = TemporaryFolder()
    private lateinit var a: LocalFs
    private lateinit var b: LocalFs
    private val meter = Meter()
    private val fsOf: (String) -> Fs = { if (it == "a") a else b }
    private val ops = FileOps(meter, fsOf)

    @Before fun setUp() {
        a = LocalFs("a", tmp.newFolder("a"))
        b = LocalFs("b", tmp.newFolder("b"))
    }

    private fun write(fs: LocalFs, path: String, text: String) = File(fs.root, path).apply { parentFile!!.mkdirs(); writeText(text) }
    private fun read(fs: LocalFs, path: String) = File(fs.root, path).readText()
    private fun at(fs: LocalFs, path: String): Entry = fs.stat(path)!!
    private fun all(fs: LocalFs) = fs.root.walk().filter { it.isFile }.map { it.relativeTo(fs.root).path }.sorted().toList()

    @Test fun copiesATreeAndKeepsDates() {
        write(a, "d/x.txt", "x").setLastModified(1_000_000_000_000)
        write(a, "d/e/y.txt", "yy")
        ops.copy(listOf(at(a, "/d")), Loc("b", "/"), OnConflict.KeepBoth, move = false)
        assertEquals(listOf("d/e/y.txt", "d/x.txt"), all(b))
        assertEquals(1_000_000_000_000, File(b.root, "d/x.txt").lastModified())
        assertEquals(3L to 3L, meter.bytes to meter.totalBytes)
        assertEquals(2, all(a).size)
    }

    @Test fun conflicts() {
        fun reset() { b.root.deleteRecursively(); b.root.mkdir(); write(a, "f", "new"); write(b, "f", "old") }
        reset()
        ops.copy(listOf(at(a, "/f")), Loc("b", "/"), OnConflict.KeepBoth, move = false)
        assertEquals("old" to "new", read(b, "f") to read(b, "f (2)"))
        reset()
        ops.copy(listOf(at(a, "/f")), Loc("b", "/"), OnConflict.Replace, move = true)
        assertEquals("new", read(b, "f"))
        assertFalse(File(a.root, "f").exists())
        reset()
        // What was skipped wasn't moved either, so it stays.
        ops.copy(listOf(at(a, "/f")), Loc("b", "/"), OnConflict.Skip, move = true)
        assertEquals("old" to "new", read(b, "f") to read(a, "f"))
    }

    @Test fun aSkippedFileKeepsItsFolderOnAMove() {
        write(a, "d/f", "new"); write(a, "d/g", "g"); write(b, "d/f", "old")
        ops.copy(listOf(at(a, "/d")), Loc("b", "/"), OnConflict.Skip, move = true)
        assertEquals(listOf("d/f"), all(a))
        assertEquals(listOf("d/f", "d/g"), all(b))
    }

    @Test fun copyingOntoItselfMakesACopy() {
        write(a, "f", "1")
        ops.copy(listOf(at(a, "/f")), Loc("a", "/"), OnConflict.Replace, move = false)
        assertEquals(listOf("f", "f (2)"), all(a))
    }

    @Test fun aFolderCantGoInsideItself() {
        write(a, "d/e/f", "1")
        assertThrows(IntoItself::class.java) { ops.copy(listOf(at(a, "/d")), Loc("a", "/d/e"), OnConflict.KeepBoth, move = true) }
    }

    @Test fun aBrokenReplaceLeavesTheOriginal() {
        write(b, "f", "old")
        val broken = object : InputStream() { override fun read(): Int = throw IOException("gone") }
        assertThrows(IOException::class.java) { ops.write(Loc("b", "/f"), 3, 0, replacing = true) { broken } }
        assertThrows(IOException::class.java) { ops.write(Loc("b", "/f"), 3, 0, replacing = true) { "n".byteInputStream() } }
        assertEquals(listOf("f"), all(b))
        assertEquals("old", read(b, "f"))
    }

    @Test fun deletingALinkSparesItsTarget() {
        write(a, "keep/f", "1")
        File(a.root, "d").mkdir()
        Files.createSymbolicLink(File(a.root, "d/link").toPath(), File(a.root, "keep").toPath())
        ops.delete(listOf(at(a, "/d")))
        assertFalse(File(a.root, "d").exists())
        assertEquals("1", read(a, "keep/f"))
    }

    @Test fun trashAndBack() {
        write(a, "d/f", "1")
        Trash.put(a, at(a, "/d/f"))
        write(a, "d/f", "2")
        val item = Trash.list(a).single()
        assertEquals("/d/f (2)", Trash.restore(a, item).path)
        assertEquals("1", read(a, "d/f (2)"))
        assertTrue(Trash.list(a).isEmpty())
        Trash.put(a, at(a, "/d"))
        Trash.expire(a)
        assertEquals(1, Trash.list(a).size)
        Trash.expire(a, System.currentTimeMillis() + 31L * 86_400_000)
        assertTrue(Trash.list(a).isEmpty())
    }

    @Test fun zipThereAndBack() {
        write(a, "d/x", "x".repeat(5000)); write(a, "d/e/y", "y")
        val archives = Archives(meter, tmp.newFolder("cache"), fsOf)
        archives.zip(listOf(at(a, "/d")), Loc("b", "/d.zip"))
        val dir = archives.extract(at(b, "/d.zip"), Loc("b", "/"))
        assertEquals("/d", dir.path)
        assertEquals(listOf("d.zip", "d/d/e/y", "d/d/x"), all(b))
        // The second time finds the folder taken.
        assertEquals("/d (2)", archives.extract(at(b, "/d.zip"), Loc("b", "/")).path)
    }
}
