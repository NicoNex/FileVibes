package com.niconex.filevibes.ui

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.TransactionTooLargeException
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.niconex.filevibes.MainActivity
import com.niconex.filevibes.R
import com.niconex.filevibes.app
import com.niconex.filevibes.data.Category
import com.niconex.filevibes.data.Ejected
import com.niconex.filevibes.data.Ejector
import com.niconex.filevibes.data.Kind
import com.niconex.filevibes.data.Mount
import com.niconex.filevibes.data.MountKind
import com.niconex.filevibes.data.Mounts
import com.niconex.filevibes.data.StreamProvider
import com.niconex.filevibes.data.isText
import com.niconex.filevibes.data.kind
import com.niconex.filevibes.data.mimeOf
import com.niconex.filevibes.fs.Connection
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.fs.LoginFailed
import com.niconex.filevibes.fs.Protocol
import com.niconex.filevibes.fs.UntrustedServer
import java.util.IdentityHashMap
import org.apache.commons.compress.utils.IOUtils
import com.niconex.filevibes.ops.FileOps
import com.niconex.filevibes.ops.Meter
import com.niconex.filevibes.ops.OnConflict
import com.niconex.filevibes.ops.Sort
import com.niconex.filevibes.ops.Task
import com.niconex.filevibes.ops.TextFile
import com.niconex.filevibes.ops.Transfer
import com.niconex.filevibes.ops.Trash
import com.niconex.filevibes.ops.isArchive
import com.niconex.filevibes.ops.sortedWith
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface Screen {
    data object Home : Screen
    data object Files : Screen
    data object Activity : Screen
    data object Settings : Screen
    data class Collection(val category: Category) : Screen
    data class Search(val from: Loc) : Screen
    data class Analyze(val mount: String) : Screen
    data object Trash : Screen
    data object AddServer : Screen
    data class EditServer(val connection: Connection) : Screen
    /** With [picking], a look at the files among which some are being selected. */
    data class Pictures(val entries: List<Entry>, val start: Int, val picking: Listing? = null) : Screen
    data class Text(val entry: Entry) : Screen
    /** Where [clip] goes; an empty one looks for a folder to keep as a favorite. */
    data class Destination(val clip: Clip, val pane: Pane) : Screen
}

val TABS = listOf(Screen.Home, Screen.Files)

sealed interface Dialog {
    data class NewItem(val dir: Loc, val folder: Boolean) : Dialog
    data class Rename(val entries: List<Entry>) : Dialog
    data class Delete(val entries: List<Entry>) : Dialog
    data class Conflict(val clip: Clip, val to: Loc, val names: List<String>) : Dialog
    data class Info(val entries: List<Entry>) : Dialog
    data class Compress(val entries: List<Entry>, val dir: Loc) : Dialog
    data class Extract(val archive: Entry) : Dialog
    data class Trust(val connection: Connection, val server: UntrustedServer) : Dialog
    data class Login(val connection: Connection) : Dialog
    data class Forget(val mount: Mount) : Dialog
    data class Eject(val mount: Mount, val phase: Phase) : Dialog
    enum class Phase { Busy, Working, Safe, Flushed }
}

data class Clip(val entries: List<Entry>, val move: Boolean)

class Message(val text: String, val action: String? = null, val run: () -> Unit = {})

/** Files on screen, and which of them are selected. */
open class Listing(protected val model: AppModel) {
    var entries by mutableStateOf(emptyList<Entry>())
    var loading by mutableStateOf(false)
    var error by mutableStateOf<Exception?>(null)
    var selected by mutableStateOf(emptySet<Loc>())
    /** Shows the selected files alone, to look them over. */
    var onlySelected by mutableStateOf(false)
    /** Where the list was left. */
    var scrolled: Pair<Int, Int>? = null
    open val shown: List<Entry> get() = entries
    /** Off where files are only opened. */
    open val selectable get() = true

    /** The order [shown] is in, where people choose it. */
    open val sort: Sort? get() = null
    val selection: List<Entry> get() = shown.filter { it.loc in selected }
    private var job: Job? = null

    fun toggle(entry: Entry) {
        // A new selection starts among all the files.
        if (selected.isEmpty()) onlySelected = false
        selected = if (entry.loc in selected) selected - entry.loc else selected + entry.loc
    }
    fun selectAll() { onlySelected = false; selected = if (selected.size == shown.size) emptySet() else shown.map { it.loc }.toSet() }
    fun clearSelection() { selected = emptySet() }
    /** Back from the selected files to all of them, then to none selected. */
    fun stepBack() { if (onlySelected) onlySelected = false else clearSelection() }

