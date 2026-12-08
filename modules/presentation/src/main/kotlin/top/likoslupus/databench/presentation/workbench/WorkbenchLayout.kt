package top.likoslupus.databench.presentation.workbench

data class WorkbenchRect(
    val x: Int,
    val y: Int,
    val width: Int,
    val height: Int,
) {

    val right: Int
        get() = x + width

    val bottom: Int
        get() = y + height

    val isEmpty: Boolean
        get() = width <= 0 || height <= 0

    fun contains(mouseX: Int, mouseY: Int): Boolean =
        mouseX in x..<right && mouseY in y..<bottom

}

data class WorkbenchMetrics(
    val toolbarHeight: Int = 26,
    val statusHeight: Int = 20,
    val iconStripeWidth: Int = 30,
    val labelsStripeWidth: Int = 48,
    val iconItemHeight: Int = 30,
    val labelsItemHeight: Int = 44,
    val splitterSize: Int = 4,
    val toolWindowHeaderHeight: Int = 26,
    val breadcrumbHeight: Int = 20,
    val minEditorWidth: Int = 180,
    val minEditorHeight: Int = 80,
    val minSideWidth: Int = 120,
    val minBottomHeight: Int = 70,
    val narrowWidth: Int = 320,
    val shortHeight: Int = 200,
)

data class ZoneRects(
    val rect: WorkbenchRect,
    val header: WorkbenchRect,
    val content: WorkbenchRect,
    val splitter: WorkbenchRect?,
)

data class WorkbenchRects(
    val toolbar: WorkbenchRect,
    val breadcrumbs: WorkbenchRect?,
    val leftStripe: WorkbenchRect,
    val rightStripe: WorkbenchRect,
    val zones: Map<ToolWindowZone, ZoneRects>,
    val editor: WorkbenchRect,
    val status: WorkbenchRect,
) {

    fun zone(zone: ToolWindowZone): ZoneRects? =
        zones[zone]

}

object WorkbenchLayout {

