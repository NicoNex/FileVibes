package com.niconex.filevibes.data

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.niconex.filevibes.fs.Connection
import com.niconex.filevibes.fs.Protocol
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import java.net.Inet4Address

private val SERVICES = mapOf(
    "_smb._tcp" to Protocol.Smb, "_nfs._tcp" to Protocol.Nfs, "_sftp-ssh._tcp" to Protocol.Sftp,
    "_ftp._tcp" to Protocol.Ftp, "_webdav._tcp" to Protocol.WebDav, "_webdavs._tcp" to Protocol.WebDav,
)

/** Servers that announce themselves on the local network (mDNS), growing as they answer; stops with its collector. */
fun discoverServers(context: Context): Flow<List<Connection>> = callbackFlow {
    val nsd = context.getSystemService(NsdManager::class.java)
    val found = Channel<Pair<NsdServiceInfo, String>>(Channel.UNLIMITED)
    val listeners = SERVICES.keys.map { type ->
        object : NsdManager.DiscoveryListener {
            override fun onServiceFound(info: NsdServiceInfo) { found.trySend(info to type) }
            override fun onServiceLost(info: NsdServiceInfo) = Unit
            override fun onDiscoveryStarted(type: String) = Unit
            override fun onDiscoveryStopped(type: String) = Unit
            override fun onStartDiscoveryFailed(type: String, error: Int) = Unit
            override fun onStopDiscoveryFailed(type: String, error: Int) = Unit
        }.also { nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, it) }
    }
    // Older Androids resolve one service at a time and refuse the rest.
    launch {
        val servers = LinkedHashMap<String, Connection>()
        for ((info, type) in found) {
            val done = CompletableDeferred<NsdServiceInfo?>()
            @Suppress("DEPRECATION") // its successor needs API 34
            nsd.resolveService(info, object : NsdManager.ResolveListener {
                override fun onServiceResolved(info: NsdServiceInfo) { done.complete(info) }
                override fun onResolveFailed(info: NsdServiceInfo, error: Int) { done.complete(null) }
            })
            val resolved = done.await() ?: continue
            @Suppress("DEPRECATION")
            val address = resolved.host ?: continue
            val host = address.hostAddress?.substringBefore('%') ?: continue
            if (address !is Inet4Address && servers.keys.any { it.startsWith("$type ${info.serviceName} ") }) continue
            val protocol = SERVICES.getValue(type)
            servers["$type ${info.serviceName} "] = Connection(
                protocol = protocol, name = info.serviceName, host = host,
                port = resolved.port.takeIf { it != protocol.port } ?: 0, secure = type != "_webdav._tcp" && type != "_ftp._tcp",
            )
            send(servers.values.toList())
        }
    }
    awaitClose { listeners.forEach { runCatching { nsd.stopServiceDiscovery(it) } } }
}
