package com.niconex.filevibes.fs

import com.niconex.filevibes.ops.Meter
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.Socket
import java.nio.file.FileAlreadyExistsException
import java.time.Duration
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.net.SocketFactory
import javax.net.ssl.SSLSocket
import org.apache.commons.net.ftp.FTP
import org.apache.commons.net.ftp.FTPClient
import org.apache.commons.net.ftp.FTPCmd
import org.apache.commons.net.ftp.FTPFile
import org.apache.commons.net.ftp.FTPReply
import org.apache.commons.net.ftp.FTPSClient

/**
 * Many servers accept a data connection only if it resumes the TLS session of the control connection. Java finds the
 * session to resume by host name and port, so the data connections give those of the control connection.
 */
private class SameSession(private val tls: Tls, private val host: String) : FTPSClient(false, tls.context) {
    override fun _openDataConnection_(command: String, arg: String?): Socket? {
        val plain = super._openDataConnection_(command, arg) ?: return null
        return (tls.sockets.createSocket(plain, host, plain.port, true) as SSLSocket).apply {
            enabledProtocols = this@SameSession.enabledProtocols
            try {
                startHandshake()
            } catch (e: IOException) {
                close()
                throw e
            }
        }
    }

    /** Has data connections made as plain sockets, for the above; to be called after PROT, which sets a factory of its own. */
    fun keepSession(control: Int) = setSocketFactory(object : SocketFactory() {
        override fun createSocket() = object : Socket() { override fun getPort() = control }
        override fun createSocket(host: String, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: String, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int) = throw UnsupportedOperationException()
        override fun createSocket(host: InetAddress, port: Int, local: InetAddress, localPort: Int) = throw UnsupportedOperationException()
    })
}

/** FTP, or FTP over explicit TLS. A control connection does one thing at a time, so each call borrows its own. */
class FtpFs(private val c: Connection) : Fs {
    override val id get() = c.id
    private val idle = ArrayDeque<FTPClient>()

    private fun connect(): FTPClient {
        val tls = if (c.secure) Tls(c.trusted) else null
        val ftp = if (tls == null) FTPClient() else SameSession(tls, c.host).apply {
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
            if (ftp is SameSession) {
                ftp.execPBSZ(0)
                ftp.execPROT("P")
                ftp.keepSession(c.effectivePort)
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

    private fun entry(loc: Loc, f: FTPFile, dir: Boolean) = Entry(loc, dir, if (dir) 0 else f.size, f.timestampInstant?.toEpochMilli() ?: 0, f.isSymbolicLink)

    override fun list(path: String): List<Entry> = use { ftp ->
        val here = Loc(id, path)
        // Changing into the folder tells one that is missing from one that is empty, and copes with spaces in LIST.
        ftp.expect(ftp.changeWorkingDirectory(real(path)), path)
        val files = if (ftp.hasFeature(FTPCmd.MLST)) ftp.mlistDir() else ftp.listFiles()
        ftp.expect(FTPReply.isPositiveCompletion(ftp.replyCode), path)
        files.filter { it != null && it.name != "." && it.name != ".." }.map {
            val loc = here.child(it.name)
            // The size given for a link is its own, and only trying tells a linked folder from a file.
            if (it.isSymbolicLink) it.size = -1
            entry(loc, it, it.isDirectory || (it.isSymbolicLink && ftp.changeWorkingDirectory(real(loc.path))))
        }
    }

    override fun stat(path: String): Entry? {
        val loc = Loc(id, path)
        val parent = loc.parent ?: return use { Entry(loc, true) }
        // Asking about one file is far cheaper than listing its folder, but not every server can, and links need the listing.
        val (found, sure) = use { ftp ->
            val f = if (ftp.hasFeature(FTPCmd.MLST)) ftp.mlistFile(real(path)) else return@use null to false
            if (f == null || f.isSymbolicLink) null to (f == null && ftp.replyCode == 550) else entry(loc, f, f.isDirectory) to true
        }
        return if (sure) found else orMissing { list(parent.path).firstOrNull { it.name == loc.name } }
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
        val sent = Meter()
        if (!ftp.storeFile(real(path), sent.watch(source))) throw IOException(ftp.replyString.trim())
        // FTP marks the end of a file by hanging up, which a dropped connection does as well: ask what arrived.
        val arrived = ftp.getSize(real(path))?.trim()?.toLongOrNull()
        if (arrived != null && arrived != sent.bytes) throw IOException("The server kept $arrived of ${sent.bytes} bytes")
        // Not every server can: the file is there either way.
        if (modified > 0) ftp.setModificationTime(real(path), STAMP.format(Instant.ofEpochMilli(modified)))
    }

    override fun mkdir(path: String) = use { ftp ->
        if (!ftp.makeDirectory(real(path))) throw IOException(ftp.replyString.trim())
    }

    override fun delete(path: String, isDir: Boolean) = try {
        use { ftp -> ftp.expect(if (isDir) ftp.removeDirectory(real(path)) else ftp.deleteFile(real(path)), path) }
    } catch (e: FileNotFoundException) {
        // One and the same code says "not there" and "not allowed".
        throw if (stat(path) == null) e else IOException(e.message)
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
