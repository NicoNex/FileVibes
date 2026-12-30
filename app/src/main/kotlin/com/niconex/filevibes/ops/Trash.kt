package com.niconex.filevibes.ops

import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.LocalFs
import com.niconex.filevibes.fs.Loc
import java.io.File
import java.io.IOException

/** Something in the trash: [entry] is where it is now, [origin] where it was. */
data class Trashed(val entry: Entry, val origin: Loc, val at: Long)

/**
 * A folder on each volume, so binning is a rename. Every item gets a folder of its own, named after the moment, with the
 * item in it and an "origin" file beside it holding the path it came from.
 */
object Trash {
    const val DIR = ".FileVibesTrash"
    const val KEEP_DAYS = 30
    private const val ORIGIN = ".origin"

    fun put(fs: LocalFs, entry: Entry): Trashed {
        val bin = File(fs.root, DIR)
        if (!bin.isDirectory && !bin.mkdir()) throw IOException("Can't create the trash on this disk")
        File(bin, ".nomedia").createNewFile()
        val now = System.currentTimeMillis()
        val slot = generateSequence(0) { it + 1 }.map { File(bin, "$now-$it") }.first { it.mkdir() }
        val here = Loc(fs.id, "/$DIR/${slot.name}/${entry.name}")
        try {
            File(slot, ORIGIN).writeText(entry.loc.path)
            fs.rename(entry.loc.path, here.path)
        } catch (e: IOException) {
            File(slot, ORIGIN).delete()
            slot.delete()
            throw e
        }
        return Trashed(entry.copy(loc = here), entry.loc, now)
    }

    fun list(fs: LocalFs): List<Trashed> = File(fs.root, DIR).listFiles().orEmpty().filter { it.isDirectory }.mapNotNull { slot ->
        val origin = File(slot, ORIGIN).takeIf { it.exists() }?.readText() ?: return@mapNotNull null
        val name = slot.list().orEmpty().firstOrNull { it != ORIGIN } ?: return@mapNotNull null
        val entry = fs.stat("/$DIR/${slot.name}/$name") ?: return@mapNotNull null
        Trashed(entry, Loc(fs.id, origin), slot.name.substringBefore('-').toLongOrNull() ?: 0)
    }

    /** Puts [item] back, beside whatever took its name since. */
    fun restore(fs: LocalFs, item: Trashed): Loc {
        val dir = item.origin.parent!!
        fs.file(dir.path).mkdirs()
        val name = freeName(item.origin.name, item.entry.isDir) { fs.stat(dir.child(it).path) != null }
        val back = dir.child(name)
        fs.rename(item.entry.loc.path, back.path)
        drop(fs, item)
        return back
    }

    /** Removes the item's slot, with whatever is left in it. */
    fun drop(fs: LocalFs, item: Trashed) {
        val slot = item.entry.loc.parent!!
        // Nothing but a slot of the trash is ever deleted this way.
        require(slot.parent?.path == "/$DIR")
        fs.file(slot.path).deleteRecursively()
    }

    fun expire(fs: LocalFs, now: Long = System.currentTimeMillis()) =
        list(fs).filter { it.at > 0 && now - it.at > KEEP_DAYS * 86_400_000L }.forEach { drop(fs, it) }
}
