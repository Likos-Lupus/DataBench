package top.likoslupus.databench.client.input

import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.keymap.KeyStroke
import top.likoslupus.databench.presentation.keymap.KeyToken

object MinecraftShortcutAdapter {

    fun toGesture(key: Int, modifiers: Int): KeyGesture.Chord? {
        val token = tokenFor(key) ?: return null
        return KeyGesture.Chord(
            KeyStroke(
                key = token,
                ctrl = modifiers and GLFW.GLFW_MOD_CONTROL != 0,
                alt = modifiers and GLFW.GLFW_MOD_ALT != 0,
                shift = modifiers and GLFW.GLFW_MOD_SHIFT != 0,
            ),
        )
    }

    fun isShift(key: Int): Boolean =
        key == GLFW.GLFW_KEY_LEFT_SHIFT || key == GLFW.GLFW_KEY_RIGHT_SHIFT

    fun strokeFor(key: Int, modifiers: Int): KeyStroke? =
        toGesture(key, modifiers)?.stroke

    fun isModifier(key: Int): Boolean =
        key == GLFW.GLFW_KEY_LEFT_SHIFT ||
                key == GLFW.GLFW_KEY_RIGHT_SHIFT ||
                key == GLFW.GLFW_KEY_LEFT_CONTROL ||
                key == GLFW.GLFW_KEY_RIGHT_CONTROL ||
                key == GLFW.GLFW_KEY_LEFT_ALT ||
                key == GLFW.GLFW_KEY_RIGHT_ALT

    private fun tokenFor(key: Int): KeyToken? =
        when (key) {
            GLFW.GLFW_KEY_A -> KeyToken.A
            GLFW.GLFW_KEY_B -> KeyToken.B
            GLFW.GLFW_KEY_C -> KeyToken.C
            GLFW.GLFW_KEY_D -> KeyToken.D
            GLFW.GLFW_KEY_E -> KeyToken.E
            GLFW.GLFW_KEY_F -> KeyToken.F
            GLFW.GLFW_KEY_G -> KeyToken.G
            GLFW.GLFW_KEY_H -> KeyToken.H
            GLFW.GLFW_KEY_I -> KeyToken.I
            GLFW.GLFW_KEY_J -> KeyToken.J
            GLFW.GLFW_KEY_K -> KeyToken.K
            GLFW.GLFW_KEY_L -> KeyToken.L
            GLFW.GLFW_KEY_M -> KeyToken.M
            GLFW.GLFW_KEY_N -> KeyToken.N
            GLFW.GLFW_KEY_O -> KeyToken.O
            GLFW.GLFW_KEY_P -> KeyToken.P
            GLFW.GLFW_KEY_Q -> KeyToken.Q
            GLFW.GLFW_KEY_R -> KeyToken.R
            GLFW.GLFW_KEY_S -> KeyToken.S
            GLFW.GLFW_KEY_T -> KeyToken.T
            GLFW.GLFW_KEY_U -> KeyToken.U
            GLFW.GLFW_KEY_V -> KeyToken.V
            GLFW.GLFW_KEY_W -> KeyToken.W
            GLFW.GLFW_KEY_X -> KeyToken.X
            GLFW.GLFW_KEY_Y -> KeyToken.Y
            GLFW.GLFW_KEY_Z -> KeyToken.Z
            GLFW.GLFW_KEY_0 -> KeyToken.DIGIT_0
            GLFW.GLFW_KEY_1 -> KeyToken.DIGIT_1
            GLFW.GLFW_KEY_2 -> KeyToken.DIGIT_2
            GLFW.GLFW_KEY_3 -> KeyToken.DIGIT_3
            GLFW.GLFW_KEY_4 -> KeyToken.DIGIT_4
            GLFW.GLFW_KEY_5 -> KeyToken.DIGIT_5
            GLFW.GLFW_KEY_6 -> KeyToken.DIGIT_6
            GLFW.GLFW_KEY_7 -> KeyToken.DIGIT_7
            GLFW.GLFW_KEY_8 -> KeyToken.DIGIT_8
            GLFW.GLFW_KEY_9 -> KeyToken.DIGIT_9
            GLFW.GLFW_KEY_F1 -> KeyToken.F1
            GLFW.GLFW_KEY_F2 -> KeyToken.F2
            GLFW.GLFW_KEY_F3 -> KeyToken.F3
            GLFW.GLFW_KEY_F4 -> KeyToken.F4
            GLFW.GLFW_KEY_F5 -> KeyToken.F5
            GLFW.GLFW_KEY_F6 -> KeyToken.F6
            GLFW.GLFW_KEY_F7 -> KeyToken.F7
            GLFW.GLFW_KEY_F8 -> KeyToken.F8
            GLFW.GLFW_KEY_F9 -> KeyToken.F9
            GLFW.GLFW_KEY_F10 -> KeyToken.F10
            GLFW.GLFW_KEY_F11 -> KeyToken.F11
            GLFW.GLFW_KEY_F12 -> KeyToken.F12
            GLFW.GLFW_KEY_ESCAPE -> KeyToken.ESCAPE
            GLFW.GLFW_KEY_ENTER, GLFW.GLFW_KEY_KP_ENTER -> KeyToken.ENTER
            GLFW.GLFW_KEY_TAB -> KeyToken.TAB
            GLFW.GLFW_KEY_SPACE -> KeyToken.SPACE
            GLFW.GLFW_KEY_LEFT -> KeyToken.LEFT
            GLFW.GLFW_KEY_RIGHT -> KeyToken.RIGHT
            GLFW.GLFW_KEY_UP -> KeyToken.UP
            GLFW.GLFW_KEY_DOWN -> KeyToken.DOWN
            GLFW.GLFW_KEY_HOME -> KeyToken.HOME
            GLFW.GLFW_KEY_END -> KeyToken.END
            GLFW.GLFW_KEY_PAGE_UP -> KeyToken.PAGE_UP
            GLFW.GLFW_KEY_PAGE_DOWN -> KeyToken.PAGE_DOWN
            GLFW.GLFW_KEY_DELETE -> KeyToken.DELETE
            GLFW.GLFW_KEY_BACKSPACE -> KeyToken.BACKSPACE
            GLFW.GLFW_KEY_INSERT -> KeyToken.INSERT
            GLFW.GLFW_KEY_MINUS -> KeyToken.MINUS
            GLFW.GLFW_KEY_EQUAL -> KeyToken.EQUALS
            GLFW.GLFW_KEY_PERIOD -> KeyToken.PERIOD
            else -> null
        }

}
