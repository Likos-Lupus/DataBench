package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.widget.FlatButton

class ConfirmActionScreen(
    title: Component,
    private val message: Component,
    private val confirmLabel: Component = Component.translatable("gui.ok"),
    private val dangerous: Boolean = false,
    private val onConfirm: () -> Unit,
    private val onCancel: () -> Unit,
) : Screen(title) {

    override fun init() {
        val buttonY = height / 2 + 30
        addRenderableWidget(
            FlatButton(
                x = width / 2 - 120,
                y = buttonY,
                width = 110,
                height = 20,
                label = Component.translatable("gui.cancel"),
                font = font,
                onPress = {
                    onCancel()
                },
            )
        )
        addRenderableWidget(
            FlatButton(
                x = width / 2 + 10,
                y = buttonY,
                width = 110,
                height = 20,
                label = confirmLabel,
                font = font,
                onPress = onConfirm,
                danger = dangerous,
            )
        )
    }

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, DataBenchTheme.BACKGROUND)
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)
        extractor.centeredText(font, title, width / 2, height / 2 - 34, DataBenchTheme.TEXT)
        extractor.centeredText(font, message, width / 2, height / 2 - 12, DataBenchTheme.TEXT_MUTED)
    }

    override fun onClose() {
        onCancel()
    }

    override fun isPauseScreen(): Boolean =
        true

}
