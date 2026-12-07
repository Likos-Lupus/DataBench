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
import top.likoslupus.databench.client.theme.DataBenchTheme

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
) : AbstractWidget(x, y, width, height, label) {

    override fun onClick(event: MouseButtonEvent, doubleClick: Boolean) {
        if (!active) return
        onPress?.invoke()
    }

    override fun keyPressed(event: KeyEvent): Boolean =
        when {
            !active -> false

            event.key() == GLFW.GLFW_KEY_ENTER
                    || event.key() == GLFW.GLFW_KEY_KP_ENTER
                    || event.key() == GLFW.GLFW_KEY_SPACE
                -> {
                onPress?.invoke()
                true
            }

            else -> false
        }

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        if (!visible)
            return

        val hovered = isHoveredOrFocused
        val background = when {
            !active -> DataBenchTheme.PANEL
            hovered -> DataBenchTheme.HOVER
            showBackground -> DataBenchTheme.PANEL
            else -> DataBenchTheme.PANEL
        }
        if (showBackground || hovered) {
            extractor.fill(
                x,
                y,
                x + width,
                y + height,
                background
            )
        }
        if (isFocused) {
            extractor.outline(
                x,
                y,
                width,
                height,
                DataBenchTheme.ACCENT
            )
        }

        val color = when {
            !active -> DataBenchTheme.TEXT_DISABLED
            danger -> DataBenchTheme.ERROR
            else -> DataBenchTheme.TEXT
        }

        val textX = if (centered) {
            x + (width - font.width(message)) / 2
        } else {
            x + 6
        }

        extractor.text(
            font,
            message,
            textX,
            y + (height - font.lineHeight) / 2,
            color,
        )
    }

    override fun updateWidgetNarration(output: NarrationElementOutput) {
        output.add(NarratedElementType.TITLE, message)
    }

    fun setOnPress(action: (() -> Unit)?) {
        onPress = action
    }

}
