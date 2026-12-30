package com.niconex.filevibes.fs

import com.hierynomus.msdtyp.AccessMask
import com.hierynomus.mserref.NtStatus
import com.hierynomus.msdtyp.FileTime
import com.hierynomus.msfscc.FileAttributes
import com.hierynomus.msfscc.fileinformation.FileBasicInformation
import com.hierynomus.mssmb2.SMB2CreateDisposition
import com.hierynomus.mssmb2.SMB2ShareAccess
import com.hierynomus.mssmb2.SMBApiException
import com.hierynomus.protocol.Packet
import com.hierynomus.protocol.PacketData
import com.hierynomus.protocol.transport.PacketHandlers
import com.hierynomus.protocol.transport.PacketReceiver
import com.hierynomus.protocol.transport.TransportLayer
import com.hierynomus.smbj.SMBClient
import com.hierynomus.smbj.SmbConfig
import com.hierynomus.smbj.auth.AuthenticationContext
import com.hierynomus.smbj.session.Session
import com.hierynomus.smbj.share.DiskShare
import com.hierynomus.smbj.transport.TransportLayerFactory
import com.hierynomus.smbj.transport.tcp.direct.DirectTcpTransportFactory
import com.rapid7.client.dcerpc.mssrvs.ServerService
import com.rapid7.client.dcerpc.transport.SMBTransportFactories
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.util.EnumSet
import java.util.concurrent.TimeUnit

/**
 * When a connection breaks, smbj first says goodbye over it and waits for an answer, taking new requests all the while,
 * and those wait in vain until they time out. This closes the socket first, so all of it fails at once and we reconnect.
 */
private class HangUp<D : PacketData<*>, P : Packet<*>> : TransportLayerFactory<D, P> {
    override fun createTransportLayer(handlers: PacketHandlers<D, P>, config: SmbConfig): TransportLayer<P> {
        lateinit var transport: TransportLayer<P>
        val receiver = object : PacketReceiver<D> by handlers.receiver {
            override fun handleError(t: Throwable) {
                runCatching { transport.disconnect() }
                // Disconnecting interrupts the thread that reads, which is this one.
                Thread.interrupted()
                handlers.receiver.handleError(t)
            }
        }
        return DirectTcpTransportFactory<D, P>().createTransportLayer(PacketHandlers(handlers.serializer, receiver, handlers.packetFactory), config).also { transport = it }
    }
}

/** SMB 2 and 3. Without a share name in the connection, the root lists the server's shares. */
class SmbFs(private val c: Connection) : Fs {
    override val id get() = c.id
    private val base = c.path.replace('\\', '/').trim('/')
    private var client: SMBClient? = null
    private var session: Session? = null
    private val shares = HashMap<String, DiskShare>()

    @Synchronized
    private fun session(): Session {
        session?.takeIf { it.connection.isConnected }?.let { return it }
        close()
        val config = SmbConfig.builder().withTimeout(30, TimeUnit.SECONDS).withSoTimeout(60, TimeUnit.SECONDS)
            .withTransportLayerFactory(HangUp()).build()
        val login = if (c.user.isEmpty()) AuthenticationContext.guest() else AuthenticationContext(c.user, c.password.toCharArray(), c.domain)
        val smb = SMBClient(config).also { client = it }
        val connection = smb.connect(c.host, c.effectivePort)
        return try {
            connection.authenticate(login).also { session = it }
        } catch (e: SMBApiException) {
            throw LoginFailed(e)
        }
    }

    @Synchronized
    private fun share(name: String): DiskShare {
        val session = session()
        shares[name]?.takeIf { it.isConnected }?.let { return it }
        return (session.connectShare(name) as? DiskShare ?: throw IOException("$name is not a folder")).also { shares[name] = it }
    }

    private fun full(path: String) = under(base, path).trim('/')

    /** Runs [block] on the share [path] is in, with the path inside it. */
    private inline fun <T> at(path: String, block: (DiskShare, String) -> T): T = io {
        val full = full(path)
        if (full.isEmpty()) throw IOException("Choose a share first")
        try {
            block(share(full.substringBefore('/')), full.substringAfter('/', "").replace('/', '\\'))
        } catch (e: SMBApiException) {
            throw when (e.status) {
                NtStatus.STATUS_OBJECT_NAME_NOT_FOUND, NtStatus.STATUS_OBJECT_PATH_NOT_FOUND, NtStatus.STATUS_NO_SUCH_FILE,
                NtStatus.STATUS_BAD_NETWORK_NAME -> FileNotFoundException(path)
                NtStatus.STATUS_OBJECT_NAME_COLLISION -> FileAlreadyExistsException(path)
                NtStatus.STATUS_ACCESS_DENIED -> java.nio.file.AccessDeniedException(path)
                else -> IOException(e.message, e)
            }
        }
    }