    fun load(onDone: () -> Unit = {}, block: suspend () -> List<Entry>) {
        job?.cancel()
        job = model.viewModelScope.launch {
            loading = true
            try {
                // A call to a dead server can't be interrupted, but what it says once we have moved on is not listened to.
                val list = withContext(Dispatchers.IO) { runCatching { block() } }
                ensureActive()
                list.onSuccess { entries = it; error = null; onDone() }.onFailure { error = it as? Exception ?: throw it }
                if (selected.isNotEmpty()) selected = selected intersect entries.mapTo(HashSet()) { it.loc }
            } finally {
                if (job == coroutineContext[Job]) loading = false
            }
        }
    }
}

/** One folder being browsed. With [clip], to choose where that goes: only the folders show, without those on their way. */
class Pane(model: AppModel, private val clip: Clip? = null) : Listing(model) {
    override val selectable get() = clip == null
    override val sort get() = model.prefs.sort
    private val taken = clip?.entries.orEmpty().mapTo(HashSet()) { it.loc }
    var loc by mutableStateOf(Loc(Mounts.PRIMARY, "/"))
        private set
    private val trail = mutableStateListOf<Loc>()
    val canGoBack get() = trail.isNotEmpty()
    var filter by mutableStateOf<String?>(null)

    /** Where each folder was scrolled to. */
    val scroll = HashMap<Loc, Pair<Int, Int>>()

    /** What the latest folders held, to show at once on the way back while they are read again. */
    private val known = object : LinkedHashMap<Loc, List<Entry>>() {
        override fun removeEldestEntry(eldest: Map.Entry<Loc, List<Entry>>) = size > 32
    }

    /** Whether the last step went further in, rather than back or up. */
    var deeper = true
        private set

    override val shown by derivedStateOf {
        val prefs = model.prefs
        entries.filter { (clip == null || it.isDir && it.loc !in taken) && (prefs.showHidden || !it.hidden) && (filter.isNullOrBlank() || it.name.contains(filter!!.trim(), ignoreCase = true)) }.sortedWith(prefs.sort)
    }

    fun open(to: Loc, remember: Boolean = true) {
        if (to == loc) return refresh()
        if (remember) trail += loc
        go(to, deeper = loc !in to)
    }

    /** Opens [to] as a fresh start: back then leaves the files instead of retracing older steps. */
    fun start(to: Loc) {
        trail.clear()
        go(to, deeper = loc !in to)
    }

    fun back() { trail.removeLastOrNull()?.let { go(it, deeper = false) } }

    private fun go(to: Loc, deeper: Boolean = true) {
        this.deeper = deeper
        loc = to
        entries = known[to].orEmpty()
        error = null
        filter = null
        clearSelection()
        refresh()
    }

    fun refresh() {
        val at = loc
        load({ known[at] = entries; model.mounts.answered(at.mount) }) { model.mounts.fs(at.mount).list(at.path) }
    }

    /** Leaves a mount that is going away. */
    fun leave(mount: String) {
        trail.removeAll { it.mount == mount }
        known.keys.removeAll { it.mount == mount }
        if (loc.mount == mount) go(Loc(Mounts.PRIMARY, "/"))
    }
}

class AppModel(application: Application) : AndroidViewModel(application) {
    private val context: Context get() = getApplication()
    val prefs = application.app.prefs
    val mounts = application.app.mounts
    val transfers = application.app.transfers
    val media = application.app.media
    val ejector = application.app.ejector

    val stack = mutableStateListOf<Screen>(Screen.Home)
    val panes = listOf(Pane(this), Pane(this))
    var active by mutableStateOf(0)

    /** Every pane on screen or under it, the one choosing a destination included. */
    private val live get() = panes + stack.filterIsInstance<Screen.Destination>().map { it.pane }
    val pane get() = panes[active]
    var clip by mutableStateOf<Clip?>(null)
    var dialog by mutableStateOf<Dialog?>(null)
    val messages = Channel<Message>(Channel.UNLIMITED)
    var recent by mutableStateOf(emptyList<Entry>())
        private set
    var allowed by mutableStateOf(Environment.isExternalStorageManager())
        private set

    /** A folder another app asked for before we may read files. */
    var waiting: Intent? = null

