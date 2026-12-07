package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.widget.FlatButton

class WorkspaceUnavailableScreen(
    private val reason: Reason,
    private val detail: String? = null,
) : Screen(Component.translatable("screen.databench.workspace.title")) {

    enum class Reason {

        NO_WORLD,
        REMOTE_SERVER,
        ERROR,

    }

    override fun init() {
        addRenderableWidget(
            FlatButton(
                x = width / 2 - 60,
                y = height / 2 + 28,
                width = 120,
                height = 20,
                label = Component.translatable("gui.done"),
                font = font,
                onPress = { minecraft.setScreen(null) },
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
            height / 2 - 38,
            DataBenchTheme.TEXT
        )
        val message = Component.translatable(
            when (reason) {
                Reason.NO_WORLD -> "screen.databench.workspace.no_world"
                Reason.REMOTE_SERVER -> "screen.databench.workspace.remote"
                Reason.ERROR -> "screen.databench.workspace.error"
            }
        )
        extractor.centeredText(
            font,
            message,
            width / 2,
            height / 2 - 16,
            DataBenchTheme.TEXT_MUTED
        )
        detail?.let {
            extractor.centeredText(
                font,
                Component.literal(it),
                width / 2,
                height / 2 + 2,
                DataBenchTheme.ERROR
            )
        }
    }

    override fun isPauseScreen(): Boolean =
        false

}
