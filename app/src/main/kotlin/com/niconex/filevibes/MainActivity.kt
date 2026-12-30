package com.niconex.filevibes

import android.app.DownloadManager
import android.content.Intent
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.core.view.WindowCompat
import com.niconex.filevibes.data.FilesApp
import com.niconex.filevibes.data.asked
import com.niconex.filevibes.ui.AppModel
import com.niconex.filevibes.ui.Dialog
import com.niconex.filevibes.ui.FileVibesTheme
import com.niconex.filevibes.ui.LocalModel
import com.niconex.filevibes.ui.Screen
import com.niconex.filevibes.ui.Shell
import com.niconex.filevibes.ui.isDark

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val dark = isDark(model.prefs.theme)
            // The app's theme may differ from the system's, and the status bar's icons follow the app.
            LaunchedEffect(dark) {
                WindowCompat.getInsetsController(window, window.decorView).run {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            CompositionLocalProvider(LocalModel provides model) {
                FileVibesTheme(model.prefs.theme, model.prefs.wallpaperColors) { Shell() }
            }
        }
        if (savedInstanceState == null) answer(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        answer(intent)
    }

    private fun answer(intent: Intent) {
        if (intent.action != Intent.ACTION_VIEW && intent.action != DownloadManager.ACTION_VIEW_DOWNLOADS) return
        // Without access to the files there is nothing to show yet.
        if (!model.allowed) { model.waiting = intent; return }
        val folder = model.mounts.asked(intent)
        if (folder != null) model.browse(folder) else if (!FilesApp(this).handOn(intent)) model.say(getString(R.string.cant_open_folder))
    }

    override fun onResume() {
        super.onResume()
        model.onResume()
    }

    /** Shortcuts for a tablet's keyboard; a text field being typed in takes its keys first. */
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (model.stack.last() != Screen.Files) return super.onKeyDown(keyCode, event)
        val pane = model.pane
        val selection = pane.selection
        when {
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_A -> pane.selectAll()
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_V -> model.paste()
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_F -> model.push(Screen.Search(pane.loc))
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_N -> model.dialog = Dialog.NewItem(pane.loc, folder = true)
            keyCode == KeyEvent.KEYCODE_F5 -> pane.refresh()
            selection.isEmpty() -> return super.onKeyDown(keyCode, event)
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_C -> model.take(pane, move = false)
            event.isCtrlPressed && keyCode == KeyEvent.KEYCODE_X -> model.take(pane, move = true)
            keyCode == KeyEvent.KEYCODE_FORWARD_DEL -> model.askDelete(selection)
            keyCode == KeyEvent.KEYCODE_F2 -> model.dialog = Dialog.Rename(selection)
            else -> return super.onKeyDown(keyCode, event)
        }
        return true
    }
}
