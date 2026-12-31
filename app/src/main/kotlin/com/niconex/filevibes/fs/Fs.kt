package com.niconex.filevibes.fs

import java.io.Closeable
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream

/** A place inside a mount. [path] is absolute within it: "/" is its root, "/a/b" has no trailing slash. */
data class Loc(val mount: String, val path: String) {
    val name: String get() = path.substringAfterLast('/')
    val parent: Loc? get() = if (path == "/") null else copy(path = path.substringBeforeLast('/').ifEmpty { "/" })
    fun child(name: String) = copy(path = if (path == "/") "/$name" else "$path/$name")
    operator fun contains(other: Loc) =
        mount == other.mount && (other.path == path || path == "/" || other.path.startsWith("$path/"))
}

data class Entry(
    val loc: Loc,
    val isDir: Boolean,
    /** In bytes; -1 when the server doesn't say. */
    val size: Long = 0,
    val modified: Long = 0,
    /** A symbolic link: deleted and moved as itself, never walked into. */
    val isLink: Boolean = false,
    /** What the interface shows, where it differs from the path (the original name of something in the trash). */
    val label: String = loc.name,
    /** When it came to be here, or [modified] where that is not known. */
    val added: Long = modified,
) {
    val name: String get() = loc.name

    /** A folder to be walked into: a link may lead anywhere, even back up. */
    val isTree: Boolean get() = isDir && !isLink
    val hidden: Boolean get() = name.startsWith('.')
}

data class Space(val total: Long, val free: Long)

/**
 * One storage volume or server. Every call blocks and may be made from any thread; failures are [IOException]s.
 * Paths are those of [Loc].
 */
interface Fs : Closeable {
    val id: String
    fun list(path: String): List<Entry>

    /** The entry at [path], or null when nothing is there. */
    fun stat(path: String): Entry?
    fun read(path: String, offset: Long = 0): InputStream

    /** Creates or overwrites [path] with everything in [source]; [size] is -1 when unknown. */
    fun put(path: String, source: InputStream, size: Long, modified: Long)
    fun mkdir(path: String)

    /** Deletes a file, a link or an empty folder. */
    fun delete(path: String, isDir: Boolean)

    /** Whether [delete] takes a folder with all it holds, in one request. */
    val deletesTrees: Boolean get() = false

    /** Fails when [to] exists; an [IOException] also means "not on the same disk", and the caller copies instead. */
    fun rename(from: String, to: String)

    /** Makes an empty file that nobody else can read, where the protocol has permissions: [put] then fills it. */
    fun createPrivate(path: String) {}

    /** Gives [path] the permissions of [model], where the protocol has any to give. */
    fun likeness(path: String, model: String) {}
    fun space(): Space? = null
    override fun close() {}
}

/** The server showed a key or certificate nobody has vouched for yet. */
class UntrustedServer(val fingerprint: String, val changed: Boolean) : IOException("Unknown server key $fingerprint")

class LoginFailed(cause: Throwable? = null) : IOException("Login refused", cause)

/** Runs a library call, turning whatever unchecked exception it uses for a failure into an [IOException]. */
internal inline fun <T> io(block: () -> T): T = try {
    block()
} catch (e: IOException) {
    throw e
} catch (e: RuntimeException) {
    if (e is java.util.concurrent.CancellationException) throw e
    throw IOException(e.message ?: e.javaClass.simpleName, e)
}

/** Null when nothing is there, as [Fs.stat] has it. */
internal inline fun <T> orMissing(block: () -> T?): T? = try {
    block()
} catch (_: FileNotFoundException) {
    null
}

/** [stream], running [after] once it is closed. */
internal class ClosingStream(private val stream: InputStream, private val after: () -> Unit) : InputStream() {
    private var closed = false
    override fun read() = stream.read()
    override fun read(b: ByteArray, off: Int, len: Int) = stream.read(b, off, len)
    override fun available() = stream.available()
    override fun close() {
        if (closed) return
        closed = true
        try {
            stream.close()
        } finally {
            after()
        }
    }
}

internal fun InputStream.skipFully(count: Long) {
    var left = count
    while (left > 0) {
        val n = skip(left)
        if (n > 0) left -= n else if (read() < 0) return else left--
    }
}
