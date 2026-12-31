package com.niconex.filevibes.fs

import android.system.OsConstants
import dev.vibenfs.nfs.BlockReader
import dev.vibenfs.nfs.NfsClient
import dev.vibenfs.nfs.NfsEntry
import dev.vibenfs.nfs.NfsVersion
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException

/** NFS v3 and v4 through VibeNFS' client. Without an export in the connection, the root lists the server's. */
class NfsFs(private val c: Connection) : Fs {
    override val id get() = c.id
    private val mounted = HashMap<String, NfsClient>()

    /** The exports the server offers; kept, as every path has to be matched against them. NFSv4 alone may tell of none, but has a root. */
    private var offered: List<String>? = null
    private val exports: List<String>
        @Synchronized get() = offered ?: NfsClient.exports(c.host, c.port).map { "/" + it.trim('/') }.ifEmpty { listOf("/") }.also { offered = it }

    @Synchronized
    private fun client(export: String): NfsClient {
        mounted[export]?.let { if (it.stale) it.close() else return it }
        // AUTH_SYS has no password, only a user number: "1000" or "1000:100".
        val uid = c.user.substringBefore(':').toIntOrNull() ?: -1
        val gid = c.user.substringAfter(':', "").toIntOrNull() ?: uid
        return try {
            NfsClient.mount(c.host, export, NfsVersion.AUTO, c.port, uid, gid).also { mounted[export] = it }
        } catch (e: IOException) {
            // A server that was asleep told of no exports either: ask again next time.
            offered = null
            throw e
        }
    }

    /** The exports as folders of the root, "/srv/media" being shown as "srv∕media": a name can't hold a real slash. */
    private fun folder(export: String) = export.trim('/').replace('/', '∕')

    private inline fun <T> at(path: String, block: (NfsClient, String) -> T): T = io {
        if (c.path.isNotBlank()) return block(client("/" + c.path.trim('/')), path)
        exports.singleOrNull()?.let { return block(client(it), path) }
        val top = path.trim('/').substringBefore('/')
        val export = exports.firstOrNull { folder(it) == top } ?: throw FileNotFoundException(path)
        block(client(export), "/" + path.trim('/').substringAfter('/', ""))
    }

    private fun atExports(path: String) = path == "/" && c.path.isBlank() && io { exports.size > 1 }

    private fun entry(nfs: NfsClient, loc: Loc, real: String, e: NfsEntry): Entry {
        val link = OsConstants.S_ISLNK(e.mode)
        val a = if (link) runCatching { nfs.stat(real) }.getOrDefault(e) else e
        return Entry(loc, a.isDirectory, if (a.isDirectory) 0 else a.size, a.lastModified, link)
    }

    override fun list(path: String): List<Entry> {
        val here = Loc(id, path)
        if (atExports(path)) return exports.map { Entry(here.child(folder(it)), true) }
        return at(path) { nfs, real -> nfs.list(real).map { entry(nfs, here.child(it.name), Loc(id, real).child(it.name).path, it) } }
    }

    override fun stat(path: String): Entry? = orMissing {
        if (atExports(path)) Entry(Loc(id, path), true)
        else at(path) { nfs, real -> entry(nfs, Loc(id, path), real, nfs.stat(real, follow = false)) }
    }

    override fun read(path: String, offset: Long): InputStream = at(path) { nfs, real ->
        val size = nfs.stat(real).size
        val reader = BlockReader(nfs, nfs.open(real, OsConstants.O_RDONLY), size)
        ClosingStream(reader.stream(null).also { it.skip(offset) }) { reader.close() }
    }

    override fun put(path: String, source: InputStream, size: Long, modified: Long) = at(path) { nfs, real ->
        val fh = try {
            nfs.open(real, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL)
        } catch (_: FileAlreadyExistsException) {
            nfs.open(real, OsConstants.O_WRONLY or OsConstants.O_TRUNC)
        }
        var failed = true
        try {
            val buf = ByteArray(1 shl 18)
            var at = 0L
            while (true) {
                val n = source.read(buf)
                if (n < 0) break
                var done = 0
                while (done < n) {
                    val part = if (done == 0) buf else buf.copyOfRange(done, n)
                    done += nfs.write(fh, part, n - done, at + done)
                }
                at += n
            }
            failed = false
        } finally {
            // The server reports a write it couldn't keep only here.
            if (failed) runCatching { nfs.close(fh) } else nfs.close(fh)
        }
    }

    override fun mkdir(path: String) = at(path) { nfs, real -> nfs.mkdir(real) }
    override fun delete(path: String, isDir: Boolean) = at(path) { nfs, real -> nfs.delete(real, isDir) }

    override fun rename(from: String, to: String) {
        if (stat(to) != null) throw FileAlreadyExistsException(to)
        at(from) { nfs, real ->
            at(to) { other, target -> if (other === nfs) nfs.rename(real, target) else throw IOException("Different exports") }
        }
    }

    override fun createPrivate(path: String) = at(path) { nfs, real ->
        nfs.close(nfs.open(real, OsConstants.O_WRONLY or OsConstants.O_CREAT or OsConstants.O_EXCL, "600".toInt(8)))
    }

    override fun likeness(path: String, model: String) = at(path) { nfs, real ->
        at(model) { _, other -> nfs.chmod(real, nfs.stat(other).mode and 0xFFF) }
    }

    override fun space(): Space? = if (atExports("/")) null else at("/") { nfs, _ -> nfs.space().let { Space(it.first, it.second) } }

    @Synchronized
    override fun close() {
        mounted.values.forEach { runCatching { it.close() } }
        mounted.clear()
    }
}
