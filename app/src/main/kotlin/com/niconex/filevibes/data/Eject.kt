package com.niconex.filevibes.data

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import android.provider.DocumentsContract
import android.provider.Settings
import com.niconex.filevibes.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

enum class Ejected {
    /** Unmounted: the drive can go. */
    Safe,

    /** Everything is written, but only the system may unmount: the user has to tap eject there. */
    Flushed,
}

/**
 * Unmounting is for the system alone (MOUNT_UNMOUNT_FILESYSTEMS is a signature permission). Shizuku, where the user has
 * it, lends the shell's rights and makes it one tap; otherwise the app writes everything out and hands over.
 */
class Ejector(private val context: Context, private val mounts: Mounts) {
    enum class Helper { Missing, NeedsPermission, Ready }

    fun helper(): Helper = when {
        !Shizuku.pingBinder() || Shizuku.isPreV11() -> Helper.Missing
        Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED -> Helper.NeedsPermission
        else -> Helper.Ready
    }

    /** Asks Shizuku for its permission; true once granted. */
    suspend fun askHelper(): Boolean {
        val answer = CompletableDeferred<Boolean>()
        val listener = Shizuku.OnRequestPermissionResultListener { _, result -> answer.complete(result == PackageManager.PERMISSION_GRANTED) }
        Shizuku.addRequestPermissionResultListener(listener)
        return try {
            Shizuku.requestPermission(1)
            answer.await()
        } finally {
            Shizuku.removeRequestPermissionResultListener(listener)
        }
    }

    /** Throws when the writes could not be brought to an end: the drive must stay where it is. */
    suspend fun eject(mount: Mount): Ejected {
        flush()
        if (helper() == Helper.Ready && unmount(mount.id)) {
            // The command returns before the news reaches us.
            val gone = withTimeoutOrNull(5_000) { mounts.all.first { all -> all.none { it.id == mount.id } } }
            if (gone != null) return Ejected.Safe
        }
        return Ejected.Flushed
    }

    /** The system's page for this one drive, where Eject is; its list of storage where a maker left that page out. */
    fun openSystemPage(mount: Mount) {
        val page = Intent("android.provider.action.DOCUMENT_ROOT_SETTINGS")
            .setDataAndType(DocumentsContract.buildRootUri("com.android.externalstorage.documents", mount.id), "vnd.android.document/root")
        try {
            context.startActivity(page.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_INTERNAL_STORAGE_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    /** Pushes every write still in memory out to the disks. */
    private suspend fun flush() = withContext(Dispatchers.IO) {
        val sync = ProcessBuilder("sync").start()
        if (!sync.waitFor(60, TimeUnit.SECONDS) || sync.exitValue() != 0) throw IOException("sync")
    }

    private suspend fun unmount(uuid: String): Boolean {
        val service = CompletableDeferred<IBinder>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) { service.complete(binder) }
            override fun onServiceDisconnected(name: ComponentName) = Unit
        }
        val args = Shizuku.UserServiceArgs(ComponentName(context.packageName, Unmounter::class.java.name))
            .daemon(false).processNameSuffix("eject").version(BuildConfig.VERSION_CODE)
        return try {
            Shizuku.bindUserService(args, connection)
            val binder = withTimeoutOrNull(10_000) { service.await() } ?: return false
            withContext(Dispatchers.IO) { runCatching { IUnmounter.Stub.asInterface(binder).unmount(uuid).isEmpty() }.getOrDefault(false) }
        } catch (_: Exception) {
            false
        } finally {
            runCatching { Shizuku.unbindUserService(args, connection, true) }
        }
    }
}

/** Runs in a process of its own with the shell's rights, started by Shizuku. */
class Unmounter : IUnmounter.Stub() {
    override fun destroy() = exitProcess(0)

    override fun unmount(uuid: String): String {
        // Lines read "public:8,1 mounted 1234-ABCD".
        val volume = run("sm", "list-volumes", "public").second.lines().map { it.trim().split(Regex("\\s+")) }
            .firstOrNull { it.size >= 3 && it[2] == uuid }?.get(0) ?: return "No volume $uuid"
        val (code, output) = run("sm", "unmount", volume)
        return if (code == 0) "" else output.ifEmpty { "sm unmount: $code" }
    }

    private fun run(vararg command: String): Pair<Int, String> {
        val process = ProcessBuilder(*command).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().readText()
        return process.waitFor() to output
    }
}
