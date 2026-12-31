package com.niconex.filevibes.fs

import java.io.FileNotFoundException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.security.MessageDigest
import java.security.PublicKey
import java.security.Security
import java.util.Base64
import java.util.EnumSet
import net.schmizz.keepalive.KeepAliveProvider
import net.schmizz.sshj.DefaultConfig
import net.schmizz.sshj.SSHClient
import net.schmizz.sshj.common.Buffer
import net.schmizz.sshj.sftp.FileAttributes
import net.schmizz.sshj.sftp.FileMode
import net.schmizz.sshj.sftp.OpenMode
import net.schmizz.sshj.sftp.Response
import net.schmizz.sshj.sftp.SFTPClient
import net.schmizz.sshj.sftp.SFTPException
import net.schmizz.sshj.transport.verification.HostKeyVerifier
import net.schmizz.sshj.userauth.UserAuthException
import net.schmizz.sshj.userauth.password.PasswordUtils
import org.bouncycastle.jce.provider.BouncyCastleProvider

/** Android's own "BC" is cut down; SSH needs the curves and ciphers of the whole one. Last, so TLS keeps its own. */
private val bouncyCastle by lazy {
    Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
    Security.addProvider(BouncyCastleProvider())
}

class SftpFs(private val c: Connection) : Fs {
    override val id get() = c.id
    private var ssh: SSHClient? = null
    private var sftp: SFTPClient? = null

    @Synchronized
    private fun sftp(): SFTPClient {
        if (ssh?.isConnected == true && ssh?.isAuthenticated == true) sftp?.let { return it }
        close()
        bouncyCastle
        var seen: String? = null
        val config = DefaultConfig().apply { keepAliveProvider = KeepAliveProvider.KEEP_ALIVE }
        val client = SSHClient(config).apply {
            connectTimeout = 15_000
            timeout = 30_000
            addHostKeyVerifier(object : HostKeyVerifier {
                override fun verify(hostname: String, port: Int, key: PublicKey): Boolean {
                    seen = fingerprint(key)
                    return seen == c.trusted
                }
                override fun findExistingAlgorithms(hostname: String, port: Int) = emptyList<String>()
            })
        }
        try {
            client.connect(c.host, c.effectivePort)
            client.connection.keepAlive.keepAliveInterval = 30
            if (c.privateKey.isBlank()) client.authPassword(c.user, c.password)
            else client.authPublickey(c.user, client.loadKeys(c.privateKey, null, c.password.takeIf { it.isNotEmpty() }?.let { PasswordUtils.createOneOff(it.toCharArray()) }))
            ssh = client
            return client.newSFTPClient().also { sftp = it }
        } catch (e: Exception) {
            runCatching { client.close() }
            val key = seen
            if (key != null && key != c.trusted) throw UntrustedServer(key, changed = c.trusted != null)
            throw if (e is UserAuthException) LoginFailed(e) else e
        }
    }

    private inline fun <T> at(path: String, block: (SFTPClient, String) -> T): T = io {
        try {
            block(sftp(), under(c.path, path))
        } catch (e: SFTPException) {
            throw when (e.statusCode) {
                Response.StatusCode.NO_SUCH_FILE, Response.StatusCode.NO_SUCH_PATH -> FileNotFoundException(path)
                Response.StatusCode.FILE_ALREADY_EXISTS -> FileAlreadyExistsException(path)
                Response.StatusCode.PERMISSION_DENIED -> java.nio.file.AccessDeniedException(path)
                else -> e
            }
        }
    }

    private fun entry(client: SFTPClient, loc: Loc, real: String, lstat: FileAttributes): Entry {
        val link = lstat.type == FileMode.Type.SYMLINK
        // A link shows as what it points to; one that points nowhere is a file.
        val a = if (link) runCatching { client.stat(real) }.getOrDefault(lstat) else lstat
        val dir = a.type == FileMode.Type.DIRECTORY
        return Entry(loc, dir, if (dir) 0 else a.size, a.mtime * 1000, link)
    }

    override fun list(path: String) = at(path) { client, real ->
        client.ls(real).map { entry(client, Loc(id, path).child(it.name), it.path, it.attributes) }
    }

    override fun stat(path: String): Entry? = orMissing {
        at(path) { client, real -> entry(client, Loc(id, path), real, client.lstat(real)) }
    }

    override fun read(path: String, offset: Long): InputStream = at(path) { client, real ->
        val file = client.open(real)
        ClosingStream(file.ReadAheadRemoteFileInputStream(16, offset)) { file.close() }
    }

    override fun put(path: String, source: InputStream, size: Long, modified: Long) = at(path) { client, real ->
        client.open(real, EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.TRUNC)).use { file ->
            file.RemoteFileOutputStream(0, 16).use { source.copyTo(it, 1 shl 15) }
        }
        if (modified > 0) (modified / 1000).let { client.setattr(real, FileAttributes.Builder().withAtimeMtime(it, it).build()) }
    }

    override fun mkdir(path: String) = at(path) { client, real -> client.mkdir(real) }

    override fun delete(path: String, isDir: Boolean) = at(path) { client, real -> if (isDir) client.rmdir(real) else client.rm(real) }

    override fun rename(from: String, to: String) = at(from) { client, real ->
        if (stat(to) != null) throw FileAlreadyExistsException(to)
        client.rename(real, under(c.path, to))
    }

    override fun createPrivate(path: String) = at(path) { client, real ->
        client.open(real, EnumSet.of(OpenMode.WRITE, OpenMode.CREAT, OpenMode.EXCL), FileAttributes.Builder().withPermissions("600".toInt(8)).build()).close()
    }

    override fun likeness(path: String, model: String) = at(path) { client, real ->
        val a = client.stat(under(c.path, model))
        // For root editing the keys of somebody else: sshd wants them to be theirs. Nobody else may give files away.
        runCatching { client.sftpEngine.setAttributes(real, FileAttributes.Builder().withUIDGID(a.uid, a.gid).build()) }
        client.chmod(real, a.mode.permissionsMask)
    }

    @Synchronized
    override fun close() {
        runCatching { sftp?.close() }
        runCatching { ssh?.close() }
        sftp = null
        ssh = null
    }
}

/** Written as `ssh-keygen -l` does, to be compared by eye. */
private fun fingerprint(key: PublicKey): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(Buffer.PlainBuffer().putPublicKey(key).compactData)
    return "SHA256:" + Base64.getEncoder().withoutPadding().encodeToString(digest)
}
