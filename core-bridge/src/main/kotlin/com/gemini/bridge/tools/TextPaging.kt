package com.gemini.bridge.tools

/**
 * Pure helpers for paging through large text without materialising it all.
 * Kept free of Android imports so the unit tests and a plain kotlinc harness
 * can exercise them directly.
 */
internal object TextPaging {

    data class Window(
        val lines: List<String>,
        /** 1-based line number of the first collected line. */
        val firstLine: Int,
        val totalLines: Int,
        /** True when a collected line was cut short by the character cap. */
        val charTruncated: Boolean
    ) {
        val lastLine: Int get() = if (lines.isEmpty()) firstLine - 1 else firstLine + lines.size - 1
    }

    /**
     * Stream [lines] once, collecting only the window that starts at
     * [startLine] (1-based) bounded by [maxLines] and [maxChars]. The whole
     * sequence is still consumed so [Window.totalLines] is exact, but nothing
     * outside the window is retained — memory stays O(window), not O(file).
     */
    fun window(
        lines: Sequence<String>,
        startLine: Int,
        maxLines: Int,
        maxChars: Int
    ): Window = window(lines.iterator(), startLine, maxLines, maxChars)

    /**
     * Same as the [Sequence] overload but pulls from an [Iterator] so callers
     * can hand over a streaming file reader that owns its own resources.
     */
    fun window(
        lines: Iterator<String>,
        startLine: Int,
        maxLines: Int,
        maxChars: Int
    ): Window {
        val start = maxOf(1, startLine)
        val maxL = maxOf(1, maxLines)
        val maxC = maxOf(1, maxChars)
        val out = mutableListOf<String>()
        var index = 0
        var chars = 0
        var charTruncated = false
        while (lines.hasNext()) {
            val line = lines.next()
            index++
            if (index < start || out.size >= maxL || charTruncated) continue
            val remaining = maxC - chars
            if (line.length <= remaining) {
                out.add(line)
                chars += line.length + 1
            } else if (out.isEmpty()) {
                // A single line longer than the whole budget: keep its head.
                out.add(clampChars(line, remaining))
                chars = maxC
                charTruncated = true
            } else {
                charTruncated = true
            }
        }
        return Window(out, start, index, charTruncated)
    }

    data class Page(
        val lines: List<String>,
        /** 1-based line number of the first collected line. */
        val firstLine: Int,
        /** True when a collected line was cut short by the character cap. */
        val charTruncated: Boolean,
        /** Total line count, only known when the source was read to the end. */
        val totalLines: Int?
    ) {
        val lastLine: Int get() = if (lines.isEmpty()) firstLine - 1 else firstLine + lines.size - 1
        val reachedEnd: Boolean get() = totalLines != null
    }

    /**
     * Like [window] but stops as soon as the requested page is complete
     * (plus one peek to know whether more lines follow). That makes each call
     * O(page), not O(file) — the difference between 20 ms and several seconds
     * on a multi-hundred-MB file. [Page.totalLines] is only set when the page
     * happens to reach the end of the source.
     */
    fun page(
        lines: Iterator<String>,
        startLine: Int,
        maxLines: Int,
        maxChars: Int
    ): Page {
        val start = maxOf(1, startLine)
        val maxL = maxOf(1, maxLines)
        val maxC = maxOf(1, maxChars)
        val out = mutableListOf<String>()
        var index = 0
        var chars = 0
        var charTruncated = false
        var total: Int? = null
        while (lines.hasNext()) {
            val line = lines.next()
            index++
            if (index < start) continue
            if (out.size >= maxL || charTruncated) {
                // One line beyond the page proves there is more; do not keep reading.
                return Page(out, start, charTruncated, null)
            }
            val remaining = maxC - chars
            if (line.length <= remaining) {
                out.add(line)
                chars += line.length + 1
            } else if (out.isEmpty()) {
                out.add(clampChars(line, remaining))
                charTruncated = true
            } else {
                charTruncated = true
            }
        }
        total = index
        return Page(out, start, charTruncated, total)
    }

    /** Non-overlapping literal occurrences of [needle] in [text]. */
    fun countOccurrences(text: String, needle: String): Int {
        if (needle.isEmpty()) return 0
        var count = 0
        var from = 0
        while (true) {
            val hit = text.indexOf(needle, from)
            if (hit < 0) return count
            count++
            from = hit + needle.length
        }
    }

    /** Literal (non-regex) replacement of the first occurrence. */
    fun replaceFirstLiteral(text: String, old: String, new: String): String {
        val hit = text.indexOf(old)
        if (hit < 0) return text
        return text.substring(0, hit) + new + text.substring(hit + old.length)
    }

    /**
     * Truncate to at most [maxChars] chars without splitting a surrogate
     * pair — a lone surrogate at the cut renders as garbage and can trip
     * downstream JSON encoders.
     */
    fun clampChars(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        var end = maxChars.coerceIn(0, text.length)
        if (end > 0 && end < text.length && text[end - 1].isHighSurrogate()) end--
        return text.substring(0, end)
    }
}
