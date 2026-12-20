package top.likoslupus.databench.presentation.workbench

enum class ToolWindowZone(
    val anchor: ToolWindowAnchor,
) {

    LEFT_TOP(ToolWindowAnchor.LEFT),
    LEFT_BOTTOM(ToolWindowAnchor.LEFT),
    BOTTOM_LEFT(ToolWindowAnchor.BOTTOM),
    BOTTOM_RIGHT(ToolWindowAnchor.BOTTOM),
    RIGHT_TOP(ToolWindowAnchor.RIGHT),
    RIGHT_BOTTOM(ToolWindowAnchor.RIGHT);

    val isSide: Boolean
        get() = anchor == ToolWindowAnchor.LEFT || anchor == ToolWindowAnchor.RIGHT

    val isBottom: Boolean
        get() = anchor == ToolWindowAnchor.BOTTOM

    val isTopHalf: Boolean
        get() = this == LEFT_TOP || this == RIGHT_TOP

    val isLeftHalf: Boolean
        get() = this == BOTTOM_LEFT

    companion object {

        fun of(anchor: ToolWindowAnchor, top: Boolean): ToolWindowZone =
            when (anchor) {
                ToolWindowAnchor.LEFT -> if (top) LEFT_TOP else LEFT_BOTTOM
                ToolWindowAnchor.RIGHT -> if (top) RIGHT_TOP else RIGHT_BOTTOM
                ToolWindowAnchor.BOTTOM -> if (top) BOTTOM_LEFT else BOTTOM_RIGHT
            }

    }

}

data class ZoneLayout(
    val windows: List<ToolWindowId> = emptyList(),
    val open: ToolWindowId? = null,
    val pinned: Boolean = true,
    val maximized: Boolean = false,
    val fraction: Double = 0.26,
    val splitFraction: Double = 0.5,
) {

    val visible: Boolean
        get() = open != null

    val active: ToolWindowId?
        get() = open

    fun normalized(): ZoneLayout {
        val unique = windows.distinct()
        val resolvedOpen = open?.takeIf { it in unique }
        return copy(
            windows = unique,
            open = resolvedOpen,
            fraction = fraction.coerceIn(MIN_FRACTION, MAX_FRACTION),
            splitFraction = splitFraction.coerceIn(MIN_SPLIT_FRACTION, MAX_SPLIT_FRACTION),
        )
    }

    companion object {

        const val MIN_FRACTION = 0.10
        const val MAX_FRACTION = 0.60
        const val MAXIMIZED_FRACTION = 0.60
        const val MIN_SPLIT_FRACTION = 0.20
        const val MAX_SPLIT_FRACTION = 0.80

    }

}

data class ToolWindowLayoutState(
    val zones: Map<ToolWindowZone, ZoneLayout> = defaultZones(),
    val stripeWidths: Map<ToolWindowAnchor, Int> = emptyMap(),
    val showStripeLabels: Boolean = false,
    val navigationBar: NavigationBarPosition = NavigationBarPosition.STATUS,
    val hiddenAll: Boolean = false,
    val sideSplitFraction: Double = 0.55,
) {

    fun zoneOf(id: ToolWindowId): ToolWindowZone? =
        zones.entries.firstOrNull { (_, zone) -> id in zone.windows }?.key

    fun zone(zone: ToolWindowZone): ZoneLayout =
        zones[zone] ?: ZoneLayout()

    fun withZone(zone: ToolWindowZone, layout: ZoneLayout): ToolWindowLayoutState =
        copy(zones = zones + (zone to layout.normalized()))

    fun windowsFor(zone: ToolWindowZone): List<ToolWindowId> =
        zone(zone).windows

    fun isVisible(id: ToolWindowId): Boolean {
        val key = zoneOf(id) ?: return false
        return !hiddenAll && zone(key).open == id
    }

    internal fun withConsole(): ToolWindowLayoutState {
        if (isAssigned(ToolWindowId.CONSOLE)) return this
        val key = ToolWindowManager.defaultZoneFor(ToolWindowId.CONSOLE)
        return withZone(key, zone(key).copy(windows = windowsFor(key) + ToolWindowId.CONSOLE))
    }

    internal fun withoutConsole(): ToolWindowLayoutState {
        val key = zoneOf(ToolWindowId.CONSOLE) ?: return this
        return withZone(key, zone(key).copy(windows = windowsFor(key) - ToolWindowId.CONSOLE))
    }

    fun isAssigned(id: ToolWindowId): Boolean =
        zones.values.any { id in it.windows }

    fun stripeWidth(anchor: ToolWindowAnchor, labels: Boolean): Int =
        if (labels) {
            stripeWidths[anchor]?.coerceIn(MIN_LABELS_WIDTH, MAX_LABELS_WIDTH)
                ?: DEFAULT_LABELS_WIDTH
        } else {
            ICON_WIDTH
        }

    fun normalized(): ToolWindowLayoutState {
        val seen = HashSet<ToolWindowId>()
        val normalizedZones = LinkedHashMap<ToolWindowZone, ZoneLayout>()
        ToolWindowZone.entries.forEach { zone ->
            val layout = zone(zone).normalized().let { candidate ->
                candidate.copy(windows = candidate.windows.filter(seen::add))
            }
            normalizedZones[zone] = layout
            seen += layout.windows
        }
        return copy(
            zones = normalizedZones,
            stripeWidths = stripeWidths.mapValues { (_, width) ->
                width.coerceIn(MIN_LABELS_WIDTH, MAX_LABELS_WIDTH)
            },
            sideSplitFraction = sideSplitFraction.coerceIn(0.15, 0.85),
        )
    }

    companion object {

        const val ICON_WIDTH = 30
        const val DEFAULT_LABELS_WIDTH = 60
        const val MIN_LABELS_WIDTH = 44
        const val MAX_LABELS_WIDTH = 120

        fun defaultZones(): Map<ToolWindowZone, ZoneLayout> =
            mapOf(
                ToolWindowZone.LEFT_TOP to ZoneLayout(
                    windows = listOf(ToolWindowId.PROJECT),
                    open = ToolWindowId.PROJECT,
                    fraction = 0.30,
                ),
                ToolWindowZone.LEFT_BOTTOM to ZoneLayout(
                    windows = listOf(ToolWindowId.STRUCTURE),
                    open = null,
                    fraction = 0.24,
                ),
                ToolWindowZone.RIGHT_TOP to ZoneLayout(
                    windows = listOf(ToolWindowId.DATAPACK),
                    open = null,
                    fraction = 0.24,
                ),
                ToolWindowZone.RIGHT_BOTTOM to ZoneLayout(
                    windows = listOf(ToolWindowId.SEARCH_RESULTS),
                    open = null,
                    fraction = 0.24,
                ),
                ToolWindowZone.BOTTOM_LEFT to ZoneLayout(
                    windows = listOf(ToolWindowId.PROBLEMS, ToolWindowId.RUN, ToolWindowId.CONSOLE),
                    open = ToolWindowId.PROBLEMS,
                    fraction = 0.28,
                ),
                ToolWindowZone.BOTTOM_RIGHT to ZoneLayout(
                    open = null,
                    fraction = 0.28,
                ),
            )

    }

}
