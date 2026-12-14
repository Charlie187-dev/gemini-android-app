package com.gemini.bridge.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPagingTest {

    @Test
    fun `window starts at the requested line and reports totals`() {
        val w = TextPaging.window((1..1000).asSequence().map { "L$it" }, 900, 50, 100_000)
        assertEquals(900, w.firstLine)
        assertEquals(949, w.lastLine)
        assertEquals(1000, w.totalLines)
        assertEquals(50, w.lines.size)
        assertEquals("L900", w.lines.first())
    }

    @Test
    fun `window respects the character budget`() {
        val w = TextPaging.window((1..10).asSequence().map { "x".repeat(100) }, 1, 300, 250)
        assertEquals(2, w.lines.size)
        assertEquals(10, w.totalLines)
        assertTrue(w.charTruncated)
    }

    @Test
    fun `window past EOF is empty but still counts lines`() {
        val w = TextPaging.window((1..3).asSequence().map { "only" }, 99, 10, 1000)
        assertTrue(w.lines.isEmpty())
        assertEquals(3, w.totalLines)
    }

    @Test
    fun `window works on a streaming iterator`() {
        val it = (1..10).asSequence().map { "n$it" }.iterator()
        val w = TextPaging.window(it, 5, 3, 1000)
        assertEquals(listOf("n5", "n6", "n7"), w.lines)
        assertEquals(10, w.totalLines)
    }

    @Test
    fun `clamp never splits a surrogate pair`() {
        val s = "a" + "\uD83D\uDE00".repeat(10)
        assertEquals("a", TextPaging.clampChars(s, 2))
    }

    @Test
    fun `countOccurrences is non-overlapping and empty-safe`() {
        assertEquals(1, TextPaging.countOccurrences("aaa", "aa"))
        assertEquals(2, TextPaging.countOccurrences("aXbXc", "X"))
        assertEquals(0, TextPaging.countOccurrences("abc", ""))
    }

    @Test
    fun `replaceFirstLiteral replaces only the first hit`() {
        assertEquals("aYbXc", TextPaging.replaceFirstLiteral("aXbXc", "X", "Y"))
        assertEquals("abc", TextPaging.replaceFirstLiteral("abc", "zz", "Y"))
    }

    @Test
    fun `page stops at the window without scanning the rest`() {
        var consumed = 0
        val it = (1..1_000_000).asSequence().map { "L$it" }.onEach { consumed++ }.iterator()
        val p = TextPaging.page(it, 1, 10, 1000)
        assertEquals(10, p.lines.size)
        assertNull(p.totalLines)
        assertTrue("consumed $consumed", consumed <= 12)
    }

    @Test
    fun `page reaching EOF reports the total`() {
        val p = TextPaging.page((1..5).asSequence().map { "l$it" }.iterator(), 3, 10, 1000)
        assertEquals(listOf("l3", "l4", "l5"), p.lines)
        assertEquals(3, p.firstLine)
        assertEquals(5, p.lastLine)
        assertEquals(5, p.totalLines)
    }

    @Test
    fun `page past EOF is empty and reports the total`() {
        val p = TextPaging.page((1..3).asSequence().map { "x" }.iterator(), 99, 10, 1000)
        assertTrue(p.lines.isEmpty())
        assertEquals(3, p.totalLines)
    }

    @Test
    fun `window does not retain lines outside the range`() {
        val w = TextPaging.window((1..1_000_000).asSequence().map { "L$it" }, 500_000, 10, 1000)
        assertEquals(10, w.lines.size)
        assertFalse(w.lines.contains("L1"))
        assertEquals(1_000_000, w.totalLines)
    }
}
