package com.niconex.filevibes.ui

import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.niconex.filevibes.R
import com.niconex.filevibes.data.discoverServers
import com.niconex.filevibes.fs.Connection
import com.niconex.filevibes.fs.Protocol
import kotlinx.coroutines.launch
import okio.buffer
import okio.source

/** A screen opened over the tabs: big title, back arrow, a column no wider than reads well. */
@Composable
fun SubScreen(title: String, subtitle: String? = null, actions: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {}, scrolls: Boolean = true, content: @Composable ColumnScope.() -> Unit) {
    val model = LocalModel.current
    val behavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val top = model.stack.last() in TABS
    Scaffold(
        Modifier.nestedScroll(behavior.nestedScrollConnection),
        topBar = {
            LargeFlexibleTopAppBar(
                { Text(title, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }, subtitle = subtitle?.let { { Text(it) } }, scrollBehavior = behavior, actions = actions,
                navigationIcon = { if (!top) IconButton(model::pop, shapes = IconButtonDefaults.shapes()) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) } },
            )
        },
    ) { padding ->
        Column(Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize()) {
            Column(
                Modifier.widthIn(max = 760.dp).fillMaxWidth().then(if (scrolls) Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding().imePadding() else Modifier),
                content = content,
            )
        }
    }
}

private const val VIBENFS = "dev.vibenfs"

