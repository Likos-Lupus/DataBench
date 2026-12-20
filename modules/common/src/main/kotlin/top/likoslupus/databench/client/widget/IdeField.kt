package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.presentation.action.ActionIcon

class IdeField(
    private val uiFont: Font,
    left: Int,
    top: Int,
    fieldWidth: Int,
    label: Component,
    private val icon: ActionIcon? = null,
    private val fieldHeight: Int = HEIGHT,
) : EditBox(uiFont, left, top, fieldWidth, fieldHeight, label) {

    private val inset =
        if (icon == null) SpacingTokens.M else SizeTokens.ICON_NORMAL + SpacingTokens.L
    private val topInset = (fieldHeight - uiFont.lineHeight) / 2

    private val frameLeft get() = x - inset

    private val frameTop get() = y - topInset

    private val frameWidth get() = width + inset + SpacingTokens.M

    var invalid = false
    var placeholder: Component? = null

    init {
        isBordered = false
        setTextShadow(false)
        setTextColor(ColorTokens.TEXT_PRIMARY)
        setTextColorUneditable(ColorTokens.TEXT_DISABLED)
        place(left, top, fieldWidth)
    }

    fun place(left: Int, top: Int, fieldWidth: Int) {
        val innerWidth = (fieldWidth - inset - SpacingTokens.M).coerceAtLeast(1)
        if (width != innerWidth) {
            setWidth(innerWidth)
            cursorPosition = cursorPosition
        }
        if (x != left + inset) x = left + inset
        if (y != top + topInset) y = top + topInset
    }

    override fun isMouseOver(mouseX: Double, mouseY: Double): Boolean =
        visible && mouseX >= frameLeft && mouseX < frameLeft + frameWidth &&
                mouseY >= frameTop && mouseY < frameTop + fieldHeight

    override fun extractWidgetRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        val border = when {
            invalid -> ColorTokens.ERROR
            active && isFocused -> ColorTokens.FOCUS
            isMouseOver(mouseX.toDouble(), mouseY.toDouble()) -> ColorTokens.TEXT_SECONDARY
            else -> ColorTokens.BORDER_STRONG
        }
        Surface.fill(extractor, frameLeft, frameTop, frameWidth, fieldHeight, ColorTokens.INPUT)
        Surface.outline(extractor, frameLeft, frameTop, frameWidth, fieldHeight, border)
        if (icon != null) {
            val iconY = frameTop + (fieldHeight - SizeTokens.ICON_NORMAL) / 2
            IconRenderer.draw(extractor, icon, frameLeft + SpacingTokens.S, iconY)
        }
        if (value.isEmpty()) placeholder?.let {
            val hint = uiFont.plainSubstrByWidth(it.string, width)
            extractor.text(uiFont, hint, x + 1, y, ColorTokens.TEXT_SECONDARY, false)
        }
        super.extractWidgetRenderState(extractor, mouseX, mouseY, partialTick)
    }

    companion object {

        const val HEIGHT = 22

    }

}
