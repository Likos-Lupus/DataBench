package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

object WorkspaceMessages {

    fun error(error: WorkspaceError): UiMessage =
        UiMessage(
            text = UiText(
                key = when (error) {
                    is WorkspaceError.PathRejected -> "error.databench.path"
                    is WorkspaceError.NotFound -> "error.databench.not_found"
                    is WorkspaceError.AlreadyExists -> "error.databench.exists"
                    is WorkspaceError.NotAFile -> "error.databench.not_a_file"
                    is WorkspaceError.NotADirectory -> "error.databench.not_a_directory"
                    is WorkspaceError.ReadOnly -> "error.databench.read_only"
                    is WorkspaceError.TooLarge -> "error.databench.too_large"
                    is WorkspaceError.InvalidUtf8 -> "error.databench.invalid_utf8"
                    is WorkspaceError.PermissionDenied -> "error.databench.permission"
                    is WorkspaceError.InsufficientSpace -> "error.databench.no_space"
                    is WorkspaceError.Conflict -> "error.databench.conflict"
                    is WorkspaceError.WorkspaceClosed -> "error.databench.closed"
                    is WorkspaceError.Io -> "error.databench.io"
                },
            ),
            severity = MessageSeverity.ERROR,
            detail = error.detail,
        )

    fun info(key: String, vararg args: String): UiMessage =
        UiMessage(UiText(key, args.toList()))

    fun warning(key: String, vararg args: String): UiMessage =
        UiMessage(UiText(key, args.toList()), MessageSeverity.WARNING)

}
