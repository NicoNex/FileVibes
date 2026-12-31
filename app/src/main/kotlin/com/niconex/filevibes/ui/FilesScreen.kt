package com.niconex.filevibes.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.NoteAdd
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Eject
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Kind
import com.niconex.filevibes.data.kind
import com.niconex.filevibes.data.MountKind
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.fs.LoginFailed
import com.niconex.filevibes.fs.UntrustedServer
import com.niconex.filevibes.ops.Sort
import com.niconex.filevibes.ops.SortBy
import com.niconex.filevibes.ops.isArchive
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** One folder on a phone; places beside it on a tablet, and a second folder for moving things across. */
@Composable
fun FilesScreen() {
    val model = LocalModel.current
    val width = windowWidth()
    val two = model.prefs.twoPanes && width == Width.Expanded
    if (!two && width != Width.Expanded) return PaneView(model.pane, Modifier.fillMaxSize(), framed = false)
    Row(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(end = 12.dp, top = 8.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        PlacesColumn(Modifier.width(232.dp).fillMaxHeight())
        if (two) model.panes.forEachIndexed { i, pane ->
            PaneView(
                pane, framed = true, active = model.active == i,
                modifier = Modifier.weight(1f).pointerInput(i) {
                    // Touching a pane anywhere makes it the one that keys and places act on.
                    awaitPointerEventScope { while (true) { awaitPointerEvent(PointerEventPass.Initial); model.active = i } }
                },
            )
        } else PaneView(model.pane, Modifier.weight(1f), framed = true)
    }
}

@Composable
private fun PlacesColumn(modifier: Modifier) {
    val model = LocalModel.current
    val mounts by model.mounts.all.collectAsState()
    val here = model.pane.loc
    val favorites = model.prefs.favorites.filter { f -> mounts.any { it.id == f.mount } }

    @Composable
    fun place(name: String, icon: androidx.compose.ui.graphics.vector.ImageVector, loc: Loc, eject: (() -> Unit)? = null) = NavigationDrawerItem(
        label = { Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        selected = here == loc || (loc.path == "/" && here.mount == loc.mount && favorites.none { it == here }),
        onClick = { model.pane.start(loc) }, icon = { Icon(icon, null) },
        badge = eject?.let { { IconButton(it) { Icon(Icons.Rounded.Eject, stringResource(R.string.eject_name, name)) } } },
    )
    Column(modifier.verticalScroll(rememberScrollState())) {
        mounts.forEach { m ->
            key(m.id) { place(m.name, m.icon, Loc(m.id, "/"), if (m.removable || (m.kind == MountKind.Network && m.online)) ({ model.eject(m) }) else null) }
        }
        NavigationDrawerItem({ Text(stringResource(R.string.add_server)) }, false, { model.push(Screen.AddServer) }, icon = { Icon(Icons.Rounded.Add, null) })
        if (favorites.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(vertical = 8.dp, horizontal = 16.dp))
            favorites.forEach { f -> key(f) { place(f.name.ifEmpty { "/" }, Icons.Rounded.Star, f) } }
        }
    }
}

@Composable
fun PaneView(pane: Pane, modifier: Modifier, framed: Boolean, active: Boolean = true) {
    val model = LocalModel.current
    BackHandler(enabled = active && (pane.canGoBack || pane.selected.isNotEmpty() || pane.filter != null)) {
        if (pane.selected.isNotEmpty()) pane.stepBack() else if (pane.filter != null) pane.filter = null else pane.back()
    }
    Surface(
        modifier, shape = if (framed) RoundedCornerShape(28.dp) else RoundedCornerShape(0.dp),
        color = if (!framed) MaterialTheme.colorScheme.surface else if (active) MaterialTheme.colorScheme.surfaceContainerLow else MaterialTheme.colorScheme.surface,
    ) {
        Box(Modifier.fillMaxSize().then(if (framed) Modifier else Modifier.statusBarsPadding())) {
            Column {
                if (pane.selected.isEmpty()) PaneBar(pane) else SelectionBar(pane)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Crumbs(pane, Modifier.weight(1f))
                    val favorite = pane.loc in model.prefs.favorites
                    IconToggleButton(favorite, { model.toggleFavorite(pane.loc) }, Modifier.padding(end = 4.dp)) {
                        Icon(if (favorite) Icons.Rounded.Star else Icons.Rounded.StarBorder, stringResource(if (favorite) R.string.unpin else R.string.pin))
                    }
                }
                PaneBody(pane, stringResource(if (pane.filter.isNullOrBlank()) R.string.empty_folder else R.string.nothing_found), Modifier.weight(1f))
            }
            val clear = if (framed) Modifier else Modifier.navigationBarsPadding()
            PaneActions(pane, clear.align(Alignment.BottomCenter))
            if (pane.selected.isEmpty() && model.clip == null && pane.error == null) NewButton(pane, clear.align(Alignment.BottomEnd))
        }
    }
}

