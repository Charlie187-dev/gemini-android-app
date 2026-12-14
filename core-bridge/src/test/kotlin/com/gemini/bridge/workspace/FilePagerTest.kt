package com.gemini.bridge.workspace

import java.io.BufferedReader
import java.io.StringReader
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FilePagerTest {

    private fun pager(text: String, max: Int = 200_000) = FilePager(
        open = { Workspace.LineStream(BufferedReader(StringReader(text))) },
        maxLines = max
    )

    @Test
    fun `pages forward once without re-reading`() {
        val text = (1..1000).joinToString("\n") { "L$it" }
        val p = pager(text)
        assertEquals(400, p.loadMore(400))
        assertEquals(1, p.lines.first().number)
        assertEquals(400, p.lines.last().number)
        assertEquals(400, p.loadMore(400))
        assertEquals(800, p.lines.last().number)
        assertEquals(200, p.loadMore(400))
        assertEquals(1000, p.lastLine)
        assertTrue(p.exhausted)
        assertEquals(0, p.loadMore())
    }

    @Test
    fun `jump restarts at the requested line`() {
        val text = (1..500).joinToString("\n") { "L$it" }
        val p = pager(text)
        p.loadMore(10)
        p.jumpTo(250)
        assertEquals(0, p.lines.size)
        p.loadMore(5)
        assertEquals(250, p.lines.first().number)
        assertEquals("L250", p.lines.first().text)
    }

    @Test
    fun `jump past EOF exhausts instead of hanging`() {
        val p = pager("a\nb\nc")
        p.jumpTo(99)
        assertTrue(p.exhausted)
        assertEquals(0, p.loadMore())
    }

    @Test
    fun `respects the retention cap`() {
        val text = (1..100).joinToString("\n") { "L$it" }
        val p = pager(text, max = 10)
        assertEquals(10, p.loadMore(50))
        assertTrue(p.atCapacity)
        assertEquals(0, p.loadMore())
        assertFalse(p.exhausted)
    }
}
