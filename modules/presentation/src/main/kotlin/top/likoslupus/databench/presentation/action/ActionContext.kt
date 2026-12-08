package top.likoslupus.databench.presentation.action

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath

data class ActionContext(
    val selectedPath: WorkspacePath? = null,
    val activeDocumentId: DocumentId? = null,
    val activePath: WorkspacePath? = null,
    val editorFocused: Boolean = false,
)
