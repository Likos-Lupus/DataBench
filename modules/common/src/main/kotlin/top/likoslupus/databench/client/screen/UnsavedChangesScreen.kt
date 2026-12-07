package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.Button
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.session.EditorSession

class UnsavedChangesScreen(
    private val session: EditorSession,
) : Screen(Component.translatable("screen.databench.unsaved")) {

    override fun init() {
        val left = width / 2 - 125
        val right = width / 2 + 5
        val buttonY = height / 2 + 20

        addRenderableWidget(
            Button.builder(Component.translatable("screen.databench.unsaved.keep")) {
                minecraft.setScreen(DataBenchScreen(session))
            }.bounds(left, buttonY, 120, 20).build()
        )
        addRenderableWidget(
            Button.builder(Component.translatable("screen.databench.unsaved.discard")) {
                session.reset()
                minecraft.setScreen(null)
            }.bounds(right, buttonY, 120, 20).build()
        )
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)
        extractor.centeredText(
            font,
            title,
            width / 2,
            height / 2 - 30,
            0xFFFFFF
        )
        extractor.centeredText(
            font,
            Component.translatable("screen.databench.unsaved.message"),
            width / 2,
            height / 2 - 10,
            0xA0A0A0,
        )
    }

    override fun onClose() {
        minecraft.setScreen(DataBenchScreen(session))
    }

    override fun isPauseScreen(): Boolean =
        true

}
