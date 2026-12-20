package top.likoslupus.databench.presentation.workbench

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test

class ToolWindowManagerTest {

    @Test
    fun defaultLayoutAssignsProjectToLeftTop() {
        val state = ToolWindowLayoutState()

        assertEquals(ToolWindowZone.LEFT_TOP, state.zoneOf(ToolWindowId.PROJECT))
        assertTrue(state.isVisible(ToolWindowId.PROJECT))
    }

    @Test
    fun existingLayoutsGainAConsoleWithoutDisplacingTheOpenWindowOrLosingCustomPlacement() {
        val bottom = ToolWindowZone.BOTTOM_LEFT
        val custom = ZoneLayout(
            listOf(ToolWindowId.RUN, ToolWindowId.PROBLEMS),
            ToolWindowId.RUN,
            fraction = 0.47,
        )
        val legacy = ToolWindowLayoutState().withZone(bottom, custom)
        val upgraded = legacy.withConsole()
        assertEquals(
            custom.copy(windows = custom.windows + ToolWindowId.CONSOLE),
            upgraded.zone(bottom)
        )
        val moved =
            ToolWindowManager.moveTo(upgraded, ToolWindowId.CONSOLE, ToolWindowZone.RIGHT_BOTTOM)
        assertEquals(moved, moved.withConsole())
    }

    @Test
    fun showingWindowOpensItsZone() {
        val state = ToolWindowManager.show(ToolWindowLayoutState(), ToolWindowId.RUN)

        assertEquals(ToolWindowId.RUN, state.zone(ToolWindowZone.BOTTOM_LEFT).open)
        assertTrue(state.isVisible(ToolWindowId.RUN))
    }

    @Test
    fun hidingWindowClosesZoneAndKeepsMembership() {
        val shown = ToolWindowManager.show(ToolWindowLayoutState(), ToolWindowId.RUN)
        val hidden = ToolWindowManager.hide(shown, ToolWindowId.RUN)

        assertNull(hidden.zone(ToolWindowZone.BOTTOM_LEFT).open)
        assertTrue(hidden.zone(ToolWindowZone.BOTTOM_LEFT).windows.contains(ToolWindowId.RUN))
    }

    @Test
    fun hidingActiveWindowDoesNotOpenAnotherWindow() {
        val state = ToolWindowLayoutState(
            zones = ToolWindowLayoutState.defaultZones() + (
                    ToolWindowZone.BOTTOM_LEFT to ZoneLayout(
                        windows = listOf(ToolWindowId.PROBLEMS, ToolWindowId.RUN),
                        open = ToolWindowId.PROBLEMS,
                    )
                    ),
        )

        val hidden = ToolWindowManager.hide(state, ToolWindowId.PROBLEMS)

        assertNull(hidden.zone(ToolWindowZone.BOTTOM_LEFT).open)
    }

    @Test
    fun secondLeftWindowUsesLeftBottomZone() {
        val state = ToolWindowManager.show(ToolWindowLayoutState(), ToolWindowId.STRUCTURE)

        assertEquals(ToolWindowId.STRUCTURE, state.zone(ToolWindowZone.LEFT_BOTTOM).open)
        assertTrue(state.isVisible(ToolWindowId.PROJECT))
        assertTrue(state.isVisible(ToolWindowId.STRUCTURE))
    }

    @Test
    fun hideAllAndRestoreAllRoundTrips() {
        val shown = ToolWindowManager.show(
            ToolWindowLayoutState(),
            ToolWindowId.STRUCTURE,
        )

        val hidden = ToolWindowManager.hideAll(shown)
        assertTrue(hidden.hiddenAll)
        assertNull(hidden.zone(ToolWindowZone.LEFT_TOP).open)
        assertNull(hidden.zone(ToolWindowZone.LEFT_BOTTOM).open)

        val restored = ToolWindowManager.restoreAll(hidden)
        assertFalse(restored.hiddenAll)
        assertEquals(ToolWindowId.PROJECT, restored.zone(ToolWindowZone.LEFT_TOP).open)
        assertEquals(ToolWindowId.STRUCTURE, restored.zone(ToolWindowZone.LEFT_BOTTOM).open)
    }

    @Test
    fun maximizeTogglesOnlyOpenZone() {
        val state = ToolWindowLayoutState(
            zones = ToolWindowLayoutState.defaultZones() + (
                    ToolWindowZone.BOTTOM_LEFT to ZoneLayout(
                        windows = listOf(ToolWindowId.PROBLEMS),
                        open = ToolWindowId.PROBLEMS,
                    )
                    ),
        )

        val maximized = ToolWindowManager.toggleMaximized(state, ToolWindowId.PROBLEMS)
        assertTrue(maximized.zone(ToolWindowZone.BOTTOM_LEFT).maximized)

        val restored = ToolWindowManager.toggleMaximized(maximized, ToolWindowId.PROBLEMS)
        assertFalse(restored.zone(ToolWindowZone.BOTTOM_LEFT).maximized)
    }

    @Test
    fun movingWindowBetweenZonesUpdatesBoth() {
        val state = ToolWindowManager.moveTo(
            ToolWindowLayoutState(),
            ToolWindowId.PROJECT,
            ToolWindowZone.RIGHT_TOP,
        )

        assertEquals(ToolWindowZone.RIGHT_TOP, state.zoneOf(ToolWindowId.PROJECT))
        assertFalse(state.zone(ToolWindowZone.LEFT_TOP).windows.contains(ToolWindowId.PROJECT))
        assertTrue(state.zone(ToolWindowZone.RIGHT_TOP).windows.contains(ToolWindowId.PROJECT))
        assertEquals(ToolWindowId.PROJECT, state.zone(ToolWindowZone.RIGHT_TOP).open)
    }

    @Test
    fun pinningIsPerZone() {
        val state = ToolWindowManager.togglePin(ToolWindowLayoutState(), ToolWindowZone.RIGHT_TOP)

        assertFalse(state.zone(ToolWindowZone.RIGHT_TOP).pinned)
        assertTrue(state.zone(ToolWindowZone.LEFT_TOP).pinned)
    }

    @Test
    fun autoHideClosesUnpinnedZonesExceptFocused() {
        val state = ToolWindowLayoutState(
            zones = ToolWindowLayoutState.defaultZones() + (
                    ToolWindowZone.RIGHT_TOP to ZoneLayout(
                        windows = listOf(ToolWindowId.DATAPACK),
                        open = ToolWindowId.DATAPACK,
                        pinned = false,
                    )
                    ),
        )

        val hidden = ToolWindowManager.autoHideUnpinned(state, ToolWindowZone.LEFT_TOP)

        assertNull(hidden.zone(ToolWindowZone.RIGHT_TOP).open)
        assertTrue(hidden.isVisible(ToolWindowId.PROJECT))
    }

    @Test
    fun cyclingNavigationBarMatchesIdeaStates() {
        val top = ToolWindowManager.cycleNavigationBar(ToolWindowLayoutState())
        val hidden = ToolWindowManager.cycleNavigationBar(top)
        val status = ToolWindowManager.cycleNavigationBar(hidden)

        assertEquals(NavigationBarPosition.TOP, top.navigationBar)
        assertEquals(NavigationBarPosition.HIDDEN, hidden.navigationBar)
        assertEquals(NavigationBarPosition.STATUS, status.navigationBar)
    }

}
