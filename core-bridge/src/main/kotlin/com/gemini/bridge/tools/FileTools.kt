package com.gemini.bridge.tools

import com.gemini.bridge.workspace.Workspace
import com.gemini.domain.ToolCall
import com.gemini.domain.ToolCallResult
import com.gemini.domain.ToolCategory
import com.gemini.domain.ToolSpec

class ReadFileTool(private val ws: Workspace) : Tool {
    override val spec = ToolSpec(
        name = "read_file",
        description = "Read a UTF-8 text file inside the workspace. Large files are " +
            "paged: 400 lines per call by default, 16k characters overall. Use " +
            "start_line / max_lines to walk through a big file; the header tells " +
            "you the next start_line.",
        category = ToolCategory.FILES,
        destructive = false,
        parameters = objectParams(
            "path" to stringProp("Relative path inside the workspace"),
            "start_line" to integerProp("1-based first line to read (default 1)"),
            "max_lines" to integerProp("Lines to return (default 400, max 2000)"),
            required = listOf("path")
        )
    )

    override suspend fun execute(call: ToolCall): ToolCallResult = runCatching {
        val path = call.arguments["path"] as? String ?: error("path is required")
        val start = (call.arguments["start_line"] as? Number)?.toInt() ?: 1
        val want = ((call.arguments["max_lines"] as? Number)?.toInt() ?: DEFAULT_LINES)
            .coerceIn(1, MAX_LINES)
        val page = ws.openLines(path).use { lines ->
            TextPaging.page(lines, start, want, ToolOutput.MAX - 200)
        }
        if (page.lines.isEmpty()) {
            val total = page.totalLines
            return@runCatching ToolOutput.clamp(
                if (total != null) "Only $total line(s) in $path (start_line=$start is past the end)."
                else "No lines in $path from start_line=$start.",
                call.id
            )
        }
        val header = buildString {
            append(path).append(" (lines ").append(page.firstLine).append('–').append(page.lastLine)
            page.totalLines?.let { append(" of ").append(it) }
            if (page.charTruncated) append(", line truncated")
            append(')')
            if (!page.reachedEnd) append("  → next: start_line=").append(page.lastLine + 1)
        }
        ToolOutput.clamp(header + "\n" + page.lines.joinToString("\n"), call.id)
    }.getOrElse { ToolOutput.error(call.id, it.message ?: "read failed") }

    private companion object {
        const val DEFAULT_LINES = 400
        const val MAX_LINES = 2_000
    }
}

class WriteFileTool(private val ws: Workspace) : Tool {
    override val spec = ToolSpec(
        name = "write_file",
        description = "Create or overwrite a text file inside the workspace.",
        category = ToolCategory.FILES,
        destructive = true,
        parameters = objectParams(
            "path" to stringProp("Relative path inside the workspace"),
            "content" to stringProp("Full UTF-8 contents to write"),
            required = listOf("path", "content")
        )
    )

    override suspend fun execute(call: ToolCall): ToolCallResult = runCatching {
        val path = call.arguments["path"] as? String ?: error("path is required")
        val content = call.arguments["content"] as? String ?: error("content is required")
        val existed = ws.exists(path)
        // The old text only feeds the diff preview. If it can't be read (too
        // big, binary), still write, just without a before/after diff.
        val before = if (existed) runCatching { ws.read(path) }.getOrNull() else null
        val entry = ws.write(path, content)
        val header = if (existed) "Updated ${entry.path} (${entry.size} B)"
                     else "Created ${entry.path} (${entry.size} B)"
        val diff = if (existed && before == null) "(previous content unreadable — diff skipped)"
                   else Diff.of(before.orEmpty(), content, entry.path)
        ToolOutput.clamp("$header\n$diff", call.id)
    }.getOrElse { ToolOutput.error(call.id, it.message ?: "write failed") }
}