private class Contents(val files: List<Entry>, val waiting: Boolean, val error: Exception?)

/** The folder's files, or what there is to say instead. */
@Composable
fun PaneBody(pane: Pane, empty: String, modifier: Modifier, onOpen: ((Entry) -> Unit)? = null) {
    var pulled by remember { mutableStateOf(false) }
    // A folder read again in a blink needs no indicator, unless someone asked.
    val slow by produceState(false, pane.loading) { if (pane.loading) delay(300) else pulled = false; value = pane.loading }
    PullToRefreshBox(pane.loading && pane.entries.isNotEmpty() && (pulled || slow), { pulled = true; pane.refresh() }, modifier) {
        AnimatedContent(pane.loc, Modifier.fillMaxSize(), transitionSpec = { sharedAxis(pane.deeper) }, label = "folder") { here ->
            // The pane has moved on by the time a folder leaves, so that one keeps what it last showed.
            val now = Contents(pane.shown, pane.loading && pane.entries.isEmpty(), pane.error)
            val last = remember { arrayOf(now) }
            if (here == pane.loc) last[0] = now
            val was = last[0]
            when {
                was.error != null -> Problem(pane, was.error)
                was.files.isNotEmpty() -> FileList(pane, was.files, pane.scroll[here], onScroll = { pane.scroll[here] = it }, onOpen = onOpen)
                was.waiting -> Waiting()
                else -> Empty(empty)
            }
        }
    }
}

@Composable
private fun PaneBar(pane: Pane) {
    val model = LocalModel.current
    val prefs = model.prefs
    var more by remember { mutableStateOf(false) }
    val mount = model.mounts[pane.loc.mount]
    Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 4.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        val up = pane.loc.parent
        if (up != null) BarButton(Icons.AutoMirrored.Rounded.ArrowBack, R.string.up) { pane.open(up) }
        else Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f).padding(start = 4.dp)) {
            Text(pane.loc.name.ifEmpty { mount?.name.orEmpty() }, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        BarButton(Icons.Rounded.Search, R.string.search) { model.push(Screen.Search(pane.loc)) }
        IconButton({ prefs.grid = !prefs.grid }, shapes = IconButtonDefaults.shapes()) {
            Icon(if (prefs.grid) Icons.AutoMirrored.Rounded.ViewList else Icons.Rounded.GridView, stringResource(if (prefs.grid) R.string.as_list else R.string.as_grid))
        }
        SortButton(prefs.sort) { prefs.sort = it }
        Box {
            BarButton(Icons.Rounded.MoreVert, R.string.more) { more = true }
            DropdownMenu(more, { more = false }, shape = MaterialTheme.shapes.large) {
                fun act(block: () -> Unit): () -> Unit = { more = false; block() }
                DropdownMenuItem({ Text(stringResource(R.string.show_hidden)) }, act { prefs.showHidden = !prefs.showHidden }, leadingIcon = { Checkbox(prefs.showHidden, null) })
                if (windowWidth() == Width.Expanded)
                    DropdownMenuItem({ Text(stringResource(R.string.two_panes)) }, act { prefs.twoPanes = !prefs.twoPanes; if (!prefs.twoPanes) model.active = 0 }, leadingIcon = { Checkbox(prefs.twoPanes, null) })
                HorizontalDivider()
                DropdownMenuItem({ Text(stringResource(R.string.select_all)) }, act(pane::selectAll))
                DropdownMenuItem({ Text(stringResource(R.string.refresh)) }, act(pane::refresh))
                DropdownMenuItem({ Text(stringResource(R.string.analyze)) }, act { model.push(Screen.Analyze(pane.loc.mount)) })
                if (mount != null && (mount.removable || mount.kind == MountKind.Network))
                    DropdownMenuItem({ Text(stringResource(if (mount.removable) R.string.eject else R.string.disconnect)) }, act { model.eject(mount) }, leadingIcon = { Icon(Icons.Rounded.Eject, null) })
                HorizontalDivider()
                MoreScreens { more = false }
            }
        }
    }
}

