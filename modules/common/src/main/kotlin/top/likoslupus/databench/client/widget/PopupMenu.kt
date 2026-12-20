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
    maxWidth: Int = Int.MAX_VALUE,
    initialSelection: Int = 0,
    private val title: String? = null,
    private val onFindAll: (() -> Unit)? = null,
) : AbstractWidget(
    x,
    y,
    maxOf(width(items, font), title?.let { (font.width(it) + 2 * INSET).coerceIn(220, 420) } ?: 0)
            .coerceAtMost(maxWidth.coerceAtLeast(1)),
    minOf(
        height(items) + if (title == null) 0 else ROW,
        maxHeight.coerceAtLeast(ROW * 2 + PAD * 2)
    ),
    Component.translatable("screen.databench.menu"),
) {

    private var selected = initialSelection.takeIf { items.getOrNull(it)?.enabled == true }
        ?: items.indexOfFirst { it.enabled }
    private var scroll = 0
    private var openIndex = -1
    private val hint = HoverHint()
    private val wheel = WheelSteps()
    private val drag = ScrollDrag()
    private val gutter = if (items.any { it.icon != null }) ICON_COLUMN else 0
    private val header = if (title == null) 0 else ROW

    private val viewport get() = height - PAD * 2 - header

    private val content = height(items) - PAD * 2

    private val track
        get() = ScrollTrack(right - 1, y + PAD + header, viewport, viewport, content, scroll)

    private val offsets = run {
        var top = 0
        IntArray(items.size) { index ->
            if (items[index].separatorBefore) top += DIVIDER
            top.also { top += ROW }
        }
    }

    init {
        revealSelection()
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.nextStratum()
        Surface.fill(extractor, x - 2, y, width + 4, height + 4, SHADOW)
        Surface.fill(extractor, x, y, width, height, ColorTokens.PANEL)
        Surface.outline(extractor, x, y, width, height, ColorTokens.BORDER_STRONG)
        if (title != null) {
            extractor.text(
                font,
                font.ellipsize(title, (width - INSET * 2).coerceAtLeast(0)),
                x + INSET,
                y + (ROW - font.lineHeight) / 2,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
            extractor.fill(x + 1, y + header - 1, right - 1, y + header, ColorTokens.BORDER_STRONG)
        }
        extractor.enableScissor(x, y + PAD + header, right, bottom - PAD)
        val hovered = indexAt(mouseX.toDouble(), mouseY.toDouble())
        val scrollbar = track
        var hintText: String? = null
        items.forEachIndexed { index, item ->
            val row = rowY(index)
            if (row + ROW < y || row - DIVIDER > bottom) return@forEachIndexed
            if (item.separatorBefore) {
                val line = row - DIVIDER / 2
                extractor.fill(x + PAD, line, right - PAD, line + 1, ColorTokens.BORDER_STRONG)
            }
            if (index == selected && item.enabled) {
                Surface.fill(extractor, x + PAD, row, width - 2 * PAD, ROW, ColorTokens.SELECTION)
            }
            val color = if (item.enabled) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_DISABLED
            val secondary =
                if (item.enabled) ColorTokens.TEXT_SECONDARY else ColorTokens.TEXT_DISABLED
            val textY = row + (ROW - font.lineHeight) / 2
            item.icon?.let { icon ->
                IconRenderer.draw(
                    extractor,
                    icon,
                    x + INSET,
                    row + (ROW - SizeTokens.ICON_NORMAL) / 2,
                    tint = if (item.enabled) -1 else ColorTokens.DISABLED_ICON,
                )
            }
            val labelX = x + INSET + gutter
            var end = right - INSET
            if (item.submenu != null) {
                end -= SizeTokens.ICON_SMALL
                IconRenderer.draw(
                    extractor,
                    ActionIcon.CHEVRON_RIGHT,
                    end,
                    row + (ROW - SizeTokens.ICON_SMALL) / 2,
                    SizeTokens.ICON_SMALL,
                )
            }
            val label = item.label.toComponent().string
            val shortcut = if (title != null && item.shortcut != null) {
                val room = end - labelX - SpacingTokens.L - minOf(
                    font.width(label),
                    (end - labelX) * 2 / 3
                )
                font.ellipsize(item.shortcut, room.coerceAtLeast(0))
            } else item.shortcut
            if (shortcut != null && font.width(shortcut) + MIN_LABEL < end - labelX) {
                end -= font.width(shortcut)
                extractor.text(font, shortcut, end, textY, secondary, false)
                end -= SpacingTokens.L
            }
            val clipped = font.ellipsize(label, end - labelX)
            extractor.text(font, clipped, labelX, textY, color, false)
            if (index == hovered) {
                hintText = item.reason?.toComponent()?.string ?: label.takeIf { it != clipped }
            }
        }
        extractor.disableScissor()
        scrollbar.draw(extractor, scrollbar.contains(mouseX, mouseY))
        hint.show(extractor, font, hintText, mouseX, mouseY, uiScale())
    }

    private fun rowY(index: Int) =
        y + PAD + header + offsets[index] - scroll

    private fun indexAt(mx: Double, my: Double): Int {
        if (mx < x || mx >= right || my < y + PAD + header || my >= bottom - PAD) return -1
        if (track.contains(mx.toInt(), my.toInt())) return -1
        val row = my - y - PAD - header + scroll
        return offsets.indexOfFirst { row >= it && row < it + ROW }
    }

    override fun mouseMoved(mouseX: Double, mouseY: Double) {
        val index = indexAt(mouseX, mouseY)
        if (index < 0) return
        selected = index
        if (index != openIndex) {
            openIndex = -1
            openSubmenu()
        }
    }

    private fun openSubmenu() {
        val item = items.getOrNull(selected) ?: return
        if (!item.enabled || item.submenu == null) return
        openIndex = selected
        onSubmenu?.invoke(item.submenu, right, rowY(selected) - PAD)
    }

    fun findAll(): Boolean {
        val invoke = onFindAll ?: return false
        onDismiss()
        invoke()
        return true
    }

    private fun invokeSelected() {
        val item = items.getOrNull(selected) ?: return
        if (!item.enabled) return
        if (item.submenu != null) return openSubmenu()
        onDismiss()
        item.onSelected?.invoke()
        item.actionId?.let(onAction)
    }

    override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false
        if (drag.start(track, event.x().toInt(), event.y().toInt()) { scroll = it }) return true
        val index = indexAt(event.x(), event.y())
        if (index >= 0) {
            selected = index
            invokeSelected()
        }
        return true
    }

    override fun mouseDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        drag.move(track, event.y().toInt()) { scroll = it }

    override fun mouseReleased(event: MouseButtonEvent): Boolean =
        drag.end()

    override fun keyPressed(event: KeyEvent): Boolean {
        when (event.key()) {
            GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_KEY_LEFT -> onDismiss()
            GLFW.GLFW_KEY_DOWN -> move(1)
            GLFW.GLFW_KEY_UP -> move(-1)
            GLFW.GLFW_KEY_HOME -> move(1, -1)
            GLFW.GLFW_KEY_END -> move(-1, items.size)
            GLFW.GLFW_KEY_RIGHT -> openSubmenu()
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> invokeSelected()
            else -> return false
        }
        return true
    }

    private fun move(direction: Int, from: Int = selected) {
        var next = from
        repeat(items.size) {
            next = (next + direction + items.size) % items.size
            if (items[next].enabled) {
                selected = next
                openIndex = -1
                revealSelection()
                return
            }
        }
    }

    private fun revealSelection() {
        val top = offsets.getOrNull(selected) ?: return
        scroll = scroll.coerceIn(top + ROW - viewport, top).coerceIn(0, track.maximum)
    }

    override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        scroll = (scroll - wheel.take(scrollY * ROW)).coerceIn(0, track.maximum)
        val hovered = indexAt(mouseX, mouseY)
        if (hovered >= 0) selected = hovered
        openIndex = -1
        return true
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(
            NarratedElementType.TITLE,
            items.getOrNull(selected)?.label?.toComponent() ?: message
        )
    }

    fun dismiss() =
        onDismiss()

    private companion object {

        const val PAD = SpacingTokens.S
        const val INSET = PAD + SpacingTokens.M
        const val ROW = SizeTokens.TREE_ROW
        const val ICON_COLUMN = SizeTokens.ICON_NORMAL + SpacingTokens.M
        const val MIN_LABEL = 64
        const val DIVIDER = SpacingTokens.L + 1
        const val SHADOW = 0x40000000

        fun width(items: List<PopupMenuItem>, font: Font): Int {
            val gutter = if (items.any { it.icon != null }) ICON_COLUMN else 0
            val widest = items.maxOfOrNull { item ->
                font.width(item.label.toComponent()) +
                        (if (item.submenu != null) ICON_COLUMN else 0) +
                        (item.shortcut?.let { font.width(it) + SizeTokens.TREE_ROW } ?: 0)
            } ?: 0
            return (widest + gutter + INSET * 2).coerceIn(132, 420)
        }

        fun height(items: List<PopupMenuItem>): Int =
            PAD * 2 + items.sumOf { ROW + if (it.separatorBefore) DIVIDER else 0 }

    }

}
