package top.likoslupus.databench.client.session

import top.likoslupus.databench.client.input.MinecraftClipboard
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.editor.Clipboard
import top.likoslupus.databench.core.editor.EditorController

class EditorSession(
    val baselineText: String = "",
    clipboard: Clipboard = MinecraftClipboard(),
) {

    val controller: EditorController = EditorController(
        document = EditorDocument(baselineText),
        clipboard = clipboard,
    )

    var scrollLine: Int = 0
    var scrollX: Int = 0

    private var dirtyVersion: Long = -1L
    private var dirtyValue: Boolean = false

    val isDirty: Boolean
        get() {
            val version = controller.document.version
            if (version != dirtyVersion) {
                dirtyVersion = version
                dirtyValue = controller.snapshot().text != baselineText
            }
            return dirtyValue
        }

    fun reset() {
        controller.reset(baselineText)
        scrollLine = 0
        scrollX = 0
        dirtyVersion = -1L
        dirtyValue = false
    }

}
