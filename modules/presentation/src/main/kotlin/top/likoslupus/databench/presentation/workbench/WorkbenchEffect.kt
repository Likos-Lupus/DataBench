package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

sealed interface WorkbenchEffect {

    data class ShowMessage(val message: UiMessage) : WorkbenchEffect

    data class RequestConfirmation(val request: ConfirmationRequest) : WorkbenchEffect

    data class FocusDocument(val documentId: DocumentId) : WorkbenchEffect

}

enum class ConfirmationKind {

    CLOSE_DOCUMENT,
    REVERT_DOCUMENT,
    CLOSE_WORKBENCH,

}

data class ConfirmationRequest(
    val kind: ConfirmationKind,
    val title: UiText,
    val message: UiText,
    val confirmLabel: UiText,
    val dangerous: Boolean,
    val documentId: DocumentId? = null,
    val path: WorkspacePath? = null,
)
