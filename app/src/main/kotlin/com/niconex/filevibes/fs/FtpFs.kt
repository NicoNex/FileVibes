package com.niconex.filevibes.fs

import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPCmd
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient
import java.io.FileNotFoundException
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

/** FTP, or FTP over explicit TLS. A control connection does one thing at a time, so each call borrows its own. */
class FtpFs(private val c: Connection) : Fs {
    override val id get() = c.id
    private val idle = ArrayDeque<FTPClient>()

    private fun connect(): FTPClient {
        val tls = if (c.secure) Tls(c.trusted) else null
        val ftp = if (tls == null) FTPClient() else FTPSClient(false).apply {
            trustManager = tls
            hostnameVerifier = tls.hosts()
            // A TLS 1.3 server sends tickets on the data connection that an upload never reads; closing on them unread
            // resets it, and the end of the file is lost.
            enabledProtocols = arrayOf("TLSv1.2")
            isEndpointCheckingEnabled = false // hostnameVerifier checks it, and knows the accepted certificate
        }
        try {
            ftp.connectTimeout = 15_000
            ftp.defaultTimeout = 30_000
            ftp.setDataTimeout(Duration.ofSeconds(30))
            ftp.isUseEPSVwithIPv4 = true // no address in the answer, so no wrong one behind a router
            ftp.autodetectUTF8 = true
            ftp.controlEncoding = "UTF-8"
            ftp.connect(c.host, c.effectivePort)
            if (!FTPReply.isPositiveCompletion(ftp.replyCode)) throw IOException(ftp.replyString.trim())
            if (!ftp.login(c.user.ifEmpty { "anonymous" }, c.password)) throw LoginFailed()
            if (ftp is FTPSClient) {
                ftp.execPBSZ(0)
                ftp.execPROT("P")
            }
            ftp.enterLocalPassiveMode()
            ftp.setFileType(FTP.BINARY_FILE_TYPE)
            ftp.listHiddenFiles = true
            return ftp
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw tls?.explain(e) ?: e
        }
    }

    private fun borrow(): FTPClient {
        while (true) {
            val ftp = synchronized(idle) { idle.removeLastOrNull() } ?: return connect()
            // A server drops idle connections without a word.
            if (runCatching { ftp.sendNoOp() }.getOrDefault(false)) return ftp
            runCatching { ftp.disconnect() }
        }
    }

    private fun giveBack(ftp: FTPClient) {
        val kept = synchronized(idle) { (idle.size < 3).also { if (it) idle.addLast(ftp) } }
        if (!kept) runCatching { ftp.disconnect() }
    }

    private inline fun <T> use(block: (FTPClient) -> T): T = io {
        val ftp = borrow()
        val result = try {
            block(ftp)
        } catch (e: Throwable) {
            runCatching { ftp.disconnect() }
            throw e
        }
        giveBack(ftp)
        result
    }

    private fun real(path: String) = under(c.path, path)

    private fun FTPClient.expect(ok: Boolean, path: String) {
        if (!ok) throw if (replyCode == 550) FileNotFoundException("$path: ${replyString.trim()}") else IOException(replyString.trim())
    }

    private fun entry(loc: Loc, f: FTPFile) =
        Entry(loc, f.isDirectory, if (f.isDirectory) 0 else f.size.coerceAtLeast(0), f.timestampInstant?.toEpochMilli() ?: 0, f.isSymbolicLink)

    override fun list(path: String): List<Entry> = use { ftp ->
        val here = Loc(id, path)
        // Changing into the folder tells one that is missing from one that is empty, and copes with spaces in LIST.
        ftp.expect(ftp.changeWorkingDirectory(real(path)), path)
        val files = if (ftp.hasFeature(FTPCmd.MLST)) ftp.mlistDir() else ftp.listFiles()
        ftp.expect(FTPReply.isPositiveCompletion(ftp.replyCode), path)
        files.filter { it != null && it.name != "." && it.name != ".." }.map { entry(here.child(it.name), it) }
    }

    override fun stat(path: String): Entry? {
        val loc = Loc(id, path)
        val parent = loc.parent ?: return use { Entry(loc, true) }
        return try {
            list(parent.path).firstOrNull { it.name == loc.name }
        } catch (_: FileNotFoundException) {
            null
        }
    }

    override fun read(path: String, offset: Long): InputStream = io {
        val ftp = borrow()
        try {
            ftp.restartOffset = offset
            val stream = ftp.retrieveFileStream(real(path))
            ftp.expect(stream != null, path)
            var ended = false
            val watched = object : InputStream() {
                override fun read() = stream.read().also { if (it < 0) ended = true }
                override fun read(b: ByteArray, off: Int, len: Int) = stream.read(b, off, len).also { if (it < 0) ended = true }
            }
            ClosingStream(watched) {
                // Left halfway, the server is still sending: that connection can't be used again.
                if (ended && runCatching { stream.close(); ftp.completePendingCommand() }.getOrDefault(false)) giveBack(ftp)
                else runCatching { ftp.disconnect() }
            }
        } catch (e: Exception) {
            runCatching { ftp.disconnect() }
            throw e
        }
    }

    override fun put(path: String, source: InputStream, size: Long, modified: Long) = use { ftp ->
        ftp.bufferSize = 1 shl 16
        var sent = 0L
        val counted = object : FilterInputStream(source) {
            override fun read() = super.read().also { if (it >= 0) sent++ }
            override fun read(b: ByteArray, off: Int, len: Int) = super.read(b, off, len).also { if (it > 0) sent += it }
        }
        ftp.expect(ftp.storeFile(real(path), counted), path)
        // FTP marks the end of a file by hanging up, which a dropped connection does as well: ask what arrived.
        val arrived = ftp.getSize(real(path))?.trim()?.toLongOrNull()
        if (arrived != null && arrived != sent) throw IOException("The server kept $arrived of $sent bytes")
        // Not every server can: the file is there either way.
        if (modified > 0) ftp.setModificationTime(real(path), STAMP.format(Instant.ofEpochMilli(modified)))
    }

    override fun mkdir(path: String) = use { ftp ->
        if (!ftp.makeDirectory(real(path))) throw IOException(ftp.replyString.trim())
    }

    override fun delete(path: String, isDir: Boolean) = use { ftp ->
        ftp.expect(if (isDir) ftp.removeDirectory(real(path)) else ftp.deleteFile(real(path)), path)
    }

    override fun rename(from: String, to: String) {
        if (stat(to) != null) throw FileAlreadyExistsException(to)
        use { ftp -> ftp.expect(ftp.rename(real(from), real(to)), from) }
    }

    override fun close() = synchronized(idle) {
        idle.forEach { runCatching { it.disconnect() } }
        idle.clear()
    }

    private companion object {
        val STAMP: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss").withZone(ZoneOffset.UTC)
    }
}
