package com.niconex.filevibes.ops

import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.fs.LocalFs
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.util.zip.GZIPInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.archivers.zip.ZipFile
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream

/** Zips on any mount; unpacks zip, 7z, tar and its compressed forms, gz, bz2 and xz. */
class Archives(private val meter: Meter, private val cache: File, private val fsOf: (String) -> Fs) {
    private val ops = FileOps(meter, fsOf)

    /** Zips [entries] into [dir] as [name], or the next free name, and returns the place. */
    fun zip(entries: List<Entry>, dir: Loc, name: String): Loc {
        val target = fsOf(dir.mount).freeIn(dir, name, false)
        ops.measure(entries)
        // Built here and sent whole: a server gets one file, written once.
        val temp = File.createTempFile("zip", null, cache)
        try {
            ZipOutputStream(BufferedOutputStream(temp.outputStream(), 1 shl 16)).use { out -> 
                // From a search, two of them may share a name.
                val names = HashSet<String>()
                entries.forEach { e -> add(out, e, "", freeName(e.name, e.isDir) { it in names }.also { names += it }) }
            }
            meter.totalBytes += temp.length()
            meter.current = target.name
            ops.write(target, temp.length(), 0, replacing = false) { temp.inputStream() }
        } finally {
            temp.delete()
        }
        return target
    }

    private fun add(out: ZipOutputStream, e: Entry, prefix: String, name: String = e.name) {
        meter.check()
        meter.current = e.name
        if (e.isDir) {
            if (e.isLink) return
            out.putNextEntry(ZipEntry("$prefix$name/"))
            out.closeEntry()
            ops.childrenOf(e).forEach { add(out, it, "$prefix$name/") }
        } else {
            out.putNextEntry(ZipEntry(prefix + name).apply { if (e.modified > 0) time = e.modified })
            fsOf(e.loc.mount).read(e.loc.path).use { meter.watch(it).copyTo(out, 1 shl 16) }
            out.closeEntry()
            meter.files++
        }
    }

    /** Unpacks [archive] into a new folder of [to] and returns that folder. */
    fun extract(archive: Entry, to: Loc): Loc {
        val fs = fsOf(to.mount)
        val dir = fs.freeIn(to, archiveStem(archive.name), true)
        fs.mkdir(dir.path)
        val made = hashSetOf("")
        val files = HashSet<String>()

        fun folder(parts: List<String>) {
            for (i in 1..parts.size) {
                val rel = parts.take(i).joinToString("/")
                if (!made.add(rel)) continue
                val path = "${dir.path}/$rel"
                try {
                    fs.mkdir(path)
                } catch (e: IOException) {
                    // "Docs" and "docs" are one folder where case doesn't count.
                    if (fs.stat(path)?.isDir != true) throw e
                }
            }
        }

        fun unpack(name: String, isDir: Boolean, size: Long, modified: Long, open: () -> InputStream) {
            meter.check()
            val parts = safeParts(name) ?: return
            meter.current = parts.last()
            if (isDir) return folder(parts)
            folder(parts.dropLast(1))
            val target = Loc(dir.mount, "${dir.path}/${parts.joinToString("/")}")
            // Without a promised size there is no telling a file cut short, only a failing stream.
            ops.write(target, size, modified, replacing = !files.add(target.path.lowercase()) && fs.stat(target.path)?.isDir == false, open = open)
            meter.files++
        }

        val ext = archive.name.lowercase()
        when {
            ext.endsWith(".zip") || ext.endsWith(".jar") || ext.endsWith(".apk") || ext.endsWith(".cbz") -> local(archive) { file ->
                ZipFile.builder().setFile(file).get().use { zip ->
                    val all = zip.entries.toList()
                    if (all.any { it.generalPurposeBit.usesEncryption() }) throw LockedArchive()
                    meter.totalFiles = all.count { !it.isDirectory }
                    meter.totalBytes = all.sumOf { it.size.coerceAtLeast(0) }
                    // A Unix link is stored as a tiny file holding its target: of no use here, and no reason to trust it.
                    all.forEach { if (it.isUnixSymlink) meter.skipped++ else unpack(it.name, it.isDirectory, it.size, it.time) { zip.getInputStream(it) } }
                }
            }
            ext.endsWith(".7z") -> local(archive) { file ->
                try {
                    SevenZFile.builder().setFile(file).get().use { seven ->
                        val all = seven.entries.toList()
                        meter.totalFiles = all.count { !it.isDirectory }
                        meter.totalBytes = all.sumOf { it.size }
                        while (true) {
                            val e = seven.nextEntry ?: break
                            unpack(e.name, e.isDirectory, e.size, if (e.hasLastModifiedDate) e.lastModifiedDate.time else 0) { seven.getInputStream(e) }
                        }
                    }
                } catch (e: org.apache.commons.compress.PasswordRequiredException) {
                    throw LockedArchive()
                }
            }
            isTar(ext) -> stream(archive, ext).use { raw ->
                TarArchiveInputStream(raw).use { tar ->
                    while (true) {
                        val e = tar.nextEntry ?: break
                        val modified = e.lastModifiedTime.toMillis()
                        when {
                            // A second name of a file that came earlier, stored without its content.
                            e.isLink -> safeParts(e.linkName)?.let { Loc(dir.mount, "${dir.path}/${it.joinToString("/")}") }?.takeIf { fs.stat(it.path)?.isDir == false }
                                ?.let { first -> unpack(e.name, false, -1, modified) { fs.read(first.path) } } ?: meter.skipped++
                            e.isSymbolicLink || e.isFIFO || e.isCharacterDevice || e.isBlockDevice -> meter.skipped++
                            // The real size: a sparse file is stored without its holes, and read with them.
                            else -> unpack(e.name, e.isDirectory, e.realSize, modified) { Unclosed(tar) }
                        }
                    }
                }
            }
            else -> unpack(archiveStem(archive.name), false, -1, archive.modified) { stream(archive, ext) }
        }
        return dir
    }

