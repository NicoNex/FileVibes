package com.niconex.filevibes.ui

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import coil3.compose.SubcomposeAsyncImage
import com.niconex.filevibes.R
import com.niconex.filevibes.fs.Entry

@Composable
fun PicturesScreen(entries: List<Entry>, start: Int, picking: Listing?) {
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
        if (picking != null) {
            val picked = entry.loc in picking.selected
            ToggleButton(picked, { picking.toggle(entry) }, Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(16.dp).height(56.dp)) {
                Icon(if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, stringResource(R.string.pick))
                Spacer(Modifier.width(8.dp))
                Text(pluralStringResource(R.plurals.selected, picking.selected.size, picking.selected.size), style = MaterialTheme.typography.titleMedium)
            }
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
