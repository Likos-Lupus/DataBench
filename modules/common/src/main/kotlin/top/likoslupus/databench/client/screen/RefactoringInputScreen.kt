package top.likoslupus.databench.client.screen

import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.widget.IdeField
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.workbench.WorkbenchEffect

internal class RefactoringInputScreen(
    back: DataBenchScreen,
    private val input: WorkbenchEffect.Input,
) : IdeDialog(input.title.toComponent(), back, 440, 128, ActionIcon.RENAME) {

    private var current = input.initial

    override fun layoutPage() {
        super.layoutPage()
        val field = inputField(contentX, contentY + 4, contentWidth, title) {
            setMaxLength(1024)
            value = current
            setHighlightPos(0)
        }
        val button = footer(Component.translatable("screen.databench.preview"), ::submit)
        button.active = current.isNotBlank()
        field.setResponder {
            current = it
            button.active = it.isNotBlank()
        }
        setInitialFocus(field)
    }

    private fun submit() {
        if (current.isBlank()) return
        onClose()
        input.submit(current)
    }

    override fun keyPressed(event: KeyEvent): Boolean {
        if (focused is IdeField &&
            (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER)
        ) {
            submit()
            return true
        }
        return super.keyPressed(event)
    }

}
