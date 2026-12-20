package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.AbstractWidget
import net.minecraft.client.gui.narration.NarrationElementOutput
import net.minecraft.client.input.KeyEvent
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.presentation.action.ActionIcon

class FlatButton(
    x: Int,
    y: Int,
    width: Int,
    height: Int,
    label: Component,
    private val font: Font,
    private var onPress: (() -> Unit)?,
    private val centered: Boolean = true,
    private val showBackground: Boolean = true,
    private val danger: Boolean = false,
    private val primary: Boolean = false,
    private val icon: ActionIcon? = null,
    private val selected: () -> Boolean = { false },
) : AbstractWidget(x, y, width, height, label) {

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) {
        if (active) onPress?.invoke()
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (!active || !visible) return false
        when (event.key()) {
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER, GLFW.GLFW_KEY_SPACE -> onPress?.invoke()
            else -> return false
        }
        return true
    }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val background = when {
            !active -> if (showBackground) ColorTokens.PANEL_SECONDARY else null
            danger && isHovered -> ColorTokens.ERROR
            primary && !danger -> if (isHovered) ColorTokens.FOCUS else ColorTokens.ACCENT
            selected() -> ColorTokens.SELECTION
            isHovered -> ColorTokens.HOVER_STRONG
            showBackground -> ColorTokens.PANEL
            else -> null
        }
        background?.let { Surface.fill(extractor, x, y, width, height, it) }
        if (active && showBackground && height >= 18) {
            extractor.fill(x + 1, y + height - 2, x + width - 1, y + height - 1, 0x44000000)
            if (primary) extractor.fill(x + 1, y, x + width - 1, y + 1, 0x33FFFFFF)
        }
        val border = when {
            active && danger -> ColorTokens.ERROR
            showBackground && !primary -> ColorTokens.BORDER_STRONG
            else -> null
        }
        border?.let { Surface.outline(extractor, x, y, width, height, it) }
        if (isFocused && active) {
            Surface.outline(extractor, x - 1, y - 1, width + 2, height + 2, ColorTokens.FOCUS)
        }
        if (icon != null) {
            val size = SizeTokens.ICON_NORMAL
            IconRenderer.draw(extractor, icon, x + (width - size) / 2, y + (height - size) / 2)
            return
        }
        val color = when {
            !active -> ColorTokens.TEXT_DISABLED
            danger && isHovered -> ColorTokens.BACKGROUND
            danger -> ColorTokens.ERROR
            else -> ColorTokens.TEXT_PRIMARY
        }
        val value =
            font.plainSubstrByWidth(message.string, (width - SpacingTokens.L).coerceAtLeast(1))
        val labelX = x + if (centered) (width - font.width(value)) / 2 else SpacingTokens.L
        extractor.text(font, value, labelX, y + (height - font.lineHeight) / 2, color, false)
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) =
        defaultButtonNarrationText(output)

    fun setOnPress(action: (() -> Unit)?) {
        onPress = action
    }

}