class EditFileTool(private val ws: Workspace) : Tool {
    override val spec = ToolSpec(
        name = "edit_file",
        description = "Replace a literal string inside a workspace file. Fails if " +
            "`old` is not unique unless `replace_all` is true.",
        category = ToolCategory.FILES,
        destructive = true,
        parameters = objectParams(
            "path" to stringProp("Relative path of the file"),
            "old" to stringProp("Exact text to replace"),
            "new" to stringProp("Replacement text"),
            "replace_all" to booleanProp("Replace all occurrences"),
            required = listOf("path", "old", "new")
        )
    )

    override suspend fun execute(call: ToolCall): ToolCallResult = runCatching {
        val path = call.arguments["path"] as? String ?: error("path is required")
        val old = call.arguments["old"] as? String ?: error("old is required")
        val new = call.arguments["new"] as? String ?: error("new is required")
        val replaceAll = (call.arguments["replace_all"] as? Boolean) ?: false
        if (old.isEmpty()) error("old must not be empty")
        val current = ws.read(path)
        // Literal counting/replacement: no regex compile and no split() of a
        // huge file into an equally huge list of parts.
        val count = TextPaging.countOccurrences(current, old)
        if (count == 0) error("old string not found in $path")
        if (count > 1 && !replaceAll) error("old string is not unique ($count matches); set replace_all=true")
        val updated = if (replaceAll) current.replace(old, new)
            else TextPaging.replaceFirstLiteral(current, old, new)
        ws.write(path, updated)
        val diff = Diff.of(current, updated, path)
        ToolOutput.clamp("Replaced $count occurrence(s) in $path\n$diff", call.id)
    }.getOrElse { ToolOutput.error(call.id, it.message ?: "edit failed") }
}

class ListDirTool(private val ws: Workspace) : Tool {
    override val spec = ToolSpec(
        name = "list_directory",
        description = "List the files and sub-directories at a workspace path.",
        category = ToolCategory.FILES,
        destructive = false,
        parameters = objectParams(
            "path" to stringProp("Relative directory path (empty for workspace root)"),
            required = emptyList()
        )
    )

    override suspend fun execute(call: ToolCall): ToolCallResult = runCatching {
        val path = (call.arguments["path"] as? String).orEmpty()
        val entries = ws.list(path)
        val rendered = if (entries.isEmpty()) "(empty)"
        else entries.joinToString("\n") {
            val suffix = if (it.isDir) "/" else " (${it.size} B)"
            "${it.name}$suffix"
        }
        ToolOutput.clamp(rendered, call.id)
    }.getOrElse { ToolOutput.error(call.id, it.message ?: "list failed") }
}

class DeleteFileTool(private val ws: Workspace) : Tool {
    override val spec = ToolSpec(
        name = "delete_file",
        description = "Delete a file or empty directory inside the workspace.",
        category = ToolCategory.FILES,
        destructive = true,
        parameters = stringParam("path", "Relative path to delete")
    )

    override suspend fun execute(call: ToolCall): ToolCallResult = runCatching {
        val path = call.arguments["path"] as? String ?: error("path is required")
        val ok = ws.delete(path)
        if (ok) ToolOutput.clamp("Deleted $path", call.id)
        else ToolOutput.error(call.id, "Failed to delete $path")
    }.getOrElse { ToolOutput.error(call.id, it.message ?: "delete failed") }
}

// ---- Gemini parameter-schema helpers ----

internal fun stringProp(description: String) = mapOf(
    "type" to "string",
    "description" to description
)

internal fun booleanProp(description: String) = mapOf(
    "type" to "boolean",
    "description" to description
)

internal fun integerProp(description: String) = mapOf(
    "type" to "integer",
    "description" to description
)

internal fun stringParam(name: String, description: String): Map<String, Any?> = mapOf(
    "type" to "object",
    "properties" to mapOf(name to stringProp(description)),
    "required" to listOf(name)
)

internal fun objectParams(vararg pairs: Pair<String, Map<String, Any?>>, required: List<String>): Map<String, Any?> =
    mapOf(
        "type" to "object",
        "properties" to pairs.toMap(),
        "required" to required
    )
