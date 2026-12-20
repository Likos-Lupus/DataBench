package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.state.*

data class ToolWindowRow(
    val label: UiText,
    val detail: String? = null,
    val icon: ActionIcon? = null,
    val severity: MessageSeverity = MessageSeverity.INFO,
    val enabled: Boolean = true,
    val actionId: ActionId? = null,
    val id: Long? = null,
    val result: SearchResult? = null,
    val problemGroup: WorkspacePath? = null,
    val collapsed: Boolean = false,
    val suffix: UiText? = null,
)

class ToolWindowList(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private var rowsProvider: () -> List<ToolWindowRow>,
    private val emptyText: UiText,
    private val font: Font,
    private val onActivate: (ToolWindowRow) -> Unit,
    private val uiScale: () -> Float = { 1f },
    private val problemState: (() -> ProblemsUiState)? = null,
    private val onProblems: (ProblemsCommand) -> Unit = {},
    private val onProblemGroup: (WorkspacePath) -> Unit = {},
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.toolwindow.list"),
) {

    private var scroll = 0
    private var selected = -1
    private val rowHeight =
        if (problemState == null) SizeTokens.TREE_ROW else SizeTokens.ICON_NORMAL + SpacingTokens.S

    private val visibleCount get() = ((height - SpacingTokens.S) / rowHeight).coerceAtLeast(1)

    private val drag = ScrollDrag()
    private val wheel = WheelSteps()
    private val hint = HoverHint()
    private var lastProblems: ProblemsUiState? = null
    private var problemRows = emptyList<ToolWindowRow>()

    private fun rows(): List<ToolWindowRow> {
        val state = problemState?.invoke() ?: return rowsProvider()
        val prior = lastProblems
        if (state === prior) return problemRows
        val switched = prior == null || prior.tab != state.tab ||
                (state.tab == ProblemsTab.FILE && prior.filePath != state.filePath)
        if (switched) {
            scroll = 0
            selected = -1
        }
        if (switched || state.items !== prior.items || state.collapsed != prior.collapsed ||
            state.inspection != prior.inspection || state.analyzingFile != prior.analyzingFile
        ) {
            problemRows = rowsProvider()
        }
        if (prior?.selectedId != null && state.selectedId == null) selected = -1
        if (state.selectedId != null && (switched || prior.selectedId != state.selectedId)) {
            val index = problemRows.indexOfFirst { it.id == state.selectedId }
            if (index >= 0) reveal(index)
        }
        lastProblems = state
        selected = selected.coerceAtMost(problemRows.lastIndex)
        scroll = scroll.coerceIn(0, track(problemRows.size).maximum)
        return problemRows
    }

    private fun reveal(index: Int) {
        selected = index
        scroll = scroll.coerceIn((selected - visibleCount + 1).coerceAtLeast(0), selected)
    }

    private fun activate(row: ToolWindowRow) {
        if (row.problemGroup != null) onProblemGroup(row.problemGroup) else onActivate(row)
    }

    fun refreshProblems(): Boolean {
        if (problemState == null) return false
        onProblems(ProblemsCommand.REFRESH)
        return true
    }

    private fun track(size: Int) =
        ScrollTrack(x + width, y, height, visibleCount, size, scroll)

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val items = rows()
        scroll = scroll.coerceIn(0, (items.size - visibleCount).coerceAtLeast(0))
        selected = selected.coerceAtMost(items.lastIndex)
        val track = track(items.size)
        var tooltip: String? = null
        extractor.fill(x, y, x + width, y + height, ColorTokens.PANEL)
        extractor.enableScissor(x, y, x + width, y + height)
        if (items.isEmpty()) {
            val text = font.ellipsize(emptyText.toComponent().string, width - SpacingTokens.XXL)
            extractor.text(
                font,
                text,
                x + (width - font.width(text)) / 2,
                y + (height - font.lineHeight) / 2,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        for (index in scroll until minOf(scroll + visibleCount, items.size)) {
            val row = items[index]
            val top = y + SpacingTokens.XS + (index - scroll) * rowHeight
            val hovered = mouseX in x..<x + width &&
                    mouseY in top..<top + rowHeight &&
                    !track.contains(mouseX, mouseY)
            val background = when {
                index == selected ->
                    if (isFocused) ColorTokens.SELECTION else ColorTokens.INACTIVE_SELECTION

                hovered && row.enabled -> ColorTokens.HOVER
                else -> null
            }
            if (background != null) {
                Surface.fill(
                    extractor,
                    x + SpacingTokens.S,
                    top,
                    width - SpacingTokens.L,
                    rowHeight,
                    background,
                )
            }
            if (problemState != null) {
                val hintText =
                    drawProblemRow(extractor, font, row, x, top, width, rowHeight, hovered)
                if (hovered) tooltip = hintText
                continue
            }
            val icon = row.icon ?: when (row.severity) {
                MessageSeverity.ERROR -> ActionIcon.ERROR
                MessageSeverity.WARNING -> ActionIcon.WARNING
                MessageSeverity.INFO -> ActionIcon.INFO
            }
            IconRenderer.draw(
                extractor,
                icon,
                x + SpacingTokens.XL,
                top + (rowHeight - SizeTokens.ICON_NORMAL) / 2,
                tint = if (row.enabled) -1 else ColorTokens.DISABLED_ICON,
            )
            val textColor = when {
                !row.enabled -> ColorTokens.TEXT_DISABLED
                row.severity == MessageSeverity.ERROR -> ColorTokens.ERROR
                row.severity == MessageSeverity.WARNING -> ColorTokens.WARNING
                else -> ColorTokens.TEXT_PRIMARY
            }
            val textX = x + SpacingTokens.XL + SizeTokens.ICON_NORMAL + SpacingTokens.M
            val textY = top + (rowHeight - font.lineHeight) / 2
            val available = (x + width - SpacingTokens.XL - textX).coerceAtLeast(0)
            val label = row.label.toComponent().string
            val detail = row.detail.orEmpty()
            val reserved = if (detail.isBlank()) 0 else minOf(
                available / 3,
                font.width(detail) + SpacingTokens.L
            )
            val text = font.ellipsize(label, available - reserved)
            extractor.text(font, text, textX, textY, textColor, false)
            val detailX = textX + font.width(text) + SpacingTokens.L
            val subtitle = font.ellipsize(detail, available - (detailX - textX))
            if (subtitle.isNotEmpty()) {
                extractor.text(font, subtitle, detailX, textY, ColorTokens.TEXT_SECONDARY, false)
            }
            if (hovered && (text != label || subtitle != detail || !row.enabled)) {
                tooltip = if (detail.isBlank()) label else "$label  $detail"
            }
        }
        lastProblems?.takeIf { it.tab == ProblemsTab.PROJECT_ERRORS && it.inspection.running }
                ?.let {
                    val processed = it.inspection.processed
                    if (processed == 0) {
                        val segment = (width / 5).coerceAtLeast(1)
                        val phase = Math.floorMod(System.nanoTime() / 1_000_000L, 1600L)
                        val offset = kotlin.math.abs(800L - phase) * (width - segment) / 800
                        val start = x + offset.toInt()
                        extractor.fill(start, y, start + segment, y + 2, ColorTokens.ACCENT)
                    } else {
                        val fraction = processed.toDouble() / it.inspection.total.coerceAtLeast(1)
                        extractor.fill(
                            x,
                            y,
                            x + (width * fraction).toInt().coerceAtLeast(1),
                            y + 2,
                            ColorTokens.ACCENT,
                        )
                    }
                }
        track.draw(extractor, track.contains(mouseX, mouseY))
        extractor.disableScissor()
        hint.show(extractor, font, tooltip, mouseX, mouseY, uiScale())
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT || !isMouseOver(event.x(), event.y()))
            return false
        val items = rows()
        val mouseY = event.y().toInt()
        if (drag.start(track(items.size), event.x().toInt(), mouseY) { scroll = it }) return true
        val dy = mouseY - y - SpacingTokens.XS
        if (dy !in 0..<visibleCount * rowHeight) return true
        val index = scroll + dy / rowHeight
        val row = items.getOrNull(index) ?: return true
        if (row.enabled) {
            selected = index
            activate(row)
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val items = rows()
        if (problemState != null) {
            val key = event.key()
            if (key == GLFW.GLFW_KEY_F5) return refreshProblems()
            if (key == GLFW.GLFW_KEY_LEFT || key == GLFW.GLFW_KEY_RIGHT) {
                val right = key == GLFW.GLFW_KEY_RIGHT
                if (event.modifiers() and (GLFW.GLFW_MOD_CONTROL or GLFW.GLFW_MOD_SUPER) != 0) {
                    onProblems(if (right) ProblemsCommand.PROJECT_ERRORS else ProblemsCommand.FILE)
                    return true
                }
                val row = items.getOrNull(selected) ?: return false
                val group = row.problemGroup
                when {
                    group != null && row.enabled && row.collapsed == right -> onProblemGroup(group)
                    group != null && row.enabled && right && selected < items.lastIndex ->
                        reveal(selected + 1)

                    group == null && !right -> {
                        val index = (selected downTo 0).firstOrNull {
                            items[it].problemGroup != null
                        }
                        if (index != null) reveal(index)
                    }
                }
                return true
            }
        }
        if (items.isEmpty()) return false
        val next = when (event.key()) {
            GLFW.GLFW_KEY_HOME -> 0
            GLFW.GLFW_KEY_END -> items.lastIndex
            GLFW.GLFW_KEY_UP -> selected - 1
            GLFW.GLFW_KEY_DOWN -> selected + 1
            GLFW.GLFW_KEY_PAGE_UP -> selected - visibleCount
            GLFW.GLFW_KEY_PAGE_DOWN -> selected + visibleCount
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                items.getOrNull(selected)?.takeIf { it.enabled }?.let(::activate)
                return true
            }

            else -> return false
        }
        val index = next.coerceIn(items.indices)
        if (problemState != null && !items[index].enabled) {
            val candidate = (index..items.lastIndex).firstOrNull { items[it].enabled }
                ?: (index downTo 0).firstOrNull { items[it].enabled }
            if (candidate != null) reveal(candidate)
        } else reveal(index)
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double) =
        drag.move(track(rows().size), event.y().toInt()) { scroll = it }

    override fun mouseReleased(event: MouseButtonEvent) =
        drag.end()

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        scroll = (scroll - wheel.take(scrollY * 3)).coerceIn(0, track(rows().size).maximum)
        return true
    }

    fun setRowsProvider(provider: () -> List<ToolWindowRow>) {
        rowsProvider = provider
        lastProblems = null
        scroll = 0
        selected = -1
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        rows().getOrNull(selected)?.let {
            output.add(NarratedElementType.HINT, it.label.toComponent())
        }
    }

}
