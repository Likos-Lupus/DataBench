package top.likoslupus.databench.application.refactor

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.TextEdit
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.FileContent
import top.likoslupus.databench.core.workspace.model.FileStamp
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.core.workspace.model.WriteResult
import top.likoslupus.databench.language.index.IndexSnapshot
import java.util.concurrent.CompletionStage
import java.util.concurrent.atomic.AtomicBoolean

sealed interface RefactorRequest {

    val path: WorkspacePath

    data class Rename(override val path: WorkspacePath, val newId: String) : RefactorRequest

    data class Copy(override val path: WorkspacePath, val newId: String) : RefactorRequest

    data class Inline(override val path: WorkspacePath, val offset: Int) : RefactorRequest

    data class RenameMacro(
        override val path: WorkspacePath,
        val oldName: String,
        val newName: String,
    ) : RefactorRequest

    data class Move(override val path: WorkspacePath, val target: WorkspacePath) : RefactorRequest

    data class RenameNamespace(
        override val path: WorkspacePath,
        val namespace: String,
    ) : RefactorRequest

    data class SafeDelete(override val path: WorkspacePath) : RefactorRequest

    data class Extract(
        override val path: WorkspacePath,
        val selection: TextRange,
        val newId: String,
    ) : RefactorRequest

    data class RenameObjective(
        override val path: WorkspacePath,
        val oldName: String,
        val newName: String,
    ) : RefactorRequest

}

interface NamespacePort {

    fun inspectNamespace(
        source: WorkspacePath,
        target: WorkspacePath,
    ): CompletionStage<Map<WorkspacePath, FileStamp>>

    fun moveNamespace(
        source: WorkspacePath,
        target: WorkspacePath,
        expected: Map<WorkspacePath, FileStamp>,
    ): CompletionStage<WriteResult>

}

internal data class DirectoryMove(
    val source: WorkspacePath,
    val target: WorkspacePath,
    val stamps: Map<WorkspacePath, FileStamp>,
)

class WorkspaceEdit internal constructor(
    index: IndexSnapshot,
    internal val originals: Map<WorkspacePath, FileContent>,
    internal val directory: DirectoryMove?,
    val textEdits: Map<WorkspacePath, List<TextEdit>>,
    val creations: Map<WorkspacePath, String>,
    val moves: Map<WorkspacePath, WorkspacePath>,
    val deleted: Set<WorkspacePath>,
    val preview: List<String>,
    val warnings: List<String>,
    val conflicts: List<String>,
) {

    val revision = index.revision
    val workspaceGeneration = index.workspaceGeneration
    val documentVersions: Map<DocumentId, Long> = index.files.values.mapNotNull { file ->
        file.stamp.documentId?.let { it to file.documentVersion }
    }.toMap()
    val affected = textEdits.keys + creations.keys + moves.keys + moves.values + deleted
    internal val started = AtomicBoolean(false)

    fun isCurrent(index: IndexSnapshot, versions: Map<DocumentId, Long>): Boolean =
        index.revision == revision && index.workspaceGeneration == workspaceGeneration &&
                documentVersions.all { (id, version) -> versions[id] == version }

}

data class RefactoringResult(
    val success: Boolean,
    val message: String,
    val partial: Boolean = false,
)