    init {
        if (allowed) start()
        viewModelScope.launch { transfers.finished.collect(::onFinished) }
        viewModelScope.launch {
            mounts.all.collect { all ->
                val ids = all.map { it.id }
                live.forEach { p -> if (p.loc.mount !in ids && Mounts.PRIMARY in ids) p.leave(p.loc.mount) }
                val d = dialog
                if (d is Dialog.Eject && d.phase == Dialog.Phase.Flushed && d.mount.id !in ids) dialog = d.copy(phase = Dialog.Phase.Safe)
            }
        }
        viewModelScope.launch { mounts.torn.collect { say(text(R.string.torn_drive)) } }
    }

    private fun start() {
        viewModelScope.launch(Dispatchers.IO) {
            mounts.all.value.filter { it.root != null && !it.readOnly }.forEach { m -> runCatching { Trash.expire(mounts.disk(m.id)) } }
        }
    }

    /** Back in front: permissions, disks and files may all have changed meanwhile. */
    fun onResume() {
        mounts.refresh()
        val was = allowed
        allowed = Environment.isExternalStorageManager()
        // The group that opens USB drives is given to a process as it starts, so this one makes way for a new one.
        if (allowed && !was) {
            context.startActivity(Intent.makeRestartActivityTask(ComponentName(context, MainActivity::class.java)).apply { waiting?.let { action = it.action; setDataAndType(it.data, it.type) } })
            Runtime.getRuntime().exit(0)
        } else if (allowed) {
            // One that is loading was just sent there by another app.
            live.filter { !it.loading && mounts[it.loc.mount]?.root != null }.forEach { it.refresh() }
            refreshRecent()
        }
    }

    fun refreshRecent() {
        viewModelScope.launch { recent = withContext(Dispatchers.IO) { runCatching { media.recent() }.getOrDefault(emptyList()) } }
    }

    fun text(id: Int, vararg args: Any): String = context.getString(id, *args)
    fun say(text: String, action: String? = null, run: () -> Unit = {}) { messages.trySend(Message(text, action, run)) }

    fun say(error: Throwable) = say(error.explain(context.resources))

    // Getting around

    fun show(tab: Screen) {
        // Home always lies underneath, so back from any tab ends there.
        stack.clear()
        stack += Screen.Home
        if (tab != Screen.Home) stack += tab
    }

    fun push(screen: Screen) { stack += screen }
    fun pop() { if (stack.size > 1) stack.removeAt(stack.lastIndex) }

    fun browse(loc: Loc) {
        pane.start(loc)
        show(Screen.Files)
    }

    /** Like [browse], but whoever is choosing where files go carries on choosing. */
    private fun arrive(loc: Loc) {
        val picker = stack.filterIsInstance<Screen.Destination>().lastOrNull() ?: return browse(loc)
        while (stack.last() != picker) pop()
        picker.pane.open(loc)
    }

    fun open(entry: Entry, among: List<Entry> = listOf(entry), picking: Listing? = null) {
        val kind = entry.kind
        when {
            entry.isDir -> if (stack.last() == Screen.Files) pane.open(entry.loc) else browse(entry.loc)
            kind == Kind.Image -> among.filter { it.kind == Kind.Image }.let { push(Screen.Pictures(it, it.indexOf(entry), picking)) }
            isArchive(entry.name) -> dialog = Dialog.Extract(entry)
            isText(entry.label) || kind == Kind.Other -> openByContents(entry)
            else -> openWith(entry)
        }
    }

    /** The file that shows for as long as a finger rests on it. */
    var peek by mutableStateOf<Entry?>(null)

    private val listings = IdentityHashMap<Screen, Listing>()

    /** The files of a [screen], which keep their selection while another screen lies on top. */
    @Suppress("UNCHECKED_CAST")
    fun <T : Listing> listingOf(screen: Screen, make: () -> T): T {
        listings.keys.retainAll { kept -> stack.any { it === kept } }
        return listings.getOrPut(screen, make) as T
    }

    private var opening: Job? = null

    /** Names say little here: many texts, like the settings of ssh, have no ending at all. */
    private fun openByContents(entry: Entry) {
        val from = stack.last() to pane.loc
        opening?.cancel()
        opening = viewModelScope.launch {
            val text = entry.size <= TEXT_LIMIT && try {
                withContext(Dispatchers.IO) { TextFile.isText(mounts.fs(entry.loc.mount).read(entry.loc.path).use { IOUtils.readRange(it, 8192) }) }
            } catch (e: IOException) {
                return@launch say(e)
            }
            // Whoever asked may have gone elsewhere meanwhile.
            if (stack.last() to pane.loc == from) if (text) push(Screen.Text(entry)) else openWith(entry)
        }
    }