    fun calculate(
        width: Int,
        height: Int,
        state: ToolWindowLayoutState,
        metrics: WorkbenchMetrics = WorkbenchMetrics(),
    ): WorkbenchRects {
        val safeWidth = width.coerceAtLeast(1)
        val safeHeight = height.coerceAtLeast(1)

        val toolbar = WorkbenchRect(0, 0, safeWidth, metrics.toolbarHeight)
        val status = WorkbenchRect(
            0,
            (safeHeight - metrics.statusHeight).coerceAtLeast(metrics.toolbarHeight),
            safeWidth,
            metrics.statusHeight,
        )
        val breadcrumbs = if (state.navigationBar == NavigationBarPosition.TOP) {
            WorkbenchRect(0, toolbar.bottom, safeWidth, metrics.breadcrumbHeight)
        } else {
            null
        }
        val contentTop = breadcrumbs?.bottom ?: toolbar.bottom
        val contentBottom = status.y.coerceAtLeast(contentTop)
        val contentHeight = (contentBottom - contentTop).coerceAtLeast(1)

        val leftStripeWidth = stripeWidth(state, ToolWindowAnchor.LEFT, metrics, safeWidth)
        val rightStripeWidth = stripeWidth(state, ToolWindowAnchor.RIGHT, metrics, safeWidth)
        val leftStripe = WorkbenchRect(0, contentTop, leftStripeWidth, contentHeight)
        val rightStripe = WorkbenchRect(
            (safeWidth - rightStripeWidth).coerceAtLeast(0),
            contentTop,
            rightStripeWidth,
            contentHeight,
        )

        val narrow = safeWidth < metrics.narrowWidth
        val short = safeHeight < metrics.shortHeight

        fun open(zone: ToolWindowZone): ZoneLayout? =
            state.zone(zone).takeIf {
                !narrow && !state.hiddenAll && it.open != null && it.windows.isNotEmpty() &&
                        (zone.isSide || !short)
            }

        val leftTop = open(ToolWindowZone.LEFT_TOP)
        val leftBottom = open(ToolWindowZone.LEFT_BOTTOM)
        val rightTop = open(ToolWindowZone.RIGHT_TOP)
        val rightBottom = open(ToolWindowZone.RIGHT_BOTTOM)
        val bottomLeft = open(ToolWindowZone.BOTTOM_LEFT)
        val bottomRight = open(ToolWindowZone.BOTTOM_RIGHT)

        val leftColumnWidth = (leftTop ?: leftBottom)
            ?.let { resolveWidth(it, safeWidth, metrics) } ?: 0
        val rightColumnWidth = (rightTop ?: rightBottom)
            ?.let { resolveWidth(it, safeWidth, metrics) } ?: 0

        val sideBudget = (safeWidth - leftStripeWidth - rightStripeWidth -
                metrics.minEditorWidth - metrics.splitterSize * 2).coerceAtLeast(0)
        val bothSidesOpen = leftColumnWidth > 0 && rightColumnWidth > 0
        val maxLeftWidth = if (bothSidesOpen) sideBudget / 2 else sideBudget
        val maxRightWidth = if (bothSidesOpen) sideBudget / 2 else sideBudget
        val fittedLeftWidth = leftColumnWidth.coerceAtMost(maxLeftWidth)
        val fittedRightWidth = rightColumnWidth.coerceAtMost(maxRightWidth)

        val bottomLeftWidth = bottomLeft?.let { resolveBottomWidth(it, safeWidth, metrics) } ?: 0
        val bottomRightWidth = bottomRight?.let { resolveBottomWidth(it, safeWidth, metrics) } ?: 0
        val bottomHeight = maxOf(
            bottomLeft?.let { resolveBottomHeight(it, contentHeight, metrics) } ?: 0,
            bottomRight?.let { resolveBottomHeight(it, contentHeight, metrics) } ?: 0,
        )

        val zones = LinkedHashMap<ToolWindowZone, ZoneRects>()
        val bottomVisible = bottomHeight > 0
        val sideBottom = if (bottomVisible) {
            (contentBottom - bottomHeight - metrics.splitterSize).coerceAtLeast(contentTop)
        } else {
            contentBottom
        }
        val sideHeight = (sideBottom - contentTop).coerceAtLeast(1)

        val leftX = leftStripeWidth
        val sideFraction = state.sideSplitFraction
        val leftStack = listOfNotNull(
            leftTop?.let { ToolWindowZone.LEFT_TOP to it.copy(fraction = sideFraction) },
            leftBottom?.let { ToolWindowZone.LEFT_BOTTOM to it.copy(fraction = sideFraction) },
        )
        assignVertical(
            zones,
            leftStack,
            leftX,
            contentTop,
            fittedLeftWidth,
            sideHeight,
            metrics,
        )

        val rightX = (safeWidth - rightStripeWidth - fittedRightWidth).coerceAtLeast(leftX)
        val rightStack = listOfNotNull(
            rightTop?.let { ToolWindowZone.RIGHT_TOP to it.copy(fraction = sideFraction) },
            rightBottom?.let { ToolWindowZone.RIGHT_BOTTOM to it.copy(fraction = sideFraction) },
        )
        assignVertical(
            zones,
            rightStack,
            rightX,
            contentTop,
            fittedRightWidth,
            sideHeight,
            metrics,
        )

        val centerLeft = leftX + if (fittedLeftWidth > 0) fittedLeftWidth + metrics.splitterSize else 0
        val centerRight = safeWidth - rightStripeWidth -
                if (fittedRightWidth > 0) fittedRightWidth + metrics.splitterSize else 0
        val centerWidth = (centerRight - centerLeft).coerceAtLeast(1)

        val dockLeft = leftStripe.right
        val dockRight = rightStripe.x.coerceAtLeast(dockLeft)
        val dockWidth = (dockRight - dockLeft).coerceAtLeast(1)
        val bottomY = if (bottomVisible) {
            (contentBottom - bottomHeight).coerceAtLeast(contentTop)
        } else {
            contentBottom
        }

        if (bottomVisible && bottomLeft != null && bottomRight != null) {
            val leftWidth = (dockWidth * bottomLeft.splitFraction)
                    .toInt()
                    .coerceIn(1, dockWidth - 1)
            zones[ToolWindowZone.BOTTOM_LEFT] = zoneRects(
                WorkbenchRect(dockLeft, bottomY, leftWidth, bottomHeight),
                metrics,
                splitterAtRight = true,
            )
            zones[ToolWindowZone.BOTTOM_RIGHT] = zoneRects(
                WorkbenchRect(dockLeft + leftWidth, bottomY, dockWidth - leftWidth, bottomHeight),
                metrics,
                splitterAtRight = false,
            )
        } else if (bottomVisible && bottomLeft != null) {
            zones[ToolWindowZone.BOTTOM_LEFT] = zoneRects(
                WorkbenchRect(dockLeft, bottomY, dockWidth, bottomHeight),
                metrics,
                splitterAtRight = false,
            )
        } else if (bottomVisible && bottomRight != null) {
            zones[ToolWindowZone.BOTTOM_RIGHT] = zoneRects(
                WorkbenchRect(dockLeft, bottomY, dockWidth, bottomHeight),
                metrics,
                splitterAtRight = false,
            )
        }

        val editorBottom = if (bottomVisible) {
            (bottomY - metrics.splitterSize).coerceAtLeast(contentTop)
        } else {
            contentBottom
        }

        val editor = WorkbenchRect(
            centerLeft,
            contentTop,
            centerWidth,
            (editorBottom - contentTop).coerceAtLeast(1),
        )

        return WorkbenchRects(
            toolbar = toolbar,
            breadcrumbs = breadcrumbs,
            leftStripe = leftStripe,
            rightStripe = rightStripe,
            zones = zones,
            editor = editor,
            status = status,
        )
    }

