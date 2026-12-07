package top.likoslupus.databench.client.input

import net.minecraft.client.gui.Font
import net.minecraft.client.gui.components.IMEPreeditOverlay
import net.minecraft.client.input.PreeditEvent
import top.likoslupus.databench.core.editor.EditorController

class ImeBridge(
    private val controller: EditorController,
) {

    var overlay: IMEPreeditOverlay? = null
        private set

    var isActive: Boolean = false
        private set

    fun update(event: PreeditEvent?, font: Font, inputHeight: Int): Boolean {
        if (event == null) {
            if (isActive) {
                isActive = false
                controller.endImeCommit()
            }
            overlay = null
        } else {
            if (!isActive) {
                isActive = true
                controller.beginImeCommit()
            }
            overlay = IMEPreeditOverlay(event, font, inputHeight)
        }
        return true
    }

    fun clear() {
        if (isActive) {
            isActive = false
            controller.endImeCommit()
        }
        overlay = null
    }

}
