package com.niconex.filevibes.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Eject
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Ejector
import com.niconex.filevibes.data.MountKind
import com.niconex.filevibes.data.mimeOf
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.ops.FileOps
import com.niconex.filevibes.ops.Meter
import com.niconex.filevibes.ops.OnConflict
import com.niconex.filevibes.ops.batchNames
import com.niconex.filevibes.ops.freeName
import com.niconex.filevibes.ops.splitName
import com.niconex.filevibes.ops.validName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.MessageDigest
import java.text.DateFormat
import java.util.Date

@Composable
fun Dialogs() {
    val model = LocalModel.current
    val close = { model.dialog = null }
    when (val d = model.dialog) {
        null -> Unit
        is Dialog.NewItem -> NameDialog(stringResource(if (d.folder) R.string.new_folder else R.string.new_file), if (d.folder) "" else ".txt", R.string.create, close) { model.create(d.dir, it, d.folder) }
        is Dialog.Rename -> if (d.entries.size == 1) {
            val e = d.entries[0]
            NameDialog(stringResource(R.string.rename), e.name, R.string.rename, close, splitName(e.name, e.isDir).first.length) { model.rename(d.entries, listOf(it)) }
        } else BatchRename(d.entries, close)
        is Dialog.Compress -> {
            val stem = d.entries.singleOrNull()?.let { splitName(it.name, it.isDir).first } ?: d.dir.name.ifEmpty { "Archive" }
            NameDialog(stringResource(R.string.compress), "$stem.zip", R.string.compress, close, stem.length) { name ->
                val taken = model.pane.entries.mapTo(HashSet()) { it.name }
                model.transfers.zip(d.entries, d.dir.child(freeName(if (name.endsWith(".zip", true)) name else "$name.zip", false) { it in taken }))
                model.pane.clearSelection()
            }
        }
        is Dialog.Extract -> AlertDialog(
            close, title = { Text(d.archive.name) }, text = { Text(stringResource(R.string.extract_text)) },
            confirmButton = { Button({ close(); model.transfers.extract(d.archive, d.archive.loc.parent!!) }) { Text(stringResource(R.string.extract)) } },
            dismissButton = { TextButton({ close(); model.openWith(d.archive, choose = true) }) { Text(stringResource(R.string.open_with)) } },
        )
        is Dialog.Delete -> Confirm(
            pluralStringResource(R.plurals.delete_title, d.entries.size, d.entries.size, d.entries[0].label), stringResource(R.string.delete_text), R.string.delete, close,
        ) { model.transfers.delete(d.entries) }
        is Dialog.Forget -> Confirm(stringResource(R.string.forget_title, d.mount.name), stringResource(R.string.forget_text), R.string.remove, close) { model.mounts.forget(d.mount.id) }
        is Dialog.Conflict -> Conflict(d, close)
        is Dialog.Info -> Info(d.entries, close)
        is Dialog.Trust -> AlertDialog(
            close, icon = { Icon(Icons.Rounded.GppMaybe, null) },
            title = { Text(stringResource(if (d.server.changed) R.string.trust_changed_title else R.string.trust_title, d.connection.host)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(stringResource(if (d.server.changed) R.string.trust_changed_text else R.string.trust_text))
                    SelectionContainer { Text(d.server.fingerprint, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = { Button({ close(); model.connectSoon(d.connection.copy(trusted = d.server.fingerprint)) }) { Text(stringResource(R.string.trust)) } },
            dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
        )
        is Dialog.Login -> {
            var user by remember(d) { mutableStateOf(d.connection.user) }
            var password by remember(d) { mutableStateOf("") }
            AlertDialog(
                close, title = { Text(stringResource(R.string.sign_in_to, d.connection.title)) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(user, { user = it }, label = { Text(stringResource(R.string.user)) }, singleLine = true)
                        PasswordField(password, { password = it }, stringResource(R.string.password))
                    }
                },
                confirmButton = { Button({ close(); model.connectSoon(d.connection.copy(user = user.trim(), password = password)) }) { Text(stringResource(R.string.sign_in)) } },
                dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
            )
        }
        is Dialog.Eject -> EjectSheet(d, close)
    }
}

@Composable
private fun Confirm(title: String, text: String, action: Int, close: () -> Unit, run: () -> Unit) = AlertDialog(
    close, title = { Text(title) }, text = { Text(text) },
    confirmButton = {
        Button({ close(); run() }, colors = ButtonDefaults.buttonColors(MaterialTheme.colorScheme.error, MaterialTheme.colorScheme.onError)) { Text(stringResource(action)) }
    },
    dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
)

/** Asks for a name, with the first [select] letters ready to be typed over. */
@Composable
private fun NameDialog(title: String, initial: String, action: Int, close: () -> Unit, select: Int = 0, run: (String) -> Unit) {
    var value by remember { mutableStateOf(TextFieldValue(initial, TextRange(0, select))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val name = value.text.trim()
    val ok = validName(name)
    val done = { if (ok) { close(); run(name) } }
    AlertDialog(
        close, title = { Text(title) },
        text = {
            OutlinedTextField(
                value, { value = it }, Modifier.fillMaxWidth().focusRequester(focus), label = { Text(stringResource(R.string.name)) }, singleLine = true,
                isError = name.isNotEmpty() && !ok, supportingText = if (name.isNotEmpty() && !ok) ({ Text(stringResource(R.string.bad_name)) }) else null,
                keyboardOptions = KeyboardOptions(KeyboardCapitalization.Sentences, imeAction = ImeAction.Done), keyboardActions = KeyboardActions { done() },
            )
        },
        confirmButton = { Button(done, enabled = ok) { Text(stringResource(action)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun BatchRename(entries: List<Entry>, close: () -> Unit) {
    val model = LocalModel.current
    var base by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val names = batchNames(base.trim().ifEmpty { "…" }, entries)
    AlertDialog(
        close, title = { Text(pluralStringResource(R.plurals.rename_many, entries.size, entries.size)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(base, { base = it }, Modifier.focusRequester(focus), label = { Text(stringResource(R.string.name)) }, singleLine = true)
                Text(stringResource(R.string.rename_preview, names.first(), names.last()), style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { Button({ close(); model.rename(entries, names) }, enabled = names.all(::validName) && base.isNotBlank()) { Text(stringResource(R.string.rename)) } },
        dismissButton = { TextButton(close) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Conflict(d: Dialog.Conflict, close: () -> Unit) {
    val model = LocalModel.current
    fun go(how: OnConflict) { close(); model.transfer(d.clip, d.to, how) }
    ModalBottomSheet(close) {
        Column(Modifier.padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(pluralStringResource(R.plurals.conflict_title, d.names.size, d.names.size, d.names[0]), style = MaterialTheme.typography.headlineSmallEmphasized)
            Text(stringResource(R.string.conflict_text), color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Button({ go(OnConflict.KeepBoth) }, Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.keep_both)) }
            FilledTonalButton({ go(OnConflict.Replace) }, Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.replace)) }
            FilledTonalButton({ go(OnConflict.Skip) }, Modifier.fillMaxWidth().height(56.dp)) { Text(stringResource(R.string.skip)) }
        }
    }
}

/** Walks through letting a disk go, up to the words that matter: it can be unplugged. */
@Composable
private fun EjectSheet(d: Dialog.Eject, close: () -> Unit) {
    val model = LocalModel.current
    val context = LocalContext.current
    ModalBottomSheet(close) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            when (d.phase) {
                Dialog.Phase.Working -> LoadingIndicator(Modifier.size(72.dp))
                Dialog.Phase.Safe -> Icon(Icons.Rounded.CheckCircle, null, Modifier.size(72.dp), tint = MaterialTheme.colorScheme.primary)
                else -> Icon(Icons.Rounded.Eject, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.secondary)
            }
            val network = d.mount.kind == MountKind.Network
            val (title, text) = when (d.phase) {
                Dialog.Phase.Working -> (if (network) R.string.disconnecting else R.string.ejecting) to R.string.ejecting_text
                Dialog.Phase.Safe -> R.string.eject_safe to R.string.eject_safe_text
                Dialog.Phase.Busy -> R.string.eject_busy to R.string.eject_busy_text
                Dialog.Phase.Flushed -> R.string.eject_last to R.string.eject_last_text
            }
            Text(stringResource(title, d.mount.name), style = MaterialTheme.typography.headlineSmallEmphasized, textAlign = TextAlign.Center)
            Text(stringResource(text, d.mount.name), color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(4.dp))
            val wide = Modifier.fillMaxWidth().height(56.dp)
            when (d.phase) {
                Dialog.Phase.Working -> Unit
                Dialog.Phase.Safe -> Button(close, wide) { Text(stringResource(R.string.done)) }
                Dialog.Phase.Busy -> {
                    Button(close, wide) { Text(stringResource(R.string.wait)) }
                    FilledTonalButton({ model.eject(d.mount, force = true) }, wide) { Text(stringResource(R.string.stop_and_eject)) }
                }
                Dialog.Phase.Flushed -> {
                    Button({ model.openSystemPage(d.mount) }, wide) { Text(stringResource(R.string.open_storage)) }
                    if (remember { model.helper() } == Ejector.Helper.NeedsPermission)
                        FilledTonalButton({ model.allowHelper(d.mount) }, wide) { Text(stringResource(R.string.use_shizuku)) }
                }
            }
        }
    }
}

@Composable
private fun Info(entries: List<Entry>, close: () -> Unit) {
    val model = LocalModel.current
    val res = LocalResources.current
    val one = entries.singleOrNull()
    // Counted as it goes: a big folder on a slow server takes a while, and stops when the sheet closes.
    val count by produceState(Triple(0L, 0, false), entries) {
        val meter = Meter { ensureActive() }
        val walk = launch(Dispatchers.IO) { runCatching { FileOps(meter, model.mounts::fs).measure(entries) } }
        while (walk.isActive) {
            value = Triple(meter.totalBytes, meter.totalFiles, false)
            delay(150)
        }
        value = Triple(meter.totalBytes, meter.totalFiles, true)
    }
    ModalBottomSheet(close) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp).navigationBarsPadding(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
                FileBadge(entries[0], false, 64.dp)
                Text(one?.label ?: pluralStringResource(R.plurals.items, entries.size, entries.size), style = MaterialTheme.typography.headlineSmallEmphasized)
            }
            Fact(R.string.size, size(count.first) + if (count.third) "" else "…")
            if (one == null || one.isDir) Fact(R.string.files, pluralStringResource(R.plurals.files, count.second, count.second))
            if (one != null) {
                if (!one.isDir) Fact(R.string.type, mimeOf(one.name))
                if (one.modified > 0) Fact(R.string.modified, DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.SHORT).format(Date(one.modified)))
                Fact(R.string.location, model.mounts.file(one.loc)?.path ?: "${model.mounts[one.loc.mount]?.name}${one.loc.path}")
                if (!one.isDir) Checksum(one) { it.explain(res) }
            }
        }
    }
}

@Composable
private fun Fact(label: Int, value: String) = Column {
    Text(stringResource(label), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    SelectionContainer { Text(value, style = MaterialTheme.typography.bodyLarge) }
}

@Composable
private fun Checksum(entry: Entry, explain: (Throwable) -> String) {
    val model = LocalModel.current
    val scope = rememberCoroutineScope()
    var sum by remember { mutableStateOf<String?>(null) }
    if (sum != null) return Fact(R.string.checksum, sum!!)
    FilledTonalButton({
        sum = "…"
        scope.launch {
            sum = withContext(Dispatchers.IO) {
                runCatching {
                    val digest = MessageDigest.getInstance("SHA-256")
                    model.mounts.fs(entry.loc.mount).read(entry.loc.path).use { input ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            ensureActive()
                            val n = input.read(buf)
                            if (n < 0) break
                            digest.update(buf, 0, n)
                        }
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }.getOrElse(explain)
            }
        }
    }) { Text(stringResource(R.string.compute_checksum)) }
}
