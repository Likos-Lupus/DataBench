package top.likoslupus.databench.client.input

import net.minecraft.client.input.KeyEvent
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.core.editor.EditorCommand
import top.likoslupus.databench.core.editor.EditorController
import top.likoslupus.databench.core.editor.EditorKey

class MinecraftKeyAdapter(
    private val controller: EditorController,
) {

    fun commandFor(event: KeyEvent): EditorCommand? {
        val key = toEditorKey(event.key()) ?: return null
        val control = event.modifiers() and GLFW.GLFW_MOD_CONTROL != 0
        val shift = event.modifiers() and GLFW.GLFW_MOD_SHIFT != 0
        val alt = event.modifiers() and GLFW.GLFW_MOD_ALT != 0
        return controller.keymap.commandFor(key, control, shift, alt)
    }

    fun keyPressed(event: KeyEvent): Boolean {
        val command = commandFor(event)
            ?: return false
        return controller.dispatch(command)
    }

    private fun toEditorKey(key: Int): EditorKey? =
        when (key) {
            GLFW.GLFW_KEY_LEFT -> EditorKey.LEFT
            GLFW.GLFW_KEY_RIGHT -> EditorKey.RIGHT
            GLFW.GLFW_KEY_UP -> EditorKey.UP
            GLFW.GLFW_KEY_DOWN -> EditorKey.DOWN
            GLFW.GLFW_KEY_HOME -> EditorKey.HOME
            GLFW.GLFW_KEY_END -> EditorKey.END
            GLFW.GLFW_KEY_PAGE_UP -> EditorKey.PAGE_UP
            GLFW.GLFW_KEY_PAGE_DOWN -> EditorKey.PAGE_DOWN
            GLFW.GLFW_KEY_BACKSPACE -> EditorKey.BACKSPACE
            GLFW.GLFW_KEY_DELETE -> EditorKey.DELETE
            GLFW.GLFW_KEY_ENTER -> EditorKey.ENTER
            GLFW.GLFW_KEY_TAB -> EditorKey.TAB
            GLFW.GLFW_KEY_A -> EditorKey.A
            GLFW.GLFW_KEY_C -> EditorKey.C
            GLFW.GLFW_KEY_V -> EditorKey.V
            GLFW.GLFW_KEY_X -> EditorKey.X
            GLFW.GLFW_KEY_Y -> EditorKey.Y
            GLFW.GLFW_KEY_Z -> EditorKey.Z
            else -> null
        }

}
