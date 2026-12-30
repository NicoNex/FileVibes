package com.niconex.filevibes.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ListItemShapes
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.niconex.filevibes.BuildConfig
import com.niconex.filevibes.R
import com.niconex.filevibes.data.FilesApp
import com.niconex.filevibes.data.Theme
import com.niconex.filevibes.ops.Trash

@Composable
fun SettingsScreen() {
    val prefs = LocalModel.current.prefs
    val context = LocalContext.current
    SubScreen(stringResource(R.string.settings)) {
        Section(R.string.appearance)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)) {
            Theme.entries.forEachIndexed { i, theme ->
                ToggleButton(
                    prefs.theme == theme, { prefs.theme = theme }, Modifier.weight(1f).height(48.dp),
                    shapes = when (i) {
                        0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                        Theme.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                        else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                    },
                ) { Text(stringResource(listOf(R.string.theme_system, R.string.theme_light, R.string.theme_dark)[i]), maxLines = 1) }
            }
        }
        Spacer(Modifier.height(12.dp))
        val locales = Build.VERSION.SDK_INT >= 33
        val dynamic = Build.VERSION.SDK_INT >= 31
        val looks = listOfNotNull<@Composable (ListItemShapes) -> Unit>(
            if (dynamic) ({ Toggle(it, R.string.wallpaper_colors, R.string.wallpaper_colors_text, prefs.wallpaperColors) { on -> prefs.wallpaperColors = on } }) else null,
            if (locales) ({ shapes ->
                SegmentedListItem(
                    { context.startActivity(Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.parse("package:${context.packageName}"))) },
                    shapes, colors = rowColors(), supportingContent = { Text(stringResource(R.string.language_text)) },
                ) { Text(stringResource(R.string.language)) }
            }) else null,
        )
        Rows(looks.size) { i, shapes -> looks[i](shapes) }
        Section(R.string.files)
        val filesApp = remember { FilesApp(context) }
        var ours by remember { mutableStateOf(false) }
        LifecycleResumeEffect(Unit) {
            ours = filesApp.isOurs()
            onPauseOrDispose {}
        }
        Rows(4) { i, shapes ->
            when (i) {
                0 -> Toggle(shapes, R.string.show_hidden, R.string.show_hidden_text, prefs.showHidden) { prefs.showHidden = it }
                1 -> Toggle(shapes, R.string.use_trash, stringResource(R.string.use_trash_text, Trash.KEEP_DAYS), prefs.useTrash) { prefs.useTrash = it }
                2 -> Toggle(shapes, R.string.two_panes, R.string.two_panes_text, prefs.twoPanes) { prefs.twoPanes = it }
                else -> SegmentedListItem(
                    filesApp::choose, shapes, colors = rowColors(),
                    supportingContent = { Text(stringResource(if (ours) R.string.default_app_on else R.string.default_app_off)) },
                ) { Text(stringResource(R.string.default_app)) }
            }
        }
        Section(R.string.about)
        Rows(1) { _, shapes ->
            SegmentedListItem(
                { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/NicoNex/FileVibes"))) } },
                shapes, colors = rowColors(), supportingContent = { Text(stringResource(R.string.about_text)) },
            ) { Text("FileVibes ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Toggle(shapes: ListItemShapes, title: Int, text: Int, value: Boolean, set: (Boolean) -> Unit) = Toggle(shapes, title, stringResource(text), value, set)

@Composable
private fun Toggle(shapes: ListItemShapes, title: Int, text: String, value: Boolean, set: (Boolean) -> Unit) =
    SegmentedListItem({ set(!value) }, shapes, colors = rowColors(), supportingContent = { Text(text) }, trailingContent = { Switch(value, null) }) { Text(stringResource(title)) }
