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
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.state.EditorTabUiState
import top.likoslupus.databench.presentation.state.WorkbenchUiState

internal data class TabSpan(val index: Int, val left: Int, val right: Int) {

    val hasClose get() = right - left >= 48

    fun closeHit(x: Int, yFromCenter: Int): Boolean =
        hasClose && x in right - 22..<right - 4 && yFromCenter in -9..<9

}

internal data class TabLayout(val spans: List<TabSpan>, val overflow: Int?) {

    companion object {

        fun fit(widths: List<Int>, activeIndex: Int, width: Int): TabLayout {
            if (widths.isEmpty() || width <= 0) return TabLayout(emptyList(), null)
            val minimum = 72
            val overflow = if (widths.size * minimum > width && widths.size > 1)
                (width - 24).coerceAtLeast(0)
            else null
            val budget = overflow ?: width
            val active = activeIndex.coerceIn(widths.indices)
            val count = (budget / minimum).coerceIn(1, widths.size)
            val start = (active - count / 2).coerceIn(0, widths.size - count)
            val sizes = widths.subList(start, start + count).toIntArray()
            var remaining = budget
            for ((rank, index) in sizes.indices.sortedBy { sizes[it] }.withIndex()) {
                val allowed = remaining / (count - rank)
                sizes[index] = minOf(sizes[index], allowed)
                remaining -= sizes[index]
            }
            var left = 0
            val tabs = sizes.asList().mapIndexedNotNull { i, size ->
                if (size <= 0) null else TabSpan(start + i, left, left + size).also { left += size }
            }
            return TabLayout(tabs, overflow)
        }

    }

}

