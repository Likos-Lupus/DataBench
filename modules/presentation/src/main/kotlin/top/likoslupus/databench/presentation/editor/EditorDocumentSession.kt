package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.UndoManager
import top.likoslupus.databench.core.editor.Clipboard
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.structure.StructureAnalyzer

/**
 * Document-scoped editor state: one buffer, one saved baseline, one undo history.
 *
 * Every editor view of the same file references this object. Undo entries remember the view that
 * created them; the document session restores that view's selection when it still exists and lets
 * other views normalize their offsets.
 */
class EditorDocumentSession(
    val document: EditorDocument,
    baselineText: String = document.snapshot().text,
    var readOnly: Boolean = false,
) {

    internal val structure = StructureAnalyzer.Cache(document)

    val undoManager: UndoManager = UndoManager()

    val views: MutableMap<EditorGroupId, EditorViewModel> = LinkedHashMap()

    var baselineText: String = baselineText
        private set

    private var dirtyVersion: Long = -1L
    private var dirtyValue: Boolean = false

    val documentId: DocumentId
        get() = document.id

    val documentVersion: Long
        get() = document.version

    val text: String
        get() = document.snapshot().text

    val isDirty: Boolean
        get() {
            val version = document.version
            if (version != dirtyVersion) {
                dirtyVersion = version
                dirtyValue = document.snapshot().text != baselineText
            }
            return dirtyValue
        }

    fun view(
        group: EditorGroupId,
        clipboard: Clipboard,
        path: WorkspacePath,
    ): EditorViewModel =
        views.getOrPut(group) {
            EditorViewModel(
                documentSession = this,
                group = group,
                clipboard = clipboard,
                path = path,
            ).also { view ->
                view.controller.onRestoreSelection = { origin, selections ->
                    views.entries.firstOrNull { it.key.name == origin }
                            ?.value
                            ?.controller
                            ?.restoreSelectionForHistory(origin, selections)
                }
            }
        }

    fun closeView(group: EditorGroupId) {
        views.remove(group)?.controller?.endTyping()
    }

    fun normalizeOtherViews(group: EditorGroupId) {
        views.forEach { (id, view) ->
            if (id != group) view.controller.normalizeAfterExternalEdit()
        }
    }

    fun markSaved(text: String) {
        baselineText = text
        dirtyVersion = -1L
        dirtyValue = false
    }

    fun reload(text: String) {
        document.reset(text)
        baselineText = text
        undoManager.clear()
        dirtyVersion = -1L
        dirtyValue = false
        views.values.forEach {
            it.resetAfterReload()
            it.ensureDerived()
        }
    }

    fun revertToBaseline() {
        reload(baselineText)
    }

}
