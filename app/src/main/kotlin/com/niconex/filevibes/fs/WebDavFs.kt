package com.niconex.filevibes.fs

import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okio.BufferedSink
import okio.source
import org.w3c.dom.Element
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.nio.file.FileAlreadyExistsException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.xml.parsers.DocumentBuilderFactory

/** WebDAV, as Nextcloud, ownCloud and most NAS boxes speak it. */
class WebDavFs(private val c: Connection) : Fs {
    override val id get() = c.id
    private val tls = Tls(c.trusted)
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).writeTimeout(60, TimeUnit.SECONDS)
        .sslSocketFactory(tls.sockets, tls).hostnameVerifier(tls.hosts())
        .build()

    private fun url(path: String, dir: Boolean = false): HttpUrl {
        val builder = HttpUrl.Builder().scheme(if (c.secure) "https" else "http").host(c.host).port(c.effectivePort)
        under(c.path, path).split('/').filter { it.isNotEmpty() }.forEach { builder.addPathSegment(it) }
        if (dir) builder.addPathSegment("")
        return builder.build()
    }

    private fun send(path: String, method: String, body: RequestBody? = null, dir: Boolean = false, vararg headers: Pair<String, String>): Response = io {
        val request = Request.Builder().url(url(path, dir)).method(method, body).apply {
            if (c.user.isNotEmpty()) header("Authorization", Credentials.basic(c.user, c.password, Charsets.UTF_8))
            headers.forEach { (k, v) -> header(k, v) }
        }.build()
        val response = try {
            http.newCall(request).execute()
        } catch (e: IOException) {
            throw tls.explain(e)
        }
        if (response.isSuccessful) return response
        response.close()
        throw when (response.code) {
            401 -> LoginFailed()
            403 -> java.nio.file.AccessDeniedException(path)
            404 -> FileNotFoundException(path)
            412 -> FileAlreadyExistsException(path)
            else -> IOException("HTTP ${response.code} ${response.message}")
        }
    }

    private fun find(path: String, depth: Int): List<DavEntry> =
        send(path, "PROPFIND", PROPS.toRequestBody("application/xml".toMediaType()), headers = arrayOf("Depth" to "$depth")).use { parseDav(it.body.byteStream()) }

    override fun list(path: String): List<Entry> {
        val here = Loc(id, path)
        // The folder answers for itself too. A server behind a proxy may give other paths than ours, so go by its own.
        val all = find(path, 1)
        val self = all.minByOrNull { it.path.length }
        return all.filter { it !== self }.map { Entry(here.child(it.path.substringAfterLast('/')), it.isDir, if (it.isDir) 0 else it.size, it.modified) }
    }

    override fun stat(path: String): Entry? = try {
        find(path, 0).firstOrNull()?.let { Entry(Loc(id, path), it.isDir, if (it.isDir) 0 else it.size, it.modified) }
    } catch (_: FileNotFoundException) {
        null
    }

    override fun read(path: String, offset: Long): InputStream {
        val response = send(path, "GET", headers = if (offset > 0) arrayOf("Range" to "bytes=$offset-") else emptyArray())
        return response.body.byteStream().also { if (offset > 0 && response.code != 206) it.skipFully(offset) }
    }

    override fun put(path: String, source: InputStream, size: Long, modified: Long) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = size
            override fun isOneShot() = true
            override fun writeTo(sink: BufferedSink) { sink.writeAll(source.source()) }
        }
        // Nextcloud keeps the date it is told; the others ignore the header.
        send(path, "PUT", body, headers = if (modified > 0) arrayOf("X-OC-Mtime" to "${modified / 1000}") else emptyArray()).close()
    }

    override fun mkdir(path: String) = send(path, "MKCOL", dir = true).close()
    override fun delete(path: String, isDir: Boolean) = send(path, "DELETE", dir = isDir).close()
    override fun rename(from: String, to: String) =
        send(from, "MOVE", headers = arrayOf("Destination" to url(to).toString(), "Overwrite" to "F")).close()

    override fun space(): Space? = find("/", 0).firstOrNull()?.let { if (it.free >= 0 && it.used >= 0) Space(it.used + it.free, it.free) else null }

    override fun close() {
        http.dispatcher.cancelAll()
        http.connectionPool.evictAll()
    }

    private companion object {
        const val PROPS = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop><d:resourcetype/><d:getcontentlength/>""" +
            """<d:getlastmodified/><d:quota-available-bytes/><d:quota-used-bytes/></d:prop></d:propfind>"""
    }
}

internal class DavEntry(val path: String, val isDir: Boolean, val size: Long, val modified: Long, val free: Long, val used: Long)

internal fun parseDav(xml: InputStream): List<DavEntry> = io {
    // An answer has no business bringing a DTD, and entities could read our own files.
    val factory = DocumentBuilderFactory.newInstance().apply { isNamespaceAware = true; isExpandEntityReferences = false }
    val builder = factory.newDocumentBuilder().apply { setEntityResolver { _, _ -> org.xml.sax.InputSource(java.io.StringReader("")) } }
    val doc = try {
        builder.parse(xml)
    } catch (e: org.xml.sax.SAXException) {
        throw IOException("Not a WebDAV folder", e)
    }
    val date = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply { timeZone = TimeZone.getTimeZone("GMT") }
    val responses = doc.getElementsByTagNameNS("DAV:", "response")
    (0 until responses.length).map { i ->
        val r = responses.item(i) as Element
        fun text(tag: String) = r.getElementsByTagNameNS("DAV:", tag).item(0)?.textContent?.trim().orEmpty()
        val raw = text("href").replace(Regex("^https?://[^/]+"), "")
        DavEntry(
            path = decode(raw).trimEnd('/'),
            isDir = r.getElementsByTagNameNS("DAV:", "collection").length > 0,
            size = text("getcontentlength").toLongOrNull() ?: -1,
            modified = runCatching { date.parse(text("getlastmodified"))!!.time }.getOrDefault(0),
            free = text("quota-available-bytes").toLongOrNull() ?: -1,
            used = text("quota-used-bytes").toLongOrNull() ?: -1,
        )
    }
}

/** Percent-decoding alone: URLDecoder would also turn a "+" in a name into a space. */
private fun decode(s: String): String = java.net.URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
