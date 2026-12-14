package com.gemini.bridge.tools

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DiffTest {

    @Test
    fun `small diff is exact`() {
        val expected = "+1 / -1 — f.txt\n@@DIFF@@ f.txt\n a\n-b\n+x\n c\n"
        assertEquals(expected, Diff.of("a\nb\nc", "a\nx\nc", "f.txt"))
    }

    @Test
    fun `created file has no phantom removed line`() {
        val d = Diff.of("", "one\ntwo", "n.txt")
        assertTrue(d.startsWith("+2 / -0"))
        assertTrue(d.contains("+one") && d.contains("+two"))
    }

    @Test
    fun `single change in a huge file stays fast and visible`() {
        val a = (1..20_000).joinToString("\n") { "line $it" }
        val b = (1..20_000).joinToString("\n") { if (it == 12_345) "CHANGED" else "line $it" }
        val start = System.nanoTime()
        val d = Diff.of(a, b, "big.kt")
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took ${ms}ms", ms < 5_000)
        assertTrue(d.contains("-line 12345"))
        assertTrue(d.contains("+CHANGED"))
    }

    @Test
    fun `fully disjoint huge files skip LCS and stay bounded`() {
        val a = (1..5_000).joinToString("\n") { "a$it" }
        val b = (1..5_000).joinToString("\n") { "b$it" }
        val start = System.nanoTime()
        val d = Diff.of(a, b, "d.txt")
        val ms = (System.nanoTime() - start) / 1_000_000
        assertTrue("took ${ms}ms", ms < 5_000)
        assertTrue(d.contains("large change"))
        assertTrue(d.lineSequence().count() <= 405)
    }
}
