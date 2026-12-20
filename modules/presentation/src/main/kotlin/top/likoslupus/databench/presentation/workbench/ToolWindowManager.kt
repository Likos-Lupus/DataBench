package top.likoslupus.databench.presentation.workbench

object ToolWindowManager {

    fun show(state: ToolWindowLayoutState, id: ToolWindowId): ToolWindowLayoutState {
        val zone = state.zoneOf(id) ?: defaultZoneFor(id)
        val layout = state.zone(zone)
        val windows = (layout.windows + id).distinct()
        return state
                .copy(hiddenAll = false)
                .withZone(
                    zone,
                    layout.copy(windows = windows, open = id, maximized = false),
                )
    }

    fun hide(state: ToolWindowLayoutState, id: ToolWindowId): ToolWindowLayoutState {
        val zone = state.zoneOf(id) ?: return state
        val layout = state.zone(zone)
        if (layout.open != id) return state
        return state.withZone(
            zone,
            layout.copy(open = null, maximized = false),
        )
    }

    fun hideZone(state: ToolWindowLayoutState, zone: ToolWindowZone): ToolWindowLayoutState =
        state.withZone(zone, state.zone(zone).copy(open = null, maximized = false))

    fun hideAll(state: ToolWindowLayoutState): ToolWindowLayoutState =
        state.copy(
            hiddenAll = true,
            zones = state.zones.mapValues { (_, layout) -> layout.copy(open = null) },
        )

    fun restoreAll(state: ToolWindowLayoutState): ToolWindowLayoutState =
        state.copy(
            hiddenAll = false,
            zones = state.zones.mapValues { (_, layout) ->
                layout.copy(open = layout.open ?: layout.windows.firstOrNull())
            },
        )

    fun toggleAll(state: ToolWindowLayoutState): ToolWindowLayoutState =
        if (state.hiddenAll) restoreAll(state) else hideAll(state)

    fun toggleMaximized(state: ToolWindowLayoutState, id: ToolWindowId): ToolWindowLayoutState {
        val zone = state.zoneOf(id) ?: return state
        val layout = state.zone(zone)
        if (layout.open != id) {
            return show(state, id)
        }
        return state.withZone(zone, layout.copy(maximized = !layout.maximized))
    }

    fun togglePin(state: ToolWindowLayoutState, zone: ToolWindowZone): ToolWindowLayoutState =
        state.withZone(zone, state.zone(zone).copy(pinned = !state.zone(zone).pinned))

    fun toggleShowLabels(state: ToolWindowLayoutState): ToolWindowLayoutState =
        state.copy(showStripeLabels = !state.showStripeLabels)

    fun setFraction(
        state: ToolWindowLayoutState,
        zone: ToolWindowZone,
        fraction: Double,
    ): ToolWindowLayoutState =
        ToolWindowZone.entries.filter { it.anchor == zone.anchor }.fold(state) { result, sibling ->
            result.withZone(
                sibling,
                result.zone(sibling).copy(fraction = fraction, maximized = false)
            )
        }

    fun setSplitFraction(
        state: ToolWindowLayoutState,
        zone: ToolWindowZone,
        fraction: Double,
    ): ToolWindowLayoutState =
        state.withZone(zone, state.zone(zone).copy(splitFraction = fraction))

    fun setStripeWidth(
        state: ToolWindowLayoutState,
        anchor: ToolWindowAnchor,
        width: Int,
    ): ToolWindowLayoutState =
        state.copy(stripeWidths = state.stripeWidths + (anchor to width))

    fun moveTo(
        state: ToolWindowLayoutState,
        id: ToolWindowId,
        zone: ToolWindowZone
    ): ToolWindowLayoutState {
        val current = state.zoneOf(id)
        if (current == zone) return state
        var next = state
        if (current != null) {
            val layout = next.zone(current)
            val remaining = layout.windows.filterNot { it == id }
            next = next.withZone(
                current,
                layout.copy(
                    windows = remaining,
                    open = if (layout.open == id) remaining.firstOrNull() else layout.open,
                ),
            )
        }
        val target = next.zone(zone)
        next = next.withZone(
            zone,
            target.copy(windows = (target.windows + id).distinct(), open = id),
        )
        return next
    }

    fun cycleNavigationBar(state: ToolWindowLayoutState): ToolWindowLayoutState =
        state.copy(
            navigationBar = when (state.navigationBar) {
                NavigationBarPosition.STATUS -> NavigationBarPosition.TOP
                NavigationBarPosition.TOP -> NavigationBarPosition.HIDDEN
                NavigationBarPosition.HIDDEN -> NavigationBarPosition.STATUS
            },
        )

    fun autoHideUnpinned(
        state: ToolWindowLayoutState,
        focusedZone: ToolWindowZone?,
    ): ToolWindowLayoutState {
        var result = state
        state.zones.forEach { (zone, layout) ->
            if (zone != focusedZone && layout.open != null && !layout.pinned) {
                result = result.withZone(zone, layout.copy(open = null, maximized = false))
            }
        }
        return result
    }

    fun defaultZoneFor(id: ToolWindowId): ToolWindowZone =
        when (id) {
            ToolWindowId.PROJECT -> ToolWindowZone.LEFT_TOP
            ToolWindowId.STRUCTURE -> ToolWindowZone.LEFT_BOTTOM
            ToolWindowId.DATAPACK -> ToolWindowZone.RIGHT_TOP
            ToolWindowId.PROBLEMS -> ToolWindowZone.BOTTOM_LEFT
            ToolWindowId.RUN, ToolWindowId.CONSOLE -> ToolWindowZone.BOTTOM_LEFT
            ToolWindowId.SEARCH_RESULTS -> ToolWindowZone.RIGHT_BOTTOM
        }

}
