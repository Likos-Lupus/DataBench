package top.likoslupus.databench.client.theme

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.screen.IdeDialog
import top.likoslupus.databench.client.widget.ScrollDrag
import top.likoslupus.databench.client.widget.ScrollTrack
import top.likoslupus.databench.client.widget.WheelSteps
import top.likoslupus.databench.presentation.action.ActionIcon

class ThemePreviewScreen(back: Screen? = null) : IdeDialog(
    Component.translatable("screen.databench.theme.preview"),
    back,
    650,
    440,
    ActionIcon.SETTINGS,
) {

    private val swatches = listOf(
        "Background" to ColorTokens.BACKGROUND,
        "Panel" to ColorTokens.PANEL,
        "Secondary" to ColorTokens.PANEL_SECONDARY,
        "Border" to ColorTokens.BORDER,
        "Accent" to ColorTokens.ACCENT,
        "Selection" to ColorTokens.SELECTION,
        "Hover" to ColorTokens.HOVER,
        "Error" to ColorTokens.ERROR,
        "Warning" to ColorTokens.WARNING,
        "Success" to ColorTokens.SUCCESS,
    )
    private var scroll = 0
    private val wheel = WheelSteps()
    private val drag = ScrollDrag()

    private val columns get() = ((contentWidth - 12) / 84).coerceAtLeast(1)

    private val paletteHeight get() = (swatches.size + columns - 1) / columns * 48

    private val iconsPerRow get() = ((contentWidth - 12) / 28).coerceAtLeast(1)

    private val total: Int
        get() {
            val rows = (ActionIcon.entries.size + iconsPerRow - 1) / iconsPerRow
            return paletteHeight + 40 + rows * 28
        }

    private val track
        get() = ScrollTrack(
            contentX + contentWidth,
            contentY,
            contentHeight,
            contentHeight,
            total,
            scroll,
        )

    override fun layoutPage() {
        super.layoutPage()
        drag.end()
        scroll = scroll.coerceIn(0, track.maximum)
        setInitialFocus(footer(Component.translatable("gui.done"), ::onClose, cancel = false))
    }

    override fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractPage(extractor, mouseX, mouseY, partialTick)
        extractor.enableScissor(
            contentX,
            contentY,
            contentX + contentWidth,
            contentY + contentHeight,
        )
        val top = contentY - scroll
        swatches.forEachIndexed { i, (label, color) ->
            val x = contentX + i % columns * 84
            val y = top + i / columns * 48
            extractor.fill(x, y, x + 76, y + 24, color)
            extractor.outline(x, y, 76, 24, ColorTokens.BORDER_STRONG)
            extractor.text(font, label, x, y + 28, ColorTokens.TEXT_SECONDARY, false)
        }
        val textY = top + paletteHeight
        extractor.text(
            font,
            "CJK  数据包编辑器 函数 标签 项目",
            contentX,
            textY,
            ColorTokens.TEXT_PRIMARY,
            false,
        )
        extractor.text(
            font,
            "function example:tick { say hello }",
            contentX,
            textY + 16,
            ColorTokens.TEXT_PRIMARY,
            false,
        )
        ActionIcon.entries.forEachIndexed { index, icon ->
            val x = contentX + (index % iconsPerRow) * 28
            val y = textY + 40 + (index / iconsPerRow) * 28
            IconRenderer.draw(extractor, icon, x, y)
            if (mouseY in contentY..<contentY + contentHeight &&
                mouseX in x..<x + 20 &&
                mouseY in y..<y + 20
            ) {
                tooltip(extractor, Component.literal(icon.name), mouseX, mouseY)
            }
        }
        extractor.disableScissor()
        track.draw(extractor, track.contains(mouseX, mouseY))
    }

    override fun pageClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean {
        if (event.button() == GLFW.GLFW_MOUSE_BUTTON_LEFT &&
            drag.start(track, event.x().toInt(), event.y().toInt()) { scroll = it }
        ) return true
        return super.pageClicked(event, doubleClick)
    }

    override fun pageDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        drag.move(track, event.y().toInt()) { scroll = it } ||
                super.pageDragged(event, dragX, dragY)

    override fun pageReleased(event: MouseButtonEvent): Boolean =
        drag.end() || super.pageReleased(event)

    override fun pageScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean {
        scroll = (scroll - wheel.take(scrollY * 24)).coerceIn(0, track.maximum)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        scroll = when (event.key()) {
            GLFW.GLFW_KEY_HOME -> 0
            GLFW.GLFW_KEY_END -> track.maximum
            GLFW.GLFW_KEY_PAGE_UP -> scroll - contentHeight
            GLFW.GLFW_KEY_PAGE_DOWN -> scroll + contentHeight
            GLFW.GLFW_KEY_UP -> scroll - 24
            GLFW.GLFW_KEY_DOWN -> scroll + 24
            else -> return super.keyPressed(event)
        }.coerceIn(0, track.maximum)
        return true
    }

}
