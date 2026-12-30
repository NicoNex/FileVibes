package com.niconex.filevibes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Category
import com.niconex.filevibes.data.Kind
import com.niconex.filevibes.data.kind
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Fs
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.ops.Trash
import com.niconex.filevibes.ops.Trashed
import com.niconex.filevibes.ops.Sort
import com.niconex.filevibes.ops.sortedWith
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Reloads after anything that changed files, the first time included. */
@Composable
private fun OnChange(block: suspend () -> Unit) = LaunchedEffect(LocalModel.current.changes) { block() }

private class SortedListing(model: AppModel, first: Sort) : Listing(model) {
    /** The files and the order they are in, which change together. */
    var arranged by mutableStateOf(emptyList<Entry>() to first)
    override val shown get() = arranged.first
    override val sort get() = arranged.second
}

/** Files from all over, too many to put in [order] on the main thread. */
@Composable
private fun rememberSorted(order: () -> Sort): Listing {
    val model = LocalModel.current
    val listing = remember { SortedListing(model, order()) }
    LaunchedEffect(listing) {
        snapshotFlow { listing.entries to order() }.collectLatest { (files, sort) ->
            listing.arranged = withContext(Dispatchers.Default) { files.sortedWith(sort) } to sort
        }
    }
    return listing
}

/** A listing under a title, with the tools for whatever is selected. */
@Composable
private fun ListScreen(listing: Listing, bar: @Composable () -> Unit, empty: String, tools: @Composable () -> Unit = { SelectionTools(listing) }, header: @Composable () -> Unit = {}, where: Boolean = false, onOpen: ((Entry) -> Unit)? = null) {
    BackHandler(listing.selected.isNotEmpty(), listing::clearSelection)
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding().imePadding()) {
        Column {
            if (listing.selected.isEmpty()) bar() else SelectionBar(listing)
            header()
            when {
                listing.shown.isNotEmpty() -> FileList(listing, where = where, onOpen = onOpen)
                listing.loading || listing.entries.isNotEmpty() -> Waiting()
                listing.error != null -> Empty(listing.error!!.explain(LocalResources.current))
                else -> Empty(empty)
            }
        }
        Rising(listing.selected.isNotEmpty(), Modifier.align(Alignment.BottomCenter), tools)
    }
}

@Composable
private fun TitleBar(title: String, icon: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack, actions: @Composable () -> Unit = {}) {
    val model = LocalModel.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton(icon, R.string.back, model::pop)
        Text(title, Modifier.weight(1f).padding(start = 4.dp), style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** Walks the folders of every place to say where the files go. */
@Composable
fun DestinationScreen(screen: Screen.Destination) {
    val (clip, pane) = screen
    val model = LocalModel.current
    // A folder made on the way shows up.
    LaunchedEffect(Unit) { snapshotFlow { model.changes }.drop(1).collect { pane.refresh() } }
    BackHandler(pane.canGoBack, pane::back)
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).statusBarsPadding().navigationBarsPadding()) {
        TitleBar(stringResource(if (clip.move) R.string.move_to else R.string.copy_to), Icons.Rounded.Close) {
            BarButton(Icons.Rounded.CreateNewFolder, R.string.new_folder) { model.dialog = Dialog.NewItem(pane.loc, folder = true) }
        }
        Crumbs(pane)
        Box(Modifier.weight(1f)) {
            val error = pane.error
            when {
                error != null -> Problem(pane, error)
                pane.shown.isNotEmpty() -> key(pane.loc) { FileList(pane, onOpen = { pane.open(it.loc) }) }
                pane.loading -> Waiting()
                else -> Empty(stringResource(R.string.no_folders))
            }
        }
        Button(
            // The button stays under the finger while the screen leaves.
            { if (model.stack.last() == screen) { model.pop(); model.paste(pane.loc, clip) } }, Modifier.fillMaxWidth().padding(16.dp).height(56.dp),
            enabled = pane.error == null && !(clip.move && clip.entries.all { it.loc.parent == pane.loc }),
        ) { Text(stringResource(if (clip.move) R.string.move_here else R.string.copy_here)) }
    }
}

