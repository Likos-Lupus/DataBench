package top.likoslupus.databench.presentation.language

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath

/**
 * Immutable document snapshot handed to the language layer at lifecycle boundaries.
 *
 * The language layer never receives a mutable editor object. Analysis requests are coalesced and
 * superseded by document version; this event only signals that a version exists.
 */
data class LanguageDocumentState(
    val documentId: DocumentId,
    val path: WorkspacePath,
    val version: Long,
    val text: String,
)

interface LanguageAnalysisEvents {

    fun documentChanged(document: LanguageDocumentState)

    fun documentClosed(
        documentId: DocumentId,
        path: WorkspacePath,
        wasDirty: Boolean,
    )

    fun projectFileChanged(path: WorkspacePath)

    fun projectFileRemoved(path: WorkspacePath)

    fun projectFileRenamed(
        source: WorkspacePath,
        target: WorkspacePath,
    )

    fun runtimeChanged() {}

    fun workspaceInvalidated()

}
