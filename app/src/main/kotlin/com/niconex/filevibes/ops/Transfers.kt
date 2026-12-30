package com.niconex.filevibes.ops

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import com.niconex.filevibes.data.Mounts
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.LocalFs
import com.niconex.filevibes.fs.Loc
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

enum class Task { Copy, Move, Delete, Trash, Restore, Compress, Extract }

class Transfer(val id: Int, val task: Task, val entries: List<Entry>, val to: Loc?) {
    sealed interface State {
        data object Running : State
        data class Done(val trashed: List<Trashed> = emptyList(), val result: Loc? = null) : State
        data class Failed(val error: Exception) : State
        data object Cancelled : State
    }

    val state = MutableStateFlow<State>(State.Running)
    internal lateinit var job: Job
    val meter = Meter { job.ensureActive() }
    val running: Boolean get() = state.value == State.Running
    fun touches(mount: String) = to?.mount == mount || entries.any { it.loc.mount == mount }
    fun cancel() = job.cancel()
    suspend fun join() = job.join()
}

/** Everything under way, kept alive by [TransferService] when the app is left. */
class Transfers(private val context: Context, private val mounts: Mounts) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lanes = Semaphore(3)
    private val list = MutableStateFlow(emptyList<Transfer>())
    val all = list.asStateFlow()
    val finished = MutableSharedFlow<Transfer>(extraBufferCapacity = 16)
    private var nextId = 1

    fun copy(chosen: List<Entry>, to: Loc, onConflict: OnConflict, move: Boolean) = chosen.outermost().let { entries ->
        start(if (move) Task.Move else Task.Copy, entries, to) { ops, _ ->
            val placed = ops.copy(entries, to, onConflict, move)
            scan(placed)
            Transfer.State.Done(result = placed.firstOrNull())
        }
    }

    fun delete(chosen: List<Entry>) = chosen.outermost().let { entries ->
        start(Task.Delete, entries, null) { ops, _ ->
            ops.delete(entries)
            Transfer.State.Done()
        }
    }

    fun trash(chosen: List<Entry>) = chosen.outermost().let { entries ->
        start(Task.Trash, entries, null) { _, meter ->
            meter.totalFiles = entries.size
            Transfer.State.Done(
                entries.map {
                    meter.check()
                    meter.current = it.name
                    Trash.put(mounts.fs(it.loc.mount) as LocalFs, it).also { meter.files++ }
                },
            )
        }
    }

    fun restore(items: List<Trashed>) = start(Task.Restore, items.map { it.entry }, null) { _, meter ->
        meter.totalFiles = items.size
        scan(items.map { Trash.restore(mounts.fs(it.entry.loc.mount) as LocalFs, it).also { meter.files++ } })
        Transfer.State.Done()
    }

    fun drop(items: List<Trashed>) = start(Task.Delete, items.map { it.entry }, null) { _, meter ->
        meter.totalFiles = items.size
        items.forEach { meter.check(); Trash.drop(mounts.fs(it.entry.loc.mount) as LocalFs, it); meter.files++ }
        Transfer.State.Done()
    }

    fun zip(entries: List<Entry>, target: Loc) = start(Task.Compress, entries, target.parent) { _, meter ->
        Archives(meter, context.cacheDir, mounts::fs).zip(entries, target)
        scan(listOf(target))
        Transfer.State.Done(result = target)
    }

    fun extract(archive: Entry, to: Loc) = start(Task.Extract, listOf(archive), to) { _, meter ->
        val dir = Archives(meter, context.cacheDir, mounts::fs).extract(archive, to)
        scan(listOf(dir))
        Transfer.State.Done(result = dir)
    }

    private fun start(task: Task, entries: List<Entry>, to: Loc?, work: (FileOps, Meter) -> Transfer.State): Transfer {
        val transfer = Transfer(synchronized(this) { nextId++ }, task, entries, to)
        val fsOf: (String) -> Fs = mounts::fs
        transfer.job = scope.launch(start = CoroutineStart.LAZY) {
            val end = try {
                lanes.withPermit { work(FileOps(transfer.meter, fsOf), transfer.meter) }
            } catch (_: CancellationException) {
                Transfer.State.Cancelled
            } catch (e: Exception) {
                android.util.Log.w("FileVibes", "$task failed", e)
                Transfer.State.Failed(e)
            }
            transfer.state.value = end
            finished.tryEmit(transfer)
        }
        list.update { listOf(transfer) + it }
        transfer.job.start()
        // Refused when the app is already in the background; the work then runs for as long as Android lets it.
        runCatching { context.startForegroundService(Intent(context, TransferService::class.java)) }
        return transfer
    }

    fun clearFinished() = list.update { all -> all.filter { it.running } }

    /** Tells the gallery and the players about files that appeared. */
    private fun scan(places: List<Loc>) {
        val paths = places.mapNotNull { mounts.file(it)?.path }
        if (paths.isNotEmpty()) MediaScannerConnection.scanFile(context, paths.toTypedArray(), null, null)
    }
}
