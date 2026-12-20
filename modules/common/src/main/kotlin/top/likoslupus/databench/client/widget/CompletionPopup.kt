package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.Surface
import top.likoslupus.databench.language.completion.CompletionKind
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.workbench.WorkbenchIntelligence
import top.likoslupus.databench.presentation.workbench.WorkbenchRect

internal class CompletionPopup(
    private val model: WorkbenchIntelligence,
) {

    private var bounds: WorkbenchRect? = null
    private var first = 0
    private var count = 0
    private var hoverOffset: Int? = null
    private var hoverSince = 0L
    private var hoverAt = 0 to 0

    fun hover(widget: CodeEditorWidget?, mouseX: Int, mouseY: Int, now: Long) {
        val offset = if (model.items.isEmpty()) widget?.offsetAt(mouseX, mouseY) else null
        if (offset != hoverOffset) {
            model.clearHover()
            hoverOffset = offset
            hoverSince = now
            hoverAt = mouseX to mouseY
        } else if (offset != null && now - hoverSince > 550) {
            hoverSince = Long.MAX_VALUE
            model.showDocumentation(offset)
        }
    }

    fun key(event: KeyEvent): Boolean {
        if (model.items.isEmpty()) return false
        when (event.key()) {
            GLFW.GLFW_KEY_UP -> model.move(-1)
            GLFW.GLFW_KEY_DOWN -> model.move(1)
            GLFW.GLFW_KEY_PAGE_UP -> model.move(-count)
            GLFW.GLFW_KEY_PAGE_DOWN -> model.move(count)
            GLFW.GLFW_KEY_TAB, GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> model.commit()
            GLFW.GLFW_KEY_ESCAPE -> model.dismiss()
            else -> return false
        }
        return true
    }

    fun click(x: Int, y: Int): Boolean {
        val box = bounds
        if (box != null && box.contains(x, y) && model.items.isNotEmpty()) {
            val offset = y - box.y - PAD
            if (offset in 0 until count * ROW) model.commit(first + offset / ROW)
            return true
        }
        model.dismiss()
        return false
    }

    fun scroll(x: Int, y: Int, delta: Double): Boolean {
        if (model.items.isEmpty() || bounds?.contains(x, y) != true) return false
        model.move(if (delta > 0) -1 else 1)
        return true
    }

    fun render(
        g: GuiGraphicsExtractor,
        font: Font,
        widget: CodeEditorWidget?,
        width: Int,
        height: Int,
    ) {
        bounds = null
        if (widget == null || width < 96 || height < 60) return
        val items = model.items
        if (items.isEmpty()) {
            model.documentation?.let { text ->
                val w = minOf(320, width - 12)
                val lines =
                    font.split(Component.literal(text), w - 16).take(minOf(9, (height - 24) / 13))
                val h = lines.size * 13 + 12
                val left = hoverAt.first.coerceIn(0, width - w)
                val top = (hoverAt.second + 14).coerceIn(0, height - h)
                g.nextStratum()
                Surface.fill(g, left, top, w, h, ColorTokens.PANEL)
                Surface.outline(g, left, top, w, h, ColorTokens.BORDER_STRONG)
                lines.forEachIndexed { i, line ->
                    g.text(font, line, left + 8, top + 6 + i * 13, ColorTokens.TEXT_PRIMARY, false)
                }
            }
            return
        }
        val (cx, cy) = widget.caretPoint()
        val w = minOf(340, width - 8)
        val selected = model.selected.coerceIn(items.indices)
        val detail = items[selected].documentation.ifBlank { items[selected].detail }
        val docs = font.split(Component.literal(detail), w - 16).take(if (height >= 180) 3 else 1)
        val footer = if (docs.isEmpty()) 0 else docs.size * 12 + 10
        val below = height - cy - 18
        val above = cy - 4
        count =
            minOf(items.size, 9, ((maxOf(above, below) - footer - 2 * PAD) / ROW).coerceAtLeast(1))
        first = first.coerceIn(
            (selected - count + 1).coerceAtLeast(0),
            minOf(selected, items.size - count)
        )
        val h = count * ROW + 2 * PAD + footer
        val x = (cx - 22).coerceIn(4, width - w - 4)
        val y = (if (below >= h || below > above) cy + 15 else cy - h - 3).coerceIn(
            0,
            (height - h).coerceAtLeast(0)
        )
        bounds = WorkbenchRect(x, y, w, h)
        g.nextStratum()
        Surface.fill(g, x, y, w, h, ColorTokens.PANEL)
        Surface.outline(g, x, y, w, h, ColorTokens.BORDER_STRONG)
        repeat(count) { row ->
            val index = first + row
            val item = items[index]
            val top = y + PAD + row * ROW
            if (index == selected)
                Surface.fill(g, x + PAD, top, w - 2 * PAD, ROW, ColorTokens.SELECTION)
            val icon = when (item.kind) {
                CompletionKind.COMMAND, CompletionKind.SNIPPET -> ActionIcon.CODE
                CompletionKind.FUNCTION -> ActionIcon.FUNCTION
                CompletionKind.TAG, CompletionKind.PROPERTY, CompletionKind.VALUE -> ActionIcon.JSON
                CompletionKind.NAMESPACE -> ActionIcon.FOLDER
                else -> ActionIcon.PACK
            }
            IconRenderer.draw(g, icon, x + 7, top + 2)
            val label = font.ellipsize(item.label, w - 38)
            val type = if (item.kind == CompletionKind.COMMAND && item.detail == "command") {
                Component.translatable("screen.databench.completion.command").string
            } else item.detail
            val info = font.ellipsize(type, w - 54 - font.width(label))
            val baseline = top + (ROW - font.lineHeight) / 2
            g.text(font, label, x + 27, baseline, ColorTokens.TEXT_PRIMARY, false)
            g.text(
                font,
                info,
                x + w - 12 - font.width(info),
                baseline,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        if (items.size > count) {
            val start = y + PAD + first * count * ROW / items.size
            g.fill(
                x + w - 5,
                start,
                x + w - 2,
                start + maxOf(3, count * count * ROW / items.size),
                ColorTokens.SCROLLBAR,
            )
        }
        if (footer > 0) {
            g.fill(
                x + PAD,
                y + h - footer,
                x + w - PAD,
                y + h - footer + 1,
                ColorTokens.BORDER_STRONG,
            )
            docs.forEachIndexed { i, line ->
                g.text(
                    font,
                    line,
                    x + 8,
                    y + h - footer + 6 + i * 12,
                    ColorTokens.TEXT_SECONDARY,
                    false,
                )
            }
        }
    }

    private companion object {

        const val ROW = 20
        const val PAD = 4

    }

}
