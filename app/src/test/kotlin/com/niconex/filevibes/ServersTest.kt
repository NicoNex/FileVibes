package com.niconex.filevibes

import com.niconex.filevibes.fs.Connection
import com.niconex.filevibes.fs.Protocol
import com.niconex.filevibes.fs.UntrustedServer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Test
import java.io.IOException
import java.util.UUID
import kotlin.random.Random

/**
 * The same round trip against real servers. FILEVIBES_SERVERS lists them, as "protocol|host|port|path|user|password|tls"
 * separated by spaces; without it nothing runs. NFS needs a device: its client is native.
 */
class ServersTest {
    @Test fun roundTrip() {
        val servers = System.getenv("FILEVIBES_SERVERS")
        assumeNotNull(servers)
        servers!!.split(' ').forEach { line ->
            val (protocol, host, port, path, user, password, tls) = line.split('|') + ""
            val c = Connection(protocol = Protocol.valueOf(protocol), host = host, port = port.toInt(), path = path, user = user, password = password, secure = tls == "tls")
            println(line)
            check(c)
        }
    }

    private operator fun <T> List<T>.component6() = this[5]
    private operator fun <T> List<T>.component7() = this[6]

    private fun check(c: Connection) {
        var fs = c.open()
        try {
            fs.list("/")
        } catch (e: UntrustedServer) {
            fs = c.copy(trusted = e.fingerprint).open()
            assertThrows(UntrustedServer::class.java) { c.copy(trusted = "other").open().list("/") }
        }
        // Without a share in the address, SMB starts from the list of shares.
        val top = if (c.protocol == Protocol.Smb && c.path.isEmpty()) "/" + fs.list("/").first { it.name == "share" }.name else ""
        val dir = "$top/tést + 1% ${UUID.randomUUID()}"
        val data = Random.nextBytes(3_000_000)
        fs.mkdir(dir)
        assertTrue(fs.list(dir).isEmpty())
        fs.put("$dir/à b#c.bin", data.inputStream(), data.size.toLong(), 1_000_000_000_000)
        val e = fs.list(dir).single()
        assertEquals("à b#c.bin", e.name)
        assertEquals(data.size.toLong(), e.size)
        if (c.protocol != Protocol.WebDav) assertEquals(1_000_000_000_000, e.modified)
        assertArrayEquals(data, fs.read(e.loc.path).use { it.readBytes() })
        assertArrayEquals(data.copyOfRange(2_000_001, data.size), fs.read(e.loc.path, 2_000_001).use { it.readBytes() })
        fs.read(e.loc.path).use { it.read() } // left halfway: the next call must still work
        fs.put("$dir/empty", ByteArray(0).inputStream(), 0, 0)
        assertThrows(IOException::class.java) { fs.rename(e.loc.path, "$dir/empty") }
        fs.rename(e.loc.path, "$dir/moved")
        assertNull(fs.stat(e.loc.path))
        assertEquals(data.size.toLong(), fs.stat("$dir/moved")!!.size)
        assertTrue(fs.stat(dir)!!.isDir)
        fs.delete("$dir/moved", false)
        fs.delete("$dir/empty", false)
        fs.delete(dir, true)
        assertNull(fs.stat(dir))
        println("  space ${fs.space()}")
        fs.close()
        assertThrows(IOException::class.java) { c.copy(password = "wrong", trusted = "x").open().list("/") }
    }
}
