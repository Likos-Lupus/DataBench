package top.likoslupus.databench.client.widget

import com.mojang.blaze3d.platform.cursor.CursorTypes
import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.*

data class BreadcrumbSegment(
    val label: String,
    val path: WorkspacePath? = null,
    val isFile: Boolean = false,
)

class WorkbenchChrome(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val state: () -> WorkbenchUiState,
    internal val breadcrumbs: () -> List<BreadcrumbSegment>,
    internal val font: Font,
    internal val uiScale: () -> Float,
    private val onAction: (ActionId) -> Unit,
    private val onToolWindow: (ToolWindowId) -> Unit,
    private val onHideZone: (ToolWindowZone) -> Unit,
    private val onToggleMaximized: (ToolWindowId) -> Unit,
    private val onTogglePin: (ToolWindowZone) -> Unit,
    private val onSetFraction: (ToolWindowZone, Double) -> Unit,
    private val onSetSplitFraction: (ToolWindowZone, Double) -> Unit,
    private val onSetSideSplitFraction: (Double) -> Unit,
    private val onStripeMenu: (ToolWindowId, Int, Int) -> Unit,
    private val onBreadcrumb: (BreadcrumbSegment) -> Unit,
    private val onMainMenu: (Int, Int) -> Unit,
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.workbench"),
) {

    internal var toolbarHits = emptyList<Hit>()
    internal var breadcrumbHits = emptyList<Hit>()
    internal var stripeHits = emptyList<Hit>()
    internal var headerHits = emptyList<Hit>()
    internal var statusHits = emptyList<Hit>()
    private var dragging: ToolWindowZone? = null
    private var draggingWidth = false
    private var draggingSideSplit = false
    private var dragAxisX = true
    private var drag: ResizeDrag? = null

    fun rects(): WorkbenchRects =
        WorkbenchLayout.calculate(
            width = this.width,
            height = this.height,
            state = state().layout,
            metrics = metrics(),
        )

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val current = state()
        val rects = rects()
        toolbarHits = emptyList()
        breadcrumbHits = emptyList()
        stripeHits = emptyList()
        headerHits = emptyList()
        statusHits = emptyList()

        extractor.fill(
            x, y,
            x + width, y + height,
            ColorTokens.BACKGROUND
        )
        drawToolbar(extractor, current, rects, mouseX, mouseY)
        drawStripes(extractor, current, rects, mouseX, mouseY)
        drawZones(extractor, current, rects, mouseX, mouseY)
        drawStatus(extractor, current, rects, mouseX, mouseY)
        drawBreadcrumbs(extractor, current, rects, mouseX, mouseY)
        drawSplitters(extractor, rects, mouseX, mouseY)
    }

    private fun drawSplitters(
        extractor: GuiGraphicsExtractor,
        rects: WorkbenchRects,
        mouseX: Int,
        mouseY: Int,
    ) {
        zoneSplitters(rects).forEach { (zone, splitter) ->
            val hovered = splitter.inflated(3).contains(mouseX, mouseY) || dragging == zone
            if (hovered) {
                extractor.requestCursor(
                    if (splitter.width <= splitter.height) CursorTypes.RESIZE_EW
                    else CursorTypes.RESIZE_NS,
                )
            }
            extractor.fill(
                splitter.x,
                splitter.y,
                splitter.right,
                splitter.bottom,
                if (hovered) ColorTokens.ACCENT else ColorTokens.BORDER,
            )
        }
    }

    private fun zoneSplitters(rects: WorkbenchRects): List<Pair<ToolWindowZone, WorkbenchRect>> =
        buildList {
            val leftTop = rects.zone(ToolWindowZone.LEFT_TOP)
            val leftBottom = rects.zone(ToolWindowZone.LEFT_BOTTOM)
            if (leftTop != null && leftBottom != null) {
                val y = (leftBottom.rect.y - metrics().splitterSize)
                if (y > leftTop.rect.y) {
                    add(
                        ToolWindowZone.LEFT_TOP to WorkbenchRect(
                            leftTop.rect.x,
                            y,
                            leftTop.rect.width,
                            metrics().splitterSize,
                        )
                    )
                }
            }
            val rightTop = rects.zone(ToolWindowZone.RIGHT_TOP)
            val rightBottom = rects.zone(ToolWindowZone.RIGHT_BOTTOM)
            if (rightTop != null && rightBottom != null) {
                val y = (rightBottom.rect.y - metrics().splitterSize)
                if (y > rightTop.rect.y) {
                    add(
                        ToolWindowZone.RIGHT_TOP to WorkbenchRect(
                            rightTop.rect.x,
                            y,
                            rightTop.rect.width,
                            metrics().splitterSize,
                        )
                    )
                }
            }
            listOf(ToolWindowZone.LEFT_TOP, ToolWindowZone.RIGHT_TOP).forEach { zone ->
                val panel = rects.zone(zone)
                    ?: return@forEach

                val splitter = if (zone == ToolWindowZone.LEFT_TOP) {
                    panel.rect.right
                } else {
                    panel.rect.x - metrics().splitterSize
                }
                add(
                    zone to WorkbenchRect(
                        splitter,
                        panel.rect.y,
                        metrics().splitterSize,
                        panel.rect.height,
                    )
                )
            }
            listOf(ToolWindowZone.LEFT_BOTTOM, ToolWindowZone.RIGHT_BOTTOM).forEach { zone ->
                val panel = rects.zone(zone)
                    ?: return@forEach

                val splitter = if (zone == ToolWindowZone.LEFT_BOTTOM) {
                    panel.rect.right
                } else {
                    panel.rect.x - metrics().splitterSize
                }
                add(
                    zone to WorkbenchRect(
                        splitter,
                        panel.rect.y,
                        metrics().splitterSize,
                        panel.rect.height,
                    )
                )
            }
            val bottomLeft = rects.zone(ToolWindowZone.BOTTOM_LEFT)
            val bottomRight = rects.zone(ToolWindowZone.BOTTOM_RIGHT)
            if (bottomLeft != null && bottomRight != null) {
                add(
                    ToolWindowZone.BOTTOM_LEFT to WorkbenchRect(
                        bottomRight.rect.x - metrics().splitterSize,
                        bottomRight.rect.y,
                        metrics().splitterSize,
                        bottomRight.rect.height,
                    )
                )
            }
            val bottomPanels = listOfNotNull(bottomLeft, bottomRight)
            if (bottomPanels.isNotEmpty()) {
                val target = if (bottomLeft != null) {
                    ToolWindowZone.BOTTOM_LEFT
                } else {
                    ToolWindowZone.BOTTOM_RIGHT
                }
                val left = bottomPanels.minOf { it.rect.x }
                val right = bottomPanels.maxOf { it.rect.right }
                val top = bottomPanels.minOf { it.rect.y } - metrics().splitterSize
                add(
                    target to WorkbenchRect(
                        left,
                        top,
                        right - left,
                        metrics().splitterSize,
                    )
                )
            }
        }

    internal fun drawHover(
        extractor: GuiGraphicsExtractor,
        hit: Hit,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hit.contains(mouseX, mouseY)) {
            extractor.fill(
                hit.x, hit.y,
                hit.x + hit.w, hit.y + hit.h,
                ColorTokens.HOVER
            )
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()
        val rects = rects()

        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            stripeHits.firstOrNull { it.contains(mx, my) }?.toolWindow?.let {
                onStripeMenu(it, mx, my)
                return true
            }
            return false
        }

        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false
        }

        zoneSplitters(rects).forEach { (zone, splitter) ->
            if (splitter.inflated(3).contains(mx, my)) {
                val widthDrag = splitter.width <= splitter.height
                val sideHorizontal = !widthDrag &&
                        (zone == ToolWindowZone.LEFT_TOP || zone == ToolWindowZone.RIGHT_TOP)
                if (doubleClick) {
                    when {
                        sideHorizontal -> onSetSideSplitFraction(DEFAULT_SIDE_SPLIT)
                        widthDrag && zone.isBottom -> onSetSplitFraction(zone, 0.5)
                        else -> onSetFraction(zone, DEFAULT_FRACTION[zone] ?: 0.26)
                    }
                } else {
                    val target = when {
                        widthDrag && zone == ToolWindowZone.LEFT_BOTTOM -> ToolWindowZone.LEFT_TOP
                        widthDrag && zone == ToolWindowZone.RIGHT_BOTTOM -> ToolWindowZone.RIGHT_TOP
                        else -> zone
                    }
                    val startFraction = if (sideHorizontal) {
                        state().layout.sideSplitFraction
                    } else {
                        state().layout.zone(target).let {
                            if (widthDrag && target.isBottom) it.splitFraction else it.fraction
                        }
                    }
                    val direction = when {
                        sideHorizontal -> 1.0
                        widthDrag && (target == ToolWindowZone.LEFT_TOP || target == ToolWindowZone.LEFT_BOTTOM) -> 1.0
                        widthDrag -> -1.0
                        else -> -1.0
                    }
                    val span = when {
                        sideHorizontal -> {
                            val left = (rects.zone(ToolWindowZone.LEFT_TOP)?.rect?.height ?: 0) +
                                    (rects.zone(ToolWindowZone.LEFT_BOTTOM)?.rect?.height ?: 0)
                            val right = (rects.zone(ToolWindowZone.RIGHT_TOP)?.rect?.height ?: 0) +
                                    (rects.zone(ToolWindowZone.RIGHT_BOTTOM)?.rect?.height ?: 0)
                            maxOf(left, right)
                        }

                        widthDrag && target.isBottom ->
                            rects.rightStripe.x - rects.leftStripe.right

                        widthDrag -> width - rects.leftStripe.width - rects.rightStripe.width

                        else -> rects.leftStripe.height
                    }
                    dragging = target
                    draggingWidth = widthDrag
                    draggingSideSplit = sideHorizontal
                    dragAxisX = widthDrag
                    drag = ResizeDrag(
                        startFraction = startFraction,
                        startPosition = if (widthDrag) mx else my,
                        span = span.coerceAtLeast(1),
                        direction = direction,
                    )
                }
                return true
            }
        }

        headerHits.firstOrNull { it.contains(mx, my) }?.let { hit ->
            when {
                hit.hideZone != null -> onHideZone(hit.hideZone)
                hit.pinZone != null -> onTogglePin(hit.pinZone)
                hit.toolWindow != null -> if (doubleClick) {
                    onToggleMaximized(hit.toolWindow)
                } else {
                    onToolWindow(hit.toolWindow)
                }
            }
            return true
        }

        stripeHits.firstOrNull { it.contains(mx, my) }?.toolWindow?.let { id ->
            onToolWindow(id)
            return true
        }

        toolbarHits.firstOrNull { it.contains(mx, my) }?.let { hit ->
            if (hit.action == MENU_ACTION) onMainMenu(mx, my) else hit.action?.let(onAction)
            return true
        }
        breadcrumbHits.firstOrNull { it.contains(mx, my) }?.segment?.let {
            onBreadcrumb(it)
            return true
        }
        statusHits.firstOrNull { it.contains(mx, my) }?.action?.let {
            onAction(it)
            return true
        }
        return false
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        val zone = dragging ?: return false
        val dragState = drag ?: return false
        val position = if (dragAxisX) event.x().toInt() else event.y().toInt()
        val next = dragState.fractionAt(position)
        if (draggingSideSplit) {
            onSetSideSplitFraction(next.coerceIn(0.15, 0.85))
        } else if (draggingWidth && zone.isBottom) {
            onSetSplitFraction(zone, next.coerceIn(0.20, 0.80))
        } else {
            onSetFraction(zone, next.coerceIn(0.12, 0.5))
        }
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging == null) return false
        dragging = null
        draggingSideSplit = false
        drag = null
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

    private fun WorkbenchRect.inflated(delta: Int): WorkbenchRect =
        WorkbenchRect(
            x - delta,
            y - delta,
            width + delta * 2,
            height + delta * 2,
        )

    internal fun metrics(): WorkbenchMetrics =
        WorkbenchMetrics(
            toolbarHeight = SizeTokens.TOOLBAR,
            statusHeight = SizeTokens.STATUS_BAR,
            iconStripeWidth = SizeTokens.TOOL_WINDOW_STRIPE,
            labelsStripeWidth = SizeTokens.TOOL_WINDOW_STRIPE_WITH_LABELS,
            iconItemHeight = SizeTokens.TOOL_WINDOW_STRIPE_ITEM,
            labelsItemHeight = SizeTokens.TOOL_WINDOW_STRIPE_ITEM_WITH_LABELS,
            splitterSize = SizeTokens.SPLITTER,
            toolWindowHeaderHeight = SizeTokens.TOOL_WINDOW_HEADER,
            breadcrumbHeight = 20,
            minEditorWidth = 180,
            minEditorHeight = 110,
            minSideWidth = 120,
            minBottomHeight = 70,
        )

    internal data class Hit(
        val x: Int,
        val y: Int,
        val w: Int,
        val h: Int,
        val action: ActionId?,
        val segment: BreadcrumbSegment? = null,
        val toolWindow: ToolWindowId? = null,
        val hideZone: ToolWindowZone? = null,
        val pinZone: ToolWindowZone? = null,
    ) {

        fun contains(mouseX: Int, mouseY: Int): Boolean =
            mouseX in x..<x + w && mouseY in y..<y + h

    }

    internal companion object {

        internal val MENU_ACTION = ActionId("databench.internal.menu")
        const val DEFAULT_SIDE_SPLIT = 0.55

        val DEFAULT_FRACTION = mapOf(
            ToolWindowZone.LEFT_TOP to 0.30,
            ToolWindowZone.LEFT_BOTTOM to 0.24,
            ToolWindowZone.RIGHT_TOP to 0.24,
            ToolWindowZone.RIGHT_BOTTOM to 0.24,
            ToolWindowZone.BOTTOM_LEFT to 0.28,
            ToolWindowZone.BOTTOM_RIGHT to 0.28,
        )

    }

}
