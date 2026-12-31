package com.niconex.filevibes

import com.niconex.filevibes.fs.Connection
import com.niconex.filevibes.fs.Protocol
import com.niconex.filevibes.fs.UntrustedServer
import com.niconex.filevibes.ops.FileOps
import com.niconex.filevibes.ops.Meter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import java.io.IOException
import java.util.UUID
import kotlin.random.Random

/** The same round trip for each of [servers]: "protocol|host|port|path|user|password|tls", separated by spaces. */
fun checkServers(servers: String) = servers.split(' ').forEach { line ->
    val f = line.split('|')
    val c = Connection(protocol = Protocol.valueOf(f[0]), host = f[1], port = f[2].toInt(), path = f[3], user = f[4], password = f[5], secure = f[6] == "tls")
    println(line)
    check(c)
}

private fun check(c: Connection) {
    var fs = c.open()
    try {
        fs.list("/")
    } catch (e: UntrustedServer) {
        fs = c.copy(trusted = e.fingerprint).open()
        assertThrows(UntrustedServer::class.java) { c.copy(trusted = "other").open().list("/") }
    }
    // Without a share or an export in the address, the root lists them.
    val top = if (c.protocol in setOf(Protocol.Smb, Protocol.Nfs) && c.path.isEmpty()) "/" + fs.list("/").first { it.name in setOf("share", "media") }.name else ""
    val dir = "$top/tést + 1% ${UUID.randomUUID()}"
    val data = Random.nextBytes(2_000_000)
    fs.mkdir(dir)
    assertTrue(fs.list(dir).isEmpty())
    fs.put("$dir/à b#c.bin", data.inputStream(), data.size.toLong(), 1_000_000_000_000)
    val e = fs.list(dir).single()
    assertEquals("à b#c.bin", e.name)
    assertEquals(data.size.toLong(), e.size)
    if (c.protocol != Protocol.WebDav && c.protocol != Protocol.Nfs) assertEquals(1_000_000_000_000, e.modified)
    assertArrayEquals(data, fs.read(e.loc.path).use { it.readBytes() })
    assertArrayEquals(data.copyOfRange(1_500_001, data.size), fs.read(e.loc.path, 1_500_001).use { it.readBytes() })
    fs.read(e.loc.path).use { it.read() } // left halfway: the next call must still work
    fs.put("$dir/empty", ByteArray(0).inputStream(), 0, 0)
    assertThrows(IOException::class.java) { fs.rename(e.loc.path, "$dir/empty") }
    fs.rename(e.loc.path, "$dir/moved")
    assertNull(fs.stat(e.loc.path))
    assertEquals(data.size.toLong(), fs.stat("$dir/moved")!!.size)
    assertTrue(fs.stat(dir)!!.isDir)
    FileOps(Meter(), { fs }).save(fs.stat("$dir/moved")!!, "edited".toByteArray())
    assertEquals("edited", fs.read("$dir/moved").use { it.readBytes() }.decodeToString())
    assertEquals(setOf("moved", "empty"), fs.list(dir).mapTo(HashSet()) { it.name })
    fs.delete("$dir/moved", false)
    fs.delete("$dir/empty", false)
    fs.delete(dir, true)
    assertNull(fs.stat(dir))
    println("  space ${fs.space()}")
    fs.close()
    if (c.protocol != Protocol.Nfs) assertThrows(IOException::class.java) { c.copy(password = "wrong", trusted = "x").open().list("/") }
}
