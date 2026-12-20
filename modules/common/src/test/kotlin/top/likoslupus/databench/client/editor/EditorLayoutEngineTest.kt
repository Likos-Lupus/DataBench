package top.likoslupus.databench.client.editor

import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EditorLayoutEngineTest {

    private fun monoWidth(codePoint: Int): Int =
        if (codePoint == ' '.code) 4 else 6

    @Test
    fun consoleWrapPreservesWordsAndLongTokensWithoutSplittingCodePoints() {
        val line = EditorLineLayout.build("abc xx😀yyyy", 4, 1) { 1 }
        assertArrayEquals(intArrayOf(0, 4, 11), line.wrapStarts(6, atWords = true))
        assertArrayEquals(intArrayOf(0, 6), line.wrapStarts(6))
    }

    @Test
    fun expandsTabsToConfiguredTabStops() {
        val layout = EditorLineLayout.build(
            lineText = "\ta",
            tabWidth = 4,
            spaceWidth = 4,
            widthOf = ::monoWidth,
        )

        assertEquals("    a", layout.display)
        assertEquals(0, layout.xOf(0))
        assertEquals(16, layout.xOf(1))
        assertEquals(22, layout.xOf(2))
        assertEquals("    ", layout.displayOf(0, 1))
    }

    @Test
    fun hitTestingSelectsNearestCodePointBoundary() {
        val layout = EditorLineLayout.build(
            lineText = "abc",
            tabWidth = 4,
            spaceWidth = 4,
            widthOf = ::monoWidth,
        )

        assertEquals(0, layout.offsetAtX(0))
        assertEquals(0, layout.offsetAtX(2))
        assertEquals(1, layout.offsetAtX(4))
        assertEquals(2, layout.offsetAtX(10))
        assertEquals(3, layout.offsetAtX(999))
    }

    @Test
    fun surrogatePairsAreNeverCaretStops() {
        val layout = EditorLineLayout.build(
            lineText = "a😀b",
            tabWidth = 4,
            spaceWidth = 4,
            widthOf = { codePoint -> if (codePoint >= 0x1F600) 12 else 6 },
        )

        assertEquals(4, layout.logical.length)
        assertEquals(1, layout.offsetAtX(10))
        assertEquals(4, layout.offsetAtX(24))
    }

    @Test
    fun wideGlyphsUseTheSameWidthsForDrawingAndHitTesting() {
        val layout = EditorLineLayout.build(
            lineText = "中a",
            tabWidth = 4,
            spaceWidth = 4,
            widthOf = { codePoint -> if (codePoint > 0x7F) 10 else 6 },
        )

        assertEquals(10, layout.xOf(1))
        assertEquals(16, layout.xOf(2))
        assertEquals(1, layout.offsetAtX(7))
    }

    @Test
    fun displaySegmentsFollowLogicalTokenBoundaries() {
        val layout = EditorLineLayout.build(
            lineText = "\"ab\"",
            tabWidth = 4,
            spaceWidth = 4,
            widthOf = ::monoWidth,
        )

        assertEquals("\"ab", layout.displayOf(0, 3))
        assertEquals("\"", layout.displayOf(3, 4))
    }

}
