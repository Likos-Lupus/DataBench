package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.presentation.state.WorkbenchUiState

class TabStrip(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    private val state: () -> WorkbenchUiState,
    private val font: Font,
    private val onSelect: (DocumentId) -> Unit,
    private val onClose: (DocumentId) -> Unit,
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
        extractor.fill(
            x, y,
            x + width, y + height,
            DataBenchTheme.PANEL
        )
        extractor.fill(
            x, y + height - 1,
            x + width, y + height,
            DataBenchTheme.BORDER
        )

        val current = state()
        val tabs = current.tabs
        if (tabs.isEmpty()) {
            extractor.text(
                font,
                Component.translatable("screen.databench.tabs.empty"),
                x + 8,
                y + (height - font.lineHeight) / 2,
                DataBenchTheme.TEXT_DISABLED,
            )
            return
        }

        val tabWidth = tabWidth(tabs.size)
        var left = x
        tabs.forEach { tab ->
            if (left >= x + width) return@forEach
            val right = minOf(x + width, left + tabWidth)
            val active = tab.documentId == current.activeDocumentId
            val hovered = mouseX in left..<right && mouseY >= y && mouseY < y + height
            if (active) {
                extractor.fill(
                    left, y,
                    right, y + height,
                    DataBenchTheme.BACKGROUND
                )
                extractor.fill(
                    left, y + height - 2,
                    right, y + height,
                    DataBenchTheme.ACCENT
                )
            } else if (hovered) {
                extractor.fill(
                    left, y,
                    right, y + height,
                    DataBenchTheme.HOVER
                )
            }

            val closeWidth = 12
            val textLeft = left + 8
            val textRight = right - closeWidth - 2
            val ro = if (tab.readOnly) " RO" else ""
            val dirty = if (tab.dirty) " *" else ""
            val label = font.plainSubstrByWidth(
                tab.name + dirty + ro,
                (textRight - textLeft).coerceAtLeast(1),
            )
            extractor.text(
                font,
                label,
                textLeft,
                y + (height - font.lineHeight) / 2,
                if (active) DataBenchTheme.TEXT else DataBenchTheme.TEXT_MUTED,
            )
            if (active || hovered) {
                extractor.text(
                    font,
                    "x",
                    right - 9,
                    y + (height - font.lineHeight) / 2,
                    DataBenchTheme.TEXT_MUTED,
                )
            }
            left = right
        }
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT)
            return false

        val tabs = state().tabs
        if (tabs.isEmpty())
            return false

        val tabWidth = tabWidth(tabs.size)
        if (event.x() < x || event.x() >= x + width)
            return false

        val index = ((event.x() - x) / tabWidth).toInt().coerceIn(0, tabs.lastIndex)
        val right = x + (index + 1) * tabWidth
        if (event.x() >= right - 12) {
            onClose(tabs[index].documentId)
        } else {
            onSelect(tabs[index].documentId)
        }
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

    private fun tabWidth(count: Int): Int =
        if (count <= 0) {
            width
        } else {
            (width / count).coerceIn(56, 180)
        }

}
