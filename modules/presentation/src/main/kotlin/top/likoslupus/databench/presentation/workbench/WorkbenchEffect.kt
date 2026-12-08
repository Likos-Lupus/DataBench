package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.search.SearchMode
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

sealed interface WorkbenchEffect {

    data class ShowMessage(val message: UiMessage) : WorkbenchEffect

    data class RequestConfirmation(val request: ConfirmationRequest) : WorkbenchEffect

    data class FocusDocument(val documentId: DocumentId) : WorkbenchEffect

    data class OpenSearch(val mode: SearchMode) : WorkbenchEffect

    data object OpenSettings : WorkbenchEffect

    data object OpenThemePreview : WorkbenchEffect

    data object OpenActionInspector : WorkbenchEffect

    data object OpenNewDataPack : WorkbenchEffect

    data class OpenNewFile(
        val packId: PackId,
        val initialPath: String,
    ) : WorkbenchEffect

    data class OpenPathInput(
        val mode: PathInputMode,
        val path: WorkspacePath,
    ) : WorkbenchEffect

    data class CopyToClipboard(
        val text: String,
        val message: UiText,
    ) : WorkbenchEffect

}

enum class PathInputMode {

    RENAME,
    MOVE,

}

enum class ConfirmationKind {

    CLOSE_DOCUMENT,
    REVERT_DOCUMENT,
    CLOSE_WORKBENCH,
    DELETE_FILE,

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
