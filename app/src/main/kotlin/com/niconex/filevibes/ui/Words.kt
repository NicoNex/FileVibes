package com.niconex.filevibes.ui

import android.content.Context
import android.content.res.Resources
import android.system.ErrnoException
import android.system.OsConstants
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Category
import com.niconex.filevibes.data.Kind
import com.niconex.filevibes.data.MountGone
import com.niconex.filevibes.fs.LoginFailed
import com.niconex.filevibes.fs.Protocol
import com.niconex.filevibes.fs.UntrustedServer
import com.niconex.filevibes.ops.IntoItself
import com.niconex.filevibes.ops.LockedArchive
import com.niconex.filevibes.ops.Task
import com.niconex.filevibes.ops.Transfer
import java.io.FileNotFoundException
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.file.AccessDeniedException
import java.nio.file.FileAlreadyExistsException

/** What went wrong, in words that say what to do about it. */
fun Throwable.explain(res: Resources): String {
    for (e in generateSequence(this) { it.cause }.take(8)) {
        val id = when (e) {
            is LoginFailed -> R.string.error_login
            is UntrustedServer -> R.string.error_untrusted
            is LockedArchive -> R.string.error_locked
            is IntoItself -> return res.getString(R.string.error_into_itself, e.name)
            is MountGone -> R.string.error_gone
            is AccessDeniedException -> R.string.error_denied
            is FileAlreadyExistsException -> R.string.error_exists
            is FileNotFoundException -> if ("EACCES" in e.message.orEmpty() || "EPERM" in e.message.orEmpty()) R.string.error_denied else R.string.error_missing
            is UnknownHostException, is ConnectException, is NoRouteToHostException, is SocketTimeoutException, is java.util.concurrent.TimeoutException -> R.string.error_unreachable
            is ErrnoException -> when (e.errno) {
                OsConstants.ENOSPC -> R.string.error_full
                OsConstants.EROFS, OsConstants.EACCES, OsConstants.EPERM -> R.string.error_denied
                else -> null
            }
            else -> null
        }
        if (id != null) return res.getString(id)
    }
    val text = message.orEmpty()
    return when {
        Regex("timed? ?out|unreachable|refused", RegexOption.IGNORE_CASE) in text -> res.getString(R.string.error_unreachable)
        // NFS goes by numbers alone, so the way in is to give the one the file belongs to.
        "NFS" in text && ("ERR_ACCES" in text || "ERR_PERM" in text) -> res.getString(R.string.error_denied_nfs)
        "ACCES" in text || "Permission denied" in text -> res.getString(R.string.error_denied)
        else -> res.getString(R.string.error_other, text.ifEmpty { javaClass.simpleName })
    }
}

private fun Transfer.phrase(res: Resources, running: Boolean): String {
    val n = entries.size
    val id = when (task) {
        Task.Copy -> if (running) R.plurals.copying else R.plurals.copied
        Task.Move -> if (running) R.plurals.moving else R.plurals.moved
        Task.Delete -> if (running) R.plurals.deleting else R.plurals.deleted
        Task.Trash -> if (running) R.plurals.trashing else R.plurals.trashed
        Task.Restore -> if (running) R.plurals.restoring else R.plurals.restored
        Task.Compress -> if (running) R.plurals.compressing else R.plurals.compressed
        Task.Extract -> if (running) R.plurals.extracting else R.plurals.extracted
    }
    return res.getQuantityString(id, n, n, entries.firstOrNull()?.label.orEmpty())
}

fun Transfer.label(res: Resources) = phrase(res, running = true)
fun Transfer.doneLabel(res: Resources) = phrase(res, running = false)

/** Empty when unknown. */
fun size(context: Context, bytes: Long): String = if (bytes < 0) "" else Formatter.formatShortFileSize(context, bytes)
@Composable fun size(bytes: Long) = size(LocalContext.current, bytes)

/** "14:05" today, "3 Mar" this year, "3 Mar 2021" before. */
fun date(context: Context, millis: Long): String = if (millis <= 0) "" else DateUtils.getRelativeTimeSpanString(context, millis).toString()

val Protocol.label: Int
    get() = when (this) {
        Protocol.Smb -> R.string.protocol_smb
        Protocol.Nfs -> R.string.protocol_nfs
        Protocol.Sftp -> R.string.protocol_sftp
        Protocol.Ftp -> R.string.protocol_ftp
        Protocol.WebDav -> R.string.protocol_webdav
        Protocol.App -> R.string.protocol_app
    }

val Kind.label: Int
    get() = when (this) {
        Kind.Folder -> R.string.folder
        Kind.Image -> R.string.images
        Kind.Video -> R.string.videos
        Kind.Audio -> R.string.audio
        Kind.Document, Kind.Pdf -> R.string.documents
        Kind.Archive -> R.string.archives
        Kind.App -> R.string.apps
        Kind.Code -> R.string.kind_code
        Kind.Other -> R.string.kind_other
    }

val Category.label: Int get() = kind.label

val Category.kind: Kind
    get() = when (this) {
        Category.Images -> Kind.Image
        Category.Videos -> Kind.Video
        Category.Audio -> Kind.Audio
        Category.Documents -> Kind.Document
        Category.Archives -> Kind.Archive
        Category.Apps -> Kind.App
    }
