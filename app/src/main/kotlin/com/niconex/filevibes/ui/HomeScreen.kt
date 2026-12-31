package com.niconex.filevibes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Eject
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Category
import com.niconex.filevibes.data.Kind
import com.niconex.filevibes.data.Mount
import com.niconex.filevibes.data.MountKind
import com.niconex.filevibes.data.Mounts
import com.niconex.filevibes.data.kind
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.fs.Loc
import com.niconex.filevibes.fs.Space
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

val Mount.icon: ImageVector
    get() = when (kind) {
        MountKind.Internal -> Icons.Rounded.Smartphone
        MountKind.SdCard -> Icons.Rounded.SdCard
        MountKind.Usb -> Icons.Rounded.Usb
        MountKind.Network -> if (connection?.protocol == com.niconex.filevibes.fs.Protocol.App) Icons.Rounded.Cloud else Icons.Rounded.Dns
    }

@Composable
fun HomeScreen() {
    val model = LocalModel.current
    val mounts by model.mounts.all.collectAsState()
    val wide = windowWidth() == Width.Expanded
    val side = if (wide) 24.dp else 16.dp
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState())) {
        TopRow(Modifier.padding(start = side, end = side - 12.dp, top = 12.dp, bottom = 12.dp))
        RunningTransfers(Modifier.padding(start = side, end = side, bottom = 8.dp))
        if (wide) Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) { Device(mounts); Drives(mounts); Network(mounts) }
            Column(Modifier.weight(1.15f)) { Favorites(mounts); Shelves() }
        } else {
            Device(mounts)
            Favorites(mounts)
            Drives(mounts)
            Network(mounts)
            Shelves()
        }
        // On a phone the tabs float over the end.
        Spacer(Modifier.navigationBarsPadding().height(if (windowWidth() == Width.Compact) PILL_ROOM + 32.dp else 24.dp))
    }
}

@Composable
private fun TopRow(modifier: Modifier) {
    val model = LocalModel.current
    var more by remember { mutableStateOf(false) }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Surface(
            onClick = { model.push(Screen.Search(Loc(Mounts.PRIMARY, "/"))) },
            shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.weight(1f).height(56.dp),
        ) {
            Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                Text(stringResource(R.string.search_files), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Box {
            BarButton(Icons.Rounded.MoreVert, R.string.more) { more = true }
            DropdownMenu(more, { more = false }, shape = MaterialTheme.shapes.large) { MoreScreens { more = false } }
        }
    }
}

@Composable
fun Heading(text: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 20.dp, bottom = 4.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLargeEmphasized)
        action()
    }
}

@Composable
private fun Device(mounts: List<Mount>) = Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    val model = LocalModel.current
    mounts.filter { it.kind == MountKind.Internal }.forEach { key(it.id) { DiskCard(it) } }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BigButton(R.string.downloads, Icons.Rounded.Download, Modifier.weight(1f)) { model.browse(Loc(Mounts.PRIMARY, "/Download")) }
        BigButton(R.string.trash, Icons.Rounded.Delete, Modifier.weight(1f)) { model.push(Screen.Trash) }
    }
}

/** What is plugged in, and where it will show when nothing is. */
@Composable
private fun Drives(mounts: List<Mount>) {
    val drives = mounts.filter { it.kind == MountKind.Usb || it.kind == MountKind.SdCard }
    Heading(stringResource(R.string.drives))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        drives.forEach { key(it.id) { DiskCard(it) } }
        if (drives.isEmpty()) ListItem(
            { Text(stringResource(R.string.no_drives)) }, Modifier.clip(MaterialTheme.shapes.large), supportingContent = { Text(stringResource(R.string.no_drives_text)) },
            leadingContent = { Icon(Icons.Rounded.Usb, null) }, colors = ListItemDefaults.colors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        )
    }
}