    fun openWith(entry: Entry, choose: Boolean = false) {
        val uri = StreamProvider.uri(entry.loc)
        val local = mounts.file(entry.loc) != null
        val view = Intent(Intent.ACTION_VIEW).setDataAndType(uri, if (choose && mimeOf(entry.name) == "application/octet-stream") "*/*" else mimeOf(entry.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK or if (local) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        try {
            context.startActivity(if (choose) Intent.createChooser(view, entry.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) else view)
        } catch (_: ActivityNotFoundException) {
            say(text(R.string.no_app, entry.name))
        }
    }

    fun share(entries: List<Entry>) {
        val uris = ArrayList(entries.filter { !it.isDir }.map { StreamProvider.uri(it.loc) })
        if (uris.isEmpty()) return say(text(R.string.share_folders))
        val types = entries.filter { !it.isDir }.map { mimeOf(it.name) }.distinct()
        val send = Intent(if (uris.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
            type = types.singleOrNull() ?: types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
            if (uris.size == 1) putExtra(Intent.EXTRA_STREAM, uris[0]) else putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            // The permission to read travels on the clip.
            clipData = ClipData.newRawUri(null, uris[0]).apply { uris.drop(1).forEach { addItem(ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: RuntimeException) {
            // What one app hands another is limited to about a megabyte, addresses of files included.
            if (e.cause !is TransactionTooLargeException) throw e
            say(text(R.string.share_too_many))
        }
    }

    // Changing files

    fun take(listing: Listing, move: Boolean) {
        clip = Clip(listing.selection, move)
        listing.clearSelection()
    }

    fun chooseDestination(listing: Listing, move: Boolean) {
        // A second tap finds nothing selected any more.
        val clip = Clip(listing.selection.ifEmpty { return }, move)
        push(Screen.Destination(clip, Pane(this, clip).apply { start(clip.entries[0].loc.parent!!) }))
        listing.clearSelection()
    }

    fun chooseFavorite() {
        val clip = Clip(emptyList(), move = false)
        push(Screen.Destination(clip, Pane(this, clip).apply { refresh() }))
    }

    fun copyPath(entries: List<Entry>) {
        val paths = entries.joinToString("\n") { mounts.file(it.loc)?.path ?: it.loc.path }
        try {
            context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(null, paths))
        } catch (e: RuntimeException) {
            if (e.cause !is TransactionTooLargeException) throw e
            return say(text(R.string.copy_too_many))
        }
        // Newer Androids show what was copied themselves.
        if (Build.VERSION.SDK_INT < 33) say(text(R.string.path_copied))
    }

    fun paste(to: Loc = pane.loc, what: Clip? = clip) {
        val c = what ?: return
        viewModelScope.launch {
            val names = c.entries.filter { it.loc.parent != to }.mapTo(HashSet()) { it.name }
            val taken = try {
                withContext(Dispatchers.IO) { mounts.fs(to.mount).list(to.path) }.map { it.name }.filter { it in names }
            } catch (e: Exception) {
                return@launch say(e)
            }
            if (taken.isEmpty()) transfer(c, to, OnConflict.KeepBoth) else dialog = Dialog.Conflict(c, to, taken)
        }
    }

    fun transfer(c: Clip, to: Loc, onConflict: OnConflict) {
        if (c === clip) clip = null
        transfers.copy(c.entries, to, onConflict, c.move)
    }

    fun askDelete(entries: List<Entry>) {
        val canTrash = prefs.useTrash && entries.all { mounts[it.loc.mount]?.root != null && "/${Trash.DIR}" !in it.loc.path }
        if (canTrash) transfers.trash(entries) else dialog = Dialog.Delete(entries)
    }

    /** Counts the changes to files, for lists that show some from all over. */
    var changes by mutableStateOf(0)
        private set

    /** Runs a quick change off the main thread, then shows [dir] again. */
    private fun change(dir: Loc, block: () -> Unit) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                say(e)
            }
            changed { it == dir.mount }
        }
    }

    fun create(dir: Loc, name: String, folder: Boolean) = change(dir) {
        val fs = mounts.fs(dir.mount)
        val path = dir.child(name).path
        if (fs.stat(path) != null) throw java.nio.file.FileAlreadyExistsException(name)
        if (folder) fs.mkdir(path) else fs.put(path, ByteArray(0).inputStream(), 0, 0)
    }

    fun rename(entries: List<Entry>, names: List<String>) = change(entries[0].loc) {
        FileOps(Meter(), mounts::fs).rename(entries, names)
    }

    fun toggleFavorite(loc: Loc) {
        prefs.favorites = if (loc in prefs.favorites) prefs.favorites - loc else prefs.favorites + loc
    }

    private fun changed(on: (String) -> Boolean) {
        live.filter { on(it.loc.mount) }.forEach { it.refresh() }
        refreshRecent()
        changes++
    }

    suspend fun save(entry: Entry, bytes: ByteArray) {
        withContext(Dispatchers.IO) { FileOps(Meter(), mounts::fs).save(entry, bytes) }
        changed { it == entry.loc.mount }
    }

    private fun onFinished(t: Transfer) {
        changed(t::touches)
        when (val s = t.state.value) {
            is Transfer.State.Failed -> say(s.error)
            is Transfer.State.Done -> when {
                s.trashed.isNotEmpty() -> say(t.doneLabel(context.resources), text(R.string.undo)) { transfers.restore(s.trashed) }
                t.meter.skipped > 0 -> say(context.resources.getQuantityString(R.plurals.skipped, t.meter.skipped, t.meter.skipped))
                t.task == Task.Extract && s.result != null -> say(t.doneLabel(context.resources), text(R.string.open)) { browse(s.result) }
                else -> say(t.doneLabel(context.resources))
            }
            else -> Unit
        }
    }

    // Disks and servers

    fun eject(mount: Mount, force: Boolean = false) {
        val busy = transfers.running.filter { it.touches(mount.id) }
        if (busy.isNotEmpty() && !force) {
            dialog = Dialog.Eject(mount, Dialog.Phase.Busy)
            return
        }
        viewModelScope.launch {
            dialog = Dialog.Eject(mount, Dialog.Phase.Working)
            busy.forEach { it.cancel(); it.join() }
            // Nothing of ours may keep the disk open, thumbnails being loaded included.
            live.forEach { it.leave(mount.id) }
            if (clip?.entries.orEmpty().any { it.loc.mount == mount.id }) clip = null
            if (mount.kind == MountKind.Network) {
                withContext(Dispatchers.IO) { mounts.disconnect(mount.id) }
                dialog = null
                return@launch say(text(R.string.disconnected, mount.name))
            }
            val done = try {
                ejector.eject(mount)
            } catch (_: IOException) {
                dialog = null
                return@launch say(text(R.string.eject_failed, mount.name))
            }
            if (dialog is Dialog.Eject) dialog = Dialog.Eject(mount, if (done == Ejected.Safe || mounts[mount.id] == null) Dialog.Phase.Safe else Dialog.Phase.Flushed)
        }
    }

    // Hanging up is network work too.
    fun forget(mount: Mount) { viewModelScope.launch(Dispatchers.IO) { mounts.forget(mount.id) } }

    fun openSystemPage(mount: Mount) = ejector.openSystemPage(mount)

    fun helper(): Ejector.Helper = runCatching { ejector.helper() }.getOrDefault(Ejector.Helper.Missing)

    fun allowHelper(mount: Mount) {
        viewModelScope.launch { if (ejector.askHelper()) eject(mount) }
    }

    /** Tries [connection] and saves it once it answers; what stands in the way is asked about, or returned as text. */
    suspend fun connect(connection: Connection): String? {
        val refused = withContext(Dispatchers.IO) {
            if (connection.protocol == Protocol.App) return@withContext null
            val fs = connection.open()
            runCatching { fs.use { it.list("/") } }.exceptionOrNull()
        }
        if (refused is UntrustedServer) {
            dialog = Dialog.Trust(connection, refused)
            return null
        }
        if (refused is Exception) return refused.explain(context.resources)
        withContext(Dispatchers.IO) { mounts.save(connection) }
        arrive(Loc(connection.id, "/"))
        return null
    }

    fun connectSoon(connection: Connection) {
        viewModelScope.launch { connect(connection)?.let { say(it) } }
    }

    fun addTree(uri: Uri, name: String) {
        context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        connectSoon(Connection(protocol = Protocol.App, name = name, host = uri.authority.orEmpty(), path = uri.toString()))
    }

    /** What a pane's error calls for, beyond reading it. */
    fun resolve(mount: String, error: Exception) {
        val c = mounts[mount]?.connection ?: return
        when (error) {
            is UntrustedServer -> dialog = Dialog.Trust(c, error)
            is LoginFailed -> dialog = Dialog.Login(c)
        }
    }

    companion object {
        const val TEXT_LIMIT = 16_000_000
    }
}

val LocalModel = staticCompositionLocalOf<AppModel> { error("No model") }
