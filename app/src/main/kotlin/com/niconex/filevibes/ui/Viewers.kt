package com.niconex.filevibes.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil3.compose.SubcomposeAsyncImage
import com.niconex.filevibes.R
import com.niconex.filevibes.data.kind
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.ops.FileOps
import com.niconex.filevibes.ops.Meter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun PicturesScreen(entries: List<Entry>, start: Int) {
    val model = LocalModel.current
    val pager = rememberPagerState(start) { entries.size }
    var bars by remember { mutableStateOf(true) }
    val entry = entries[pager.currentPage]
    // Always on black, whatever the theme: a photo's own tones are what is being looked at.
    val window = LocalActivity.current!!.window
    DisposableEffect(window) {
        val icons = WindowCompat.getInsetsController(window, window.decorView)
        val dark = icons.isAppearanceLightStatusBars
        icons.isAppearanceLightStatusBars = false
        onDispose { icons.isAppearanceLightStatusBars = dark }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager, Modifier.fillMaxSize(), pageSpacing = 16.dp, key = { entries[it].loc.toString() }) { page -> Picture(entries[page]) { bars = !bars } }
        if (bars) Row(Modifier.fillMaxWidth().background(Color.Black.copy(alpha = 0.5f)).statusBarsPadding().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(model::pop) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back), tint = Color.White) }
            Text(entry.name, Modifier.weight(1f), color = Color.White, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            IconButton({ model.dialog = Dialog.Info(listOf(entry)) }) { Icon(Icons.Rounded.Info, stringResource(R.string.details), tint = Color.White) }
            IconButton({ model.share(listOf(entry)) }) { Icon(Icons.Rounded.Share, stringResource(R.string.share), tint = Color.White) }
            IconButton({ model.openWith(entry, choose = true) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_with), tint = Color.White) }
        }
    }
}

@Composable
private fun Picture(entry: Entry, onTap: () -> Unit) {
    val model = LocalModel.current
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    fun move(zoom: Float, pan: Offset, around: Offset, width: Int, height: Int) {
        val next = (scale * zoom).coerceIn(1f, 8f)
        val centre = Offset(width / 2f, height / 2f)
        // The point between the fingers stays between them.
        val moved = (offset - (around - centre)) * (next / scale) + (around - centre) + pan
        val limitX = width * (next - 1) / 2
        val limitY = height * (next - 1) / 2
        scale = next
        offset = Offset(moved.x.coerceIn(-limitX, limitX), moved.y.coerceIn(-limitY, limitY))
    }
    SubcomposeAsyncImage(
        remember(entry) { model.mounts.file(entry.loc) ?: entry }, entry.name, contentScale = ContentScale.Fit,
        loading = { Waiting() }, error = { Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(stringResource(R.string.cant_show), color = Color.White) } },
        modifier = Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { onTap() }, onDoubleTap = { at -> move(if (scale > 1.1f) 1f / scale else 3f, Offset.Zero, at, size.width, size.height) })
            }
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        // One finger on a picture at rest belongs to the pager.
                        if (event.changes.size > 1 || scale > 1.01f) {
                            move(event.calculateZoom(), event.calculatePan(), event.calculateCentroid().takeIf { it != Offset.Unspecified } ?: Offset.Zero, size.width, size.height)
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
    )
}

@Composable
fun TextScreen(entry: Entry) {
    val model = LocalModel.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<String?>(null) }
    var text by remember { mutableStateOf("") }
    var saving by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val changed = saved != null && text != saved

    LaunchedEffect(entry) {
        val read = withContext(Dispatchers.IO) {
            runCatching {
                val bytes = model.mounts.fs(entry.loc.mount).read(entry.loc.path).use { it.readBytes() }
                // Refused rather than mangled: what isn't UTF-8 would be saved back as question marks.
                Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)).toString()
            }
        }
        read.onSuccess { text = it; saved = it }.onFailure {
            model.pop()
            if (it is java.nio.charset.CharacterCodingException) model.openWith(entry) else model.say(it.explain(res))
        }
    }
    fun save(then: () -> Unit = {}) {
        val now = text
        saving = true
        scope.launch {
            val done = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = now.toByteArray()
                    FileOps(Meter(), model.mounts::fs).write(entry.loc, bytes.size.toLong(), 0, replacing = true) { bytes.inputStream() }
                }
            }
            saving = false
            done.onSuccess { saved = now; model.say(res.getString(R.string.saved)); model.refresh(entry.loc.mount); then() }.onFailure { model.say(it.explain(res)) }
        }
    }
    BackHandler(changed) { leaving = true }
    Scaffold(
        topBar = {
            TopAppBar(
                { Text(entry.name, style = MaterialTheme.typography.titleLargeEmphasized, maxLines = 1, overflow = TextOverflow.MiddleEllipsis) },
                navigationIcon = { IconButton({ if (changed) leaving = true else model.pop() }) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
                actions = {
                    IconButton({ model.openWith(entry, choose = true) }) { Icon(Icons.AutoMirrored.Rounded.OpenInNew, stringResource(R.string.open_with)) }
                    IconButton({ save() }, enabled = changed && !saving) { Icon(Icons.Rounded.Save, stringResource(R.string.save)) }
                },
            )
        },
    ) { padding ->
        if (saved == null) Waiting() else TextField(
            text, { text = it }, Modifier.padding(padding).fillMaxSize().imePadding(), textStyle = MaterialTheme.typography.bodyLarge,
            colors = TextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent,
                focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            ),
        )
    }
    if (leaving) AlertDialog(
        { leaving = false }, title = { Text(stringResource(R.string.unsaved_title)) }, text = { Text(stringResource(R.string.unsaved_text, entry.name)) },
        confirmButton = { Button({ leaving = false; save { model.pop() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton({ leaving = false; model.pop() }) { Text(stringResource(R.string.discard)) } },
    )
}