@Composable
fun CollectionScreen(category: Category) {
    val model = LocalModel.current
    val prefs = model.prefs
    val listing = rememberSorted { prefs.collectionSort }
    OnChange { listing.load { model.media.of(category) } }
    ListScreen(listing, { TitleBar(stringResource(category.label)) { SortButton(prefs.collectionSort) { prefs.collectionSort = it } } }, stringResource(R.string.empty_category), where = category != Category.Images && category != Category.Videos)
}

@Composable
fun TrashScreen() {
    val model = LocalModel.current
    var items by remember { mutableStateOf(emptyList<Trashed>()) }
    val listing = remember { Listing(model) }
    var sure by remember { mutableStateOf<List<Trashed>?>(null) }
    OnChange {
        listing.load {
            items = model.mounts.all.value.filter { it.root != null }.flatMap { Trash.list(model.mounts.disk(it.id)) }.sortedByDescending { it.at }
            items.map { it.entry }
        }
    }
    fun chosen() = items.filter { it.entry.loc in listing.selected }
    ListScreen(
        listing, empty = stringResource(R.string.empty_trash),
        bar = { TitleBar(stringResource(R.string.trash)) { if (items.isNotEmpty()) TextButton({ sure = items }) { Text(stringResource(R.string.empty_it)) } } },
        header = { if (items.isNotEmpty()) Text(stringResource(R.string.trash_text, Trash.KEEP_DAYS), Modifier.padding(horizontal = 24.dp, vertical = 4.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) },
        tools = {
            HorizontalFloatingToolbar(expanded = true, modifier = Modifier.padding(16.dp)) {
                TextButton({ model.transfers.restore(chosen()); listing.clearSelection() }) { Icon(Icons.Rounded.Restore, null, Modifier.size(20.dp)); Text(stringResource(R.string.restore), Modifier.padding(start = 8.dp)) }
                TextButton({ sure = chosen() }) { Icon(Icons.Rounded.DeleteForever, null, Modifier.size(20.dp)); Text(stringResource(R.string.delete), Modifier.padding(start = 8.dp)) }
            }
        },
        // What is in the trash isn't opened, only chosen.
        onOpen = listing::toggle,
    )
    sure?.let { doomed ->
        Confirm(pluralStringResource(R.plurals.delete_title, doomed.size, doomed.size, doomed[0].entry.name), stringResource(R.string.delete_text), R.string.delete, { sure = null }) {
            model.transfers.drop(doomed)
            listing.clearSelection()
        }
    }
}

/** Visits everything under [from], parents first; folders that can't be read are passed over. */
private suspend fun walk(fs: Fs, from: String, hidden: Boolean, visit: (Entry) -> Unit) {
    val left = ArrayDeque(listOf(from))
    while (left.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val here = left.removeLast()
        val list = try {
            fs.list(here)
        } catch (e: IOException) {
            if (here == from) throw e else continue
        }
        for (e in list) {
            if ((e.hidden && !hidden) || e.name == Trash.DIR) continue
            visit(e)
            if (e.isTree) left += e.loc.path
        }
    }
}

@Composable
fun SearchScreen(from: Loc) {
    val model = LocalModel.current
    val listing = rememberSorted { model.prefs.sort }
    var query by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf<Kind?>(null) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalFocusManager.current
    LaunchedEffect(Unit) { if (query.isEmpty() && kind == null) focus.requestFocus() }
    LaunchedEffect(query, kind, model.changes) {
        val q = query.trim()
        listing.clearSelection()
        listing.entries = emptyList()
        listing.error = null
        if (q.isEmpty() && kind == null) return@LaunchedEffect
        listing.loading = true
        try {
            delay(250) // until the typing pauses
            withContext(Dispatchers.IO) {
                val found = ArrayList<Entry>()
                var shown = System.currentTimeMillis()
                try {
                    walk(model.mounts.fs(from.mount), from.path, model.prefs.showHidden) { e ->
                        if (e.name.contains(q, ignoreCase = true) && (kind == null || e.kind == kind || (kind == Kind.Document && e.kind == Kind.Pdf))) found += e
                        // What turned up so far, now and then.
                        if (System.currentTimeMillis() - shown > 300) {
                            shown = System.currentTimeMillis()
                            listing.entries = found.toList()
                        }
                    }
                } catch (e: IOException) {
                    listing.error = e
                }
                listing.entries = found
            }
        } finally {
            listing.loading = false
        }
    }
    ListScreen(
        listing, empty = stringResource(if (query.isBlank() && kind == null) R.string.search_hint else R.string.nothing_found), where = true,
        bar = {
            TextField(
                query, { query = it }, Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp).focusRequester(focus), singleLine = true, shape = CircleShape,
                placeholder = { Text(stringResource(R.string.search_in, from.name.ifEmpty { model.mounts[from.mount]?.name.orEmpty() }), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                leadingIcon = { IconButton(model::pop) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                trailingIcon = {
                    if (listing.loading) LoadingIndicator(Modifier.size(32.dp))
                    else if (query.isNotEmpty()) IconButton({ query = "" }) { Icon(Icons.Rounded.Close, stringResource(R.string.clear)) }
                },
                colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions { keyboard.clearFocus() },
            )
        },
        header = {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                SortButton(model.prefs.sort) { model.prefs.sort = it }
                Category.entries.forEach { c -> FilterChip(kind == c.kind, { kind = if (kind == c.kind) null else c.kind }, { Text(stringResource(c.label)) }) }
            }
        },
    )
}

private class Usage(val byKind: Map<Kind, Long>, val folders: List<Pair<Entry, Long>>)

@Composable
fun AnalyzeScreen(mount: String) {
    val model = LocalModel.current
    val listing = remember { Listing(model) }
    var usage by remember { mutableStateOf<Usage?>(null) }
    OnChange {
        listing.load {
            val fs = model.mounts.fs(mount)
            val kinds = HashMap<Kind, Long>()
            val folders = HashMap<String, Long>()
            val files = ArrayList<Entry>()
            walk(fs, "/", hidden = true) { e ->
                if (!e.isDir) {
                    val bytes = e.size.coerceAtLeast(0)
                    kinds.merge(if (e.kind == Kind.Pdf) Kind.Document else e.kind, bytes, Long::plus)
                    if (e.loc.path.lastIndexOf('/') > 0) folders.merge(e.loc.path.substring(1).substringBefore('/'), bytes, Long::plus)
                    files += e
                }
            }
            val top = Loc(mount, "/")
            usage = Usage(kinds, folders.entries.sortedByDescending { it.value }.take(6).map { Entry(top.child(it.key), true) to it.value })
            files.sortedByDescending { it.size }.take(100)
        }
    }
    val u = usage
    ListScreen(
        listing, { TitleBar(stringResource(R.string.analyze)) }, stringResource(R.string.empty_folder), where = true,
        header = { if (u != null && listing.selected.isEmpty()) UsageChart(u) },
    )
}

@Composable
private fun UsageChart(u: Usage) {
    val model = LocalModel.current
    val total = u.byKind.values.sum().coerceAtLeast(1)
    val scheme = MaterialTheme.colorScheme
    val colors = listOf(scheme.primary, scheme.tertiary, scheme.secondary, scheme.outline)
    // Four parts at most: more than that and the bar is a puzzle.
    val kinds = u.byKind.entries.sortedByDescending { it.value }
    val parts = kinds.take(3).map { stringResource(it.key.label) to it.value } + (stringResource(R.string.kind_rest) to kinds.drop(3).sumOf { it.value })
    Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().height(28.dp).clip(RoundedCornerShape(14.dp)), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            parts.forEachIndexed { i, (_, bytes) -> if (bytes * 200 > total) Box(Modifier.weight(bytes.toFloat()).fillMaxHeight().clip(RoundedCornerShape(6.dp)).background(colors[i])) }
        }
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            parts.forEachIndexed { i, (name, bytes) ->
                if (bytes > 0) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(12.dp).clip(CircleShape).background(colors[i]))
                    Text("$name  ${size(bytes)}", style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            u.folders.forEach { (folder, bytes) ->
                androidx.compose.material3.AssistChip({ model.browse(folder.loc) }, { Text("${folder.name}  ${size(bytes)}") }, leadingIcon = { Icon(Kind.Folder.icon, null, Modifier.size(18.dp)) })
            }
        }
        Text(stringResource(R.string.largest), style = MaterialTheme.typography.titleSmall, color = scheme.primary)
    }
}
