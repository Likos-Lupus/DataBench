package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.state.EditorTabUiState
import top.likoslupus.databench.presentation.state.WorkbenchUiState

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
    private val onOverflow: (Int, Int) -> Unit = { _, _ -> },
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.tabs"),
) {

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(x, y, x + width, y + height, ColorTokens.PANEL_SECONDARY)
        extractor.fill(x, y + height - 1, x + width, y + height, ColorTokens.BORDER)

        val current = state()
        val tabs = tabs(current)
        val active = activeId(current)
        if (tabs.isEmpty()) {
            extractor.text(
                font,
                Component.translatable("screen.databench.tabs.empty"),
                x + SpacingTokens.L,
                y + (height - font.lineHeight) / 2,
                ColorTokens.TEXT_DISABLED,
            )
            return
        }

        val activeIndex = tabs.indexOfFirst { it.documentId == active }.coerceAtLeast(0)
        val layout = layoutTabs(tabs, activeIndex)
        tabs.drop(layout.startIndex).take(layout.visibleCount).forEachIndexed { offset, tab ->
            val index = layout.startIndex + offset
            val left = x + offset * TAB_WIDTH
            val right = minOf(x + width, left + TAB_WIDTH)
            val isActive = tab.documentId == active
            val hovered = mouseX in left..<right && mouseY in y..<y + height
            when {
                isActive -> {
                    extractor.fill(left, y, right, y + height, ColorTokens.BACKGROUND)
                    extractor.fill(left, y + height - 2, right, y + height, ColorTokens.ACCENT)
                }

                hovered -> extractor.fill(left, y, right, y + height, ColorTokens.HOVER)
            }

            var textLeft = left + SpacingTokens.M
            if (tab.pinned) {
                IconRenderer.draw(
                    extractor,
                    ActionIcon.PIN,
                    textLeft,
                    y + (height - SizeTokens.ICON_SMALL) / 2,
                    SizeTokens.ICON_SMALL,
                )
                textLeft += SizeTokens.ICON_SMALL + 2
            }
            val closeWidth = 14
            val textRight = right - closeWidth - 2
            val label = font.plainSubstrByWidth(
                tab.name,
                (textRight - textLeft).coerceAtLeast(1),
            )
            extractor.text(
                font,
                label,
                textLeft,
                y + (height - font.lineHeight) / 2,
                if (isActive) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY,
            )
            var markerX = textLeft + font.width(label) + 3
            if (tab.dirty) {
                extractor.fill(
                    markerX,
                    y + height / 2 - 2,
                    markerX + 4,
                    y + height / 2 + 2,
                    ColorTokens.TEXT_PRIMARY
                )
                markerX += 6
            }
            if (tab.readOnly) {
                extractor.text(
                    font,
                    "RO",
                    markerX.coerceAtMost(textRight - font.width("RO")),
                    y + (height - font.lineHeight) / 2,
                    ColorTokens.TEXT_DISABLED,
                )
            }
            if (isActive || hovered) {
                IconRenderer.draw(
                    extractor,
                    ActionIcon.CLOSE,
                    right - 14,
                    y + (height - SizeTokens.ICON_SMALL) / 2,
                    SizeTokens.ICON_SMALL,
                )
            }
        }

        if (layout.overflow) {
            val buttonLeft = x + width - 24
            val hovered = mouseX in buttonLeft..<x + width && mouseY in y..<y + height
            if (hovered) {
                extractor.fill(buttonLeft, y, x + width, y + height, ColorTokens.HOVER)
            }
            IconRenderer.draw(
                extractor,
                ActionIcon.MORE,
                buttonLeft + 4,
                y + (height - SizeTokens.ICON_SMALL) / 2,
                SizeTokens.ICON_SMALL,
            )
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT &&
            event.button() != GLFW.GLFW_MOUSE_BUTTON_RIGHT
        ) {
            return false
        }
        val current = state()
        val tabs = tabs(current)
        if (tabs.isEmpty()) return false
        if (event.x() < x || event.x() >= x + width) return false

        val active = activeId(current)
        val activeIndex = tabs.indexOfFirst { it.documentId == active }.coerceAtLeast(0)
        val layout = layoutTabs(tabs, activeIndex)
        if (layout.overflow && event.x() >= x + width - 24) {
            onOverflow(x + width - 24, y + height)
            return true
        }

        val offset = ((event.x() - x) / TAB_WIDTH).toInt()
                .coerceIn(0, layout.visibleCount - 1)
        val index = layout.startIndex + offset
        val tab = tabs.getOrNull(index) ?: return true
        val right = x + (offset + 1) * TAB_WIDTH
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT &&
            event.y() >= y && event.y() < y + height && event.x() >= right - 14
        ) {
            onClose(tab.documentId)
        } else if (event.button() == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            onContextMenu(tab.documentId, event.x().toInt(), event.y().toInt())
        } else {
            onSelect(tab.documentId)
        }
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

    private fun tabs(current: WorkbenchUiState): List<EditorTabUiState> {
        val ids = current.editorGroups.firstOrNull { it.id == group }?.tabs ?: emptyList()
        return ids.mapNotNull { id -> current.tabs.firstOrNull { it.documentId == id } }
    }

    private fun activeId(current: WorkbenchUiState): DocumentId? =
        current.editorGroups.firstOrNull { it.id == group }?.activeDocumentId

    private fun layoutTabs(tabs: List<EditorTabUiState>, activeIndex: Int): TabLayout {
        val overflowSpace = if (tabs.size * TAB_WIDTH > width) 24 else 0
        val count = ((width - overflowSpace) / TAB_WIDTH).coerceAtLeast(1)
        val visibleCount = minOf(tabs.size, count)
        val start = if (activeIndex >= visibleCount) {
            (activeIndex - visibleCount + 1).coerceAtMost((tabs.size - visibleCount).coerceAtLeast(0))
        } else {
            0
        }
        return TabLayout(
            startIndex = start,
            visibleCount = visibleCount,
            overflow = tabs.size > visibleCount || start > 0,
        )
    }

    private data class TabLayout(
        val startIndex: Int,
        val visibleCount: Int,
        val overflow: Boolean,
    )

    private companion object {

        const val TAB_WIDTH = 140

    }

}
