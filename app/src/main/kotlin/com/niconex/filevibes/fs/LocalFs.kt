package com.niconex.filevibes.fs

import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

/** Built-in storage, an SD card or a USB drive, through the path Android mounted it at. */
class LocalFs(override val id: String, val root: File) : Fs {
    fun file(path: String) = if (path == "/") root else File(root, path)

    private fun entry(path: String, f: File): Entry {
        // One question to the disk, where File asks one for each fact.
        val own = try {
            Files.readAttributes(f.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
        } catch (_: IOException) {
            return Entry(Loc(id, path), false)
        }
        val a = if (own.isSymbolicLink) runCatching { Files.readAttributes(f.toPath(), BasicFileAttributes::class.java) }.getOrDefault(own) else own
        return Entry(Loc(id, path), a.isDirectory, if (a.isDirectory) 0 else a.size(), a.lastModifiedTime().toMillis(), own.isSymbolicLink)
    }

    override fun list(path: String): List<Entry> {
        val dir = file(path)
        val names = dir.list() ?: throw if (dir.exists()) AccessDeniedException(path) else FileNotFoundException("$dir")
        val at = Loc(id, path)
        return names.map { entry(at.child(it).path, File(dir, it)) }
    }

    override fun stat(path: String) = file(path).takeIf { it.exists() || Files.isSymbolicLink(it.toPath()) }?.let { entry(path, it) }

    override fun read(path: String, offset: Long): InputStream =
        FileInputStream(file(path)).also { if (offset > 0) it.channel.position(offset) }

    override fun put(path: String, source: InputStream, size: Long, modified: Long) {
        val f = file(path)
        FileOutputStream(f).use {
            source.copyTo(it, 1 shl 18)
            // On the disk before a move deletes the original, and before anyone unplugs the drive.
            it.fd.sync()
        }
        if (modified > 0) f.setLastModified(modified)
    }

    override fun mkdir(path: String) {
        if (!file(path).mkdir()) throw if (file(path).exists()) FileAlreadyExistsException(path) else IOException("Can't create $path")
    }

    override fun delete(path: String, isDir: Boolean) {
        val f = file(path)
        if (!f.delete() && (f.exists() || Files.isSymbolicLink(f.toPath()))) throw IOException("Can't delete $path")
    }

    override fun rename(from: String, to: String) {
        // Shared storage ignores case: there "a" to "A" finds itself, and is a rename all the same.
        if (file(to).exists() && !from.equals(to, ignoreCase = true)) throw FileAlreadyExistsException(to)
        if (!file(from).renameTo(file(to))) throw IOException("Can't rename $from")
    }

    override fun space() = Space(root.totalSpace, root.usableSpace)
}
