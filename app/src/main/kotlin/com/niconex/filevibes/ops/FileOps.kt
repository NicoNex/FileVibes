package com.niconex.filevibes.ops

import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.Loc
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.util.UUID

/** What to do with a file whose name is taken. Folders of the same name merge, and it applies inside them. */
enum class OnConflict { KeepBoth, Replace, Skip }

/** How far a piece of work got. Written by the thread doing it, read by the interface. */
class Meter(private val alive: () -> Unit = {}) {
    @Volatile var totalBytes = 0L
    @Volatile var totalFiles = 0
    @Volatile var bytes = 0L
    @Volatile var files = 0
    @Volatile var skipped = 0
    @Volatile var current = ""

    /** Throws when the user cancelled: called between any two steps. */
    fun check() = alive()

    fun watch(stream: InputStream): InputStream = object : InputStream() {
        override fun read() = stream.read().also { if (it >= 0) bytes++ }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            check()
            return stream.read(b, off, len).also { if (it > 0) bytes += it }
        }
        override fun close() = stream.close()
    }
}

/** Copying, moving and deleting across any two mounts. */
class FileOps(private val meter: Meter, private val fsOf: (String) -> Fs) {
    private val Loc.fs get() = fsOf(mount)

    /** Adds what [entries] hold to the meter's totals. */
    fun measure(entries: List<Entry>) {
        for (e in entries) {
            meter.check()
            if (e.isDir && !e.isLink) measure(e.loc.fs.list(e.loc.path))
            else {
                meter.totalFiles++
                meter.totalBytes += e.size
            }
        }
    }

    /** Returns where each of [entries] ended up; the skipped ones are left out. */
    fun copy(entries: List<Entry>, to: Loc, onConflict: OnConflict, move: Boolean): List<Loc> {
        entries.firstOrNull { it.isDir && to in it.loc }?.let { throw IntoItself(it.name) }
        val pending = if (move) entries.filter { it.loc.parent != to } else entries
        // On one disk a move is a rename, and nothing needs counting.
        val left = ArrayList<Entry>()
        val done = ArrayList<Loc>()
        for (e in pending) {
            val target = to.child(e.name)
            if (move && e.loc.mount == to.mount && to.fs.stat(target.path) == null) {
                meter.current = e.name
                val renamed = try {
                    to.fs.rename(e.loc.path, target.path)
                    true
                } catch (_: IOException) {
                    false // another share, another export: copied below
                }
                if (renamed) {
                    done += target
                    continue
                }
            }
            left += e
        }
        measure(left)
        for (e in left) copyOne(e, to, onConflict, move, top = true)?.let { done += it }
        return done
    }

    /** The place [e] was copied to, or null when it, or anything inside it, was skipped. */
    private fun copyOne(e: Entry, dir: Loc, onConflict: OnConflict, move: Boolean, top: Boolean = false): Loc? {
        meter.check()
        meter.current = e.name
        val fs = dir.fs
        var target = dir.child(e.name)
        val there = fs.stat(target.path)
        val numbered = there != null && (target == e.loc || there.isDir != e.isDir || (onConflict == OnConflict.KeepBoth && (!e.isDir || top)))
        if (numbered) target = dir.child(freeName(e.name, e.isDir) { fs.stat(dir.child(it).path) != null })

        if (e.isDir) {
            // A link to a folder may lead anywhere, even back up here.
            if (e.isLink) {
                meter.skipped++
                return null
            }
            if (there == null || numbered) fs.mkdir(target.path)
            val children = e.loc.fs.list(e.loc.path)
            val whole = children.map { copyOne(it, target, onConflict, move) != null }.all { it }
            if (move && whole) e.loc.fs.delete(e.loc.path, true)
            return target.takeIf { whole || top }
        }

        if (there != null && !numbered && onConflict == OnConflict.Skip) {
            meter.skipped++
            meter.files++
            meter.bytes += e.size
            return null
        }
        write(target, e.size, e.modified, replacing = there != null && !numbered) { e.loc.fs.read(e.loc.path) }
        if (move) e.loc.fs.delete(e.loc.path, false)
        meter.files++
        return target
    }

    /**
     * Writes a file under a passing name and gives it its own once complete, so neither a cancel nor a dropped
     * connection leaves half a file, or takes the one being replaced. [size] -1 is unknown.
     */
    fun write(target: Loc, size: Long, modified: Long, replacing: Boolean, open: () -> InputStream) {
        val fs = target.fs
        val temp = target.parent!!.child(".fv-${UUID.randomUUID().toString().take(8)}.part")
        val before = meter.bytes
        try {
            open().use { fs.put(temp.path, meter.watch(it), size, modified) }
            meter.check()
            val got = meter.bytes - before
            if (size >= 0 && got != size) throw IOException("Got $got of $size bytes of ${target.name}")
            if (replacing) fs.delete(target.path, false)
            fs.rename(temp.path, target.path)
        } catch (e: Throwable) {
            runCatching { fs.delete(temp.path, false) }
            throw e
        }
    }

    fun delete(entries: List<Entry>) {
        for (e in entries) {
            meter.check()
            meter.current = e.name
            val fs = e.loc.fs
            // A link goes as itself; what it points to stays.
            if (e.isDir && !e.isLink) delete(fs.list(e.loc.path))
            try {
                fs.delete(e.loc.path, e.isDir && !e.isLink)
            } catch (_: FileNotFoundException) {
                // Gone already is what was asked for.
            }
            meter.files++
        }
    }
}

class IntoItself(val name: String) : IOException("$name can't go inside itself")
