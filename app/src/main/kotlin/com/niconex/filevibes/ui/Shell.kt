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
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SwapVert
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavEntry
import androidx.navigation3.ui.NavDisplay
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Kind

enum class Width { Compact, Medium, Expanded }

/** Phone, small tablet or unfolded phone, tablet: Material's own breakpoints. */
@Composable
fun windowWidth(): Width {
    val dp = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.width.toDp() }
    return if (dp < 600.dp) Width.Compact else if (dp < 840.dp) Width.Medium else Width.Expanded
}

private class TabLook(val label: Int, val icon: ImageVector, val chosen: ImageVector)

private fun look(tab: Screen) = when (tab) {
    Screen.Home -> TabLook(R.string.home, Icons.Outlined.Home, Icons.Rounded.Home)
    Screen.Files -> TabLook(R.string.files, Icons.Outlined.Folder, Icons.Rounded.Folder)
    Screen.Activity -> TabLook(R.string.activity, Icons.Outlined.SwapVert, Icons.Rounded.SwapVert)
    else -> TabLook(R.string.settings, Icons.Outlined.Settings, Icons.Rounded.Settings)
}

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
    // The bar and the rail lie over the screens, and the tabs leave room for them: nothing changes size as they come and go.
    var room by remember { mutableStateOf(PaddingValues()) }
    val density = LocalDensity.current
    // Leaving a tab, the bar still shows which one it was.
    val tab = model.stack.last { it in TABS }
    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
        Scaffold(
            // Above the button and the toolbars of the files.
            snackbarHost = { SnackbarHost(snackbar, Modifier.padding(bottom = if (screen != Screen.Files) 0.dp else if (compact) 88.dp else 124.dp)) { Snackbar(it, shape = MaterialTheme.shapes.large) } },
            bottomBar = {
                AnimatedVisibility(tabs && compact, enter = slideInVertically(tween(300)) { it }, exit = slideOutVertically(tween(300)) { it }) {
                    Box(Modifier.onSizeChanged { room = PaddingValues(bottom = with(density) { it.height.toDp() }) }) { Bar(tab) }
                }
            },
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
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).then(if (it in TABS) Modifier.padding(room).consumeWindowInsets(room) else Modifier)) { Content(it) }
                }
            }
        }
        AnimatedVisibility(tabs && !compact, enter = slideInHorizontally(tween(300)) { -it }, exit = slideOutHorizontally(tween(300)) { -it }) {
            Box(Modifier.onSizeChanged { room = PaddingValues(start = with(density) { it.width.toDp() }) }) { Rail(tab) }
        }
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

@Composable
private fun TabIcon(tab: Screen, selected: Boolean) {
    val running = LocalModel.current.running()
    val look = look(tab)
    BadgedBox({ if (tab == Screen.Activity && running > 0) Badge { Text("$running") } }) {
        Icon(if (selected) look.chosen else look.icon, null)
    }
}

@Composable
private fun Bar(current: Screen) {
    val model = LocalModel.current
    ShortNavigationBar {
        TABS.forEach { tab ->
            ShortNavigationBarItem(tab == current, { model.show(tab) }, { TabIcon(tab, tab == current) }, { Text(stringResource(look(tab).label)) })
        }
    }
}

@Composable
private fun Rail(current: Screen) {
    val model = LocalModel.current
    WideNavigationRail(arrangement = Arrangement.Center) {
        TABS.forEach { tab ->
            WideNavigationRailItem(tab == current, { model.show(tab) }, { TabIcon(tab, tab == current) }, { Text(stringResource(look(tab).label)) }, railExpanded = false)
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
