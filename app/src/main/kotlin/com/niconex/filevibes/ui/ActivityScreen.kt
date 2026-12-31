package com.niconex.filevibes.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.niconex.filevibes.R
import com.niconex.filevibes.ops.Transfer
import kotlinx.coroutines.delay

/** How many transfers are under way. */
@Composable
fun AppModel.running(): Int = transfers.all.collectAsState().value.count { it.state.collectAsState().value == Transfer.State.Running }

@Composable
fun ActivityScreen() {
    val model = LocalModel.current
    val all by model.transfers.all.collectAsState()
    SubScreen(
        stringResource(R.string.activity),
        actions = { if (all.isNotEmpty()) TextButton(model.transfers::clearFinished) { Text(stringResource(R.string.clear)) } },
    ) {
        if (all.isEmpty()) Text(stringResource(R.string.no_activity), Modifier.padding(horizontal = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { all.forEach { key(it) { TransferCard(it) } } }
        Spacer(Modifier.height(24.dp))
    }
}

/** The transfers under way, each leading to all of them. */
@Composable
fun RunningTransfers(modifier: Modifier) {
    val model = LocalModel.current
    val running = model.transfers.all.collectAsState().value.filter { it.state.collectAsState().value == Transfer.State.Running }
    if (running.isNotEmpty()) Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        running.forEach { key(it) { TransferCard(it, Modifier.clickable { model.push(Screen.Activity) }) } }
    }
}

private class Glimpse(val bytes: Long, val total: Long, val files: Int, val totalFiles: Int, val current: String, val speed: Long)

@Composable
private fun TransferCard(t: Transfer, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val res = LocalResources.current
    val state by t.state.collectAsState()
    val now by produceState(Glimpse(0, 0, 0, 0, "", 0), state) {
        var last = t.meter.bytes
        var speed = 0.0
        while (true) {
            val bytes = t.meter.bytes
            // Smoothed over a few seconds, or the figure can't be read.
            speed += ((bytes - last) * 4 - speed) * 0.2
            last = bytes
            value = Glimpse(bytes, t.meter.totalBytes, t.meter.files, t.meter.totalFiles, t.meter.current, speed.toLong())
            if (state != Transfer.State.Running) break
            delay(250)
        }
    }
    val fraction = when {
        now.total > 0 -> now.bytes.toFloat() / now.total
        now.totalFiles > 0 -> now.files.toFloat() / now.totalFiles
        else -> 0f
    }.coerceIn(0f, 1f)
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(modifier.padding(start = 20.dp, end = 12.dp, top = 16.dp, bottom = 16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            when (state) {
                Transfer.State.Running -> CircularWavyProgressIndicator({ fraction }, Modifier.size(48.dp))
                is Transfer.State.Done -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
                is Transfer.State.Failed -> Icon(Icons.Rounded.Error, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.error)
                Transfer.State.Cancelled -> Icon(Icons.Rounded.Block, null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
            }
            Column(Modifier.weight(1f)) {
                Text(if (state is Transfer.State.Done) t.doneLabel(res) else t.label(res), style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = when (val s = state) {
                    Transfer.State.Running -> if (now.total > 0) stringResource(R.string.progress, size(context, now.bytes), size(context, now.total), size(context, now.speed)) else now.current
                    is Transfer.State.Failed -> stringResource(R.string.failed_at, s.error.explain(res), t.meter.current)
                    is Transfer.State.Done -> if (now.total > 0) size(context, now.total) else ""
                    Transfer.State.Cancelled -> stringResource(R.string.cancelled)
                }
                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (state == Transfer.State.Running && now.total > 0)
                    Text(now.current, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
            }
            if (state == Transfer.State.Running) IconButton(t::cancel) { Icon(Icons.Rounded.Close, stringResource(R.string.cancel)) }
        }
    }
}
