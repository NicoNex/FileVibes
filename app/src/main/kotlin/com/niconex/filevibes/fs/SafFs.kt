package com.niconex.filevibes.fs

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import com.niconex.filevibes.ops.freeName
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.util.concurrent.ConcurrentHashMap

/** A folder another app shares through the system picker: a VibeNFS mount, a cloud drive. */
class SafFs(override val id: String, private val resolver: ContentResolver, private val tree: Uri) : Fs {
    /** Documents go by opaque ids, found one folder at a time from the root down. */
    private val ids = ConcurrentHashMap(mapOf("/" to DocumentsContract.getTreeDocumentId(tree)))

    private fun uri(doc: String) = DocumentsContract.buildDocumentUriUsingTree(tree, doc)

    private fun doc(path: String): String = ids[path] ?: run {
        val parent = Loc(id, path).parent!!.path
        list(parent)
        ids[path] ?: throw FileNotFoundException(path)
    }

    private fun forget(path: String) = ids.keys.removeAll { it == path || it.startsWith("$path/") }

    /** A provider in another process reports trouble with whatever unchecked exception crosses over. */
    private inline fun <T> ask(block: () -> T): T = try {
        io(block)
    } catch (e: IOException) {
        throw if (e.cause is SecurityException) java.nio.file.AccessDeniedException(e.message) else e
    }

    override fun list(path: String): List<Entry> = ask {
        val here = Loc(id, path)
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, doc(path))
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED)
        complete(children, columns).use {
            buildList {
                val names = HashSet<String>()
                while (it.moveToNext()) {
                    val dir = it.getString(2) == Document.MIME_TYPE_DIR
                    // A cloud drive tells files apart by id and may hold two of one name.
                    val name = freeName(it.getString(1).replace('/', '∕'), dir) { n -> n in names }.also { n -> names += n }
                    val loc = here.child(name)
                    ids[loc.path] = it.getString(0)
                    add(Entry(loc, dir, if (dir) 0 else if (it.isNull(3)) -1 else it.getLong(3), it.getLong(4)))
                }
            }
        }
    }

    /** All the rows: an app still fetching them hands over what it has, and a move would take that for the whole folder. */
    private fun complete(children: Uri, columns: Array<String>): Cursor {
        val until = System.nanoTime() + 60_000_000_000
        while (true) {
            val cursor = resolver.query(children, columns, null, null, null) ?: throw IOException("No answer from the app")
            if (!cursor.extras.getBoolean(DocumentsContract.EXTRA_LOADING)) return cursor
            cursor.close()
            if (System.nanoTime() > until) throw IOException("The app is still loading this folder")
            Thread.sleep(500)
        }
    }

    override fun stat(path: String): Entry? {
        val loc = Loc(id, path)
        val parent = loc.parent ?: return Entry(loc, true)
        return try {
            list(parent.path).firstOrNull { it.name == loc.name }
        } catch (_: FileNotFoundException) {
            null
        }
    }

    override fun read(path: String, offset: Long): InputStream = ask {
        (resolver.openInputStream(uri(doc(path))) ?: throw FileNotFoundException(path)).also { if (offset > 0) it.skipFully(offset) }
    }

    private fun create(path: String, mime: String): String = ask {
        val loc = Loc(id, path)
        val made = DocumentsContract.createDocument(resolver, uri(doc(loc.parent!!.path)), mime, loc.name) ?: throw IOException("Can't create $path")
        DocumentsContract.getDocumentId(made).also { ids[path] = it }
    }

    override fun put(path: String, source: InputStream, size: Long, modified: Long) = ask {
        val target = stat(path)?.let { doc(path) } ?: create(path, "application/octet-stream")
        val fd = resolver.openFileDescriptor(uri(target), "wt") ?: throw IOException("Can't write $path")
        ParcelFileDescriptor.AutoCloseOutputStream(fd).use { source.copyTo(it, 1 shl 17) }
        Unit
    }

    override fun mkdir(path: String) {
        if (stat(path) != null) throw FileAlreadyExistsException(path)
        create(path, Document.MIME_TYPE_DIR)
    }

    override fun delete(path: String, isDir: Boolean) = ask {
        if (!DocumentsContract.deleteDocument(resolver, uri(doc(path)))) throw IOException("Can't delete $path")
        forget(path)
        Unit
    }

    override fun rename(from: String, to: String) = ask {
        val a = Loc(id, from)
        val b = Loc(id, to)
        if (stat(to) != null) throw FileAlreadyExistsException(to)
        var doc = uri(doc(from))
        if (a.parent != b.parent) {
            if (a.name != b.name) throw IOException("Moving and renaming at once")
            doc = DocumentsContract.moveDocument(resolver, doc, uri(doc(a.parent!!.path)), uri(doc(b.parent!!.path))) ?: throw IOException("Can't move $from")
        } else {
            // Null means the document kept its id.
            doc = DocumentsContract.renameDocument(resolver, doc, b.name) ?: doc
        }
        forget(from)
        ids[to] = DocumentsContract.getDocumentId(doc)
    }

    override fun space(): Space? = null
}
