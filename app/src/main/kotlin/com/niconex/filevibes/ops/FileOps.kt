package com.niconex.filevibes.ops

import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.Loc
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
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

    /** What this run made. Two files of one name from different folders are both wanted, whatever is to happen to older ones. */
    private val made = HashSet<Loc>()

    /** Many disks ignore case, so "A.jpg" may be the "a.jpg" made a moment ago. */
    private fun Loc.key() = copy(path = path.lowercase())

    /** Names in the folders written to, in lower case. Asking about each file instead costs a trip to the server, or a whole listing. */
    private val names = HashMap<Loc, HashSet<String>>()

    private fun existing(dir: Loc, name: String): Entry? {
        val known = names.getOrPut(dir) { dir.fs.list(dir.path).mapTo(HashSet()) { it.name.lowercase() } }
        return if (name.lowercase() in known) dir.fs.stat(dir.child(name).path) else null
    }

    private fun made(place: Loc) {
        made += place.key()
        names[place.parent!!]?.add(place.name.lowercase())
    }

    /** What the folders were found to hold when measured, for the walk that follows. */
    private val children = HashMap<Loc, List<Entry>>()
    fun childrenOf(e: Entry): List<Entry> = children.remove(e.loc) ?: e.loc.fs.list(e.loc.path)

    /** Adds what [entries] hold to the meter's totals; [keep] when they are walked again afterwards. */
    fun measure(entries: List<Entry>, keep: Boolean = true) {
        for (e in entries) {
            meter.check()
            if (e.isTree) measure(e.loc.fs.list(e.loc.path).also { if (keep) children[e.loc] = it }, keep)
            else {
                meter.totalFiles++
                meter.totalBytes += e.size.coerceAtLeast(0)
            }
        }
    }

    /** Returns where each of [entries] ended up; the skipped ones are left out. */
    fun copy(entries: List<Entry>, to: Loc, onConflict: OnConflict, move: Boolean): List<Loc> {
        entries.firstOrNull { it.isDir && to in it.loc }?.let { throw IntoItself(it.name) }
        made.clear()
        names.clear()
        val pending = if (move) entries.filter { it.loc.parent != to } else entries
        // On one disk a move is a rename, and nothing needs counting.
        val left = ArrayList<Entry>()
        val done = ArrayList<Loc>()
        for (e in pending) {
            val target = to.child(e.name)
            if (move && e.loc.mount == to.mount && existing(to, e.name) == null) {
                meter.current = e.name
                val renamed = try {
                    to.fs.rename(e.loc.path, target.path)
                    true
                } catch (_: IOException) {
                    false // another share, another export: copied below
                }
                if (renamed) {
                    made(target)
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
        val there = existing(dir, e.name)
        val ours = generateSequence(target.key()) { it.parent }.any { it in made }
        val numbered = there != null && (target == e.loc || there.isDir != e.isDir || (!e.isDir && ours) || (onConflict == OnConflict.KeepBoth && (!e.isDir || top)))
        if (numbered) target = dir.child(freeName(e.name, e.isDir) { existing(dir, it) != null })

        if (e.isDir) {
            if (!e.isTree) {
                meter.skipped++
                return null
            }
            if (there == null || numbered) {
                fs.mkdir(target.path)
                made(target)
                names[target] = HashSet()
            }
            val whole = childrenOf(e).map { copyOne(it, target, onConflict, move) != null }.all { it }
            if (move && whole) {
                // Some servers delete a folder with all it holds, and more may have turned up in it since it was listed.
                if (e.loc.fs.list(e.loc.path).isEmpty()) e.loc.fs.delete(e.loc.path, true) else meter.skipped++
            }
            return target.takeIf { whole || top }
        }

        if (there != null && !numbered && onConflict == OnConflict.Skip) {
            meter.skipped++
            meter.files++
            meter.bytes += e.size.coerceAtLeast(0)
            return null
        }
        write(target, e.size, e.modified, replacing = there != null && !numbered) { e.loc.fs.read(e.loc.path) }
        made(target)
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
        val temp = passing(target, "part")
        val before = meter.bytes
        try {
            // The old one may be a key or a password, not to be seen by others on the server even for a moment.
            if (replacing) fs.createPrivate(temp.path)
            open().use { fs.put(temp.path, meter.watch(it), size, modified) }
            meter.check()
            val got = meter.bytes - before
            if (size >= 0 && got != size) throw IOException("Got $got of $size bytes of ${target.name}")
            if (replacing) replace(target, temp) else fs.rename(temp.path, target.path)
        } catch (e: Throwable) {
            runCatching { fs.delete(temp.path, false) }
            throw e
        }
    }

    private fun passing(beside: Loc, ext: String) = beside.parent!!.child(".fv-${UUID.randomUUID().toString().take(8)}.$ext")

    /** Puts [temp] in the place of [target], which stays under another name until that has worked. */
    private fun replace(target: Loc, temp: Loc) {
        val fs = target.fs
        runCatching { fs.likeness(temp.path, target.path) }
        // Should the connection drop halfway, the old file is still there, and to be seen.
        val old = fs.freeIn(target.parent!!, target.name + ".old", false)
        fs.rename(target.path, old.path)
        try {
            fs.rename(temp.path, target.path)
        } catch (e: Throwable) {
            runCatching { fs.rename(old.path, target.path) }
            throw e
        }
        runCatching { fs.delete(old.path, false) }
    }

    /** Writes [bytes] over the file [e]. */
    fun save(e: Entry, bytes: ByteArray) {
        // shortcut: what a link points to is overwritten in place, without a copy to go back to; resolve links if that ever bites
        if (e.isLink) e.loc.fs.put(e.loc.path, bytes.inputStream(), bytes.size.toLong(), 0)
        else write(e.loc, bytes.size.toLong(), 0, replacing = true) { bytes.inputStream() }
    }

    /** Gives [entries] their new [names], all or none; one may take the name another is giving up. */
    fun rename(entries: List<Entry>, names: List<String>) {
        val todo = entries.zip(names).filter { (e, name) -> e.name != name }.map { (e, name) -> e.loc to e.loc.parent!!.child(name) }
        val leaving = todo.mapTo(HashSet()) { it.first.key() }
        val taken = todo.mapTo(HashSet()) { it.first.parent!! }.flatMapTo(HashSet()) { dir -> dir.fs.list(dir.path).map { it.loc.key() } } - leaving
        todo.firstOrNull { it.second.key() in taken }?.let { throw FileAlreadyExistsException(it.second.name) }
        val steps = if (todo.size == 1 || todo.none { it.second.key() in leaving }) todo else {
            val between = todo.map { passing(it.first, "name") }
            todo.zip(between) { (from, _), mid -> from to mid } + between.zip(todo) { mid, (_, to) -> mid to to }
        }
        val done = ArrayList<Pair<Loc, Loc>>()
        try {
            for ((from, to) in steps) {
                from.fs.rename(from.path, to.path)
                done += from to to
            }
        } catch (e: IOException) {
            done.asReversed().forEach { (from, to) -> runCatching { from.fs.rename(to.path, from.path) } }
            throw e
        }
    }

    fun delete(entries: List<Entry>) {
        for (e in entries) {
            meter.check()
            meter.current = e.name
            val fs = e.loc.fs
            // A link goes as itself; what it points to stays.
            if (e.isTree && !fs.deletesTrees) delete(fs.list(e.loc.path))
            try {
                fs.delete(e.loc.path, e.isTree)
            } catch (_: FileNotFoundException) {
                // Gone already is what was asked for.
            }
            meter.files++
        }
    }
}

/** Without what lies inside another of them: a search finds a folder and its files alike, and the folder takes them along. */
fun List<Entry>.outermost(): List<Entry> {
    val dirs = filter { it.isTree }.mapTo(HashSet()) { it.loc }
    return filter { e -> generateSequence(e.loc.parent) { it.parent }.none { it in dirs } }
}

class IntoItself(val name: String) : IOException("$name can't go inside itself")
