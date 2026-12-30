package com.niconex.filevibes.data

import android.content.ContentProvider
import android.content.ContentValues
import android.database.MatrixCursor
import android.net.Uri
import android.os.Handler
import android.os.HandlerThread
import android.os.ParcelFileDescriptor
import android.os.ProxyFileDescriptorCallback
import android.os.storage.StorageManager
import android.provider.OpenableColumns
import android.system.ErrnoException
import android.system.OsConstants
import com.niconex.filevibes.BuildConfig
import com.niconex.filevibes.app
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.fs.skipFully
import java.io.FileNotFoundException
import java.io.InputStream

/**
 * Hands files to other apps, one granted uri at a time: "content://…files/<mount>/<path>". A file on a server is read
 * as it is asked for and can be sought in, so a film plays without being downloaded.
 */
class StreamProvider : ContentProvider() {
    override fun onCreate() = true

    private fun loc(uri: Uri): Loc = uri.pathSegments.let { Loc(it.first(), "/" + it.drop(1).joinToString("/")) }

    override fun getType(uri: Uri) = mimeOf(loc(uri).name)

    override fun query(uri: Uri, projection: Array<String>?, selection: String?, selectionArgs: Array<String>?, sortOrder: String?): MatrixCursor {
        val loc = loc(uri)
        val columns = (projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE))
        val size by lazy { runCatching { context!!.app.mounts.fs(loc.mount).stat(loc.path)?.size }.getOrNull()?.takeIf { it >= 0 } }
        return MatrixCursor(columns, 1).apply {
            addRow(columns.map {
                when (it) {
                    OpenableColumns.DISPLAY_NAME -> loc.name
                    OpenableColumns.SIZE -> size
                    else -> null
                }
            })
        }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val loc = loc(uri)
        val mounts = context!!.app.mounts
        mounts.file(loc)?.let { return ParcelFileDescriptor.open(it, ParcelFileDescriptor.parseMode(mode)) }
        if (mode != "r") throw FileNotFoundException("Files on a server open read-only")
        val fs = mounts.fs(loc.mount)
        val size = fs.stat(loc.path)?.size ?: throw FileNotFoundException(loc.path)
        // Seeking takes a known size; without one the file is sent from start to end.
        if (size < 0) return openPipeHelper(uri, getType(uri), null, null) { out, _, _, _, _ ->
            runCatching { ParcelFileDescriptor.AutoCloseOutputStream(out).use { sink -> fs.read(loc.path).use { it.copyTo(sink) } } }
        }
        // A thread for each open file: a slow server holds up nothing else.
        val thread = HandlerThread("stream").apply { start() }
        return try {
            context!!.getSystemService(StorageManager::class.java)
                .openProxyFileDescriptor(ParcelFileDescriptor.MODE_READ_ONLY, RemoteReader(fs, loc.path, size, thread), Handler(thread.looper))
        } catch (e: Exception) {
            thread.quitSafely()
            throw e
        }
    }

    override fun insert(uri: Uri, values: ContentValues?) = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<String>?) = 0

    companion object {
        fun uri(loc: Loc): Uri = Uri.Builder().scheme("content").authority("${BuildConfig.APPLICATION_ID}.files").appendPath(loc.mount)
            .apply { loc.path.split('/').filter { it.isNotEmpty() }.forEach { appendPath(it) } }.build()
    }
}

/** Reads on from where the last read ended, and opens the file again when asked for somewhere else. */
private class RemoteReader(private val fs: Fs, private val path: String, private val size: Long, private val thread: HandlerThread) : ProxyFileDescriptorCallback() {
    private var stream: InputStream? = null
    private var at = 0L

    override fun onGetSize() = size

    override fun onRead(offset: Long, size: Int, data: ByteArray): Int {
        if (offset >= this.size) return 0
        try {
            val ahead = offset - at
            if (stream != null && ahead in 1..NEAR) stream!!.skipFully(ahead)
            else if (stream == null || ahead != 0L) {
                stream?.close()
                stream = null
                // Requests come in small pieces, a trip to the server each if passed on as they are.
                stream = fs.read(path, offset).buffered(1 shl 18)
            }
            var done = 0
            while (done < size) {
                val n = stream!!.read(data, done, size - done)
                if (n < 0) break
                done += n
            }
            at = offset + done
            return done
        } catch (e: Exception) {
            runCatching { stream?.close() }
            stream = null
            throw ErrnoException("read", OsConstants.EIO, e)
        }
    }

    override fun onRelease() {
        runCatching { stream?.close() }
        thread.quitSafely()
    }

    private companion object {
        /** Reading this far on costs less than a new request. */
        const val NEAR = 1L shl 19
    }
}
