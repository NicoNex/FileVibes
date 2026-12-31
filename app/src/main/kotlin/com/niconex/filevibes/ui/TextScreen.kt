package com.niconex.filevibes.ui

import android.text.TextUtils
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.automirrored.rounded.WrapText
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.niconex.filevibes.R
import com.niconex.filevibes.data.Prefs
import com.niconex.filevibes.fs.Entry
import com.niconex.filevibes.ops.TAB
import com.niconex.filevibes.ops.TextFile
import com.niconex.filevibes.ops.columns
import com.niconex.filevibes.ops.lineStarts
import java.io.IOException
import java.nio.charset.CharacterCodingException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.apache.commons.compress.utils.IOUtils

/** Above these the keyboard would lag behind the fingers, and a file is only shown. */
private const val EDIT_LIMIT = 8_000_000
private const val LINE_LIMIT = 50_000

private fun editable(text: String): Boolean {
    var start = 0
    while (text.length <= EDIT_LIMIT) {
        val end = text.indexOf('\n', start).let { if (it < 0) text.length else it }
        if (end - start > LINE_LIMIT) return false
        if (end == text.length) return true
        start = end + 1
    }
    return false
}

/** Any file of text, read and changed as it is. */
@Composable
fun TextScreen(entry: Entry) {
    val model = LocalModel.current
    val res = LocalResources.current
    val scope = rememberCoroutineScope()
    var file by remember { mutableStateOf<TextFile?>(null) }
    var saved by remember { mutableStateOf("") }
    var changed by remember { mutableStateOf(false) }
    val context = LocalContext.current
    val editor = remember { CodeView(context, model.prefs, scope) { changed = !it.loading && !TextUtils.equals(it.text, saved) } }
    var saving by remember { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    var finding by remember { mutableStateOf(false) }
    val editable = remember(file) { file?.let { editable(it.text) } == true }
    val prefs = model.prefs
    var menu by remember { mutableStateOf(false) }

    LaunchedEffect(entry) {
        val read = withContext(Dispatchers.IO) {
            runCatching {
                val fs = model.mounts.fs(entry.loc.mount)
                val size = fs.stat(entry.loc.path)?.size ?: -1
                val bytes = fs.read(entry.loc.path).use { IOUtils.readRange(it, AppModel.TEXT_LIMIT + 1) }
                if (bytes.size > AppModel.TEXT_LIMIT) throw IOException(res.getString(R.string.text_too_large))
                // Not every server says that it stopped halfway, and saving half a file would lose the rest.
                if (bytes.size < size) throw IOException("Got ${bytes.size} of $size bytes of ${entry.name}")
                TextFile.read(bytes)
            }
        }
        read.onSuccess {
            saved = it.text
            file = it
            if (editable(it.text)) editor.fill(it.text)
        }.onFailure { model.pop(); model.say(it) }
    }
    fun save(then: () -> Unit = {}) {
        saving = true
        scope.launch {
            // Half a text must never take the place of the whole.
            snapshotFlow { editor.loading }.first { !it }
            val now = editor.text.toString()
            val done = runCatching { model.save(entry, withContext(Dispatchers.Default) { file!!.bytes(now) }) }
            saving = false
            done.onSuccess { saved = now; changed = !TextUtils.equals(editor.text, now); model.say(res.getString(R.string.saved)); then() }
                .onFailure { if (it is CharacterCodingException) model.say(res.getString(R.string.not_in_encoding)) else model.say(it) }
        }
    }
    BackHandler(changed) { leaving = true }
    BackHandler(finding) { finding = false }
    Scaffold(
        topBar = {
            TopAppBar(
                {
                    Column {
                        Text(entry.name, style = MaterialTheme.typography.titleMediumEmphasized, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                        if (file != null && !editable) Text(stringResource(R.string.read_only), style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = { BarButton(Icons.AutoMirrored.Rounded.ArrowBack, R.string.back) { if (changed) leaving = true else model.pop() } },
                actions = {
                    if (editable) {
                        BarButton(Icons.AutoMirrored.Rounded.Undo, R.string.undo) { editor.undo() }
                        BarButton(Icons.Rounded.Search, R.string.search) { finding = !finding }
                        BarButton(Icons.Rounded.Save, R.string.save, changed && !editor.loading && !saving) { save() }
                    }
                    Box {
                        BarButton(Icons.Rounded.MoreVert, R.string.more) { menu = true }
                        DropdownMenu(menu, { menu = false }) {
                            if (editable) DropdownMenuItem({ Text(stringResource(R.string.redo)) }, { menu = false; editor.redo() }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.Redo, null) })
                            DropdownMenuItem(
                                { Text(stringResource(R.string.wrap_lines)) }, { menu = false; prefs.wrapLines = !prefs.wrapLines; if (editable) editor.wrap(prefs.wrapLines) }, enabled = !editor.loading,
                                leadingIcon = { Icon(Icons.AutoMirrored.Rounded.WrapText, null) }, trailingIcon = { Checkbox(prefs.wrapLines, null) },
                            )
                            DropdownMenuItem({ Text(stringResource(R.string.open_with)) }, { menu = false; model.openWith(entry, choose = true) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null) })
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(top = padding.calculateTopPadding()).fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom))) {
            val shown = file
            if (shown == null) Waiting() else if (editable) {
                if (editor.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (finding) FindBar(editor) { finding = false }
                val scheme = MaterialTheme.colorScheme
                AndroidView({ editor }, Modifier.weight(1f).fillMaxWidth()) { it.paint(scheme) }
            } else Lines(shown.text, prefs)
        }
    }
    if (leaving) AlertDialog(
        { leaving = false }, title = { Text(stringResource(R.string.unsaved_title)) }, text = { Text(stringResource(R.string.unsaved_text, entry.name)) },
        confirmButton = { Button({ leaving = false; save { model.pop() } }) { Text(stringResource(R.string.save)) } },
        dismissButton = { TextButton({ leaving = false; model.pop() }) { Text(stringResource(R.string.discard)) } },
    )
}

@Composable
private fun FindBar(editor: CodeView, close: () -> Unit) {
    val focus = remember { FocusRequester() }
    var query by remember { mutableStateOf("") }
    var at by remember { mutableIntStateOf(0) }
    var count by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    suspend fun go(to: Int) {
        // Typing in the text since may have moved everything.
        if (editor.matches.isEmpty()) editor.find(query)
        count = editor.matches.size
        if (count == 0) return
        at = Math.floorMod(to, count)
        editor.choose(editor.matches[at])
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    // A text being laid out can't be searched until it is all there.
    LaunchedEffect(query, editor.loading) {
        if (editor.loading) return@LaunchedEffect
        editor.forget()
        if (query.isNotEmpty()) delay(150)
        go(at)
    }
    DisposableEffect(Unit) { onDispose { editor.forget() } }
    Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        TextField(
            query, { query = it; at = 0 }, Modifier.weight(1f).focusRequester(focus), singleLine = true, shape = CircleShape,
            placeholder = { Text(stringResource(R.string.search)) },
            trailingIcon = { if (query.isNotEmpty()) Text(if (count == 0) "0" else "${at + 1}/$count", Modifier.padding(end = 16.dp), style = MaterialTheme.typography.labelLarge) },
            keyboardOptions = KeyboardOptions(KeyboardCapitalization.None, autoCorrectEnabled = false, imeAction = ImeAction.Search), keyboardActions = KeyboardActions { scope.launch { go(at + 1) } },
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
        )
        BarButton(Icons.Rounded.KeyboardArrowUp, R.string.previous, count > 0) { scope.launch { go(at - 1) } }
        BarButton(Icons.Rounded.KeyboardArrowDown, R.string.next, count > 0) { scope.launch { go(at + 1) } }
        BarButton(Icons.Rounded.Close, R.string.cancel, onClick = close)
    }
}

@Composable
private fun code(size: Float) = TextStyle(MaterialTheme.colorScheme.onSurface, size.sp, fontFamily = FontFamily.Monospace, lineHeight = (size * 1.5f).sp)

/** Two fingers set the size of the text; one is left to whatever is below. */
private fun Modifier.pinch(done: () -> Unit, zoom: (Float) -> Unit) = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.size > 1) {
                zoom(event.calculateZoom())
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        done()
    }
}

/** A long text in pieces, for a line of a million letters would hold everything up: where each starts, and the number of the line it opens, or 0. */
private class Pieces(val text: String) {
    val from: IntArray
    val number: IntArray
    val lines: Int
    val longest: Int

    init {
        val starts = lineStarts(text)
        val ends = IntArray(starts.size) { starts.getOrElse(it + 1) { text.length + 1 } - 1 }
        lines = starts.size
        from = IntArray(starts.indices.sumOf { maxOf(1, (ends[it] - starts[it] + PIECE - 1) / PIECE) })
        number = IntArray(from.size)
        var n = 0
        var widest = 0
        for (i in starts.indices) {
            number[n] = i + 1
            var at = starts[i]
            do {
                from[n++] = at
                widest = maxOf(widest, columns(text, at, minOf(at + PIECE, ends[i])))
                at += PIECE
            } while (at < ends[i])
        }
        longest = widest
    }

    fun piece(i: Int) = text.substring(from[i], minOf(from[i] + PIECE, if (i + 1 < from.size) from[i + 1] else text.length)).trimEnd('\n', '\r').replace("\t", " ".repeat(TAB))
}

/** A text too long to edit, laid out only where it is looked at. */
@Composable
private fun Lines(text: String, prefs: Prefs) {
    val pieces = produceState<Pieces?>(null) { value = withContext(Dispatchers.Default) { Pieces(text) } }.value ?: return Waiting()
    var size by remember { mutableFloatStateOf(prefs.textSize) }
    val style = code(size)
    val across = rememberScrollState()
    val letter = with(LocalDensity.current) { rememberTextMeasurer().measure("0".repeat(100), style).size.width.toDp() } / 100
    val gutter = letter * maxOf(2, "${pieces.lines}".length) + 24.dp
    BoxWithConstraints(Modifier.fillMaxSize().pinch({ if (size != prefs.textSize) prefs.textSize = size }) { size = (size * it).coerceIn(CodeView.SIZES) }) {
        val wide = if (prefs.wrapLines) maxWidth else maxOf(maxWidth, gutter + letter * pieces.longest + 12.dp)
        SelectionContainer(Modifier.horizontalScroll(across)) {
            LazyColumn(Modifier.width(wide).fillMaxHeight(), contentPadding = PaddingValues(vertical = 8.dp)) {
                items(pieces.from.size) { i ->
                    val number = pieces.number[i]
                    Row(Modifier.fillMaxWidth().padding(end = 12.dp)) {
                        Text(
                            if (number > 0) "$number" else "", Modifier.graphicsLayer { translationX = across.value.toFloat() }.zIndex(1f).background(MaterialTheme.colorScheme.background).width(gutter).padding(end = 12.dp),
                            MaterialTheme.colorScheme.outline, style = style, textAlign = TextAlign.End,
                        )
                        Text(pieces.piece(i), style = style, softWrap = prefs.wrapLines)
                    }
                }
            }
        }
    }
}

private const val PIECE = 2000
