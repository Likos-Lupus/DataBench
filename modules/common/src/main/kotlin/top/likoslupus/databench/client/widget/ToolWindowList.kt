package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarratedElementType
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiText

data class ToolWindowRow(
    val label: UiText,
    val detail: String? = null,
    val icon: ActionIcon? = null,
    val severity: MessageSeverity = MessageSeverity.INFO,
    val enabled: Boolean = true,
    val actionId: ActionId? = null,
    val id: Long? = null,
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
) : AbstractWidget(
    x,
    y,
    width,
    height,
    Component.translatable("screen.databench.toolwindow.list"),
) {

    private var scroll = 0
    private val rowHeight = SizeTokens.TREE_ROW

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(x, y, x + width, y + height, ColorTokens.PANEL)
        val items = rowsProvider()
        if (items.isEmpty()) {
            extractor.text(
                font,
                emptyText.toComponent(),
                x + SpacingTokens.L,
                y + SpacingTokens.L,
                ColorTokens.TEXT_DISABLED,
            )
            return
        }
        val visible = (height / rowHeight).coerceAtLeast(1)
        scroll = scroll.coerceIn(0, (items.size - visible).coerceAtLeast(0))
        extractor.enableScissor(x, y, x + width, y + height)
        items.drop(scroll).take(visible).forEachIndexed { index, row ->
            val top = y + index * rowHeight
            val hovered = mouseX in x..<x + width && mouseY in top..<top + rowHeight
            if (hovered) {
                extractor.fill(x, top, x + width, top + rowHeight, ColorTokens.HOVER)
            }
            val icon = row.icon ?: when (row.severity) {
                MessageSeverity.ERROR -> ActionIcon.PROBLEM
                MessageSeverity.WARNING -> ActionIcon.PROBLEM
                MessageSeverity.INFO -> ActionIcon.OUTPUT
            }
            IconRenderer.draw(
                extractor,
                icon,
                x + SpacingTokens.M,
                top + 2,
                SizeTokens.ICON_NORMAL,
            )
            val textColor = when {
                !row.enabled -> ColorTokens.TEXT_DISABLED
                row.severity == MessageSeverity.ERROR -> ColorTokens.ERROR
                row.severity == MessageSeverity.WARNING -> ColorTokens.WARNING
                else -> ColorTokens.TEXT_PRIMARY
            }
            val labelWidth = width - 44
            val label = font.plainSubstrByWidth(
                row.label.toComponent().string,
                labelWidth,
            )
            extractor.text(
                font,
                label,
                x + 28,
                top + (rowHeight - font.lineHeight) / 2,
                textColor,
            )
            row.detail?.takeIf { it.isNotBlank() }?.let { detail ->
                val detailText = font.plainSubstrByWidth(
                    detail,
                    (width - 28 - font.width(label) - 10).coerceAtLeast(1),
                )
                if (detailText.isNotEmpty()) {
                    extractor.text(
                        font,
                        detailText,
                        x + 28 + font.width(label) + 8,
                        top + (rowHeight - font.lineHeight) / 2,
                        ColorTokens.TEXT_DISABLED,
                    )
                }
            }
        }
        extractor.disableScissor()
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            return false
        }

        if (event.x() < x || event.x() >= x + width || event.y() < y || event.y() >= y + height) {
            return false
        }

        val items = rowsProvider()
        val index = scroll + ((event.y() - y) / rowHeight).toInt()
        items.getOrNull(index)?.let(onActivate)
        return true
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val visible = (height / rowHeight).coerceAtLeast(1)
        scroll = (scroll - scrollY.toInt() * 3)
                .coerceIn(0, (rowsProvider().size - visible).coerceAtLeast(0))
        return true
    }

    fun setRowsProvider(provider: () -> List<ToolWindowRow>) {
        rowsProvider = provider
        scroll = 0
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

}
