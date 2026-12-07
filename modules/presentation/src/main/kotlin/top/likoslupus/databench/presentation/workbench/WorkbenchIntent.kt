package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath

sealed interface WorkbenchIntent {

    data object RefreshWorkspace : WorkbenchIntent

    data class ScrollTree(val row: Int) : WorkbenchIntent

    data class SelectPath(val path: WorkspacePath) : WorkbenchIntent

    data class ToggleDirectory(val path: WorkspacePath) : WorkbenchIntent

    data class OpenFile(val path: WorkspacePath) : WorkbenchIntent

    data class ActivateDocument(val documentId: DocumentId) : WorkbenchIntent

    data class CloseDocument(val documentId: DocumentId) : WorkbenchIntent

    data class ConfirmCloseDocument(val documentId: DocumentId) : WorkbenchIntent

    data object SaveAll : WorkbenchIntent

    data class RevertDocument(val documentId: DocumentId) : WorkbenchIntent

    data class ConfirmRevertDocument(val documentId: DocumentId) : WorkbenchIntent

    data class CreateFile(
        val packId: PackId,
        val relativePath: String,
    ) : WorkbenchIntent

    data class RenameFile(
        val source: WorkspacePath,
        val targetRelativePath: String,
    ) : WorkbenchIntent

    data class DeleteFile(val path: WorkspacePath) : WorkbenchIntent

    data object DiscardAll : WorkbenchIntent

    data object WorkspaceInvalidated : WorkbenchIntent

}
