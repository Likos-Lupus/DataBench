package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.widget.FlatButton

class WorkspaceMessageScreen(
    title: Component,
    private val message: Component,
    private val back: Screen?,
) : Screen(title) {

    override fun init() {
        addRenderableWidget(
            FlatButton(
                x = width / 2 - 55,
                y = height / 2 + 32,
                width = 110,
                height = 20,
                label = Component.translatable("gui.ok"),
                font = font,
                onPress = { minecraft.setScreen(back) },
            )
        )
    }

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(
            0,
            0,
            width,
            height,
            DataBenchTheme.BACKGROUND
        )
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(
            extractor,
            mouseX,
            mouseY,
            partialTick
        )
        extractor.centeredText(
            font,
            title,
            width / 2,
            height / 2 - 30,
            DataBenchTheme.TEXT
        )
        extractor.centeredText(
            font,
            message,
            width / 2,
            height / 2 - 8,
            DataBenchTheme.TEXT_MUTED
        )
    }

    override fun onClose() {
        minecraft.setScreen(back)
    }

    override fun isPauseScreen(): Boolean =
        true

}
