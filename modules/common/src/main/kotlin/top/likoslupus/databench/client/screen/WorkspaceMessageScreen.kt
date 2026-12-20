package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import net.minecraft.util.FormattedCharSequence
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.ScrollDrag
import top.likoslupus.databench.client.widget.ScrollTrack
import top.likoslupus.databench.client.widget.WheelSteps
import top.likoslupus.databench.presentation.action.ActionIcon

open class WorkspaceMessageScreen(
    title: Component,
    private val message: Component,
    back: Screen?,
    icon: ActionIcon = ActionIcon.INFO,
    private val detail: String? = null,
) : IdeDialog(title, back, 420, 360, icon) {

    private var lines: List<FormattedCharSequence> = emptyList()
    private var bodyLines = 0
    private var scroll = 0
    private val wheel = WheelSteps()
    private val drag = ScrollDrag()

    private val track
        get() = ScrollTrack(
            contentX + contentWidth,
            contentY,
            contentHeight,
            capacity,
            lines.size,
            scroll,
        )

    private val lineHeight get() = font.lineHeight + SpacingTokens.S

    private val capacity get() = (contentHeight / lineHeight).coerceAtLeast(1)

    private val maxScroll get() = (lines.size - capacity).coerceAtLeast(0)

    override val panelHeight get() = minOf(super.panelHeight, 100 + lines.size * lineHeight)

    override fun layoutPage() {
        val available = (contentWidth - SpacingTokens.L).coerceAtLeast(1)
        val body = font.split(message, available)
        bodyLines = body.size
        lines = body + (detail?.let { font.split(Component.literal(it), available) } ?: emptyList())
        drag.end()
        scroll = scroll.coerceIn(0, maxScroll)
        super.layoutPage()
        addButtons()
    }

    protected open fun addButtons() {
        setInitialFocus(footer(Component.translatable("gui.ok"), ::onClose, cancel = false))
    }

    override fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractPage(extractor, mouseX, mouseY, partialTick)
        val count = minOf(capacity, lines.size - scroll)
        val top = contentY + (contentHeight - count * lineHeight) / 2 + SpacingTokens.XS
        repeat(count) { i ->
            val color = if (scroll + i < bodyLines) ColorTokens.TEXT_PRIMARY else ColorTokens.ERROR
            extractor.text(font, lines[scroll + i], contentX, top + i * lineHeight, color, false)
        }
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
        if (mouseX < panelX ||
            mouseX >= panelX + panelWidth ||
            mouseY < panelY ||
            mouseY >= footerY
        )
            return false
        scroll = (scroll - wheel.take(scrollY * 3)).coerceIn(0, maxScroll)
        return true
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        val delta = when (event.key()) {
            GLFW.GLFW_KEY_HOME -> -scroll
            GLFW.GLFW_KEY_END -> maxScroll - scroll
            GLFW.GLFW_KEY_UP -> -1
            GLFW.GLFW_KEY_DOWN -> 1
            GLFW.GLFW_KEY_PAGE_UP -> -capacity
            GLFW.GLFW_KEY_PAGE_DOWN -> capacity
            else -> return super.keyPressed(event)
        }
        scroll = (scroll + delta).coerceIn(0, maxScroll)
        return true
    }

    override fun isPauseScreen(): Boolean = true

}
