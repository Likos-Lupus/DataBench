package top.likoslupus.databench.client.theme

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.presentation.action.ActionIcon

class ThemePreviewScreen : Screen(Component.translatable("screen.databench.theme.preview")) {

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, ColorTokens.BACKGROUND)
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)
        extractor.text(font, title, SpacingTokens.XXL, 16, ColorTokens.TEXT_PRIMARY)
        val swatches = listOf(
            "Background" to ColorTokens.BACKGROUND,
            "Panel" to ColorTokens.PANEL,
            "Panel secondary" to ColorTokens.PANEL_SECONDARY,
            "Border" to ColorTokens.BORDER,
            "Accent" to ColorTokens.ACCENT,
            "Selection" to ColorTokens.SELECTION,
            "Hover" to ColorTokens.HOVER,
            "Error" to ColorTokens.ERROR,
            "Warning" to ColorTokens.WARNING,
            "Success" to ColorTokens.SUCCESS,
        )
        var x = SpacingTokens.XXL
        var y = 40
        swatches.forEach { (label, color) ->
            extractor.fill(x, y, x + 56, y + 28, color)
            extractor.outline(x, y, 56, 28, ColorTokens.BORDER_STRONG)
            extractor.text(font, label, x, y + 32, ColorTokens.TEXT_SECONDARY)
            x += 92
            if (x + 64 > width) {
                x = SpacingTokens.XXL
                y += 62
            }
        }

        y += 62
        extractor.text(
            font,
            "CJK: 数据包编辑器 函数 标签 项目",
            SpacingTokens.XXL,
            y,
            ColorTokens.TEXT_PRIMARY,
        )
        extractor.text(
            font,
            "Code: function example:tick { say hello }",
            SpacingTokens.XXL,
            y + 16,
            ColorTokens.TEXT_PRIMARY,
        )

        y += 44
        ActionIcon.entries.forEachIndexed { index, icon ->
            val ix = SpacingTokens.XXL + (index % 12) * 28
            val iy = y + (index / 12) * 28
            IconRenderer.draw(extractor, icon, ix, iy)
        }
    }

    override fun isPauseScreen(): Boolean =
        false

}