@Composable
fun SortButton(sort: Sort, set: (Sort) -> Unit) {
    var open by remember { mutableStateOf(false) }
    fun pick(to: Sort) { open = false; set(to) }
    Box {
        BarButton(Icons.AutoMirrored.Rounded.Sort, R.string.sort) { open = true }
        DropdownMenu(open, { open = false }, shape = MaterialTheme.shapes.large) {
            SortBy.entries.forEach { by ->
                // The newest and the largest are what people look for first.
                val falling = by != SortBy.Name && by != SortBy.Type
                DropdownMenuItem({ Text(stringResource(by.label)) }, { pick(if (by == sort.by) sort else Sort(by, falling)) }, leadingIcon = { RadioButton(sort.by == by, null) })
            }
            HorizontalDivider()
            DropdownMenuItem({ Text(stringResource(R.string.descending)) }, { pick(sort.copy(descending = !sort.descending)) }, leadingIcon = { Checkbox(sort.descending, null) })
        }
    }
}

val SortBy.label: Int
    get() = when (this) {
        SortBy.Name -> R.string.sort_name
        SortBy.Date -> R.string.sort_date
        SortBy.Added -> R.string.sort_added
        SortBy.Size -> R.string.sort_size
        SortBy.Type -> R.string.sort_type
    }

