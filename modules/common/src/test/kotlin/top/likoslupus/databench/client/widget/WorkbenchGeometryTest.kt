package top.likoslupus.databench.client.widget

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.client.editor.FoldedLines
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.editor.EditorFoldingState
import top.likoslupus.databench.presentation.editor.FoldRegion

class WorkbenchGeometryTest {

    @Test
    fun narrowSplitsKeepTheActiveTabAndOverflowControlSeparate() {
        val widths = listOf(80, 200, 120, 90)
        for (active in widths.indices) {
            for (width in 60..520) {
                val layout = TabLayout.fit(widths, active, width)
                val limit = layout.overflow ?: width
                assertTrue(layout.spans.any { it.index == active })
                assertTrue(layout.spans.all {
                    it.left >= 0 &&
                            it.left < it.right &&
                            it.right <= limit
                })
                assertTrue(layout.spans.zipWithNext().all { (a, b) -> a.right == b.left })
                assertEquals(layout.spans.size < widths.size, layout.overflow != null)
            }
        }
    }

    @Test
    fun tabsShareSpaceBeforeOverflowAndNeverTurnATinyTabIntoACloseButton() {
        val layout = TabLayout.fit(listOf(80, 200, 200), 2, 300)
        assertNull(layout.overflow)
        assertEquals(listOf(80, 110, 110), layout.spans.map { it.right - it.left })
        assertFalse(layout.spans[0].closeHit(79, -14))
        assertTrue(layout.spans[0].closeHit(68, 0))
        val small = TabLayout.fit(listOf(100, 120), 1, 60).spans.single()
        assertFalse(small.closeHit(25, 0))
    }

    @Test
    fun partialWheelTicksAccumulateWithoutMovingBackAfterADirectionChange() {
        val wheel = WheelSteps()
        assertEquals(0, wheel.take(0.75))
        assertEquals(0, wheel.take(-0.5))
        assertEquals(-1, wheel.take(-0.5))
        assertEquals(2, wheel.take(2.25))
    }

    @Test
    fun keyboardSkipsLoadingRowsAndWrapsTypeAheadThroughMatchingSiblings() {
        fun row(name: String?) =
            TreeRow(
                name?.let { WorkspacePath.parseFull("pack/$it") },
                name.orEmpty(),
                1,
                false,
                readOnly = false,
                isZip = false,
                expanded = false,
                loading = name == null,
            )

        val rows = listOf(row(null), row("main"), row(null), row("map"), row("other"), row(null))
        assertEquals(1, TreeNavigation.nearest(rows, -5, -1))
        assertEquals(4, TreeNavigation.nearest(rows, 8, 1))
        assertEquals(3, TreeNavigation.nearest(rows, 2, 1))
        assertEquals(1, TreeNavigation.nearest(rows, 2, -1))
        assertEquals(3, TreeNavigation.prefix(rows, 1, "M"))
        assertEquals(1, TreeNavigation.prefix(rows, 3, "m"))
        assertEquals(1, TreeNavigation.prefix(rows, 1, "ma"))
    }

    @Test
    fun scrollbarDragUsesTheGrabbedPixelAndReachesBothEndsAfterResize() {
        val drag = ScrollDrag()
        val track = ScrollTrack(200, 50, 120, 10, 50000, 0)
        var row = -1
        assertTrue(drag.start(track, 198, 58) { row = it })
        assertEquals(-1, row)
        val shorter = track.copy(height = 90, visible = 8)
        drag.move(shorter, 500) { row = it }
        assertEquals(49992, row)
        drag.move(shorter, 58) { row = it }
        assertEquals(0, row)
        assertTrue(drag.end())
        assertFalse(drag.move(track, 100) { row = it })
        assertFalse(track.copy(total = 10).contains(198, 58))
    }

    @Test
    fun foldedLinePositionsRemainInvertibleWithNestedAndAdjacentFolds() {
        val regions = listOf(
            FoldRegion("outer", TextRange(0, 20), 1, 5),
            FoldRegion("inner", TextRange(2, 10), 2, 3),
            FoldRegion("adjacent", TextRange(22, 30), 6, 8),
        )
        val lines = FoldedLines(10, EditorFoldingState(regions, regions.map { it.id }.toSet()))
        assertEquals(listOf(0, 1, 6, 9), (0 until lines.count).map(lines::lineAt))
        assertEquals(1, lines.rowOf(4))
        assertEquals(2, lines.rowOf(8))
        for (row in 0 until lines.count) assertEquals(row, lines.rowOf(lines.lineAt(row)))
    }

}