    fun stripeWidth(
        state: ToolWindowLayoutState,
        anchor: ToolWindowAnchor,
        metrics: WorkbenchMetrics,
        totalWidth: Int = Int.MAX_VALUE,
    ): Int =
        if (showLabels(state, totalWidth)) {
            state.stripeWidth(anchor, labels = true)
        } else {
            metrics.iconStripeWidth
        }

    fun itemHeight(
        state: ToolWindowLayoutState,
        metrics: WorkbenchMetrics,
        totalWidth: Int = Int.MAX_VALUE,
    ): Int =
        if (showLabels(state, totalWidth)) metrics.labelsItemHeight else metrics.iconItemHeight

    fun showLabels(state: ToolWindowLayoutState, totalWidth: Int): Boolean =
        state.showStripeLabels && totalWidth >= 480

    private fun assignVertical(
        zones: MutableMap<ToolWindowZone, ZoneRects>,
        stack: List<Pair<ToolWindowZone, ZoneLayout>>,
        x: Int,
        top: Int,
        width: Int,
        height: Int,
        metrics: WorkbenchMetrics,
    ) {
        if (stack.isEmpty() || width <= 0) return
        if (stack.size == 1) {
            val (zone, _) = stack.single()
            zones[zone] = zoneRects(
                WorkbenchRect(x, top, width, height),
                metrics,
                splitterAtRight = false,
            )
            return
        }
        val (firstZone, first) = stack[0]
        val (secondZone, _) = stack[1]
        val available = (height - metrics.splitterSize).coerceAtLeast(2)
        val firstHeight = if (first.maximized) available else
            (available * first.fraction).toInt().coerceIn(
                metrics.minBottomHeight,
                (available - metrics.minBottomHeight).coerceAtLeast(metrics.minBottomHeight),
            )
        zones[firstZone] = zoneRects(
            WorkbenchRect(x, top, width, firstHeight),
            metrics,
            splitterAtRight = false,
        )
        zones[secondZone] = zoneRects(
            WorkbenchRect(
                x,
                top + firstHeight + metrics.splitterSize,
                width,
                (height - firstHeight - metrics.splitterSize).coerceAtLeast(1),
            ),
            metrics,
            splitterAtRight = false,
        )
    }

    private fun zoneRects(
        rect: WorkbenchRect,
        metrics: WorkbenchMetrics,
        splitterAtRight: Boolean,
    ): ZoneRects {
        val headerHeight = metrics.toolWindowHeaderHeight.coerceAtMost(rect.height)
        return ZoneRects(
            rect = rect,
            header = WorkbenchRect(rect.x, rect.y, rect.width, headerHeight),
            content = WorkbenchRect(
                rect.x,
                rect.y + headerHeight,
                rect.width,
                (rect.height - headerHeight).coerceAtLeast(1),
            ),
            splitter = if (splitterAtRight) {
                WorkbenchRect(rect.right, rect.y, metrics.splitterSize, rect.height)
            } else {
                null
            },
        )
    }

    private fun resolveWidth(layout: ZoneLayout, safeWidth: Int, metrics: WorkbenchMetrics): Int {
        val available = (safeWidth - metrics.iconStripeWidth * 2).coerceAtLeast(1)
        val target = if (layout.maximized) {
            available * ZoneLayout.MAXIMIZED_FRACTION
        } else {
            available * layout.fraction
        }
        val minimum = minOf(metrics.minSideWidth, available / 2)
        val maximum = (available * 0.6).coerceAtLeast(minimum.toDouble()).toInt()
        return target.toInt().coerceIn(minimum, maximum)
    }

    private fun resolveBottomWidth(
        layout: ZoneLayout,
        safeWidth: Int,
        metrics: WorkbenchMetrics
    ): Int {
        val available = (safeWidth - metrics.iconStripeWidth * 2).coerceAtLeast(2)
        return (available * layout.fraction).toInt().coerceIn(1, available - 1)
    }

    private fun resolveBottomHeight(
        layout: ZoneLayout,
        contentHeight: Int,
        metrics: WorkbenchMetrics
    ): Int {
        val target = if (layout.maximized) {
            contentHeight * ZoneLayout.MAXIMIZED_FRACTION
        } else {
            contentHeight * layout.fraction
        }
        return target.toInt().coerceIn(
            metrics.minBottomHeight,
            (contentHeight - metrics.minEditorHeight).coerceAtLeast(metrics.minBottomHeight),
        )
    }

}
