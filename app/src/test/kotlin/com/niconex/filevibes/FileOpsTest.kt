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
import com.niconex.filevibes.ops.outermost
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

    @Test fun aCopyIsNewHereHoweverOldItsContents() {
        write(a, "old.txt", "x").setLastModified(1_000_000_000_000)
        val before = System.currentTimeMillis() - 5_000
        ops.copy(listOf(at(a, "/old.txt")), Loc("b", "/"), OnConflict.KeepBoth, move = false)
        val copy = at(b, "/old.txt")
        assertEquals(1_000_000_000_000, copy.modified)
        assertTrue(copy.added > before)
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
        assertEquals("/d.zip", archives.zip(listOf(at(a, "/d")), Loc("b", "/"), "d.zip").path)
        val dir = archives.extract(at(b, "/d.zip"), Loc("b", "/"))
        assertEquals("/d", dir.path)
        assertEquals(listOf("d.zip", "d/d/e/y", "d/d/x"), all(b))
        // The second time finds the folder taken.
        assertEquals("/d (2)", archives.extract(at(b, "/d.zip"), Loc("b", "/")).path)
    }

    @Test fun twoOfOneNameFromDifferentFoldersAreBothKept() {
        for (move in listOf(false, true)) for (how in OnConflict.entries) {
            a.root.deleteRecursively(); a.root.mkdir(); b.root.deleteRecursively(); b.root.mkdir()
            write(a, "x/f", "1"); write(a, "y/F", "2"); write(a, "x/d/f", "3"); write(a, "y/d/f", "4"); write(b, "old", "5")
            ops.copy(listOf(at(a, "/x/f"), at(a, "/y/F"), at(a, "/x/d"), at(a, "/y/d")), Loc("b", "/"), how, move)
            assertEquals("$move $how", listOf("1", "2", "3", "4", "5"), all(b).map { read(b, it) }.sorted())
        }
    }

    @Test fun renamesManyThroughEachOther() {
        for (i in 1..3) write(a, "T $i", "$i")
        ops.rename(listOf(3, 1, 2).map { at(a, "/T $it") }, listOf("T 1", "T 2", "T 3"))
        assertEquals(listOf("3", "1", "2"), (1..3).map { read(a, "T $it") })
        write(a, "taken", "t")
        assertThrows(java.nio.file.FileAlreadyExistsException::class.java) { ops.rename(listOf(at(a, "/T 1"), at(a, "/T 2")), listOf("new", "taken")) }
        assertEquals(listOf("T 1", "T 2", "T 3", "taken"), all(a))
    }

    @Test fun aFailedSwapLosesNeitherFile() {
        write(b, "f", "old")
        val stuck = object : Fs by b {
            override fun rename(from: String, to: String) = if (from.endsWith(".part")) throw IOException("gone") else b.rename(from, to)
        }
        assertThrows(IOException::class.java) { FileOps(meter) { stuck }.write(Loc("b", "/f"), 3, 0, replacing = true) { "new".byteInputStream() } }
        assertEquals("old", read(b, "f"))
        assertEquals(listOf("f"), all(b))
    }

    @Test fun whatIsInsideAChosenFolderGoesWithIt() {
        write(a, "d/e/f", "1"); write(a, "dd", "2")
        assertEquals(listOf("/d", "/dd"), listOf(at(a, "/d"), at(a, "/d/e"), at(a, "/d/e/f"), at(a, "/dd")).outermost().map { it.loc.path })
    }

    @Test fun tarLinksAndHoles() {
        val src = tmp.newFolder("src")
        File(src, "a").writeText("hello")
        Files.createLink(File(src, "b").toPath(), File(src, "a").toPath())
        Files.createSymbolicLink(File(src, "c").toPath(), File("a").toPath())
        java.io.RandomAccessFile(File(src, "sparse"), "rw").use { it.setLength(3_000_000); it.seek(1_000_000); it.write(7) }
        val made = ProcessBuilder("tar", "-S", "-czf", File(a.root, "t.tar.gz").path, "-C", src.path, "a", "b", "c", "sparse").inheritIO().start().waitFor()
        assertEquals(0, made)
        val m = Meter()
        Archives(m, tmp.newFolder("cache2"), fsOf).extract(at(a, "/t.tar.gz"), Loc("b", "/"))
        assertEquals(listOf("t/a", "t/b", "t/sparse"), all(b))
        assertEquals("hello", read(b, "t/b"))
        assertEquals(3_000_000, File(b.root, "t/sparse").length())
        assertEquals(1, m.skipped)
    }
}
