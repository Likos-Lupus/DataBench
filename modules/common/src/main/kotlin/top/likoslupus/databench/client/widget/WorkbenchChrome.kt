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
import top.likoslupus.databench.client.theme.Surface
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.state.ProblemsCommand
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.*

data class BreadcrumbSegment(
    val label: String,
    val path: WorkspacePath? = null,
    val isFile: Boolean = false,
    val target: EditorBreadcrumb? = null,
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
    private val onConsole: (ConsoleControl) -> Unit = {},
    internal val consoleActive: (ConsoleControl) -> Boolean = { false },
    private val onProblems: (ProblemsCommand) -> Unit = {},
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.workbench"),
) {

    internal var emptyHits = emptyList<Hit>()
    internal var statusStart = 0
    internal var toolbarHits = emptyList<Hit>()
    internal var breadcrumbHits = emptyList<Hit>()
    internal var stripeHits = emptyList<Hit>()
    internal var headerHits = emptyList<Hit>()
    internal var statusHits = emptyList<Hit>()
    private var dragging: Divider? = null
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
        emptyHits = emptyList()
        breadcrumbHits = emptyList()
        stripeHits = emptyList()
        headerHits = emptyList()
        statusHits = emptyList()

        extractor.fill(
            x,
            y,
            x + width,
            y + height,
            ColorTokens.BACKGROUND,
        )
        if (current.tabs.isEmpty())
            drawEmptyEditor(extractor, current, rects.editor, mouseX, mouseY)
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
        val dividers = zoneSplitters(rects)
        val active = dragging ?: dividers.firstOrNull { it.hit(mouseX, mouseY) }
        for (divider in dividers) {
            val splitter = divider.bounds
            val hovered = active != null &&
                    divider.kind == active.kind &&
                    divider.zone.anchor == active.zone.anchor
            if (hovered) {
                extractor.requestCursor(
                    if (divider.kind.xAxis) CursorTypes.RESIZE_EW else CursorTypes.RESIZE_NS
                )
            }
            extractor.fill(
                splitter.x,
                splitter.y,
                splitter.right,
                splitter.bottom,
                if (hovered) ColorTokens.ACCENT else ColorTokens.PANEL,
            )
        }
    }

    private enum class Kind(val xAxis: Boolean) {

        COLUMN(true),
        BOTTOM_HEIGHT(false),
        SIDE_STACK(false),
        BOTTOM_COLUMNS(true),

    }

    private data class Divider(
        val zone: ToolWindowZone,
        val kind: Kind,
        val bounds: WorkbenchRect,
        val size: Int,
        val span: Int,
        val direction: Double = 1.0,
    ) {

        fun hit(x: Int, y: Int): Boolean =
            if (kind.xAxis) x in bounds.x - 2..<bounds.right + 2 && y in bounds.y..<bounds.bottom
            else y in bounds.y - 2..<bounds.bottom + 2 && x in bounds.x..<bounds.right

        fun start(x: Int, y: Int) =
            ResizeDrag(
                size.toDouble() / span.coerceAtLeast(1),
                if (kind.xAxis) x else y,
                span,
                direction,
            )

    }

    private fun zoneSplitters(rects: WorkbenchRects): List<Divider> =
        buildList {
            val gap = metrics().splitterSize
            val dockWidth = rects.rightStripe.x - rects.leftStripe.right
            val left = rects.zone(ToolWindowZone.BOTTOM_LEFT)?.rect
            val right = rects.zone(ToolWindowZone.BOTTOM_RIGHT)?.rect
            val bottom = left ?: right
            if (bottom != null) {
                val zone =
                    if (left == null) ToolWindowZone.BOTTOM_RIGHT else ToolWindowZone.BOTTOM_LEFT
                val bounds = WorkbenchRect(rects.leftStripe.right, bottom.y - gap, dockWidth, gap)
                add(
                    Divider(
                        zone,
                        Kind.BOTTOM_HEIGHT,
                        bounds,
                        bottom.height,
                        rects.leftStripe.height,
                        -1.0,
                    )
                )
            }
            if (left != null && right != null) {
                val bounds = WorkbenchRect(left.right, left.y, gap, left.height)
                add(
                    Divider(
                        ToolWindowZone.BOTTOM_LEFT,
                        Kind.BOTTOM_COLUMNS,
                        bounds,
                        left.width,
                        dockWidth - gap,
                    )
                )
            }
            for (anchor in listOf(ToolWindowAnchor.LEFT, ToolWindowAnchor.RIGHT)) {
                val upper = ToolWindowZone.of(anchor, true)
                val lower = ToolWindowZone.of(anchor, false)
                val first = rects.zone(upper)?.rect
                val second = rects.zone(lower)?.rect
                val column = first ?: second ?: continue
                val zone = if (first == null) lower else upper
                val onLeft = anchor == ToolWindowAnchor.LEFT
                val bounds = WorkbenchRect(
                    if (onLeft) column.right else column.x - gap,
                    rects.editor.y,
                    gap,
                    rects.editor.height,
                )
                add(
                    Divider(
                        zone,
                        Kind.COLUMN,
                        bounds,
                        column.width,
                        dockWidth,
                        if (onLeft) 1.0 else -1.0,
                    )
                )
                if (first != null && second != null) {
                    val split = WorkbenchRect(first.x, first.bottom, first.width, gap)
                    add(
                        Divider(
                            upper,
                            Kind.SIDE_STACK,
                            split,
                            first.height,
                            first.height + second.height,
                        )
                    )
                }
            }
        }

    internal fun drawHover(
        extractor: GuiGraphicsExtractor,
        hit: Hit,
        mouseX: Int,
        mouseY: Int,
    ) {
        if (hit.contains(mouseX, mouseY)) {
            Surface.fill(extractor, hit.x, hit.y, hit.w, hit.h, ColorTokens.HOVER)
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        val mx = event.x().toInt()
        val my = event.y().toInt()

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

        headerHits.firstOrNull { it.contains(mx, my) }?.let { hit ->
            when {
                hit.console != null -> onConsole(hit.console)
                hit.problem != null -> onProblems(hit.problem)
                hit.hideZone != null -> onHideZone(hit.hideZone)
                hit.pinZone != null -> onTogglePin(hit.pinZone)
                hit.action != null -> onAction(hit.action)
                hit.toolWindow != null && doubleClick -> onToggleMaximized(hit.toolWindow)
            }
            return true
        }

        stripeHits.firstOrNull { it.contains(mx, my) }?.toolWindow?.let { id ->
            onToolWindow(id)
            return true
        }

        emptyHits.firstOrNull { it.contains(mx, my) }?.action?.let {
            onAction(it)
            return true
        }
        toolbarHits.firstOrNull { it.contains(mx, my) }?.let { hit ->
            if (hit.action == MENU_ACTION) onMainMenu(hit.x, hit.y + hit.h) else hit.action?.let(
                onAction
            )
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

    fun beginResize(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false
        val mx = event.x().toInt()
        val my = event.y().toInt()
        val divider = zoneSplitters(rects()).firstOrNull { it.hit(mx, my) } ?: return false
        if (doubleClick) {
            when (divider.kind) {
                Kind.SIDE_STACK -> onSetSideSplitFraction(DEFAULT_SIDE_SPLIT)
                Kind.BOTTOM_COLUMNS -> onSetSplitFraction(divider.zone, 0.5)
                else -> onSetFraction(divider.zone, DEFAULT_FRACTION.getValue(divider.zone))
            }
        } else {
            dragging = divider
            drag = divider.start(mx, my)
        }
        return true
    }

    override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean {
        val divider = dragging ?: return false
        val dragState = drag ?: return false
        val position = if (divider.kind.xAxis) event.x().toInt() else event.y().toInt()
        val next = dragState.fractionAt(position)
        when (divider.kind) {
            Kind.SIDE_STACK -> onSetSideSplitFraction(next.coerceIn(0.15, 0.85))
            Kind.BOTTOM_COLUMNS -> onSetSplitFraction(
                divider.zone,
                next.coerceIn(
                    ZoneLayout.MIN_SPLIT_FRACTION,
                    ZoneLayout.MAX_SPLIT_FRACTION,
                ),
            )

            else ->
                onSetFraction(
                    divider.zone,
                    next.coerceIn(ZoneLayout.MIN_FRACTION, ZoneLayout.MAX_FRACTION)
                )
        }
        return true
    }

    override fun mouseReleased(event: MouseButtonEvent): Boolean {
        if (dragging == null) return false
        dragging = null
        drag = null
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

    internal fun metrics(): WorkbenchMetrics =
        WorkbenchMetrics(
            toolbarHeight = if (height < 300) 32 else SizeTokens.TOOLBAR,
            statusHeight = SizeTokens.STATUS_BAR,
            iconStripeWidth = if (width < 480) 30 else SizeTokens.TOOL_WINDOW_STRIPE,
            labelsStripeWidth = SizeTokens.TOOL_WINDOW_STRIPE_WITH_LABELS,
            iconItemHeight = if (height < 300) 28 else SizeTokens.TOOL_WINDOW_STRIPE_ITEM,
            labelsItemHeight = SizeTokens.TOOL_WINDOW_STRIPE_ITEM_WITH_LABELS,
            splitterSize = SizeTokens.SPLITTER,
            toolWindowHeaderHeight = SizeTokens.TOOL_WINDOW_HEADER,
            breadcrumbHeight = 20,
            minEditorWidth = 180,
            minEditorHeight = 80,
            minSideWidth = 120,
            minBottomHeight = 76,
            narrowWidth = 360,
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
        val problem: ProblemsCommand? = null,
        val console: ConsoleControl? = null,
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
