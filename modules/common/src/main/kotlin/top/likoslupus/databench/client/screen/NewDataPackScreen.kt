package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.IdeField
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel

class NewDataPackScreen(
    private val viewModel: WorkbenchViewModel,
    back: Screen,
) : IdeDialog(
    Component.translatable("screen.databench.datapack.new"),
    back,
    444,
    200,
    ActionIcon.DATAPACK,
) {

    private lateinit var nameBox: IdeField
    private var name = "new_pack"
    private var description =
        Component.translatable("screen.databench.datapack.default_description").string
    private val nameLabel = Component.translatable("screen.databench.datapack.name")
    private val descriptionLabel = Component.translatable("screen.databench.datapack.description")

    private val labelHeight get() = font.lineHeight + SpacingTokens.S

    private val row get() = labelHeight + IdeField.HEIGHT + SpacingTokens.L

    override fun layoutPage() {
        super.layoutPage()
        nameBox = inputField(contentX, contentY + labelHeight, contentWidth, nameLabel) {
            setMaxLength(120)
            value = name
            setHighlightPos(0)
            setResponder {
                name = it
                invalid = false
            }
        }
        inputField(contentX, contentY + row + labelHeight, contentWidth, descriptionLabel) {
            setMaxLength(256)
            value = description
            setResponder { description = it }
        }
        footer(Component.translatable("screen.databench.datapack.create"), ::create)
        setInitialFocus(nameBox)
    }

    override fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractPage(extractor, mouseX, mouseY, partialTick)
        label(extractor, nameLabel.string, contentX, contentY, contentWidth)
        label(extractor, descriptionLabel.string, contentX, contentY + row, contentWidth)
        val profile = MinecraftVersionProfile.current
        val hint = if (nameBox.invalid) {
            Component.translatable("screen.databench.datapack.invalid_name")
        } else {
            Component.translatable(
                "screen.databench.datapack.format",
                profile.minecraftVersion,
                profile.dataPackFormat.toString(),
            )
        }
        val color = if (nameBox.invalid) ColorTokens.ERROR else ColorTokens.TEXT_SECONDARY
        font.split(hint, contentWidth).take(2).forEachIndexed { index, line ->
            extractor.text(
                font,
                line,
                contentX,
                contentY + 2 * row + index * labelHeight,
                color,
                false,
            )
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (focused is IdeField &&
            (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)
        ) {
            create()
            return true
        }
        return super.keyPressed(event)
    }

    private fun create() {
        val id = name.trim()
        if (PackId.parse(id) == null || !Regex("[a-z0-9_.-]+").matches(id)) {
            nameBox.invalid = true
            setInitialFocus(nameBox)
            return
        }
        viewModel.dispatch(WorkbenchIntent.CreateDataPack(id, description.trim()))
        onClose()
    }

}
