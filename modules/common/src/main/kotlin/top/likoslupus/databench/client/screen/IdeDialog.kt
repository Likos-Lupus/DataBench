package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.IdeField
import top.likoslupus.databench.client.widget.ellipsize
import top.likoslupus.databench.presentation.action.ActionIcon

abstract class IdeDialog(
    title: Component,
    back: Screen?,
    private val preferredWidth: Int,
    private val preferredHeight: Int,
    private val icon: ActionIcon,
    private val footerHeight: Int = 40,
) : ScaledScreen(title, back) {

    override val overlay = back is ScaledScreen
    private val fields = mutableMapOf<Component, IdeField>()

    protected val panelWidth
        get() = minOf(preferredWidth, width - SpacingTokens.XXL).coerceAtLeast(1)

    protected open val panelHeight
        get() = minOf(preferredHeight, height - SpacingTokens.XXL).coerceAtLeast(1)

    protected val panelX get() = (width - panelWidth) / 2

    protected val panelY get() = (height - panelHeight) / 2

    protected val contentX get() = panelX + SpacingTokens.XL

    protected val contentY get() = panelY + HEADER + SpacingTokens.L

    protected val contentWidth get() = panelWidth - SpacingTokens.XL * 2

    protected val contentHeight get() = footerY - contentY - SpacingTokens.L

    protected val footerY get() = panelY + panelHeight - footerHeight

    override fun layoutPage() {
        addRenderableWidget(
            FlatButton(
                panelX + panelWidth - HEADER,
                panelY + (HEADER - BUTTON) / 2,
                BUTTON,
                BUTTON,
                Component.translatable("gui.close"),
                font,
                ::onClose,
                showBackground = false,
                icon = ActionIcon.CLOSE,
            )
        )
    }

    protected fun inputField(
        left: Int,
        top: Int,
        width: Int,
        label: Component,
        icon: ActionIcon? = null,
        initialize: IdeField.() -> Unit = {},
    ): IdeField {
        val field = fields.getOrPut(label) {
            IdeField(font, left, top, width, label, icon).apply(initialize)
        }
        field.place(left, top, width)
        return addRenderableWidget(field)
    }

    protected fun footer(
        primary: Component,
        onPrimary: () -> Unit,
        cancel: Boolean = true,
        danger: Boolean = false,
        onApply: (() -> Unit)? = null,
        applyLabel: Component = Component.translatable("screen.databench.settings.apply"),
    ): FlatButton {
        val count = 1 + (if (cancel) 1 else 0) + (if (onApply != null) 1 else 0)
        val gap = SpacingTokens.L
        val maxWidth = (contentWidth - (count - 1) * gap) / count
        var right = contentX + contentWidth
        fun button(label: Component, action: () -> Unit, main: Boolean = false): FlatButton {
            val width =
                (font.width(label) + SpacingTokens.XL * 2).coerceAtLeast(70).coerceAtMost(maxWidth)
            val left = right - width
            right = left - gap
            return addRenderableWidget(
                FlatButton(
                    left,
                    footerY + (footerHeight - BUTTON) / 2,
                    width,
                    BUTTON,
                    label,
                    font,
                    action,
                    primary = main,
                    danger = danger && main,
                )
            )
        }
        if (onApply != null) button(applyLabel, onApply)
        if (cancel) {
            val cancelButton = button(Component.translatable("gui.cancel"), ::onClose)
            if (danger) setInitialFocus(cancelButton)
        }
        return button(primary, onPrimary, main = true)
    }

    override fun extractPageBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, if (overlay) SCRIM else ColorTokens.BACKGROUND)
        Surface.fill(extractor, panelX + 2, panelY + 3, panelWidth, panelHeight, SHADOW)
        Surface.fill(extractor, panelX, panelY, panelWidth, panelHeight, ColorTokens.PANEL)
        Surface.outline(
            extractor,
            panelX,
            panelY,
            panelWidth,
            panelHeight,
            ColorTokens.BORDER_STRONG,
        )
        divider(extractor, panelY + HEADER)
        if (footerHeight > 0) divider(extractor, footerY)
        IconRenderer.draw(extractor, icon, contentX, panelY + (HEADER - SizeTokens.ICON_NORMAL) / 2)
        val caption =
            font.plainSubstrByWidth(title.string, (contentWidth - HEADER * 2).coerceAtLeast(1))
        extractor.text(
            font,
            caption,
            contentX + SizeTokens.ICON_NORMAL + SpacingTokens.M,
            panelY + (HEADER - font.lineHeight) / 2,
            ColorTokens.TEXT_PRIMARY,
            false,
        )
    }

    protected fun divider(extractor: GuiGraphicsExtractor, y: Int) {
        extractor.fill(panelX + 1, y, panelX + panelWidth - 1, y + 1, ColorTokens.BORDER)
    }

    protected fun label(
        extractor: GuiGraphicsExtractor,
        value: String,
        x: Int,
        y: Int,
        available: Int,
        color: Int = ColorTokens.TEXT_PRIMARY,
    ) {
        extractor.text(font, font.ellipsize(value, available), x, y, color, false)
    }

    protected companion object {

        const val HEADER = 30
        const val BUTTON = 22
        const val SCRIM = 0x70000000
        const val SHADOW = 0x40000000

    }

}
