package top.likoslupus.databench.client.screen

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

class PageViewportTest {

    @Test
    fun autoGuiScaleKeepsTheSamePixelGridAsTwoTimesGuiScale() {
        val normal = PageViewport(720, 450, 1f, 2)
        val auto = PageViewport(480, 300, 1f, 3)
        assertEquals(normal.width, auto.width)
        assertEquals(normal.height, auto.height)
        assertEquals(normal.zoom, auto.zoom)
        assertEquals(2f, auto.scale * 3)
        assertEquals(1f, auto.copy(requestedScale = 0.5f).scale * 3)
    }

    @Test
    fun narrowDialogsUseTheSameBoundsAsTheWorkbenchWithoutLosingTheRequestedZoom() {
        val narrow = PageViewport(320, 240, 2f)
        assertEquals(320f / 520f, narrow.scale)
        assertTrue(narrow.width >= 520 && narrow.height >= 320)
        val expanded = narrow.copy(guiWidth = 1280, guiHeight = 720)
        assertEquals(2f, expanded.scale)
        assertEquals(640, expanded.width)
        assertEquals(360, expanded.height)
        assertEquals(0.5f, expanded.copy(requestedScale = 0.5f).scale)
    }

    @Test
    fun fractionalZoomCoversTheLastPixelAndKeepsTooltipAndHitTestTogether() {
        for (zoom in 5..20) {
            val view = PageViewport(1177, 667, zoom / 10f)
            assertTrue(view.width * view.scale >= 1177 - 0.001)
            assertTrue(view.height * view.scale >= 667 - 0.001)
            assertTrue(view.pixel(-1) < 0)
            for (x in 0 until view.guiWidth) {
                val logical = view.pixel(x)
                assertTrue(logical in 0 until view.width)
                assertEquals(logical, view.logical(x.toDouble()).toInt())
                assertTrue(abs(view.gui(logical) - x) <= 2)
            }
        }
    }

    @Test
    fun dragDisplacementsStayFractionalEvenWhenZoomedIn() {
        val view = PageViewport(1280, 720, 1.5f)
        assertEquals(0.25, view.logical(0.375), 0.00001)
        assertEquals(-0.25, view.logical(-0.375), 0.00001)
        assertEquals(view.logical(751.75) - view.logical(751.375), view.logical(0.375), 0.00001)
    }

}
