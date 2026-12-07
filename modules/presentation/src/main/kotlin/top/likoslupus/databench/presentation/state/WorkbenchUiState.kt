package top.likoslupus.databench.presentation.state

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.TreeRow
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath

sealed interface WorkspaceUiState {

    data object Loading : WorkspaceUiState

    data class Ready(val packCount: Int) : WorkspaceUiState

    data object Invalidated : WorkspaceUiState

    data class Failed(val error: WorkspaceError) : WorkspaceUiState

}

data class ProjectTreeUiState(
    val rows: List<TreeRow> = emptyList(),
    val selectedPath: WorkspacePath? = null,
    val scrollRow: Int = 0,
)

data class EditorTabUiState(
    val documentId: DocumentId,
    val path: WorkspacePath,
    val name: String,
    val dirty: Boolean,
    val readOnly: Boolean,
)

data class WorkbenchActionState(
    val canRefresh: Boolean = false,
    val canSaveAll: Boolean = false,
    val canRevert: Boolean = false,
    val canCreateFile: Boolean = false,
    val canRename: Boolean = false,
    val canDelete: Boolean = false,
)

data class WorkbenchUiState(
    val generation: Long,
    val workspace: WorkspaceUiState = WorkspaceUiState.Loading,
    val project: ProjectTreeUiState = ProjectTreeUiState(),
    val tabs: List<EditorTabUiState> = emptyList(),
    val activeDocumentId: DocumentId? = null,
    val actions: WorkbenchActionState = WorkbenchActionState(),
    val busy: Boolean = false,
    val revision: Long = 0L,
)