@Composable
fun SelectionBar(listing: Listing) {
    val selection = listing.selection
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp).height(64.dp), verticalAlignment = Alignment.CenterVertically) {
        BarButton(Icons.Rounded.Close, R.string.clear_selection, onClick = listing::clearSelection)
        Box(Modifier.weight(1f).padding(horizontal = 4.dp)) {
            ToggleButton(listing.onlySelected, { listing.onlySelected = it }) {
                Icon(Icons.Rounded.FilterList, stringResource(R.string.only_selected), Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text(pluralStringResource(R.plurals.selected, selection.size, selection.size), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        val bytes = selection.sumOf { it.size.coerceAtLeast(0) }
        if (bytes > 0) Text(size(bytes), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        BarButton(Icons.Rounded.SelectAll, R.string.select_all, onClick = listing::selectAll)
    }
}

/** The way here, each step a way back; the first opens the other places. */
@Composable
fun Crumbs(pane: Pane, modifier: Modifier = Modifier) {
    val model = LocalModel.current
    val mounts by model.mounts.all.collectAsState()
    val mount = mounts.firstOrNull { it.id == pane.loc.mount }
    val steps = remember(pane.loc) { generateSequence(pane.loc) { it.parent }.toList().reversed() }
    val scroll = rememberScrollState()
    var places by remember { mutableStateOf(false) }
    LaunchedEffect(pane.loc, scroll.maxValue) { scroll.animateScrollTo(scroll.maxValue) }
    Row(modifier.fillMaxWidth().horizontalScroll(scroll).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box {
            Surface(onClick = { places = true }, shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.secondaryContainer) {
                Row(Modifier.height(36.dp).padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (mount != null) Icon(mount.icon, stringResource(R.string.places), Modifier.size(18.dp))
                    Text(mount?.name.orEmpty(), style = MaterialTheme.typography.labelLarge)
                }
            }
            DropdownMenu(places, { places = false }, shape = MaterialTheme.shapes.large) {
                mounts.forEach { m -> DropdownMenuItem({ Text(m.name) }, { places = false; pane.open(Loc(m.id, "/")) }, leadingIcon = { Icon(m.icon, null) }) }
                HorizontalDivider()
                DropdownMenuItem({ Text(stringResource(R.string.add_server)) }, { places = false; model.push(Screen.AddServer) }, leadingIcon = { Icon(Icons.Rounded.Add, null) })
            }
        }
        steps.drop(1).forEach { step ->
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.outline)
            TextButton({ pane.open(step) }, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(step.name, color = if (step == pane.loc) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

private class Finger {
    var down = false
    var wait: Job? = null
}

/** Ends a look at a file when the finger lifts, and keeps the list from scrolling under it until then. */
private suspend fun PointerInputScope.follow(finger: Finger, model: AppModel) = awaitEachGesture {
    val start = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
    finger.down = true
    try {
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (model.peek != null) event.changes.forEach { it.consume() }
            // A finger that moves on is scrolling.
            else if ((event.changes[0].position - start.position).getDistance() > viewConfiguration.touchSlop) finger.wait?.cancel()
        } while (event.changes.any { it.pressed })
    } finally {
        finger.down = false
        finger.wait?.cancel()
        model.peek = null
    }
}

/** Any listing, as rows or tiles. [scrolled] is where it was left. */
@Composable
fun FileList(listing: Listing, all: List<Entry> = listing.shown, scrolled: Pair<Int, Int>? = null, onScroll: (Pair<Int, Int>) -> Unit = {}, where: Boolean = false, onOpen: ((Entry) -> Unit)? = null) {
    val model = LocalModel.current
    val haptics = LocalHapticFeedback.current
    val only = listing.onlySelected && listing.selected.isNotEmpty()
    val files = if (only) all.filter { it.loc in listing.selected } else all
    // Rows and tiles both live in a grid: turning one into the other keeps the place.
    val state = remember { LazyGridState(scrolled?.first ?: 0, scrolled?.second ?: 0) }
    DisposableEffect(state) { onDispose { onScroll(state.firstVisibleItemIndex to state.firstVisibleItemScrollOffset) } }
    // In a new order the list starts over, rather than follow the file that was on top.
    val order = remember { arrayOf(listing.sort) }
    SideEffect { if (order[0] != listing.sort) { order[0] = listing.sort; state.requestScrollToItem(0) } }
    fun tap(e: Entry) = if (listing.selected.isNotEmpty()) listing.toggle(e) else if (onOpen != null) onOpen(e) else model.open(e, files)
    val scope = rememberCoroutineScope()
    val finger = remember { Finger() }
    fun hold(e: Entry) {
        if (!listing.selectable) return tap(e)
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        // A tap already selects by then, so holding only looks. Without a finger, as from TalkBack, nothing would end the look.
        if (listing.selected.isNotEmpty() && finger.down) { model.peek = e; return }
        listing.toggle(e)
        if (finger.down) finger.wait = scope.launch {
            delay(600)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            model.peek = e
        }
    }
    // Tiles have no room for where a file is.
    val grid = model.prefs.grid && !where
    LazyVerticalGrid(
        if (grid) GridCells.Adaptive(108.dp) else GridCells.Fixed(1), Modifier.fillMaxSize().pointerInput(Unit) { follow(finger, model) }, if (only) rememberLazyGridState() else state,
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 8.dp, bottom = PILL_ROOM + 64.dp),
        verticalArrangement = Arrangement.spacedBy(if (grid) 8.dp else ListItemDefaults.SegmentedGap),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        itemsIndexed(files, key = { _, e -> e.loc.toString() }, contentType = { _, _ -> grid }) { i, e ->
            val selected = e.loc in listing.selected
            // While files are being selected a tap selects, so looking at one has a button of its own.
            val peek = if (listing.selected.isNotEmpty() && onOpen == null && !e.isDir && e.kind != Kind.App && !isArchive(e.name)) ({ model.open(e, files, listing) }) else null
            if (grid) FileTile(e, selected, { tap(e) }, { hold(e) }, peek, Modifier.animateItem())
            else FileRow(e, selected, i, files.size, where, listing.sort?.by == SortBy.Added, { tap(e) }, { hold(e) }, peek, Modifier.animateItem())
        }
    }
}

@Composable
fun FileRow(e: Entry, selected: Boolean, index: Int, count: Int, where: Boolean, byAdded: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, peek: (() -> Unit)?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    SegmentedListItem(
        selected = selected, onClick = onClick, onLongClick = onLongClick, modifier = modifier,
        shapes = ListItemDefaults.segmentedShapes(index, count), colors = rowColors(),
        leadingContent = { FileBadge(e, selected, 44.dp) },
        supportingContent = {
            val facts = listOf(if (e.isDir) "" else size(e.size), date(context, if (byAdded) e.added else e.modified)).filter { it.isNotEmpty() }.joinToString("   ")
            Text(if (where) e.loc.parent!!.path else facts, maxLines = 1, overflow = TextOverflow.Ellipsis)
        },
        trailingContent = if (peek != null) ({ BarButton(Icons.Rounded.OpenInFull, R.string.peek, onClick = peek) }) else if (where && !e.isDir) ({ Text(size(e.size)) }) else null,
    ) { Text(e.label, maxLines = 2, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun FileTile(e: Entry, selected: Boolean, onClick: () -> Unit, onLongClick: () -> Unit, peek: (() -> Unit)?, modifier: Modifier) {
    Surface(
        modifier.clip(MaterialTheme.shapes.large).combinedClickable(onClick = onClick, onLongClick = onLongClick).semantics { this.selected = selected },
        // A folder is its own card.
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else if (e.isDir) Color.Transparent else MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().aspectRatio(1.15f), contentAlignment = Alignment.Center) {
                FileBadge(e, selected, if (e.isDir || pictureOf(e) != null) maxHeight else maxHeight * 0.75f)
            }
            Text(e.label, style = MaterialTheme.typography.labelMedium, maxLines = 2, minLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        }
        if (peek != null) Box(contentAlignment = Alignment.TopEnd) {
            IconButton(peek, Modifier.size(44.dp)) {
                Icon(
                    Icons.Rounded.OpenInFull, stringResource(R.string.peek), tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(28.dp).background(MaterialTheme.colorScheme.surface.copy(alpha = 0.85f), CircleShape).padding(6.dp),
                )
            }
        }
    }
}

/** What can be done with the selection, or with what was taken earlier. */
@Composable
private fun PaneActions(pane: Pane, modifier: Modifier) {
    val model = LocalModel.current
    val clip = model.clip
    Rising(pane.selected.isNotEmpty(), modifier) { SelectionTools(pane, pane) }
    Rising(pane.selected.isEmpty() && clip != null && pane == model.pane, modifier) {
        if (clip != null) HorizontalFloatingToolbar(
            expanded = true, colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(),
            // Above the tabs, which lead to where it goes.
            modifier = Modifier.padding(16.dp).padding(bottom = if (windowWidth() == Width.Compact) PILL_ROOM else 0.dp),
        ) {
            IconButton({ model.clip = null }) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
            Text(pluralStringResource(R.plurals.items, clip.entries.size, clip.entries.size), Modifier.align(Alignment.CenterVertically).padding(horizontal = 8.dp), style = MaterialTheme.typography.labelLarge)
            Button({ model.paste(pane.loc) }, enabled = pane.error == null) {
                Icon(if (clip.move) Icons.AutoMirrored.Rounded.DriveFileMove else Icons.Rounded.ContentPaste, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(stringResource(if (clip.move) R.string.move_here else R.string.copy_here))
            }
        }
    }
}

@Composable
fun Rising(visible: Boolean, modifier: Modifier, content: @Composable () -> Unit) = AnimatedVisibility(
    visible, modifier,
    enter = slideInVertically(MaterialTheme.motionScheme.defaultSpatialSpec()) { it } + fadeIn(),
    exit = slideOutVertically(MaterialTheme.motionScheme.fastSpatialSpec()) { it } + fadeOut(),
) { content() }

@Composable
fun SelectionTools(listing: Listing, pane: Pane? = null) {
    val model = LocalModel.current
    val chosen = listing.selection
    var more by remember { mutableStateOf(false) }
    fun act(block: () -> Unit): () -> Unit = { more = false; block() }
    HorizontalFloatingToolbar(expanded = true, colors = FloatingToolbarDefaults.vibrantFloatingToolbarColors(), modifier = Modifier.padding(16.dp)) {
        fun toFiles() { if (pane == null) model.show(Screen.Files) }
        IconButton({ model.take(listing, move = false); toFiles() }) { Icon(Icons.Rounded.ContentCopy, stringResource(R.string.copy)) }
        IconButton({ model.take(listing, move = true); toFiles() }) { Icon(Icons.Rounded.ContentCut, stringResource(R.string.cut)) }
        IconButton({ model.share(chosen) }) { Icon(Icons.Rounded.Share, stringResource(R.string.share)) }
        IconButton({ model.askDelete(chosen); listing.clearSelection() }) { Icon(Icons.Rounded.Delete, stringResource(R.string.delete)) }
        Box {
            IconButton({ more = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more)) }
            DropdownMenu(more, { more = false }, shape = MaterialTheme.shapes.large) {
                val one = chosen.singleOrNull()
                val other = model.panes.firstOrNull { it !== pane }
                if (pane != null && model.prefs.twoPanes && windowWidth() == Width.Expanded && other != null) {
                    DropdownMenuItem({ Text(stringResource(R.string.copy_across)) }, act { model.paste(other.loc, Clip(chosen, move = false)); pane.clearSelection() })
                    DropdownMenuItem({ Text(stringResource(R.string.move_across)) }, act { model.paste(other.loc, Clip(chosen, move = true)); pane.clearSelection() })
                    HorizontalDivider()
                }
                DropdownMenuItem({ Text(stringResource(R.string.move_to)) }, act { model.chooseDestination(listing, move = true) })
                DropdownMenuItem({ Text(stringResource(R.string.copy_to)) }, act { model.chooseDestination(listing, move = false) })
                if (pane != null) DropdownMenuItem({ Text(stringResource(R.string.duplicate)) }, act { model.paste(pane.loc, Clip(chosen, move = false)); pane.clearSelection() })
                DropdownMenuItem({ Text(stringResource(R.string.rename)) }, act { model.dialog = Dialog.Rename(chosen); listing.clearSelection() })
                if (one != null && !one.isDir) DropdownMenuItem({ Text(stringResource(R.string.open_with)) }, act { model.openWith(one, choose = true) })
                if (one != null && !one.isDir) DropdownMenuItem({ Text(stringResource(R.string.open_as_text)) }, act { model.push(Screen.Text(one)) })
                if (pane == null && one != null) DropdownMenuItem({ Text(stringResource(R.string.show_in_folder)) }, act { model.browse(one.loc.parent!!) })
                if (pane != null) DropdownMenuItem({ Text(stringResource(R.string.compress)) }, act { model.dialog = Dialog.Compress(chosen, pane.loc) })
                if (one != null && !one.isDir && isArchive(one.name)) DropdownMenuItem({ Text(stringResource(R.string.extract)) }, act { model.dialog = Dialog.Extract(one); listing.clearSelection() })
                if (one?.isDir == true) DropdownMenuItem(
                    { Text(stringResource(if (one.loc in model.prefs.favorites) R.string.unpin else R.string.pin)) },
                    act { model.toggleFavorite(one.loc); listing.clearSelection() },
                )
                DropdownMenuItem({ Text(stringResource(R.string.copy_path)) }, act { model.copyPath(chosen); listing.clearSelection() })
                DropdownMenuItem({ Text(stringResource(R.string.details)) }, act { model.dialog = Dialog.Info(chosen) })
            }
        }
    }
}

@Composable
private fun NewButton(pane: Pane, modifier: Modifier) {
    val model = LocalModel.current
    var open by remember { mutableStateOf(false) }
    BackHandler(open) { open = false }
    FloatingActionButtonMenu(
        open, modifier = modifier,
        button = {
            ToggleFloatingActionButton(open, { open = it }) {
                Icon(if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add, stringResource(R.string.create), Modifier.animateIcon({ checkedProgress }))
            }
        },
    ) {
        FloatingActionButtonMenuItem({ open = false; model.dialog = Dialog.NewItem(pane.loc, folder = false) }, { Text(stringResource(R.string.new_file)) }, { Icon(Icons.AutoMirrored.Rounded.NoteAdd, null) })
        FloatingActionButtonMenuItem({ open = false; model.dialog = Dialog.NewItem(pane.loc, folder = true) }, { Text(stringResource(R.string.new_folder)) }, { Icon(Icons.Rounded.CreateNewFolder, null) })
    }
}

@Composable
fun Waiting() = Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    // Most folders answer before anyone could read this, and a flash of it looks like a stutter.
    val late by produceState(false) { delay(200); value = true }
    if (late) LoadingIndicator(Modifier.size(64.dp))
}

@Composable
fun Empty(text: String, action: @Composable () -> Unit = {}) = Column(
    // Scrollable, so pulling down still refreshes.
    Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 32.dp, vertical = 72.dp),
    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(20.dp),
) {
    KindMark(com.niconex.filevibes.data.Kind.Folder, 96.dp)
    Text(text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
    action()
}

@Composable
private fun Problem(pane: Pane, error: Exception) {
    val model = LocalModel.current
    Empty(error.explain(LocalResources.current)) {
        if (error is LoginFailed || error is UntrustedServer) Button({ model.resolve(pane.loc.mount, error) }) { Text(stringResource(if (error is LoginFailed) R.string.sign_in else R.string.check_key)) }
        else Button(pane::refresh) { Text(stringResource(R.string.retry)) }
    }
}
