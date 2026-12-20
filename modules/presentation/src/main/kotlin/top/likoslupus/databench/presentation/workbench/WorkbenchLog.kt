package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.state.*

internal fun WorkbenchViewModel.reportProblem(
    error: WorkspaceError,
    path: WorkspacePath?,
) {
    val message = WorkspaceMessages.error(error)
    logOutput(
        "Problems",
        message.text,
        MessageSeverity.ERROR,
        listOfNotNull(path?.toString(), message.detail).joinToString("  ").ifBlank { null },
    )
}

internal fun WorkbenchViewModel.logOutput(
    category: String,
    message: UiText,
    severity: MessageSeverity = MessageSeverity.INFO,
    detail: String? = null,
) {
    val id = nextNotificationId++
    val background = message.key == "output.databench.workspace.refreshed"
    if (!background &&
        category != "Runtime" &&
        (settings.showNotifications || severity != MessageSeverity.INFO)
    ) {
        notificationState = ToastUiState(id, UiMessage(message, severity, detail))
    }
    notifications = notifications.appended(
        NotificationEntry(
            id = id,
            timestampMillis = System.currentTimeMillis(),
            severity = severity,
            category = category,
            message = message,
            detail = detail,
        ),
        unread = !background,
    )
}

internal fun WorkbenchViewModel.openProblem(problemId: Long) {
    val problem = state.problems.items.firstOrNull { it.id == problemId } ?: return
    val path = problem.path ?: return
    intelligence.inspections.select(problem)
    executeSearchResult(
        SearchResult(
            SearchResultKind.FILE,
            path.toString(),
            path = path,
            range = problem.range,
            contentHash = problem.contentHash,
        )
    )
}

internal fun WorkbenchViewModel.moveProblem(direction: Int) {
    val visible = state.problems.items
    if (visible.isEmpty()) return
    val index = visible.indexOfFirst { it.id == state.problems.selectedId }
    val next = when {
        index < 0 -> if (direction > 0) 0 else visible.lastIndex
        else -> Math.floorMod(index + direction, visible.size)
    }
    openProblem(visible[next].id)
}
