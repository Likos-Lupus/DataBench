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
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.state.UiText

data class PopupMenuItem(
    val label: UiText,
    val actionId: ActionId? = null,
    val enabled: Boolean = true,
    val reason: UiText? = null,
    val shortcut: String? = null,
    val icon: ActionIcon? = null,
    val submenu: List<PopupMenuItem>? = null,
    val separatorBefore: Boolean = false,
    val onSelected: (() -> Unit)? = null,
)

class PopupMenu(
    x: Int,
    y: Int,
    private val items: List<PopupMenuItem>,
    private val font: Font,
    maxHeight: Int = Int.MAX_VALUE,
    private val uiScale: () -> Float = { 1f },
    private val onAction: (ActionId) -> Unit,
    private val onDismiss: () -> Unit,
    private val onSubmenu: ((List<PopupMenuItem>, Int, Int) -> Unit)? = null,
) : AbstractWidget(
    x,
    y,
    width(items, font),
    minOf(height(items), maxHeight.coerceAtLeast(ROW_HEIGHT + SpacingTokens.XS * 2)),
    Component.translatable("screen.databench.menu"),
) {

    private var selectedIndex: Int = items.indexOfFirst { it.enabled }.coerceAtLeast(0)
    private var scroll: Int = 0
    private var hoveredSubmenu: Int? = null

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(x, y, x + width, y + height, ColorTokens.PANEL)
        extractor.outline(x, y, width, height, ColorTokens.BORDER_STRONG)
        extractor.enableScissor(x, y + SpacingTokens.XS, x + width, y + height - SpacingTokens.XS)
        val layout = layout()
        val visibleTop = y + SpacingTokens.XS + scroll
        layout.forEachIndexed { index, row ->
            val rowY = visibleTop + row.top
            if (rowY + ROW_HEIGHT < y || rowY > y + height) return@forEachIndexed
            val item = row.item
            val hovered = mouseX in x..<x + width && mouseY in rowY..<rowY + ROW_HEIGHT
            if (hovered || index == selectedIndex) {
                extractor.fill(
                    x + 1,
                    rowY,
                    x + width - 1,
                    rowY + ROW_HEIGHT,
                    if (item.enabled) ColorTokens.HOVER else ColorTokens.PANEL_SECONDARY,
                )
            }
            val color = if (item.enabled) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_DISABLED
            item.icon?.let { icon ->
                IconRenderer.draw(
                    extractor,
                    icon,
                    x + SpacingTokens.L,
                    rowY + (ROW_HEIGHT - SizeTokens.ICON_NORMAL) / 2,
                    SizeTokens.ICON_NORMAL,
                )
            }
            val labelX = x + SpacingTokens.L + if (item.icon != null) 22 else 0
            extractor.text(
                font,
                item.label.toComponent(),
                labelX,
                rowY + (ROW_HEIGHT - font.lineHeight) / 2,
                color,
            )
            if (item.submenu != null) {
                IconRenderer.draw(
                    extractor,
                    ActionIcon.CHEVRON_RIGHT,
                    x + width - SpacingTokens.L - SizeTokens.ICON_SMALL,
                    rowY + (ROW_HEIGHT - SizeTokens.ICON_SMALL) / 2,
                    SizeTokens.ICON_SMALL,
                )
            }
            item.shortcut?.let { shortcut ->
                extractor.text(
                    font,
                    shortcut,
                    x + width - SpacingTokens.L - font.width(shortcut),
                    rowY + (ROW_HEIGHT - font.lineHeight) / 2,
                    ColorTokens.TEXT_SECONDARY,
                )
            }
            if (hovered && !item.enabled) {
                item.reason?.let { reason ->
                    extractor.setTooltipForNextFrame(
                        font,
                        reason.toComponent(),
                        (mouseX * uiScale()).toInt(),
                        (mouseY * uiScale()).toInt(),
                    )
                }
            }
        }
        extractor.disableScissor()
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        val index = items.indexOfFirst { item ->
            item.enabled && item.submenu != null && rowContains(item, mouseX, mouseY)
        }
        if (index >= 0 && index != hoveredSubmenu) {
            hoveredSubmenu = index
            val item = items[index]
            val row = layout().getOrNull(index)
            onSubmenu?.invoke(
                item.submenu!!,
                x + width,
                y + SpacingTokens.XS + scroll + (row?.top ?: 0),
            )
        } else if (index < 0) {
            hoveredSubmenu = null
        }
    }

    private fun rowContains(item: PopupMenuItem, mouseX: Double, mouseY: Double): Boolean {
        if (mouseX < x || mouseX >= x + width) return false
        val index = items.indexOf(item)
        val row = layout().getOrNull(index) ?: return false
        val top = y + SpacingTokens.XS + scroll + row.top
        return mouseY >= top && mouseY < top + ROW_HEIGHT
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT)
            return false

        val item = itemAt(event.x(), event.y()) ?: run {
            onDismiss()
            return true
        }

        if (item.enabled) {
            if (item.submenu != null) {
                val index = items.indexOf(item)
                val rowY = y + SpacingTokens.XS + scroll + layout().getOrNull(index)?.top.orZero()
                onSubmenu?.invoke(item.submenu, x + width, rowY)
            } else {
                item.onSelected?.invoke()
                item.actionId?.let(onAction)
                onDismiss()
            }
        }
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean =
        when (event.key()) {
            GLFW.GLFW_KEY_ESCAPE -> {
                onDismiss()
                true
            }

            GLFW.GLFW_KEY_DOWN -> {
                moveSelection(1)
                true
            }

            GLFW.GLFW_KEY_UP -> {
                moveSelection(-1)
                true
            }

            GLFW.GLFW_KEY_RIGHT -> {
                items.getOrNull(selectedIndex)?.takeIf { it.enabled && it.submenu != null }
                        ?.let { item ->
                            val row = layout().getOrNull(selectedIndex)
                            onSubmenu?.invoke(
                                item.submenu!!,
                                x + width,
                                y + SpacingTokens.XS + scroll + (row?.top ?: 0),
                            )
                        }
                true
            }

            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> {
                items.getOrNull(selectedIndex)?.takeIf { it.enabled }?.let { item ->
                    if (item.submenu != null) {
                        val row = layout().getOrNull(selectedIndex)
                        onSubmenu?.invoke(
                            item.submenu,
                            x + width,
                            y + SpacingTokens.XS + scroll + (row?.top ?: 0),
                        )
                    } else {
                        item.onSelected?.invoke()
                        item.actionId?.let(onAction)
                        onDismiss()
                    }
                }
                true
            }

            else -> false
        }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        val max = (contentHeight() - (height - SpacingTokens.XS * 2)).coerceAtLeast(0)
        scroll = (scroll - scrollY.toInt() * 18).coerceIn(0, max)
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

    fun dismiss() {
        onDismiss()
    }

    private fun moveSelection(direction: Int) {
        if (items.isEmpty())
            return

        var index = selectedIndex
        repeat(items.size) {
            index = (index + direction + items.size) % items.size
            if (items[index].enabled) {
                selectedIndex = index
                ensureSelectedVisible()
                return
            }
        }
    }

    private fun ensureSelectedVisible() {
        val row = layout().getOrNull(selectedIndex)
            ?: return

        val viewport = height - SpacingTokens.XS * 2
        when {
            row.top < scroll -> scroll = row.top
            row.top + ROW_HEIGHT > scroll + viewport -> scroll = row.top + ROW_HEIGHT - viewport
        }
    }

    private fun itemAt(mouseX: Double, mouseY: Double): PopupMenuItem? {
        if (mouseX < x || mouseX >= x + width)
            return null

        val layout = layout()
        val visibleTop = y + SpacingTokens.XS + scroll
        layout.forEach { row ->
            val rowY = visibleTop + row.top
            if (mouseY >= rowY && mouseY < rowY + ROW_HEIGHT)
                return row.item
        }

        return null
    }

    private fun layout(): List<Row> {
        var top = 0
        return items.map { item ->
            if (item.separatorBefore) {
                top += 5
            }
            Row(item, top).also { top += ROW_HEIGHT }
        }
    }

    private fun contentHeight(): Int =
        layout().lastOrNull()?.let { it.top + ROW_HEIGHT } ?: 0

    private fun Int?.orZero(): Int = this ?: 0

    private data class Row(
        val item: PopupMenuItem,
        val top: Int,
    )

    private companion object {

        const val ROW_HEIGHT = 18

        fun width(items: List<PopupMenuItem>, font: Font): Int {
            val widest = items.maxOfOrNull { item ->
                font.width(item.label.toComponent().string) +
                        (if (item.icon != null) 22 else 0) +
                        (if (item.submenu != null) 20 else 0) +
                        (item.shortcut?.let { font.width(it) + 24 } ?: 0)
            } ?: 120
            return (widest + 32).coerceIn(120, 360)
        }

        fun height(items: List<PopupMenuItem>): Int =
            SpacingTokens.XS * 2 +
                    items.sumOf { ROW_HEIGHT + if (it.separatorBefore) 5 else 0 }

    }

}
