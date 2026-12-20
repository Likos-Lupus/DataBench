package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.client.widget.IdeField
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

class PathInputScreen(
    private val mode: Mode,
    private val packId: PackId,
    initial: String,
    private val source: WorkspacePath? = null,
    back: Screen?,
    private val onSubmit: (String, (UiMessage?) -> Unit) -> Unit,
) : IdeDialog(Component.translatable(mode.key), back, 464, 164, mode.icon) {

    enum class Mode(val key: String, val icon: ActionIcon) {

        NEW("action.databench.file.new", ActionIcon.NEW),
        RENAME("screen.databench.rename", ActionIcon.RENAME),
        MOVE("screen.databench.move", ActionIcon.FOLDER),

    }

    private lateinit var editBox: IdeField
    private lateinit var applyButton: FlatButton
    private var pending = false
    private var errorMessage: UiMessage? = null
    private var value = initial

    private val fieldY get() = contentY + font.lineHeight + SpacingTokens.M

    override fun layoutPage() {
        super.layoutPage()
        editBox = inputField(contentX, fieldY, contentWidth, title) {
            setMaxLength(512)
            value = this@PathInputScreen.value
            if (mode == Mode.RENAME) {
                val fileStart = value.lastIndexOf('/') + 1
                val end = value.lastIndexOf('.').takeIf { it > fileStart } ?: value.length
                moveCursorTo(fileStart, false)
                moveCursorTo(end, true)
            }
            setResponder {
                this@PathInputScreen.value = it
                errorMessage = null
            }
        }
        applyButton = footer(Component.translatable("screen.databench.apply"), ::submit)
        setPending(pending)
        setInitialFocus(editBox)
    }

    override fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        editBox.invalid = errorMessage != null
        super.extractPage(extractor, mouseX, mouseY, partialTick)
        val pack = Component.translatable("screen.databench.pack", packId.value)
        label(extractor, pack.string, contentX, contentY, contentWidth)
        val hint =
            errorMessage?.toComponent() ?: Component.translatable("screen.databench.path_hint")
        val color = if (errorMessage == null) ColorTokens.TEXT_SECONDARY else ColorTokens.ERROR
        val hintY = fieldY + IdeField.HEIGHT + SpacingTokens.L
        val lineHeight = font.lineHeight + SpacingTokens.XS
        val lines = font.split(hint, contentWidth)
        val max = ((footerY - hintY) / lineHeight).coerceAtLeast(1)
        lines.take(max).forEachIndexed { i, text ->
            extractor.text(font, text, contentX, hintY + i * lineHeight, color, false)
        }
        if (lines.size > max &&
            mouseY in hintY..<footerY &&
            mouseX in contentX..<contentX + contentWidth
        ) {
            tooltip(extractor, hint, mouseX, mouseY)
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (editBox.isFocused &&
            (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)
        ) {
            submit()
            return true
        }
        return super.keyPressed(event)
    }

    private fun setPending(value: Boolean) {
        pending = value
        editBox.setEditable(!pending)
        applyButton.active = !pending
    }

    private fun submit() {
        if (pending || (mode != Mode.NEW && source == null)) return
        val raw = value.trim()
        if (raw.isEmpty()) {
            errorMessage = UiMessage(UiText("screen.databench.path_required"))
            return
        }
        setPending(true)
        onSubmit(raw) { message ->
            setPending(false)
            if (message == null) onClose() else errorMessage = message
        }
    }

}
