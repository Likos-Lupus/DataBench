package top.likoslupus.databench.application.workspace

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.FileEntry
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath

data class WorkspaceSnapshot(
    val entries: List<FileEntry>,
)

data class WorkspaceRefreshResult(
    val root: List<FileEntry>,
    val directories: Map<WorkspacePath, List<FileEntry>>,
    val errors: Map<WorkspacePath, WorkspaceError>,
    val rootError: WorkspaceError? = null,
)

data class OpenedDocument(
    val path: WorkspacePath,
    val text: String,
    val stamp: FileStamp,
    val readOnly: Boolean,
)

sealed interface OpenDocumentResult {

    data class Opened(val document: OpenedDocument) : OpenDocumentResult

    data class Failed(val error: WorkspaceError) : OpenDocumentResult

}

sealed interface DocumentSaveResult {

    data class Saved(
        val path: WorkspacePath,
        val stamp: FileStamp,
    ) : DocumentSaveResult

    data class Conflict(
        val path: WorkspacePath,
        val current: FileStamp,
    ) : DocumentSaveResult

    data class ReadOnly(
        val path: WorkspacePath,
    ) : DocumentSaveResult

    data class Failure(
        val path: WorkspacePath,
        val error: WorkspaceError,
    ) : DocumentSaveResult

}

data class DocumentToSave(
    val documentId: DocumentId,
    val path: WorkspacePath,
    val text: String,
    val stamp: FileStamp,
    val readOnly: Boolean,
    val dirty: Boolean,
)

data class DocumentSaveOutcome(
    val documentId: DocumentId,
    val path: WorkspacePath,
    val text: String,
    val result: DocumentSaveResult,
)

data class SaveAllResult(
    val outcomes: List<DocumentSaveOutcome>,
) {

    val savedCount: Int
        get() = outcomes.count { it.result is DocumentSaveResult.Saved }

    val skippedReadOnlyCount: Int
        get() = outcomes.count { it.result is DocumentSaveResult.ReadOnly }

    val failedCount: Int
        get() = outcomes.count {
            it.result is DocumentSaveResult.Conflict || it.result is DocumentSaveResult.Failure
        }

    val allSucceeded: Boolean
        get() = failedCount == 0

}

sealed interface FileOperationResult {

    data class Created(
        val path: WorkspacePath,
        val stamp: FileStamp,
    ) : FileOperationResult

    data class Renamed(
        val source: WorkspacePath,
        val target: WorkspacePath,
        val stamp: FileStamp,
    ) : FileOperationResult

    data class Deleted(
        val path: WorkspacePath,
    ) : FileOperationResult

    data class Failure(
        val error: WorkspaceError,
    ) : FileOperationResult

}
