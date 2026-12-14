package com.gemini.app.ui.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowUpward
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gemini.app.ui.chat.ChatViewModel
import com.gemini.bridge.workspace.FilePager
import com.gemini.bridge.workspace.Workspace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Workspace file browser with a paged, virtualised viewer. Reading is done
 * through [FilePager], so opening a 200 MB log costs the same as a 2 KB file
 * and scrolling forward never re-reads what is already on screen.
 */
@Composable
fun FileBrowserDialog(viewModel: ChatViewModel, onDismiss: () -> Unit) {
    var dir by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<Workspace.Entry>>(emptyList()) }
    var listing by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var openFile by remember { mutableStateOf<String?>(null) }
    var reload by remember { mutableStateOf(0) }

    LaunchedEffect(dir, reload) {
        listing = true
        val result = withContext(Dispatchers.IO) {
            runCatching { viewModel.listWorkspace(dir) }
        }
        entries = result.getOrDefault(emptyList())
        error = result.exceptionOrNull()?.message
        listing = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(10.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface
        ) {
            Column(modifier = Modifier.fillMaxSize().padding(14.dp)) {
                val file = openFile
                if (file == null) {
                    BrowserHeader(
                        dir = dir,
                        listing = listing,
                        onUp = { dir = parent(dir) },
                        onRefresh = { reload++ },
                        onClose = onDismiss
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    error?.let {
                        Text(
                            it,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(vertical = 6.dp)
                        )
                    }
                    if (listing && entries.isEmpty()) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth().padding(top = 8.dp))
                    } else {
                        LazyColumn(modifier = Modifier.fillMaxSize()) {
                            items(entries, key = { it.path }) { entry ->
                                EntryRow(entry) {
                                    if (entry.isDir) dir = entry.path else openFile = entry.path
                                }
                            }
                        }
                    }
                } else {
                    FileViewer(
                        path = file,
                        viewModel = viewModel,
                        onBack = { openFile = null }
                    )
                }
            }
        }
    }
}

private fun parent(path: String): String =
    if (path.contains('/')) path.substringBeforeLast('/') else ""

@Composable
private fun BrowserHeader(
    dir: String,
    listing: Boolean,
    onUp: () -> Unit,
    onRefresh: () -> Unit,
    onClose: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onUp, enabled = dir.isNotEmpty()) {
            Icon(Icons.Default.ArrowUpward, contentDescription = "Up")
        }
        Column(modifier = Modifier.weight(1f)) {
            Text("Files", style = MaterialTheme.typography.titleMedium)
            Text(
                if (dir.isEmpty()) "workspace root" else dir,
                style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        TextButton(onClick = onRefresh, enabled = !listing) { Text("Refresh") }
        TextButton(onClick = onClose) { Text("Close") }
    }
}

@Composable
private fun EntryRow(entry: Workspace.Entry, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            if (entry.isDir) Icons.Default.Folder else Icons.Default.Description,
            contentDescription = null,
            tint = if (entry.isDir) MaterialTheme.colorScheme.primary
                   else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Text(
            entry.name,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (!entry.isDir) {
            Text(
                formatSize(entry.size),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

private fun formatSize(size: Long): String = when {
    size >= 1_000_000 -> String.format("%.1f MB", size / 1_000_000f)
    size >= 1_000 -> "${size / 1_000} KB"
    else -> "$size B"
}

private data class ViewSnapshot(
    val lines: List<FilePager.Line>,
    val exhausted: Boolean,
    val atCapacity: Boolean
)

@Composable
private fun FileViewer(path: String, viewModel: ChatViewModel, onBack: () -> Unit) {
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()

    // One pager per opened file; the stream is closed when the viewer leaves.
    val pager = remember(path) {
        FilePager(open = { viewModel.openWorkspaceLines(path) ?: error("Cannot open $path") })
    }
    DisposableEffect(path) {
        onDispose { pager.close() }
    }

    var snapshot by remember(path) {
        mutableStateOf(ViewSnapshot(emptyList(), exhausted = false, atCapacity = false))
    }
    var loading by remember(path) { mutableStateOf(false) }
    var query by remember(path) { mutableStateOf("") }
    var goto by remember(path) { mutableStateOf("") }
    var notice by remember(path) { mutableStateOf<String?>(null) }

    suspend fun loadMore(count: Int = 600) {
        if (loading) return
        loading = true
        try {
            val outcome = withContext(Dispatchers.IO) { runCatching { pager.loadMore(count) } }
            val failure = outcome.exceptionOrNull()
            if (failure != null) {
                notice = failure.message ?: "read failed"
                return
            }
            snapshot = ViewSnapshot(pager.lines.toList(), pager.exhausted, pager.atCapacity)
        } finally {
            loading = false
        }
    }

    LaunchedEffect(path) { loadMore() }

    val nearEnd by remember(listState) {
        derivedStateOf {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            last >= snapshot.lines.size - 40
        }
    }
    LaunchedEffect(nearEnd, snapshot.lines.size) {
        if (nearEnd && !snapshot.exhausted && !snapshot.atCapacity) loadMore()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back")
            }
            Text(
                path.substringAfterLast('/'),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Find in file") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                enabled = query.isNotBlank(),
                onClick = {
                    scope.launch {
                        notice = "searching…"
                        val match = withContext(Dispatchers.IO) {
                            viewModel.findInWorkspaceFile(path, query)
                        }
                        if (match == null) {
                            notice = "no match for \"$query\""
                        } else {
                            val jump = withContext(Dispatchers.IO) {
                                runCatching { pager.jumpTo(match) }
                            }
                            if (jump.isFailure) {
                                notice = jump.exceptionOrNull()?.message ?: "jump failed"
                            } else {
                                loadMore()
                                listState.scrollToItem(0)
                                notice = "match at line $match"
                            }
                        }
                    }
                }
            ) { Icon(Icons.Default.Search, contentDescription = "Find") }
        }
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedTextField(
                value = goto,
                onValueChange = { goto = it.filter(Char::isDigit) },
                placeholder = { Text("Go to line") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(1f)
            )
            TextButton(
                enabled = goto.toIntOrNull() != null,
                onClick = {
                    val target = goto.toIntOrNull() ?: return@TextButton
                    scope.launch {
                        val jump = withContext(Dispatchers.IO) {
                            runCatching { pager.jumpTo(target) }
                        }
                        if (jump.isFailure) {
                            notice = jump.exceptionOrNull()?.message ?: "jump failed"
                        } else {
                            loadMore()
                            listState.scrollToItem(0)
                            notice = "at line $target"
                        }
                    }
                }
            ) { Text("Go") }
        }
        notice?.let {
            Text(
                it,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
            )
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        val lines = snapshot.lines
        if (lines.isEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (loading) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    if (loading) "Reading…" else "Empty file.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            SelectionContainer(modifier = Modifier.fillMaxSize()) {
                LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(lines, key = { it.number }) { line ->
                        Row(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                line.number.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.width(48.dp).padding(end = 8.dp),
                                textAlign = androidx.compose.ui.text.style.TextAlign.End
                            )
                            Text(
                                line.text,
                                style = MaterialTheme.typography.bodySmall.copy(
                                    fontFamily = FontFamily.Monospace
                                ),
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    if (loading) {
                        item("loading") {
                            LinearProgressIndicator(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp)
                            )
                        }
                    }
                    if (snapshot.atCapacity) {
                        item("capacity") {
                            Text(
                                "Line limit reached for this view. Use Go to line to jump.",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(8.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
