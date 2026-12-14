package com.gemini.bridge.workspace

import java.io.Closeable

/**
 * Sequential pager over a re-openable line source (a workspace file).
 *
 * Forward paging keeps one stream open and never re-reads what it already
 * passed, so walking a multi-hundred-MB file costs O(file) in total instead of
 * O(file) per page. Lines are retained for the UI up to [maxLines]; beyond that
 * the pager reports [atCapacity] and the caller should jump instead of append.
 * Not thread-safe: drive it from one coroutine at a time.
 */
class FilePager(
    private val open: () -> Workspace.LineStream,
    private val maxLines: Int = 200_000
) : Closeable {

    data class Line(val number: Int, val text: String)

    private var stream: Workspace.LineStream? = null
    private val loaded = ArrayList<Line>()
    private var nextNumber = 1

    /** True once the end of the file has been observed. */
    var exhausted = false
        private set

    /** Snapshot of every line loaded so far, in order. */
    val lines: List<Line> get() = loaded

    val lastLine: Int get() = loaded.lastOrNull()?.number ?: (nextNumber - 1)

    val atCapacity: Boolean get() = loaded.size >= maxLines

    /**
     * Appends up to [count] more lines and returns how many were added.
     * A return of 0 with [exhausted] false means [atCapacity].
     */
    fun loadMore(count: Int = 400): Int {
        if (exhausted || atCapacity) return 0
        val s = stream ?: open().also { stream = it }
        var added = 0
        while (added < count && loaded.size < maxLines && s.hasNext()) {
            loaded.add(Line(nextNumber++, s.next()))
            added++
        }
        if (!s.hasNext()) {
            exhausted = true
            closeStream()
        }
        return added
    }

    /**
     * Restarts at [line] (1-based), dropping everything loaded. The skip is a
     * plain forward scan, so use it for jumps, not for normal paging.
     */
    fun jumpTo(line: Int) {
        closeStream()
        loaded.clear()
        exhausted = false
        nextNumber = 1
        val target = maxOf(1, line)
        val s = open().also { stream = it }
        while (nextNumber < target && s.hasNext()) {
            s.next()
            nextNumber++
        }
        if (!s.hasNext()) {
            exhausted = true
            closeStream()
        }
    }

    private fun closeStream() {
        runCatching { stream?.close() }
        stream = null
    }

    override fun close() = closeStream()
}
