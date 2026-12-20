package top.likoslupus.databench.client.editor

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.semantic.SymbolId
import top.likoslupus.databench.presentation.editor.*

class VisualRowsTest {

    private fun layout(text: String) =
        EditorLineLayout.build(text, 4, 4) { cp ->
            when {
                cp > 0xFFFF -> 12
                cp > 127 -> 10
                else -> 6
            }
        }

    @Test
    fun navigationHitTargetsFollowWrappedGlyphsAndClipAtTheViewportEdges() {
        val text = "😀foo:bar "
        val line = layout(text)
        val link = EditorLink(
            EditorNavigation.DEFINITION,
            SymbolId("function:foo:bar"),
            TextRange(2, 9),
            "foo:bar",
        )
        val marker = EditorNavigationMarker(90, 18, 117, 32, link.usages())
        val geometry = EditorGeometry(
            0,
            0,
            130,
            72,
            4,
            68,
            52,
            120,
            48,
            14,
            listOf(EditorRow(0, 4, line, 0, 5), EditorRow(0, 18, line, 5)),
            emptyList(),
            LineIndex.of(text),
            0,
            0,
            analysis = EditorAnalysis(links = mapOf(0 to listOf(link))),
            navigation = listOf(marker),
        )
        assertNull(geometry.navigationAt(64, 4, false))
        assertEquals(link, geometry.navigationAt(64, 4, true)?.destination(false))
        assertNull(geometry.navigationAt(63, 4, true))
        assertEquals(link.usages(), geometry.navigationAt(75, 19, true)?.destination(true))
        assertNull(geometry.navigationAt(76, 19, true))
        assertNull(geometry.navigationAt(52, 32, true))
        assertEquals(marker, geometry.navigationAt(90, 18, false))
        assertNull(geometry.navigationAt(117, 18, false))
        assertNull(geometry.navigationAt(89, 18, true))
        val scrolled = geometry.copy(scrollX = 16)
        assertEquals(link, scrolled.navigationAt(52, 4, true)?.link)
        assertNull(scrolled.navigationAt(51, 4, true))
    }

    @Test
    fun wrappedRowsPreserveSurrogatesTabsAndUtf16OffsetsAfterResize() {
        val text = "a\t中😀b\r\n123"
        val index = LineIndex.of(text)
        val map = FoldedLines(2, EditorFoldingState())
        val layouts = List(2) { layout(index.lineText(text, it)) }
        for (width in listOf(16, 7, 1, 40, 90, 16)) {
            val rows = VisualRows(map, index, width, layouts::get)
            for (offset in listOf(0, 1, 2, 3, 5, 6, 8, 9, 10, 11)) {
                val position = rows.at(offset)
                assertEquals(
                    offset,
                    rows.offset(position, rows.xOf(offset)),
                    "width=$width offset=$offset",
                )
                val row = rows.row(position, 0)
                assertTrue(row.contains(index.columnOf(offset)))
                assertFalse(
                    row.start < row.layout.logical.length &&
                            row.layout.logical[row.start].isLowSurrogate()
                )
            }
        }
    }

    @Test
    fun inlaysOnlyFitAfterTheLastVisibleCharacterOfTheFinalWrappedRow() {
        val layout = layout("ab中😀")
        val first = EditorRow(0, 0, layout, 0, 2)
        val last = EditorRow(0, 14, layout, 2, layout.logical.length)
        assertNull(first.inlayStart(30, 200, 0, 24))
        val start = requireNotNull(last.inlayStart(30, 120, 0, 24))
        assertTrue(start > 30 + last.width)
        assertNull(last.inlayStart(30, start + 23, 0, 24))
        assertEquals(start - 5, last.inlayStart(30, 120, 5, 24))
        assertNull(last.inlayStart(30, 120, last.width + 1, 24))
    }

    @Test
    fun wrappedScrollPositionsReachLastFullPageEvenForASingleLogicalLine() {
        val text = "abcdefghij"
        val visual = VisualRows(FoldedLines(1, EditorFoldingState()), LineIndex.of(text), 12) {
            layout(text)
        }
        assertEquals(5, visual.rowCount)
        assertEquals(RowPosition(0, 2), visual.clampTop(RowPosition(0, 4), 3))
        assertEquals(RowPosition(0), visual.clampTop(RowPosition(0, 2), 10))
        for (i in 0 until visual.rowCount) {
            assertEquals(i, visual.ordinal(visual.fromRow(i)))
        }
    }

    @Test
    fun largeDocumentsMeasureOnlyVisitedWrappedLinesWithoutCountingThemTwice() {
        val text = List(20_000) { "abcd" }.joinToString("\n")
        val index = LineIndex.of(text)
        var measured = 0
        val visual = VisualRows(FoldedLines(index.lineCount, EditorFoldingState()), index, 12) {
            measured++
            layout("abcd")
        }
        repeat(3) { visual.position(100, 1) }
        visual.position(5000, 1)
        assertEquals(20_002, visual.rowCount)
        assertEquals(RowPosition(5000, 1), visual.fromRow(5002))
        assertTrue(measured < 10)
    }

    @Test
    fun verticalMotionAndRevealSkipFoldedLinesAndCountContinuations() {
        val text = "abcd\nhidden\nefghi"
        val index = LineIndex.of(text)
        val fold = FoldRegion("1", TextRange(0, 11), 0, 1)
        val lines = FoldedLines(3, EditorFoldingState(listOf(fold), setOf("1")))
        val visual = VisualRows(lines, index, 12) { layout(index.lineText(text, it)) }
        val positions = listOf(
            RowPosition(0),
            RowPosition(0, 1),
            RowPosition(2),
            RowPosition(2, 1),
            RowPosition(2, 2),
        )
        for ((i, position) in positions.withIndex()) {
            assertEquals(position, visual.step(positions.first(), i))
            assertEquals(position, visual.step(positions.last(), i - positions.lastIndex))
        }
        assertEquals(positions[2], visual.reveal(positions.first(), positions.last(), 3))
        assertNull(visual.step(positions.last(), 1, false))
        assertNull(visual.step(positions.first(), -1, false))
    }

}
