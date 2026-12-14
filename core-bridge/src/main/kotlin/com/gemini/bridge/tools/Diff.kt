package com.gemini.bridge.tools

/**
 * Minimal unified-diff generator used for the write/edit tool output. Good
 * enough to render inline in the chat — not a production diff library.
 *
 * Large-file safety (the old version OOM/froze on big edits):
 *  1. It built a full n×m LCS table *before* applying [maxLines] — a 5k-line
 *     file meant a ~25M-cell table. Now the common prefix/suffix is trimmed
 *     first and LCS only runs on the middle when it fits a fixed cell
 *     budget; bigger middles get a plain remove-all / add-all listing.
 *  2. Emission used to spend the [maxLines] budget on leading unchanged
 *     context, so a one-line change at line 12,000 produced 400 identical
 *     context lines and hid the change. Small diffs still print in full;
 *     oversized ones print a window around the changes with the unchanged
 *     spans summarised in one line each.
 */
internal object Diff {

    const val HEADER_MARKER = "@@DIFF@@"

    /** LCS table budget: at most ~1M cells (~4 MB of ints) regardless of file size. */
    private const val MAX_LCS_CELLS = 1_000_000L

    /** Context lines kept around the changed middle when the diff is oversized. */
    private const val CONTEXT_LINES = 5

    fun of(before: String, after: String, path: String, maxLines: Int = 400): String {
        // "".lines() is [""] in Kotlin; an empty side means zero lines here.
        val a = if (before.isEmpty()) emptyList() else before.lines()
        val b = if (after.isEmpty()) emptyList() else after.lines()
        val n = a.size
        val m = b.size

        var prefix = 0
        val maxPrefix = minOf(n, m)
        while (prefix < maxPrefix && a[prefix] == b[prefix]) prefix++
        var suffix = 0
        while (suffix < maxPrefix - prefix && a[n - 1 - suffix] == b[m - 1 - suffix]) suffix++

        val midA = a.subList(prefix, n - suffix)
        val midB = b.subList(prefix, m - suffix)
        val useLcs = (midA.size + 1L) * (midB.size + 1L) <= MAX_LCS_CELLS

        // Middle entries as (prefixChar, line); plus/minus totals count every
        // middle line even when emission later truncates for display.
        val mid = mutableListOf<Pair<Char, String>>()
        var plus = 0
        var minus = 0
        if (useLcs) {
            val ln = midA.size
            val lm = midB.size
            val lcs = Array(ln + 1) { IntArray(lm + 1) }
            for (i in ln - 1 downTo 0) for (j in lm - 1 downTo 0) {
                lcs[i][j] = if (midA[i] == midB[j]) lcs[i + 1][j + 1] + 1
                    else maxOf(lcs[i + 1][j], lcs[i][j + 1])
            }
            var i = 0
            var j = 0
            while (i < ln && j < lm) {
                when {
                    midA[i] == midB[j] -> { mid.add(' ' to midA[i]); i++; j++ }
                    lcs[i + 1][j] >= lcs[i][j + 1] -> { mid.add('-' to midA[i]); i++; minus++ }
                    else -> { mid.add('+' to midB[j]); j++; plus++ }
                }
            }
            while (i < ln) { mid.add('-' to midA[i]); i++; minus++ }
            while (j < lm) { mid.add('+' to midB[j]); j++; plus++ }
        } else {
            for (line in midA) { mid.add('-' to line); minus++ }
            for (line in midB) { mid.add('+' to line); plus++ }
        }

        val out = StringBuilder()
        out.append(HEADER_MARKER).append(' ').append(path).append('\n')
        var emitted = 0
        var truncated = false

        fun emit(line: String) {
            if (emitted >= maxLines) {
                truncated = true
                return
            }
            out.append(line).append('\n')
            emitted++
        }

        val totalEntries = prefix + mid.size + suffix
        if (totalEntries <= maxLines) {
            for (i in 0 until prefix) emit(" " + a[i])
            for ((kind, line) in mid) emit("$kind$line")
            for (s in 0 until suffix) emit(" " + a[n - suffix + s])
        } else {
            val headContext = minOf(CONTEXT_LINES, prefix)
            val headSkipped = prefix - headContext
            if (headSkipped > 0) emit("… $headSkipped unchanged lines skipped")
            for (i in prefix - headContext until prefix) emit(" " + a[i])
            for ((kind, line) in mid) emit("$kind$line")
            if (!useLcs && mid.isNotEmpty()) out.append("… large change — minimal diff skipped\n")
            val tailContext = minOf(CONTEXT_LINES, suffix)
            for (s in 0 until tailContext) emit(" " + a[n - suffix + s])
            val tailSkipped = suffix - tailContext
            if (tailSkipped > 0) emit("… $tailSkipped unchanged lines skipped")
        }

        if (truncated) out.append("… diff truncated\n")
        return "+$plus / -$minus — $path\n$out"
    }
}
