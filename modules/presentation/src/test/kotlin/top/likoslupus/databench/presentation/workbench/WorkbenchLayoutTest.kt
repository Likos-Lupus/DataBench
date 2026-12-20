package top.likoslupus.databench.presentation.workbench

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class WorkbenchLayoutTest {

    private val metrics = WorkbenchMetrics()

    private fun openAllZones(): ToolWindowLayoutState =
        ToolWindowLayoutState(
            zones = mapOf(
                ToolWindowZone.LEFT_TOP to ZoneLayout(
                    windows = listOf(ToolWindowId.PROJECT),
                    open = ToolWindowId.PROJECT,
                ),
                ToolWindowZone.LEFT_BOTTOM to ZoneLayout(
                    windows = listOf(ToolWindowId.STRUCTURE),
                    open = ToolWindowId.STRUCTURE,
                ),
                ToolWindowZone.RIGHT_TOP to ZoneLayout(
                    windows = listOf(ToolWindowId.DATAPACK),
                    open = ToolWindowId.DATAPACK,
                ),
                ToolWindowZone.RIGHT_BOTTOM to ZoneLayout(
                    windows = listOf(ToolWindowId.SEARCH_RESULTS),
                    open = ToolWindowId.SEARCH_RESULTS,
                ),
                ToolWindowZone.BOTTOM_LEFT to ZoneLayout(
                    windows = listOf(ToolWindowId.PROBLEMS),
                    open = ToolWindowId.PROBLEMS,
                ),
                ToolWindowZone.BOTTOM_RIGHT to ZoneLayout(
                    windows = listOf(ToolWindowId.RUN),
                    open = ToolWindowId.RUN,
                ),
            ),
        )

    @Test
    fun allSixZonesArePlacedWithoutOverlap() {
        val rects = WorkbenchLayout.calculate(1600, 900, openAllZones())

        ToolWindowZone.entries.forEach { zone ->
            assertNotNull(rects.zone(zone), "zone $zone missing")
        }

        val editor = rects.editor
        ToolWindowZone.entries.forEach { zone ->
            val zoneRect = rects.zone(zone)!!.rect
            assertFalse(
                zoneRect.x < editor.right && zoneRect.right > editor.x &&
                        zoneRect.y < editor.bottom && zoneRect.bottom > editor.y,
                "zone $zone overlaps the editor: $zoneRect vs $editor",
            )
        }
    }

    @Test
    fun sideZonesStackVerticallyInsideTheirColumn() {
        val rects = WorkbenchLayout.calculate(1600, 900, openAllZones())

        val leftTop = rects.zone(ToolWindowZone.LEFT_TOP)!!.rect
        val leftBottom = rects.zone(ToolWindowZone.LEFT_BOTTOM)!!.rect
        assertEquals(leftTop.x, leftBottom.x)
        assertEquals(leftTop.width, leftBottom.width)
        assertTrue(leftBottom.y > leftTop.y)

        val rightTop = rects.zone(ToolWindowZone.RIGHT_TOP)!!.rect
        val rightBottom = rects.zone(ToolWindowZone.RIGHT_BOTTOM)!!.rect
        assertEquals(rightTop.x, rightBottom.x)
        assertTrue(rightBottom.y > rightTop.y)
    }

    @Test
    fun bothSideColumnsUseTheSameSplitFraction() {
        val rects = WorkbenchLayout.calculate(1600, 900, openAllZones())

        val leftTop = rects.zone(ToolWindowZone.LEFT_TOP)!!.rect
        val rightTop = rects.zone(ToolWindowZone.RIGHT_TOP)!!.rect

        assertEquals(leftTop.height, rightTop.height)
        assertEquals(leftTop.y, rightTop.y)
    }

    @Test
    fun changingSideSplitFractionMovesBothSides() {
        val state = openAllZones().copy(sideSplitFraction = 0.35)
        val rects = WorkbenchLayout.calculate(1600, 900, state)

        val leftTop = rects.zone(ToolWindowZone.LEFT_TOP)!!.rect
        val rightTop = rects.zone(ToolWindowZone.RIGHT_TOP)!!.rect
        val leftBottom = rects.zone(ToolWindowZone.LEFT_BOTTOM)!!.rect
        val rightBottom = rects.zone(ToolWindowZone.RIGHT_BOTTOM)!!.rect

        assertEquals(leftTop.height, rightTop.height)
        assertEquals(leftBottom.height, rightBottom.height)
    }

    @Test
    fun bottomZonesShareOneRow() {
        val rects = WorkbenchLayout.calculate(1600, 900, openAllZones())

        val bottomLeft = rects.zone(ToolWindowZone.BOTTOM_LEFT)!!.rect
        val bottomRight = rects.zone(ToolWindowZone.BOTTOM_RIGHT)!!.rect
        assertEquals(bottomLeft.y, bottomRight.y)
        assertEquals(bottomLeft.height, bottomRight.height)
        assertTrue(bottomRight.x > bottomLeft.x)
    }

    @Test
    fun bottomDockSpansUnderSideColumns() {
        val rects = WorkbenchLayout.calculate(1600, 900, openAllZones())

        val bottom = rects.zone(ToolWindowZone.BOTTOM_LEFT)!!.rect
        val project = rects.zone(ToolWindowZone.LEFT_TOP)!!.rect

        assertEquals(rects.leftStripe.right, bottom.x)
        assertEquals(rects.rightStripe.x, rects.zone(ToolWindowZone.BOTTOM_RIGHT)!!.rect.right)
        assertTrue(project.bottom <= bottom.y)
    }

    @Test
    fun stripesAlwaysExistAndTouchEditorTop() {
        val rects = WorkbenchLayout.calculate(1600, 900, openAllZones())

        assertEquals(rects.editor.y, rects.leftStripe.y)
        assertEquals(rects.editor.y, rects.rightStripe.y)
        assertTrue(rects.leftStripe.width > 0)
        assertTrue(rects.rightStripe.width > 0)
    }

    @Test
    fun labelsWidenStripesAndShrinkEditor() {
        val withLabels = WorkbenchLayout.calculate(
            1400,
            800,
            openAllZones().copy(showStripeLabels = true),
        )
        val withoutLabels = WorkbenchLayout.calculate(
            1400,
            800,
            openAllZones().copy(showStripeLabels = false),
        )

        assertTrue(withLabels.leftStripe.width > withoutLabels.leftStripe.width)
        assertTrue(withoutLabels.editor.width > withLabels.editor.width)
    }

    @Test
    fun defaultLayoutAtGameResolutionShowsProject() {
        val rects = WorkbenchLayout.calculate(854, 480, ToolWindowLayoutState())

        val project = rects.zone(ToolWindowZone.LEFT_TOP)
        assertNotNull(project)
        assertTrue(project!!.rect.width > 100)
        assertTrue(rects.editor.x > project.rect.right)
    }

    @Test
    fun persistedDefaultStateStillShowsOpenZones() {
        val state = ToolWindowLayoutState(
            showStripeLabels = false,
            navigationBar = NavigationBarPosition.TOP,
        )
        val rects = WorkbenchLayout.calculate(854, 480, state)
        assertNotNull(rects.zone(ToolWindowZone.LEFT_TOP))
    }

    @Test
    fun commonSmallWindowStillShowsOpenZones() {
        val state = ToolWindowLayoutState(showStripeLabels = false)
        val rects = WorkbenchLayout.calculate(427, 240, state)

        assertNotNull(rects.zone(ToolWindowZone.LEFT_TOP))
        assertNotNull(rects.zone(ToolWindowZone.BOTTOM_LEFT))
        assertTrue(rects.editor.width >= 170)
    }

    @Test
    fun narrowScreenStillKeepsEditor() {
        val rects = WorkbenchLayout.calculate(300, 220, openAllZones())

        assertNull(rects.zone(ToolWindowZone.LEFT_TOP))
        assertNull(rects.zone(ToolWindowZone.RIGHT_TOP))
        assertTrue(rects.editor.width >= 180)
    }

    @Test
    fun shortScreenDropsBottomZones() {
        val rects = WorkbenchLayout.calculate(1400, 180, openAllZones())

        assertNull(rects.zone(ToolWindowZone.BOTTOM_LEFT))
        assertNull(rects.zone(ToolWindowZone.BOTTOM_RIGHT))
        assertNotNull(rects.zone(ToolWindowZone.LEFT_TOP))
    }

    @Test
    fun editorNeverDropsBelowMinimum() {
        val rects = WorkbenchLayout.calculate(854, 480, openAllZones())

        assertTrue(rects.editor.width >= metrics.minEditorWidth - 8)
        assertTrue(rects.editor.height > 60)
    }

    @Test
    fun maximizedZoneTakesLargerFraction() {
        val normal = openAllZones()
        val maximized = normal.withZone(
            ToolWindowZone.BOTTOM_LEFT,
            normal.zone(ToolWindowZone.BOTTOM_LEFT).copy(maximized = true),
        )

        val normalRects = WorkbenchLayout.calculate(1600, 900, normal)
        val maxRects = WorkbenchLayout.calculate(1600, 900, maximized)

        assertTrue(
            maxRects.zone(ToolWindowZone.BOTTOM_LEFT)!!.rect.height >
                    normalRects.zone(ToolWindowZone.BOTTOM_LEFT)!!.rect.height,
        )
    }

    @Test
    fun resizingEitherHalfOfADockUpdatesItsHiddenSiblingAndExitsMaximizedMode() {
        val initial = openAllZones()
        val maximized = ToolWindowManager.toggleMaximized(initial, ToolWindowId.PROBLEMS)
        val resized = ToolWindowManager.setFraction(maximized, ToolWindowZone.BOTTOM_RIGHT, 0.2)
        val rects = WorkbenchLayout.calculate(1200, 720, resized)
        val left = rects.zone(ToolWindowZone.BOTTOM_LEFT)!!
        val right = rects.zone(ToolWindowZone.BOTTOM_RIGHT)!!
        assertEquals((rects.leftStripe.height * 0.2).toInt(), left.rect.height)
        assertEquals(left.rect.right + metrics.splitterSize, right.rect.x)
        assertEquals(left.splitter!!.right, right.rect.x)
        val hidden = ToolWindowManager.hide(initial, ToolWindowId.PROJECT)
        val widened = ToolWindowManager.setFraction(hidden, ToolWindowZone.LEFT_BOTTOM, 0.35)
        val restored = ToolWindowManager.show(widened, ToolWindowId.PROJECT)
        assertEquals(0.35, restored.zone(ToolWindowZone.LEFT_TOP).fraction)
    }

    @Test
    fun smallWindowsRetainEditorSpaceAndDoNotLetStackedPanelsOverlapTheStatusBar() {
        for (width in listOf(180, 340, 427, 600, 854)) {
            for (height in listOf(124, 180, 208, 240, 275, 340)) {
                val state = openAllZones().copy(showStripeLabels = true, sideSplitFraction = 0.85)
                val rects = WorkbenchLayout.calculate(width, height, state)
                assertTrue(rects.editor.width >= metrics.minEditorWidth)
                assertTrue(
                    rects.editor.height >= minOf(metrics.minEditorHeight, rects.leftStripe.height)
                )
                for (panel in rects.zones.values) {
                    assertTrue(panel.rect.bottom <= rects.status.y)
                    assertTrue(panel.content.bottom <= panel.rect.bottom)
                }
            }
        }
    }

    @Test
    fun resizeDragUsesTotalDisplacementFromStart() {
        val drag = ResizeDrag(
            startFraction = 0.30,
            startPosition = 100,
            span = 400,
        )

        assertEquals(0.45, drag.fractionAt(160), 0.0001)
        assertEquals(0.55, drag.fractionAt(200), 0.0001)
        assertEquals(0.40, drag.fractionAt(140), 0.0001)
    }

    @Test
    fun resizeDragRespectsDirectionAndClampsSpan() {
        val rightSide = ResizeDrag(
            startFraction = 0.40,
            startPosition = 300,
            span = 1000,
            direction = -1.0,
        )

        assertEquals(0.30, rightSide.fractionAt(400), 0.0001)
    }

    @Test
    fun navigationBarTopInsertsRowAboveEditor() {
        val top = WorkbenchLayout.calculate(
            1400,
            800,
            openAllZones().copy(navigationBar = NavigationBarPosition.TOP),
        )
        val status = WorkbenchLayout.calculate(
            1400,
            800,
            openAllZones().copy(navigationBar = NavigationBarPosition.STATUS),
        )

        assertTrue(top.editor.y > status.editor.y)
        assertNotNull(top.breadcrumbs)
    }

}