@Composable
private fun BigButton(label: Int, icon: ImageVector, modifier: Modifier, onClick: () -> Unit) =
    Surface(onClick, modifier.height(64.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, null, tint = MaterialTheme.colorScheme.primary)
            Text(stringResource(label), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }

/** The folders someone chose to keep at hand. */
@Composable
private fun Favorites(mounts: List<Mount>) {
    val model = LocalModel.current
    val favorites = model.prefs.favorites.mapNotNull { loc -> mounts.firstOrNull { it.id == loc.mount }?.let { loc to it } }
    Heading(stringResource(R.string.favorites)) {
        FilledTonalIconButton(model::chooseFavorite, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Add, stringResource(R.string.add_favorite)) }
    }
    if (favorites.isEmpty()) Column(Modifier.padding(horizontal = 16.dp)) {
        EmptyCard(Icons.Rounded.Star, R.string.no_favorites, R.string.no_favorites_text, model::chooseFavorite)
    }
    Tiles(favorites) { (loc, mount), modifier ->
        var menu by remember { mutableStateOf(false) }
        Box(modifier) {
            Tile(Kind.Folder, loc.name.ifEmpty { mount.name }, Modifier.fillMaxWidth(), { menu = true }) { model.browse(loc) }
            DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.large) {
                DropdownMenuItem({ Text(stringResource(R.string.unpin)) }, { menu = false; model.toggleFavorite(loc) })
            }
        }
    }
}