class TabStrip(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val group: EditorGroupId,
    private val state: () -> WorkbenchUiState,
    private val font: Font,
    private val onSelect: (DocumentId) -> Unit,
    private val onClose: (DocumentId) -> Unit,
    private val onContextMenu: (DocumentId, Int, Int) -> Unit = { _, _, _ -> },
    private val uiScale: () -> Float = { state().uiScale },
    private val onOverflow: (Int, Int) -> Unit = { _, _ -> },
) : AbstractWidget(x, y, width, height, Component.translatable("screen.databench.tabs")) {

    private val hint = HoverHint()
    private val wheel = WheelSteps()

    private data class Tabs(
        val items: List<EditorTabUiState>,
        val active: Int,
        val layout: TabLayout,
    )

    private fun tabs(state: WorkbenchUiState): Tabs {
        val pane = state.editorGroups.firstOrNull { it.id == group }
        val byId = state.tabs.associateBy { it.documentId }
        val items = pane?.tabs.orEmpty().mapNotNull { byId[it] }
        val active = items.indexOfFirst { it.documentId == pane?.activeDocumentId }
        val widths = items.map { tab ->
            val marker = if (tab.pinned || tab.readOnly) SizeTokens.ICON_NORMAL else 0
            (font.width(tab.name) + TAB_PADDING + ICON_SPACE + CLOSE_SPACE + marker).coerceIn(
                72,
                200
            )
        }
        return Tabs(items, active, TabLayout.fit(widths, active, width))
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val current = state()
        val tabs = tabs(current)
        if (tabs.items.isEmpty()) return
        extractor.enableScissor(x, y, x + width, y + height)
        extractor.fill(x, y, x + width, y + height, ColorTokens.EDITOR)
        extractor.fill(x, y + height - 1, x + width, y + height, ColorTokens.BORDER)
        val centerY = y + height / 2
        var tooltip: String? = null
        for (span in tabs.layout.spans) {
            val tab = tabs.items[span.index]
            val left = x + span.left
            val right = x + span.right
            val active = span.index == tabs.active
            val hovered = mouseX in left..<right && mouseY in y..<y + height
            val overClose = hovered && span.closeHit(mouseX - x, mouseY - centerY)
            extractor.enableScissor(left, y, right, y + height)
            if (active) {
                extractor.fill(left, y, right, y + height - 1, ColorTokens.TAB_SELECTED)
                val accent =
                    if (group == current.activeGroup) ColorTokens.ACCENT else ColorTokens.SCROLLBAR
                Surface.fill(
                    extractor,
                    left,
                    y + height - SpacingTokens.S,
                    right - left,
                    SpacingTokens.S,
                    accent,
                )
            } else if (hovered) {
                Surface.fill(
                    extractor,
                    left,
                    y + SpacingTokens.XS,
                    right - left,
                    height - SpacingTokens.S,
                    ColorTokens.PANEL,
                )
            }
            var textX = left + TAB_PADDING
            if (right - left >= 80) {
                val icon = IconRenderer.fileIcon(tab.path.fileName ?: tab.name)
                IconRenderer.draw(extractor, icon, textX, centerY - SizeTokens.ICON_NORMAL / 2)
                textX += ICON_SPACE
            }
            var textRight = right - if (span.hasClose) CLOSE_SPACE else TAB_PADDING
            if ((tab.pinned || tab.readOnly) && textRight - textX > SizeTokens.ICON_NORMAL) {
                textRight -= SizeTokens.ICON_NORMAL
                val marker = if (tab.pinned) ActionIcon.PIN else ActionIcon.LOCK
                IconRenderer.draw(
                    extractor,
                    marker,
                    textRight + 2,
                    centerY - SizeTokens.ICON_SMALL / 2,
                    SizeTokens.ICON_SMALL,
                )
            }
            val label = font.ellipsize(tab.name, textRight - textX)
            val textColor = when {
                tab.dirty -> ColorTokens.LINK
                active || hovered -> ColorTokens.TEXT_PRIMARY
                else -> ColorTokens.TEXT_SECONDARY
            }
            extractor.text(font, label, textX, centerY - font.lineHeight / 2, textColor, false)
            val closeX = right - CLOSE_SPACE / 2 - SpacingTokens.XS
            if (overClose)
                Surface.fill(extractor, closeX - 8, centerY - 8, 16, 16, ColorTokens.HOVER_STRONG)
            if (span.hasClose && tab.dirty && !hovered) {
                Surface.fill(extractor, closeX - 3, centerY - 3, 6, 6, ColorTokens.LINK)
            } else if (span.hasClose && (active || hovered)) {
                IconRenderer.draw(
                    extractor,
                    ActionIcon.CLOSE,
                    closeX - 6,
                    centerY - 6,
                    SizeTokens.ICON_SMALL,
                )
            }
            if (hovered) {
                tooltip = if (overClose) Component.translatable("action.databench.tab.close").string
                else buildString {
                    append(tab.path)
                    if (tab.readOnly)
                        append("  ")
                                .append(Component.translatable("screen.databench.readonly").string)
                    if (tab.dirty)
                        append("  ")
                                .append(Component.translatable("status.databench.modified").string)
                }
            }
            extractor.disableScissor()
        }
        tabs.layout.overflow?.let { offset ->
            val left = x + offset
            if (mouseX in left..<x + width && mouseY in y..<y + height) {
                Surface.fill(extractor, left, centerY - 10, 20, 20, ColorTokens.HOVER)
                tooltip = message.string
            }
            IconRenderer.draw(extractor, ActionIcon.CHEVRON_DOWN, left + 2, centerY - 8)
        }
        extractor.disableScissor()
        hint.show(extractor, font, tooltip, mouseX, mouseY, uiScale())
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (!isMouseOver(event.x(), event.y())) return false
        val tabs = tabs(state())
        val localX = (event.x() - x).toInt()
        tabs.layout.overflow?.let { offset ->
            if (localX >= offset && event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                onOverflow(x + offset, y + height)
                return true
            }
        }
        val span = tabs.layout.spans.firstOrNull { localX in it.left..<it.right } ?: return false
        val id = tabs.items[span.index].documentId
        when (event.button()) {
            GLFW.GLFW_MOUSE_BUTTON_LEFT ->
                if (span.closeHit(localX, event.y().toInt() - y - height / 2)) {
                    onClose(id)
                } else onSelect(id)

            GLFW.GLFW_MOUSE_BUTTON_RIGHT -> onContextMenu(id, event.x().toInt(), event.y().toInt())
            GLFW.GLFW_MOUSE_BUTTON_MIDDLE -> onClose(id)
            else -> return false
        }
        return true
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val direction = scrollY.takeUnless { it == 0.0 } ?: -scrollX
        if (direction == 0.0) return false
        val delta = wheel.take(-direction)
        return delta == 0 || step(delta, wrap = false)
    }

    override fun keyPressed(event: KeyEvent): Boolean =
        when (event.key()) {
            GLFW.GLFW_KEY_LEFT -> step(-1)
            GLFW.GLFW_KEY_RIGHT -> step(1)
            GLFW.GLFW_KEY_HOME -> select { it.items.firstOrNull() }
            GLFW.GLFW_KEY_END -> select { it.items.lastOrNull() }
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE ->
                select { it.items.getOrNull(it.active) }

            GLFW.GLFW_KEY_DELETE -> {
                val current = tabs(state())
                current.items.getOrNull(current.active)?.let { onClose(it.documentId) }
                true
            }

            GLFW.GLFW_KEY_DOWN -> {
                onOverflow(x + width, y + height)
                true
            }

            else -> false
        }

    private fun select(tab: (Tabs) -> EditorTabUiState?): Boolean {
        val next = tab(tabs(state())) ?: return false
        onSelect(next.documentId)
        return true
    }

    private fun step(delta: Int, wrap: Boolean = true): Boolean {
        val tabs = tabs(state())
        if (tabs.items.isEmpty()) return false
        val target = if (wrap) Math.floorMod(tabs.active + delta, tabs.items.size)
        else (tabs.active + delta).coerceIn(tabs.items.indices)
        if (target != tabs.active) onSelect(tabs.items[target].documentId)
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
        val tabs = tabs(state())
        tabs.items.getOrNull(tabs.active)?.let {
            output.add(NarratedElementType.HINT, Component.literal(it.path.toString()))
        }
    }

    private companion object {

        const val TAB_PADDING = SpacingTokens.L
        const val ICON_SPACE = SizeTokens.ICON_NORMAL + SpacingTokens.S
        const val CLOSE_SPACE = 24

    }

}