@Composable
fun AddServerScreen() {
    val model = LocalModel.current
    val context = LocalContext.current
    val found by remember { discoverServers(context) }.collectAsState(emptyList())
    val hasVibeNfs = remember { runCatching { context.packageManager.getPackageInfo(VIBENFS, 0) }.isSuccess }
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { uri ->
            val doc = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            val name = runCatching {
                context.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }
            }.getOrNull()
            model.pop()
            // The top folder of an app often has no name: the app's own says more than an authority.
            val app = context.packageManager.resolveContentProvider(uri.authority.orEmpty(), 0)?.applicationInfo?.loadLabel(context.packageManager)
            model.addTree(uri, name?.trim('/')?.ifEmpty { null } ?: app?.toString() ?: uri.authority.orEmpty())
        }
    }
    fun pickFrom(authority: String?) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
        if (authority != null) intent.putExtra(DocumentsContract.EXTRA_INITIAL_URI, DocumentsContract.buildRootsUri(authority))
        pick.launch(intent)
    }

    SubScreen(stringResource(R.string.add_server)) {
        if (found.isNotEmpty()) {
            Section(R.string.nearby)
            Rows(found.size) { i, shapes ->
                val c = found[i]
                SegmentedListItem(
                    { model.push(Screen.EditServer(c)) }, shapes, colors = rowColors(), leadingContent = { Icon(Icons.Rounded.Dns, null) },
                    supportingContent = { Text(stringResource(R.string.at_host, stringResource(c.protocol.label), c.host)) },
                ) { Text(c.name) }
            }
        } else Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            LoadingIndicator(Modifier.size(32.dp))
            Text(stringResource(R.string.looking), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Section(R.string.by_address)
        val protocols = Protocol.entries - Protocol.App
        Rows(protocols.size) { i, shapes ->
            val p = protocols[i]
            SegmentedListItem(
                { model.push(Screen.EditServer(Connection(protocol = p, secure = p == Protocol.WebDav))) }, shapes, colors = rowColors(),
                supportingContent = { Text(stringResource(p.hint)) },
            ) { Text(stringResource(p.label)) }
        }
        Section(R.string.other_apps)
        Rows(if (hasVibeNfs) 2 else 1) { i, shapes ->
            val vibe = hasVibeNfs && i == 0
            SegmentedListItem(
                { pickFrom(if (vibe) "$VIBENFS.documents" else null) }, shapes, colors = rowColors(), leadingContent = { Icon(Icons.Rounded.Cloud, null) },
                supportingContent = { Text(stringResource(if (vibe) R.string.vibenfs_hint else R.string.app_hint)) },
            ) { Text(if (vibe) "VibeNFS" else stringResource(R.string.pick_folder)) }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun Section(title: Int) = Text(
    stringResource(title), Modifier.padding(start = 8.dp, top = 24.dp, bottom = 8.dp), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary,
)

@Composable
fun Rows(count: Int, row: @Composable (Int, androidx.compose.material3.ListItemShapes) -> Unit) =
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) { repeat(count) { row(it, ListItemDefaults.segmentedShapes(it, count)) } }

private val Protocol.hint: Int
    get() = when (this) {
        Protocol.Smb -> R.string.hint_smb
        Protocol.Nfs -> R.string.hint_nfs
        Protocol.Sftp -> R.string.hint_sftp
        Protocol.Ftp -> R.string.hint_ftp
        Protocol.WebDav -> R.string.hint_webdav
        Protocol.App -> R.string.app_hint
    }

@Composable
fun EditServerScreen(saved: Connection) {
    val model = LocalModel.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val p = saved.protocol
    var c by remember { mutableStateOf(saved) }
    var port by remember { mutableStateOf(if (saved.port > 0) "${saved.port}" else "") }
    var trying by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    val pickKey = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        // A key is a few kilobytes; whatever is larger was picked by mistake.
        if (uri != null) runCatching { context.contentResolver.openInputStream(uri)!!.source().buffer().use { it.request(64_000); it.buffer.readUtf8() } }
            .onSuccess { if ("PRIVATE KEY" in it) c = c.copy(privateKey = it) else problem = model.text(R.string.not_a_key) }
            .onFailure { problem = it.explain(context.resources) }
    }
    val portOk = port.isEmpty() || port.toIntOrNull() in 1..65535
    val nfsUserOk = p != Protocol.Nfs || c.user.isBlank() || Regex("\\d+(:\\d+)?") matches c.user.trim()

    SubScreen(stringResource(p.label), stringResource(p.hint)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            val wide = Modifier.fillMaxWidth()
            Field(c.host, { c = c.copy(host = it) }, R.string.host, wide, KeyboardType.Uri, hint = R.string.host_hint)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Field(c.path, { c = c.copy(path = it) }, if (p == Protocol.Smb) R.string.share_name else if (p == Protocol.Nfs) R.string.export else R.string.folder, Modifier.weight(1f), KeyboardType.Uri, hint = if (p == Protocol.Smb || p == Protocol.Nfs) R.string.share_hint else null)
                OutlinedTextField(
                    port, { port = it.filter(Char::isDigit).take(5) }, Modifier.weight(0.5f), label = { Text(stringResource(R.string.port)) }, singleLine = true, isError = !portOk,
                    placeholder = { c.effectivePort.takeIf { c.port == 0 && it > 0 }?.let { Text("$it") } }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            if (p == Protocol.Ftp || p == Protocol.WebDav) Row(
                wide.toggleable(c.secure, role = Role.Switch) { c = c.copy(secure = it) }.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.encrypt), style = MaterialTheme.typography.bodyLarge)
                    Text(
                        stringResource(if (c.secure) R.string.encrypt_on else R.string.encrypt_off), style = MaterialTheme.typography.bodyMedium,
                        color = if (c.secure) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.error,
                    )
                }
                Switch(c.secure, null)
            }
            if (p == Protocol.Nfs) Field(c.user, { c = c.copy(user = it) }, R.string.nfs_user, wide, KeyboardType.Ascii, hint = R.string.nfs_user_hint, error = !nfsUserOk)
            else {
                Field(c.user, { c = c.copy(user = it) }, R.string.user, wide, KeyboardType.Email, hint = if (p == Protocol.Smb || p == Protocol.Ftp) R.string.guest_hint else null)
                PasswordField(c.password, { c = c.copy(password = it) }, stringResource(if (c.privateKey.isEmpty()) R.string.password else R.string.passphrase), wide)
            }
            if (p == Protocol.Sftp) Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(if (c.privateKey.isEmpty()) R.string.key_none else R.string.key_set), Modifier.weight(1f).padding(start = 4.dp))
                if (c.privateKey.isNotEmpty()) TextButton({ c = c.copy(privateKey = "") }) { Text(stringResource(R.string.remove)) }
                TextButton({ pickKey.launch(arrayOf("*/*")) }) { Text(stringResource(R.string.key_choose)) }
            }
            if (p == Protocol.Smb) Field(c.domain, { c = c.copy(domain = it) }, R.string.domain, wide, KeyboardType.Ascii)
            Field(c.name, { c = c.copy(name = it) }, R.string.display_name, wide, KeyboardType.Text)
            problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            if (trying) LinearWavyProgressIndicator(wide.padding(vertical = 8.dp))
            Button(
                {
                    trying = true
                    problem = null
                    scope.launch {
                        problem = model.connect(c.copy(host = c.host.trim(), port = port.toIntOrNull() ?: 0, path = c.path.trim(), user = c.user.trim(), name = c.name.trim()))
                        trying = false
                    }
                },
                wide.height(ButtonDefaults.MediumContainerHeight), enabled = c.host.isNotBlank() && portOk && nfsUserOk && !trying,
            ) { Text(stringResource(R.string.connect), style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun Field(value: String, onChange: (String) -> Unit, label: Int, modifier: Modifier, type: KeyboardType, hint: Int? = null, error: Boolean = false) = OutlinedTextField(
    value, onChange, modifier, label = { Text(stringResource(label), maxLines = 1) }, singleLine = true, isError = error,
    supportingText = hint?.let { { Text(stringResource(it)) } }, keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = type),
)

@Composable
fun PasswordField(value: String, onChange: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value, onChange, modifier, label = { Text(label) }, singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password),
        trailingIcon = {
            IconButton({ visible = !visible }) {
                Icon(if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility, stringResource(if (visible) R.string.hide_password else R.string.show_password))
            }
        },
    )
}
