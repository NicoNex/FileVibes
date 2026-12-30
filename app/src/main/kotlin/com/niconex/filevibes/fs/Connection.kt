package com.niconex.filevibes.fs

import java.util.UUID
import kotlinx.serialization.Serializable

enum class Protocol(val port: Int) {
    Smb(445), Nfs(0), Sftp(22), Ftp(21), WebDav(443),

    /** A folder picked from another app; its address is the tree uri in [Connection.path]. */
    App(0),
}

/** A server as the user saved it. */
@Serializable
data class Connection(
    val id: String = UUID.randomUUID().toString(),
    val protocol: Protocol,
    val name: String = "",
    val host: String = "",
    /** 0 is the protocol's own port. */
    val port: Int = 0,
    /** Where to start: an SMB share, an NFS export, a folder. */
    val path: String = "",
    val user: String = "",
    val password: String = "",
    val domain: String = "",
    /** SFTP private key, in PEM or OpenSSH form; [password] then unlocks it. */
    val privateKey: String = "",
    /** TLS for FTP and WebDAV. */
    val secure: Boolean = true,
    /** The key or certificate the user accepted. */
    val trusted: String? = null,
) {
    val title: String get() = name.ifBlank { host }
    val effectivePort: Int get() = if (port > 0) port else if (protocol == Protocol.WebDav && !secure) 80 else protocol.port
    val address: String get() = "${protocol.name.lowercase()}://$host${if (port > 0) ":$port" else ""}/${path.trim('/')}"

    fun open(): Fs = when (protocol) {
        Protocol.Smb -> SmbFs(this)
        Protocol.Nfs -> NfsFs(this)
        Protocol.Sftp -> SftpFs(this)
        Protocol.Ftp -> FtpFs(this)
        Protocol.WebDav -> WebDavFs(this)
        Protocol.App -> error("Opened by Mounts, which has a context")
    }
}

/** Joins the folder a connection starts from with a path inside it. */
internal fun under(base: String, path: String): String =
    ("/" + base.trim('/') + "/" + path.trim('/')).replace(Regex("/+"), "/").let { if (it.length > 1) it.trimEnd('/') else it }
