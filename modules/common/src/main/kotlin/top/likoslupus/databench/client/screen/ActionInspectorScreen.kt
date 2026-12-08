package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.ToolWindowList
import top.likoslupus.databench.client.widget.ToolWindowRow
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

class ActionInspectorScreen(
    private val viewModel: WorkbenchViewModel,
    private val back: Screen,
) : Screen(Component.translatable("screen.databench.actions")) {

    override fun init() {
        addRenderableWidget(
            ToolWindowList(
                x = SpacingTokens.XXL,
                y = 44,
                width = (width - SpacingTokens.XXL * 2).coerceAtLeast(120),
                height = (height - 90).coerceAtLeast(40),
                rowsProvider = {
                    viewModel.state.actionStates.values.map {
                        ToolWindowRow(
                            label = UiText(
                                "screen.databench.actions.row",
                                it.id.value,
                                it.shortcut ?: "-",
                                if (it.enabled) "enabled" else "disabled",
                            ),
                            detail = it.availability.reason?.key,
                            icon = it.action.icon,
                            enabled = it.enabled,
                        )
                    }
                },
                emptyText = UiText("screen.databench.actions.empty"),
                font = font,
                onActivate = {},
            )
        )
        addRenderableWidget(
            FlatButton(
                x = width - 120,
                y = height - 38,
                width = 104,
                height = 20,
                label = Component.translatable("gui.done"),
                font = font,
                onPress = { minecraft.execute { minecraft.setScreen(back) } },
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
            0, 0,
            width, height,
            ColorTokens.BACKGROUND
        )
        extractor.fill(
            0, 0,
            width, 32,
            ColorTokens.PANEL
        )
        extractor.fill(
            0, 32,
            width, 33,
            ColorTokens.BORDER
        )
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)
        extractor.text(
            font,
            title,
            SpacingTokens.XXL, 11,
            ColorTokens.TEXT_PRIMARY
        )
    }

    override fun isPauseScreen(): Boolean =
        false

}
