package top.likoslupus.databench.core.document

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class SelectionTest {

    @Test
    fun reversedSelectionNormalizes() {
        val selection = Selection(8, 3)
        assertTrue(selection.isReversed)
        assertEquals(3, selection.start)
        assertEquals(8, selection.end)
        assertEquals(TextRange(3, 8), selection.normalizedRange())
    }

    @Test
    fun selectionClampsToDocumentBounds() {
        val selection = Selection(8, 20).clamp(10)
        assertEquals(8, selection.anchor)
        assertEquals(10, selection.caret)
        assertFalse(selection.isEmpty)
    }

    @Test
    fun extendKeepsAnchorAndCollapseMovesBothEnds() {
        val selection = Selection(2, 2)
        assertEquals(
            Selection(2, 5),
            selection.withCaret(5, extend = true)
        )
        assertEquals(
            Selection(5, 5),
            selection.withCaret(5, extend = false)
        )
    }

}