    private fun stream(archive: Entry, ext: String): InputStream {
        val raw = BufferedInputStream(fsOf(archive.loc.mount).read(archive.loc.path), 1 shl 16)
        return when {
            ext.endsWith("gz") -> GZIPInputStream(raw, 1 shl 16)
            ext.endsWith("bz2") -> BZip2CompressorInputStream(raw, true)
            ext.endsWith("xz") -> XZCompressorInputStream(raw, true)
            else -> raw
        }
    }

    /** These two keep their index at the end, so one on a server comes over first. */
    private fun local(archive: Entry, block: (File) -> Unit) {
        val fs = fsOf(archive.loc.mount)
        if (fs is LocalFs) return block(fs.file(archive.loc.path))
        val temp = File.createTempFile("archive", null, cache)
        try {
            meter.totalBytes = archive.size.coerceAtLeast(0)
            fs.read(archive.loc.path).use { input -> temp.outputStream().use { meter.watch(input).copyTo(it, 1 shl 16) } }
            meter.bytes = 0
            block(temp)
        } finally {
            temp.delete()
        }
    }

    /** One entry of a tar: closing it must leave the tar open for the next. */
    private class Unclosed(private val tar: InputStream) : InputStream() {
        override fun read() = tar.read()
        override fun read(b: ByteArray, off: Int, len: Int) = tar.read(b, off, len)
    }
}

class LockedArchive : IOException("The archive has a password")

private val TARS = listOf(".tar", ".tar.gz", ".tgz", ".tar.bz2", ".tbz2", ".tar.xz", ".txz")
private fun isTar(name: String) = TARS.any { name.endsWith(it) }
fun isArchive(name: String): Boolean =
    name.lowercase().let { n -> isTar(n) || listOf(".zip", ".jar", ".cbz", ".7z", ".gz", ".bz2", ".xz").any { n.endsWith(it) } }

private fun archiveStem(name: String) = splitName(name).first

/** The path of an archive's entry as names, or null when it is empty or climbs out of the folder. */
internal fun safeParts(name: String): List<String>? {
    val parts = name.split('/', '\\').filter { it.isNotEmpty() && it != "." }
    return parts.takeIf { it.isNotEmpty() && ".." !in it }
}
