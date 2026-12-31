package com.niconex.filevibes.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.FloatingToolbarExitDirection
import androidx.compose.material3.FloatingToolbarScrollBehavior
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.WideNavigationRail
import androidx.compose.material3.WideNavigationRailItem
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Kind
import com.niconex.filevibes.data.Mounts
import com.niconex.filevibes.fs.Loc

enum class Width { Compact, Medium, Expanded }

/** Phone, small tablet or unfolded phone, tablet: Material's own breakpoints. */
@Composable
fun windowWidth(): Width {
    val dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (dp < 600.dp) Width.Compact else if (dp < 840.dp) Width.Medium else Width.Expanded
}

private class TabLook(val label: Int, val icon: ImageVector, val chosen: ImageVector)

private fun look(tab: Screen) = if (tab == Screen.Home) TabLook(R.string.home, Icons.Outlined.Home, Icons.Rounded.Home) else TabLook(R.string.files, Icons.Outlined.Folder, Icons.Rounded.Folder)

/** Material's shared axis: what leaves is gone before what comes shows, so the two never blur together. */
fun sharedAxis(deeper: Boolean): ContentTransform {
    val way = if (deeper) 1 else -1
    return slideInHorizontally(tween(300)) { way * it / 10 } + fadeIn(tween(210, 90)) togetherWith slideOutHorizontally(tween(300)) { -way * it / 10 } + fadeOut(tween(90))
}

/** Tabs lie side by side, so none of them comes from further in. */
private val betweenTabs = (fadeIn(tween(210, 90)) togetherWith fadeOut(tween(90))).let { fade -> NavDisplay.transitionSpec { fade } + NavDisplay.popTransitionSpec { fade } }

@Composable
fun Shell() {
    val model = LocalModel.current
    if (!model.allowed) return Welcome()
    AskPermissions()
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(Unit) {
        for (m in model.messages) {
            // A new message doesn't queue behind an old one that has been read.
            if (snackbar.showSnackbar(m.text, m.action, duration = if (m.action == null) SnackbarDuration.Short else SnackbarDuration.Long) == SnackbarResult.ActionPerformed) m.run()
        }
    }
    val screen = model.stack.last()
    val tabs = screen in TABS
    val compact = windowWidth() == Width.Compact
    // The rail lies over the screens, and the tabs leave room for it: nothing changes size as it comes and goes.
    var room by remember { mutableStateOf(PaddingValues()) }
    val density = LocalDensity.current
    // Leaving a tab, the rail still shows which one it was.
    val tab = model.stack.last { it in TABS }
    val choosing = screen == Screen.Files && model.pane.selected.isNotEmpty()
    val scroll = FloatingToolbarDefaults.exitAlwaysScrollBehavior(FloatingToolbarExitDirection.Bottom)
    // A folder may be too short to scroll the pill back in.
    LaunchedEffect(screen, choosing, model.pane.loc) { scroll.state.offset = 0f }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).then(if (tabs && compact) Modifier.nestedScroll(scroll) else Modifier)) {
        Scaffold(
            // Above the pill, the button and the toolbars of the files.
            snackbarHost = { SnackbarHost(snackbar, Modifier.navigationBarsPadding().padding(bottom = if (tabs && compact) PILL_ROOM + 16.dp else if (screen == Screen.Files) 100.dp else 0.dp)) { Snackbar(it, shape = MaterialTheme.shapes.large) } },
            contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0),
        ) { _ ->
            NavDisplay(
                backStack = model.stack,
                onBack = model::pop,
                transitionSpec = { sharedAxis(deeper = true) },
                popTransitionSpec = { sharedAxis(deeper = false) },
                // Under the finger the screen slides off the one below.
                predictivePopTransitionSpec = { slideInHorizontally(tween(300, easing = LinearEasing)) { -it / 4 } togetherWith slideOutHorizontally(tween(300, easing = LinearEasing)) { it } },
            ) { key ->
                // The key goes into the saved state, where a screen's own text would bring along every picture it shows, or a password.
                NavEntry(key, contentKey = System.identityHashCode(key), metadata = if (key in TABS) betweenTabs else emptyMap()) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).then(if (it in TABS && !compact) Modifier.padding(room).consumeWindowInsets(room) else Modifier)) { Content(it) }
                }
            }
        }
        AnimatedVisibility(tabs && !compact, enter = slideInHorizontally(tween(300)) { -it }, exit = slideOutHorizontally(tween(300)) { -it }) {
            Box(Modifier.onSizeChanged { room = PaddingValues(start = with(density) { it.width.toDp() }) }) { Rail(tab) }
        }
        // Beside the button that creates files, where there is one.
        val aside = animateDpAsState(if (tab == Screen.Files && model.clip == null && model.pane.error == null) 72.dp else 0.dp, MaterialTheme.motionScheme.defaultSpatialSpec())
        // What can be done with the chosen files takes its place.
        Rising(tabs && compact && !choosing, Modifier.align(Alignment.BottomCenter).offset { IntOffset(-(aside.value / 2).roundToPx(), 0) }) { Pill(tab, scroll) }
    }
    Dialogs()
}

