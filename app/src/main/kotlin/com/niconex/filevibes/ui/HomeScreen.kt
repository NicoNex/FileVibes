package com.niconex.filevibes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PieChart
import androidx.compose.material.icons.rounded.SdCard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WavyProgressIndicatorDefaults
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
    Column(Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        SearchField(Modifier.padding(horizontal = if (wide) 24.dp else 16.dp, vertical = 12.dp))
        if (wide) Row(Modifier.padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) { Places(mounts) }
            Column(Modifier.weight(1.15f)) { Shelves() }
        } else {
            Places(mounts)
            Shelves()
        }
        Spacer(Modifier.navigationBarsPadding())
    }
}

@Composable
private fun SearchField(modifier: Modifier) {
    val model = LocalModel.current
    Surface(
        onClick = { model.push(Screen.Search(Loc(Mounts.PRIMARY, "/"))) },
        shape = CircleShape, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = modifier.fillMaxWidth().height(56.dp),
    ) {
        Row(Modifier.padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            Icon(Icons.Rounded.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(R.string.search_files), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
fun Heading(text: String, modifier: Modifier = Modifier, action: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(start = 24.dp, end = 12.dp, top = 20.dp, bottom = 4.dp).height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), style = MaterialTheme.typography.titleLargeEmphasized)
        action()
    }
}

@Composable
private fun Places(mounts: List<Mount>) {
    val model = LocalModel.current
    val (servers, disks) = mounts.partition { it.kind == MountKind.Network }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        disks.forEach { key(it.id) { DiskCard(it) } }
    }
    Heading(stringResource(R.string.network)) {
        FilledTonalIconButton({ model.push(Screen.AddServer) }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.Add, stringResource(R.string.add_server)) }
    }
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        if (servers.isEmpty()) SegmentedListItem(
            onClick = { model.push(Screen.AddServer) }, shapes = ListItemDefaults.segmentedShapes(0, 1), colors = rowColors(),
            leadingContent = { Icon(Icons.Rounded.Dns, null) }, supportingContent = { Text(stringResource(R.string.no_servers_text)) },
        ) { Text(stringResource(R.string.no_servers)) }
        servers.forEachIndexed { i, m -> key(m.id) { ServerRow(m, i, servers.size) } }
    }
}

@Composable
fun rowColors() = ListItemDefaults.segmentedColors(
    containerColor = MaterialTheme.colorScheme.surfaceContainer,
    selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
    selectedContentColor = MaterialTheme.colorScheme.onSecondaryContainer,
)

@Composable
fun spaceOf(mount: Mount): Space? {
    val model = LocalModel.current
    val transfers by model.transfers.all.collectAsState()
    val running = transfers.count { it.state.collectAsState().value == com.niconex.filevibes.ops.Transfer.State.Running }
    return produceState<Space?>(null, mount.id, mount.online, running) {
        if (mount.online) value = withContext(Dispatchers.IO) { runCatching { model.mounts.fs(mount.id).space() }.getOrNull() }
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
                else IconButton({ model.push(Screen.Analyze(mount.id)) }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.PieChart, stringResource(R.string.analyze)) }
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
                    IconButton({ menu = true }, shapes = IconButtonDefaults.shapes()) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.more)) }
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
    Heading(stringResource(R.string.categories))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Category.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { category ->
                    Surface(
                        onClick = { model.push(Screen.Collection(category)) }, shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer, modifier = Modifier.weight(1f),
                    ) {
                        Column(Modifier.padding(vertical = 16.dp, horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            KindMark(category.kind, 56.dp)
                            Text(stringResource(category.label), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
    if (model.recent.isNotEmpty()) {
        Heading(stringResource(R.string.recent))
        RecentCarousel(model.recent)
    }
    Heading(stringResource(R.string.shortcuts))
    FlowRow(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Shortcut(stringResource(R.string.downloads), Icons.Rounded.Download) { model.browse(Loc(Mounts.PRIMARY, "/Download")) }
        model.prefs.favorites.filter { model.mounts[it.mount] != null }.forEach { loc ->
            Shortcut(loc.name.ifEmpty { model.mounts[loc.mount]!!.name }, Icons.Rounded.Folder) { model.browse(loc) }
        }
        Shortcut(stringResource(R.string.trash), Icons.Rounded.Delete) { model.push(Screen.Trash) }
    }
}

@Composable
private fun Shortcut(name: String, icon: ImageVector, onClick: () -> Unit) =
    AssistChip(onClick, { Text(name, maxLines = 1) }, leadingIcon = { Icon(icon, null, Modifier.size(18.dp)) }, shape = CircleShape, modifier = Modifier.height(40.dp))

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
