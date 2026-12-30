package com.niconex.filevibes.ops

import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.Loc

enum class SortBy { Name, Date, Added, Size, Type }

data class Sort(val by: SortBy = SortBy.Name, val descending: Boolean = false)

/** "photo 9" before "photo 10", ignoring case. */
object NaturalOrder : Comparator<String> {
    override fun compare(a: String, b: String): Int {
        var i = 0
        var j = 0
        while (i < a.length && j < b.length) {
            if (a[i].isAsciiDigit() && b[j].isAsciiDigit()) {
                val x = a.digitsAt(i)
                val y = b.digitsAt(j)
                val nx = x.trimStart('0')
                val ny = y.trimStart('0')
                // Longer is larger once zeros are gone, however many digits there are.
                val c = if (nx.length != ny.length) nx.length - ny.length else nx.compareTo(ny)
                if (c != 0) return c
                i += x.length
                j += y.length
            } else {
                val c = a[i].lowercaseChar().compareTo(b[j].lowercaseChar())
                if (c != 0) return c
                i++
                j++
            }
        }
        val rest = (a.length - i) - (b.length - j)
        return if (rest != 0) rest else a.compareTo(b)
    }

    private fun Char.isAsciiDigit() = this in '0'..'9'
    private fun String.digitsAt(from: Int): String {
        var end = from
        while (end < length && this[end].isAsciiDigit()) end++
        return substring(from, end)
    }
}

fun List<Entry>.sortedWith(sort: Sort): List<Entry> {
    val byName = compareBy(NaturalOrder, Entry::label)
    val key: Comparator<Entry> = when (sort.by) {
        SortBy.Name -> byName
        SortBy.Date -> compareBy(Entry::modified)
        SortBy.Added -> compareBy(Entry::added)
        SortBy.Size -> compareBy(Entry::size)
        SortBy.Type -> compareBy { extension(it.label) }
    }
    // Folders stay on top whichever way the rest runs.
    return sortedWith(compareByDescending(Entry::isDir).then(if (sort.descending) key.reversed() else key).then(byName))
}

/** The extension in lower case, "" for none; ".profile" has none. */
fun extension(name: String): String = name.lastIndexOf('.').let { if (it > 0) name.substring(it + 1).lowercase() else "" }

/** Splits "a.tar.gz" into "a" and ".tar.gz", so a number goes where it leaves the type alone. */
fun splitName(name: String, isDir: Boolean = false): Pair<String, String> {
    if (isDir) return name to ""
    val dot = name.lastIndexOf('.')
    if (dot <= 0) return name to ""
    val start = if (name.substring(0, dot).endsWith(".tar", ignoreCase = true) && dot > 4) dot - 4 else dot
    return name.substring(0, start) to name.substring(start)
}

/** [name], or the first "name (2)", "name (3)"... that [taken] doesn't claim. */
fun freeName(name: String, isDir: Boolean, taken: (String) -> Boolean): String {
    if (!taken(name)) return name
    val (stem, ext) = splitName(name, isDir)
    return generateSequence(2) { it + 1 }.map { "$stem ($it)$ext" }.first { !taken(it) }
}

/** Where [name] fits in [dir], numbered if it is taken. */
fun Fs.freeIn(dir: Loc, name: String, isDir: Boolean): Loc = dir.child(freeName(name, isDir) { stat(dir.child(it).path) != null })

/** Whether a disk will take [name]; Android's shared storage refuses the characters FAT does. */
fun validName(name: String): Boolean =
    name.isNotBlank() && name != "." && name != ".." && name.toByteArray().size <= 255 && name.none { it in "/\\:*?\"<>|" || it < ' ' }

/** Names for renaming many at once: "Trip" makes "Trip 01.jpg", "Trip 02.jpg", keeping each extension. */
fun batchNames(base: String, entries: List<Entry>): List<String> {
    val digits = entries.size.toString().length
    return entries.mapIndexed { i, e -> "$base ${(i + 1).toString().padStart(digits, '0')}${splitName(e.name, e.isDir).second}" }
}