@Composable
private fun Content(screen: Screen) = when (screen) {
    Screen.Home -> HomeScreen()
    Screen.Files -> FilesScreen()
    Screen.Activity -> ActivityScreen()
    Screen.Settings -> SettingsScreen()
    Screen.Trash -> TrashScreen()
    Screen.AddServer -> AddServerScreen()
    is Screen.EditServer -> EditServerScreen(screen.connection)
    is Screen.Collection -> CollectionScreen(screen.category)
    is Screen.Search -> SearchScreen(screen.from)
    is Screen.Analyze -> AnalyzeScreen(screen.mount)
    is Screen.Pictures -> PicturesScreen(screen.entries, screen.start)
    is Screen.Text -> TextScreen(screen.entry)
    is Screen.Destination -> DestinationScreen(screen)
}

/** Home shows the transfers under way, so it says when there are any. */
@Composable
private fun TabIcon(tab: Screen, selected: Boolean) {
    val running = LocalModel.current.running()
    BadgedBox({ if (tab == Screen.Home && running > 0) Badge { Text("$running") } }) {
        Icon(if (selected) look(tab).chosen else look(tab).icon, null)
    }
}

private fun AppModel.choose(tab: Screen) {
    // Files again, from somewhere within them, leads back to the top.
    if (tab == Screen.Files && stack.last() == tab) pane.start(Loc(Mounts.PRIMARY, "/")) else show(tab)
}

/** The tabs on a phone: a toolbar that floats over the files and makes way as they are scrolled. */
@Composable
private fun Pill(current: Screen, scroll: FloatingToolbarScrollBehavior) {
    val model = LocalModel.current
    val scheme = MaterialTheme.colorScheme
    HorizontalFloatingToolbar(
        expanded = true, scrollBehavior = scroll, expandedShadowElevation = 6.dp, contentPadding = PaddingValues(8.dp),
        colors = FloatingToolbarDefaults.standardFloatingToolbarColors(toolbarContainerColor = scheme.surfaceContainerHighest),
        modifier = Modifier.navigationBarsPadding().padding(FloatingToolbarDefaults.ScreenOffset),
    ) {
        val at by animateFloatAsState(TABS.indexOf(current).toFloat(), MaterialTheme.motionScheme.defaultSpatialSpec())
        Row(
            Modifier.selectableGroup().drawBehind {
                val item = Size(size.width / TABS.size, size.height)
                drawRoundRect(scheme.secondaryContainer, Offset(at * item.width, 0f), item, CornerRadius(size.height / 2))
            },
        ) {
            TABS.forEach { tab ->
                Row(
                    Modifier.width(112.dp).height(48.dp).clip(CircleShape).selectable(tab == current, role = Role.Tab) { model.choose(tab) },
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically,
                ) {
                    CompositionLocalProvider(LocalContentColor provides if (tab == current) scheme.onSecondaryContainer else scheme.onSurfaceVariant) {
                        TabIcon(tab, tab == current)
                        Text(stringResource(look(tab).label), style = MaterialTheme.typography.labelLarge, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The screens that no tab leads to, at the end of a menu. */
@Composable
fun MoreScreens(close: () -> Unit) {
    val model = LocalModel.current
    DropdownMenuItem({ Text(stringResource(R.string.activity)) }, { close(); model.push(Screen.Activity) }, leadingIcon = { Icon(Icons.Rounded.SwapVert, null) })
    DropdownMenuItem({ Text(stringResource(R.string.settings)) }, { close(); model.push(Screen.Settings) }, leadingIcon = { Icon(Icons.Rounded.Settings, null) })
}

@Composable
private fun Rail(current: Screen) {
    val model = LocalModel.current
    WideNavigationRail(arrangement = Arrangement.Center) {
        TABS.forEach { tab ->
            WideNavigationRailItem(tab == current, { model.choose(tab) }, { TabIcon(tab, tab == current) }, { Text(stringResource(look(tab).label)) }, railExpanded = false)
        }
    }
}

/** Progress shows in a notification, and from Android 17 a server on the local network needs leave to be reached. */
@Composable
private fun AskPermissions() {
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    LaunchedEffect(Unit) {
        val wanted = buildList {
            if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            if (Build.VERSION.SDK_INT >= 37) add("android.permission.ACCESS_LOCAL_NETWORK")
        }
        if (wanted.isNotEmpty()) ask.launch(wanted.toTypedArray())
    }
}

@Composable
private fun Welcome() {
    val context = LocalContext.current
    Surface(Modifier.fillMaxSize()) {
        Column(
            Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(32.dp).fillMaxWidth(),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(48.dp))
            // The kinds of file, by their shapes.
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    listOf(Kind.Image, Kind.Audio, Kind.Archive).forEach { KindMark(it, 72.dp) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindMark(Kind.Document, 72.dp)
                    KindMark(Kind.Folder, 112.dp)
                    KindMark(Kind.Video, 72.dp)
                }
            }
            Spacer(Modifier.height(48.dp))
            Column(Modifier.widthIn(max = 480.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.displaySmallEmphasized, textAlign = TextAlign.Center)
                Spacer(Modifier.height(16.dp))
                Text(stringResource(R.string.welcome_text), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
                Spacer(Modifier.height(32.dp))
                Button(
                    onClick = {
                        val own = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${context.packageName}"))
                        // Some makers left out the page for a single app.
                        runCatching { context.startActivity(own) }.onFailure { context.startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.fillMaxWidth().height(ButtonDefaults.MediumContainerHeight),
                ) { Text(stringResource(R.string.welcome_button), style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
}

/** What the floating tabs take of the bottom of a phone's screen. */
val PILL_ROOM = 72.dp
