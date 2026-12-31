package com.niconex.filevibes.data

import android.app.usage.StorageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.os.storage.StorageManager
import android.os.storage.StorageVolume
import com.niconex.filevibes.R
import com.niconex.filevibes.fs.Connection
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.fs.LocalFs
import com.niconex.filevibes.fs.Protocol
import com.niconex.filevibes.fs.SafFs
import com.niconex.filevibes.fs.Space
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

enum class MountKind { Internal, SdCard, Usb, Network }

data class Mount(
    val id: String,
    val name: String,
    val kind: MountKind,
    val connection: Connection? = null,
    val root: File? = null,
    /** A server that answered, or a disk that is mounted. */
    val online: Boolean = true,
    val readOnly: Boolean = false,
) {
    val removable: Boolean get() = kind == MountKind.SdCard || kind == MountKind.Usb
}

class MountGone(name: String) : IOException("$name is no longer connected")

/** Every place files can be: the volumes Android has mounted and the servers the user saved. */
class Mounts(private val context: Context, private val vault: Vault) {
    private val storage = context.getSystemService(StorageManager::class.java)
    private val open = ConcurrentHashMap<String, Fs>()
    private val connections = MutableStateFlow(vault.load())
    private val online = MutableStateFlow(emptySet<String>())
    private val state = MutableStateFlow(emptyList<Mount>())
    val all = state.asStateFlow()

    /** Free and total, for the device itself in the figures Android's own settings show. */
    fun space(id: String): Space? {
        if (id != PRIMARY) return fs(id).space()
        val stats = context.getSystemService(StorageStatsManager::class.java)
        return Space(stats.getTotalBytes(StorageManager.UUID_DEFAULT), stats.getFreeBytes(StorageManager.UUID_DEFAULT))
    }

    /** Disks pulled out without being ejected. */
    val torn = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    init {
        refresh()
        storage.registerStorageVolumeCallback(context.mainExecutor, object : StorageManager.StorageVolumeCallback() {
            override fun onStateChanged(volume: StorageVolume) = refresh()
        })
        val filter = IntentFilter(Intent.ACTION_MEDIA_BAD_REMOVAL).apply { addDataScheme("file") }
        context.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                torn.tryEmit(Unit)
            }
        }, filter)
    }

    /** Reads the volumes again: Android has no word for "the user just granted access". */
    fun refresh() {
        val disks = storage.storageVolumes.mapNotNull { v ->
            val mounted = v.state == Environment.MEDIA_MOUNTED || v.state == Environment.MEDIA_MOUNTED_READ_ONLY
            val root = v.directory?.takeIf { mounted } ?: return@mapNotNull null
            val name = if (v.isPrimary) context.getString(R.string.this_device) else v.getDescription(context)
            Mount(
                id = if (v.isPrimary) PRIMARY else v.uuid ?: return@mapNotNull null,
                name = name,
                kind = when {
                    v.isPrimary -> MountKind.Internal
                    // Android keeps USB drives, which may go at any moment, off /storage and out of the media index.
                    root.path.startsWith("/mnt/media_rw/") -> MountKind.Usb
                    else -> MountKind.SdCard
                },
                root = root,
                readOnly = v.state == Environment.MEDIA_MOUNTED_READ_ONLY,
            )
        }
        val servers = connections.value.map { Mount(it.id, it.title, MountKind.Network, it, online = it.id in online.value) }
        val now = disks + servers
        state.value = now
        open.keys.filter { id -> now.none { it.id == id } }.forEach { open.remove(it)?.close() }
    }

    operator fun get(id: String): Mount? = all.value.firstOrNull { it.id == id }

    /** The files of a mount. Servers connect on their first call, not here. */
    fun fs(id: String): Fs {
        val mount = this[id] ?: throw MountGone(id)
        return open.computeIfAbsent(id) {
            val c = mount.connection
            when {
                c == null -> LocalFs(id, mount.root!!)
                c.protocol == Protocol.App -> SafFs(id, context.contentResolver, Uri.parse(c.path))
                else -> c.open()
            }
        }
    }

    /** A disk of this device; servers have no trash. */
    fun disk(id: String) = fs(id) as LocalFs

    fun file(loc: Loc): File? = this[loc.mount]?.root?.let { if (loc.path == "/") it else File(it, loc.path) }

    /** Where a path of the whole device is among the mounts. */
    fun locate(path: String): Loc? = all.value.firstNotNullOfOrNull { m ->
        val root = m.root?.path ?: return@firstNotNullOfOrNull null
        if (path == root) Loc(m.id, "/") else if (path.startsWith("$root/")) Loc(m.id, path.removePrefix(root)) else null
    }

    fun answered(id: String) {
        if (this[id]?.kind != MountKind.Network || id in online.value) return
        online.update { it + id }
        refresh()
    }

    /** Closes the sessions with a server; it connects again when next opened. */
    fun disconnect(id: String) {
        open.remove(id)?.close()
        online.update { it - id }
        refresh()
    }

    fun save(connection: Connection) {
        connections.update { list -> if (list.any { it.id == connection.id }) list.map { if (it.id == connection.id) connection else it } else list + connection }
        vault.save(connections.value)
        disconnect(connection.id)
    }

    fun forget(id: String) {
        val gone = connections.value.firstOrNull { it.id == id } ?: return
        if (gone.protocol == Protocol.App) runCatching {
            context.contentResolver.releasePersistableUriPermission(Uri.parse(gone.path), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        connections.update { list -> list.filter { it.id != id } }
        vault.save(connections.value)
        disconnect(id)
    }

    companion object {
        const val PRIMARY = "primary"
    }
}
