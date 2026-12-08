package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.editor.Clipboard
import top.likoslupus.databench.core.editor.EditorController
import top.likoslupus.databench.core.editor.EmptyClipboard

class EditorSession(
    initialText: String = "",
    clipboard: Clipboard = EmptyClipboard,
    document: EditorDocument = EditorDocument(initialText),
    baselineText: String = document.snapshot().text,
) {

    var baselineText: String = baselineText
        private set

    val controller: EditorController = EditorController(
        document = document,
        clipboard = clipboard,
    )

    var scrollLine: Int = 0
    var scrollX: Int = 0

    private var dirtyVersion: Long = -1L
    private var dirtyValue: Boolean = false

    val documentId: DocumentId
        get() = controller.document.id

    val documentVersion: Long
        get() = controller.document.version

    val text: String
        get() = controller.snapshot().text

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

    fun markSaved(text: String) {
        baselineText = text
        dirtyVersion = -1L
        dirtyValue = false
    }

    fun reload(text: String) {
        baselineText = text
        controller.reset(text)
        scrollLine = 0
        scrollX = 0
        dirtyVersion = -1L
        dirtyValue = false
    }

    fun discard() {
        reset()
    }

    companion object {

        fun viewOf(
            source: EditorSession,
            clipboard: Clipboard = EmptyClipboard,
        ): EditorSession =
            EditorSession(
                clipboard = clipboard,
                document = source.controller.document,
                baselineText = source.baselineText,
            )

    }

}
