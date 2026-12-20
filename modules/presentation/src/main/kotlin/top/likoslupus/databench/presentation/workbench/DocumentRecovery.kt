package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.state.UiText
import java.util.concurrent.CompletionStage

data class RecoveryDraft(val stamp: FileStamp, val text: String)

interface DocumentRecovery : AutoCloseable {

    fun read(path: WorkspacePath): CompletionStage<RecoveryDraft?>

    fun update(path: WorkspacePath, draft: RecoveryDraft?): CompletionStage<Unit>

}

internal data class RecoveryCheckpoint(
    val path: WorkspacePath,
    val stamp: FileStamp,
    val version: Long,
)

internal fun WorkbenchViewModel.checkpoint(document: WorkbenchViewModel.OpenDocumentState) {
    if (recovery == null || invalidated || document.readOnly) return
    if (!document.session.isDirty) return forgetDraft(document)
    val previous = document.checkpoint
    val current =
        RecoveryCheckpoint(document.path, document.stamp, document.session.documentVersion)
    if (previous == current) return
    document.checkpoint = current
    val draft = RecoveryDraft(current.stamp, document.session.text)
    recovery.update(current.path, draft).whenComplete { _, error ->
        if (error != null) onClient {
            if (!invalidated && document.checkpoint == current) {
                if (!document.recoveryFailed)
                    alert("message.databench.recovery.failed", current.path.toString())
                document.recoveryFailed = true
            }
        } else if (previous != null && previous.path != current.path) {
            clearDraft(previous.path)
        }
    }
}

internal fun WorkbenchViewModel.forgetDraft(document: WorkbenchViewModel.OpenDocumentState) {
    val recorded = document.checkpoint ?: return
    document.checkpoint = null
    document.recoveryFailed = false
    clearDraft(recorded.path)
}

private fun WorkbenchViewModel.clearDraft(path: WorkspacePath) {
    recovery?.update(path, null)?.whenComplete { _, error ->
        if (error != null) onClient {
            if (!invalidated) alert("message.databench.recovery.failed", path.toString())
        }
    }
}

internal fun WorkbenchViewModel.reviewDraft(document: WorkbenchViewModel.OpenDocumentState) {
    if (recovery == null ||
        invalidated ||
        document.readOnly ||
        document.session.isDirty ||
        document.reviewed
    )
        return
    document.reviewed = true
    val path = document.path
    val session = document.session
    val stamp = document.stamp
    val version = session.documentVersion
    fun current() =
        !invalidated && documents[document.documentId] === document &&
                document.path == path && document.stamp == stamp &&
                session.documentVersion == version &&
                !document.readOnly && !session.readOnly && !session.isDirty
    recovery.read(path).whenComplete { draft, error ->
        onClient {
            if (!current()) return@onClient
            if (error != null) {
                alert("message.databench.recovery.failed", path.toString())
                return@onClient
            }
            if (draft == null) return@onClient
            if (draft.text == session.text) {
                clearDraft(path)
                return@onClient
            }
            if (activeDocument() !== document) {
                document.reviewed = false
                return@onClient
            }
            val changed = draft.stamp != stamp
            val title =
                if (changed) "screen.databench.recovery.changed" else "screen.databench.recovery"
            val start = firstDifference(session.text, draft.text)
            emit(
                WorkbenchEffect.Review(
                    title = UiText(title),
                    lines = listOf(
                        path.toString(),
                        "- " + preview(session.text, start),
                        "+ " + preview(draft.text, start),
                    ),
                    danger = changed,
                    apply = restore@{
                        val editor = activeEditor
                        if (!current() ||
                            editor == null ||
                            editor.documentId != document.documentId ||
                            refactoring.applying
                        ) {
                            return@restore alert("message.databench.stale")
                        }
                        val controller = editor.controller
                        controller.endTyping()
                        val before = controller.selections
                        val edit = session.document.replace(
                            TextRange(0, session.document.length),
                            draft.text
                        )
                        controller.setCaret(start)
                        session.undoManager.record(edit, before, controller.selections, editor.key)
                        editor.afterMutation()
                        syncEditorState()
                        emit(WorkbenchEffect.FocusDocument(document.documentId))
                    },
                )
            )
        }
    }
}

private fun firstDifference(a: String, b: String): Int {
    val limit = minOf(a.length, b.length)
    var start = 0
    while (start < limit && a[start] == b[start]) start++
    return start
}

private fun preview(text: String, offset: Int): String {
    val start = (offset - 40).coerceAtLeast(0)
    val end = (offset + 240).coerceAtMost(text.length)
    return (if (start > 0) "…" else "") + text.substring(
        start,
        end
    ) + if (end < text.length) "…" else ""
}
