package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

class NewDataPackScreen(
    private val viewModel: WorkbenchViewModel,
    private val back: Screen,
) : Screen(Component.translatable("screen.databench.datapack.new")) {

    private lateinit var nameBox: EditBox
    private lateinit var descriptionBox: EditBox
    private var error: String? = null

    override fun init() {
        val boxWidth = minOf(420, width - 48)
        val left = (width - boxWidth) / 2
        nameBox = EditBox(
            font,
            left, height / 2 - 28,
            boxWidth,
            18,
            Component.empty()
        )
        nameBox.setMaxLength(120)
        nameBox.value = "new_pack"
        nameBox.isBordered = false
        nameBox.setTextColor(ColorTokens.TEXT_PRIMARY)
        addRenderableWidget(nameBox)

        descriptionBox = EditBox(
            font,
            left, height / 2 + 10,
            boxWidth,
            18,
            Component.empty()
        )
        descriptionBox.setMaxLength(256)
        descriptionBox.value = Component.translatable("screen.databench.datapack.default_description").string
        descriptionBox.isBordered = false
        descriptionBox.setTextColor(ColorTokens.TEXT_PRIMARY)
        addRenderableWidget(descriptionBox)

        addRenderableWidget(
            FlatButton(
                x = width / 2 - 120,
                y = height / 2 + 58,
                width = 110,
                height = 20,
                label = Component.translatable("gui.cancel"),
                font = font,
                onPress = { close() },
            )
        )
        addRenderableWidget(
            FlatButton(
                x = width / 2 + 10,
                y = height / 2 + 58,
                width = 110,
                height = 20,
                label = Component.translatable("screen.databench.datapack.create"),
                font = font,
                onPress = ::create,
            )
        )
        setInitialFocus(nameBox)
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
        val boxWidth = minOf(420, width - 48)
        val left = (width - boxWidth) / 2
        extractor.fill(
            left, height / 2 - 28,
            left + boxWidth, height / 2 - 10,
            ColorTokens.PANEL
        )
        extractor.outline(
            left, height / 2 - 28,
            boxWidth,
            18,
            ColorTokens.BORDER
        )
        extractor.fill(
            left, height / 2 + 10,
            left + boxWidth, height / 2 + 28,
            ColorTokens.PANEL
        )
        extractor.outline(
            left, height / 2 + 10,
            boxWidth,
            18,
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
        extractor.centeredText(
            font,
            title,
            width / 2, height / 2 - 66,
            ColorTokens.TEXT_PRIMARY
        )
        val left = (width - minOf(420, width - 48)) / 2
        extractor.text(
            font,
            Component.translatable("screen.databench.datapack.name"),
            left, height / 2 - 42,
            ColorTokens.TEXT_SECONDARY,
        )
        extractor.text(
            font,
            Component.translatable("screen.databench.datapack.description"),
            left, height / 2 - 4,
            ColorTokens.TEXT_SECONDARY,
        )
        extractor.text(
            font,
            error ?: Component.translatable("screen.databench.datapack.format").string,
            left, height / 2 + 40,
            if (error != null) ColorTokens.ERROR else ColorTokens.TEXT_DISABLED,
        )
    }

    override fun keyPressed(event: KeyEvent): Boolean =
        if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
            create()
            true
        } else {
            super.keyPressed(event)
        }

    override fun onClose() {
        close()
    }

    override fun isPauseScreen(): Boolean =
        false

    private fun create() {
        val name = nameBox.value.trim()
        if (PackId.parse(name) == null || !Regex("[a-z0-9_.-]+").matches(name)) {
            error = Component.translatable("screen.databench.datapack.invalid_name").string
            return
        }
        viewModel.dispatch(WorkbenchIntent.CreateDataPack(name, descriptionBox.value.trim()))
        close()
    }

    private fun close() {
        minecraft.execute { minecraft.setScreen(back) }
    }

}