    override fun list(path: String): List<Entry> {
        val here = Loc(id, path)
        if (full(path).isEmpty()) return io {
            // Type 0 is a disk; the rest are printers and pipes. A name ending in $ is an administrative share.
            ServerService(SMBTransportFactories.SRVSVC.getTransport(session())).shares1
                .filter { it.type == 0 && !it.netName.endsWith('$') }
                .map { Entry(here.child(it.netName), true) }
        }
        return at(path) { share, rel ->
            share.list(rel).filter { it.fileName != "." && it.fileName != ".." }.map {
                val dir = it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_DIRECTORY.value != 0L
                val link = it.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L
                Entry(here.child(it.fileName), dir, if (dir) 0 else it.endOfFile, it.lastWriteTime.toEpochMillis(), link, added = added(it.creationTime, it.lastWriteTime))
            }
        }
    }

    /** Some servers leave the date of creation at zero, which is the year 1601. */
    private fun added(created: FileTime, written: FileTime) = created.toEpochMillis().takeIf { it > 0 } ?: written.toEpochMillis()

    override fun stat(path: String): Entry? {
        if (full(path).isEmpty()) return io { session(); Entry(Loc(id, path), true) }
        return orMissing {
            at(path) { share, rel ->
                if (rel.isEmpty()) return@at Entry(Loc(id, path), true)
                val info = share.getFileInformation(rel)
                val dir = info.standardInformation.isDirectory
                val link = info.basicInformation.fileAttributes and FileAttributes.FILE_ATTRIBUTE_REPARSE_POINT.value != 0L
                Entry(Loc(id, path), dir, if (dir) 0 else info.standardInformation.endOfFile, info.basicInformation.lastWriteTime.toEpochMillis(), link, added = added(info.basicInformation.creationTime, info.basicInformation.lastWriteTime))
            }
        }
    }

    override fun read(path: String, offset: Long): InputStream = at(path) { share, rel ->
        val file = share.openFile(rel, EnumSet.of(AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
        object : InputStream() {
            var at = offset
            override fun read(): Int = ByteArray(1).let { if (read(it, 0, 1) == 1) it[0].toInt() and 0xff else -1 }
            override fun read(b: ByteArray, off: Int, len: Int): Int =
                if (len == 0) 0 else io { file.read(b, at, off, len) }.also { if (it > 0) at += it }
            override fun close() = file.closeSilently()
        }.buffered(1 shl 20) // each read is a trip to the server
    }

    override fun put(path: String, source: InputStream, size: Long, modified: Long) = at(path) { share, rel ->
        share.openFile(rel, EnumSet.of(AccessMask.GENERIC_WRITE), null, EnumSet.noneOf(SMB2ShareAccess::class.java), SMB2CreateDisposition.FILE_OVERWRITE_IF, null).use { file ->
            val buf = ByteArray(1 shl 20)
            var at = 0L
            while (true) {
                val n = source.read(buf)
                if (n < 0) break
                var done = 0
                while (done < n) done += file.write(buf, at + done, done, n - done).toInt()
                at += n
            }
            if (modified > 0) {
                val keep = FileBasicInformation.DONT_SET
                file.setFileInformation(FileBasicInformation(keep, keep, FileTime.ofEpochMillis(modified), keep, 0))
            }
        }
    }

    override fun mkdir(path: String) = at(path) { share, rel -> share.mkdir(rel) }

    override fun delete(path: String, isDir: Boolean) = at(path) { share, rel ->
        if (isDir) share.rmdir(rel, false) else share.rm(rel)
    }

    override fun rename(from: String, to: String) = at(from) { share, rel ->
        val target = full(to)
        if (target.substringBefore('/') != full(from).substringBefore('/')) throw IOException("Different shares")
        share.open(rel, EnumSet.of(AccessMask.DELETE, AccessMask.GENERIC_READ), null, SMB2ShareAccess.ALL, SMB2CreateDisposition.FILE_OPEN, null)
            .use { it.rename(target.substringAfter('/', "").replace('/', '\\')) }
    }

    override fun space(): Space? {
        if (base.isEmpty()) return null
        return at("/") { share, _ -> share.shareInformation.let { Space(it.totalSpace, it.callerFreeSpace) } }
    }

    @Synchronized
    override fun close() {
        shares.clear()
        runCatching { session?.close() }
        runCatching { client?.close() }
        session = null
        client = null
    }
}
