package com.niconex.filevibes.data

import android.content.ContentResolver
import android.os.Bundle
import android.provider.MediaStore
import android.provider.MediaStore.Files.FileColumns
import android.webkit.MimeTypeMap
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.ops.extension
import com.niconex.filevibes.ops.isArchive

/** What a file is, as far as its name tells. */
enum class Kind { Folder, Image, Video, Audio, Document, Pdf, Archive, App, Code, Other }

private val CODE = setOf("kt", "kts", "java", "js", "ts", "py", "c", "h", "cpp", "cc", "hpp", "rs", "go", "rb", "php", "sh", "css", "html", "htm", "xml", "json", "yaml", "yml", "toml", "sql", "gradle", "swift", "lua", "ini", "conf", "properties")
private val TEXT = setOf("txt", "md", "log", "csv", "srt", "vtt", "tex", "nfo", "env", "gitignore")
private val DOCUMENT = setOf("doc", "docx", "odt", "rtf", "xls", "xlsx", "ods", "ppt", "pptx", "odp", "epub", "mobi") + TEXT

fun mimeOf(name: String): String = extension(name).let { ext ->
    // Android didn't know this one until lately.
    if (ext == "jxl") "image/jxl" else MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: if (ext in CODE || ext in TEXT) "text/plain" else "application/octet-stream"
}

fun kindOf(name: String): Kind {
    val ext = extension(name)
    return when {
        ext == "pdf" -> Kind.Pdf
        ext == "apk" || ext == "apks" || ext == "xapk" -> Kind.App
        ext in CODE -> Kind.Code
        ext in DOCUMENT -> Kind.Document
        isArchive(name) || ext == "rar" -> Kind.Archive
        else -> mimeOf(name).let {
            when (it.substringBefore('/')) {
                "image" -> Kind.Image
                "video" -> Kind.Video
                "audio" -> Kind.Audio
                "text" -> Kind.Document
                else -> Kind.Other
            }
        }
    }
}

val Entry.kind: Kind get() = if (isDir) Kind.Folder else kindOf(label)
fun isText(name: String) = extension(name).let { it in CODE || it in TEXT } || mimeOf(name).startsWith("text/")

enum class Category { Images, Videos, Audio, Documents, Archives, Apps }

/** Android's own index of the shared storage: instant where walking the disks would take minutes. */
class Media(private val resolver: ContentResolver, private val mounts: Mounts) {
    private fun query(where: String, limit: Int? = null): List<Entry> {
        val args = Bundle().apply {
            putString(ContentResolver.QUERY_ARG_SQL_SELECTION, "($where) AND ${FileColumns.DATA} NOT LIKE '%/.%'")
            putString(ContentResolver.QUERY_ARG_SQL_SORT_ORDER, "${FileColumns.DATE_MODIFIED} DESC")
            if (limit != null) putInt(ContentResolver.QUERY_ARG_LIMIT, limit)
        }
        val columns = arrayOf(FileColumns.DATA, FileColumns.SIZE, FileColumns.DATE_MODIFIED, FileColumns.DATE_ADDED)
        return resolver.query(MediaStore.Files.getContentUri(MediaStore.VOLUME_EXTERNAL), columns, args, null)?.use {
            buildList {
                while (it.moveToNext()) {
                    val loc = mounts.locate(it.getString(0) ?: continue) ?: continue
                    add(Entry(loc, false, it.getLong(1), it.getLong(2) * 1000, added = it.getLong(3) * 1000))
                }
            }
        }.orEmpty()
    }

    fun of(category: Category): List<Entry> = query(
        when (category) {
            Category.Images -> "${FileColumns.MEDIA_TYPE} = ${FileColumns.MEDIA_TYPE_IMAGE} OR ${endsWith("jxl")}"
            Category.Videos -> "${FileColumns.MEDIA_TYPE} = ${FileColumns.MEDIA_TYPE_VIDEO}"
            Category.Audio -> "${FileColumns.MEDIA_TYPE} = ${FileColumns.MEDIA_TYPE_AUDIO}"
            Category.Documents -> "${FileColumns.MEDIA_TYPE} = ${FileColumns.MEDIA_TYPE_DOCUMENT}"
            Category.Archives -> endsWith("zip", "7z", "rar", "tar", "gz", "tgz", "bz2", "xz")
            Category.Apps -> endsWith("apk", "apks", "xapk")
        },
    )

    fun recent(): List<Entry> = query("${FileColumns.MIME_TYPE} IS NOT NULL AND ${FileColumns.SIZE} > 0", limit = 16)

    private fun endsWith(vararg ext: String) = ext.joinToString(" OR ") { "${FileColumns.DISPLAY_NAME} LIKE '%.$it'" }
}