/** Three to a row, all as wide. */
@Composable
private fun <T> Tiles(all: List<T>, tile: @Composable (T, Modifier) -> Unit) = Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
    all.chunked(3).forEach { row ->
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { key(it) { tile(it, Modifier.weight(1f)) } }
            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun Tile(kind: Kind, name: String, modifier: Modifier, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) = Surface(
    modifier.clip(MaterialTheme.shapes.large).combinedClickable(onClick = onClick, onLongClick = onLongClick), color = MaterialTheme.colorScheme.surfaceContainer,
) {
    Column(Modifier.padding(vertical = 16.dp, horizontal = 8.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KindMark(kind, 56.dp)
        Text(name, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun Network(mounts: List<Mount>) {
    val model = LocalModel.current
    val servers = mounts.filter { it.kind == MountKind.Network }
    Heading(stringResource(R.string.network)) {
        FilledTonalIconButton({ model.push(Screen.AddServer) }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Add, stringResource(R.string.add_server)) }
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (servers.isEmpty()) EmptyCard(Icons.Rounded.Dns, R.string.no_servers, R.string.no_servers_text) { model.push(Screen.AddServer) }
        servers.forEachIndexed { i, m -> key(m.id) { ServerRow(m, i, servers.size) } }
    }
}

@Composable
private fun EmptyCard(icon: ImageVector, title: Int, text: Int, onClick: () -> Unit) = SegmentedListItem(
    onClick = onClick, shapes = ListItemDefaults.segmentedShapes(0, 1), colors = rowColors(),
    leadingContent = { Icon(icon, null) }, supportingContent = { Text(stringResource(text)) },
) { Text(stringResource(title)) }

@Composable
fun rowColors() = ListItemDefaults.segmentedColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
    selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
)

@Composable
fun spaceOf(mount: Mount): Space? {
    val model = LocalModel.current
    val running = model.running()
    // Other apps fill the disk too, while this one is out of sight.
    var visits by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { visits++; onPauseOrDispose {} }
    return produceState<Space?>(null, mount.id, mount.online, running, visits, model.changes) {
        if (visits > 0 && mount.online) value = withContext(Dispatchers.IO) { runCatching { model.mounts.space(mount.id) }.getOrNull() }
    }.value?.takeIf { it.total > 0 }
}

/** A disk and how full it is: the wave is the used part. */
@Composable
private fun DiskCard(mount: Mount) {
    val model = LocalModel.current
    val space = spaceOf(mount)
    val main = mount.kind == MountKind.Internal
    val scheme = MaterialTheme.colorScheme
    val container = if (main) scheme.primaryContainer else scheme.secondaryContainer
    val content = if (main) scheme.onPrimaryContainer else scheme.onSecondaryContainer
    Surface(
        onClick = { model.browse(Loc(mount.id, "/")) },
        shape = RoundedCornerShape(if (main) 32.dp else 24.dp), color = container, contentColor = content, modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(start = 24.dp, end = 16.dp, top = if (main) 20.dp else 12.dp, bottom = if (main) 24.dp else 20.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Icon(mount.icon, null)
                Text(mount.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (mount.removable) FilledTonalIconButton(
                    { model.eject(mount) }, shapes = IconButtonDefaults.shapes(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(containerColor = content.copy(alpha = 0.12f), contentColor = content),
                ) { Icon(Icons.Rounded.Eject, stringResource(R.string.eject_name, mount.name)) }
                else BarButton(Icons.Rounded.PieChart, R.string.analyze) { model.push(Screen.Analyze(mount.id)) }
            }
            if (space != null) {
                val used = space.total - space.free
                if (main) Text(stringResource(R.string.free, size(space.free)), style = MaterialTheme.typography.displaySmallEmphasized)
                Spacer(Modifier.height(if (main) 16.dp else 12.dp))
                val stroke = with(LocalDensity.current) { Stroke((if (main) 10.dp else 6.dp).toPx(), cap = StrokeCap.Round) }
                LinearWavyProgressIndicator(
                    { used.toFloat() / space.total },
                    Modifier.fillMaxWidth().height(if (main) 20.dp else 14.dp).padding(end = 8.dp), color = content, trackColor = content.copy(alpha = 0.2f),
                    stroke = stroke, trackStroke = stroke, wavelength = 44.dp, waveSpeed = 0.dp, amplitude = { 1f },
                )
                Spacer(Modifier.height(10.dp))
                Text(
                    if (main) stringResource(R.string.used_of, size(used), size(space.total)) else stringResource(R.string.free_of, size(space.free), size(space.total)),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun ServerRow(mount: Mount, index: Int, count: Int) {
    val model = LocalModel.current
    val c = mount.connection ?: return
    var menu by remember { mutableStateOf(false) }
    val space = spaceOf(mount)
    SegmentedListItem(
        onClick = { model.browse(Loc(mount.id, "/")) }, shapes = ListItemDefaults.segmentedShapes(index, count), colors = rowColors(),
        onLongClick = { menu = true },
        leadingContent = { Icon(mount.icon, null, tint = if (mount.online) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant) },
        supportingContent = {
            Text(
                when {
                    !mount.online -> stringResource(R.string.not_connected, stringResource(c.protocol.label))
                    space != null -> stringResource(R.string.free_of, size(space.free), size(space.total))
                    else -> stringResource(R.string.connected, stringResource(c.protocol.label))
                },
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            Row {
                if (mount.online) IconButton({ model.eject(mount) }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Eject, stringResource(R.string.disconnect_name, mount.name)) }
                Box {
                    BarButton(Icons.Rounded.MoreVert, R.string.more) { menu = true }
                    DropdownMenu(menu, { menu = false }, shape = MaterialTheme.shapes.large) {
                        if (c.protocol != com.niconex.filevibes.fs.Protocol.App) DropdownMenuItem({ Text(stringResource(R.string.edit)) }, { menu = false; model.push(Screen.EditServer(c)) })
                        DropdownMenuItem({ Text(stringResource(R.string.remove)) }, { menu = false; model.dialog = Dialog.Forget(mount) })
                    }
                }
            }
        },
    ) { Text(mount.name, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
private fun Shelves() {
    val model = LocalModel.current
    if (model.recent.isNotEmpty()) {
        Heading(stringResource(R.string.recent))
        RecentCarousel(model.recent)
    }
    Heading(stringResource(R.string.categories))
    Tiles(Category.entries) { category, modifier -> Tile(category.kind, stringResource(category.label), modifier) { model.push(Screen.Collection(category)) } }
}

@Composable
private fun RecentCarousel(recent: List<Entry>) {
    val model = LocalModel.current
    // Keyed on the files: the carousel keeps its count from when it was made.
    key(recent) {
        HorizontalMultiBrowseCarousel(
            rememberCarouselState { recent.size }, preferredItemWidth = 168.dp, itemSpacing = 8.dp,
            contentPadding = PaddingValues(horizontal = 16.dp), modifier = Modifier.fillMaxWidth().height(168.dp),
        ) { i ->
            val entry = recent[i]
            val picture = pictureOf(entry)
            val (container, content) = entry.kind.colors
            Box(Modifier.fillMaxSize().maskClip(MaterialTheme.shapes.extraLarge).clickable { model.open(entry, recent) }) {
                Surface(Modifier.fillMaxSize(), color = container, contentColor = content) {
                    if (picture != null) AsyncImage(picture, entry.name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
                        Icon(entry.kind.icon, null, Modifier.size(32.dp))
                        Text(entry.name, style = MaterialTheme.typography.labelLarge, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}
