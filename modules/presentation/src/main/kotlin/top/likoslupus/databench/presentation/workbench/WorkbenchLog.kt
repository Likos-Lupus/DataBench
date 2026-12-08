package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.state.*

internal fun WorkbenchViewModel.reportProblem(
    error: WorkspaceError,
    path: WorkspacePath?,
) {
    val message = WorkspaceMessages.error(error)
    problems += ProblemUiState(
        id = nextProblemId++,
        severity = ProblemSeverity.ERROR,
        message = message.text,
        detail = message.detail,
        path = path,
        source = "Workspace",
    )
    logOutput(
        "Problems",
        message.text,
        MessageSeverity.ERROR,
        message.detail,
    )
}

internal fun WorkbenchViewModel.logOutput(
    category: String,
    message: UiText,
    severity: MessageSeverity = MessageSeverity.INFO,
    detail: String? = null,
) {
    outputState = outputState.appended(
        OutputEntryUiState(
            id = nextOutputId++,
            timestampMillis = System.currentTimeMillis(),
            severity = severity,
            category = category,
            message = message,
            detail = detail,
        )
    )
}

internal fun WorkbenchViewModel.openProblem(problemId: Long) {
    val problem = problems.firstOrNull { it.id == problemId }
        ?: return

    selectedProblemId = problemId
    val path = problem.path
    if (path != null) {
        val document = documents.values.firstOrNull { it.path == path }
        if (document != null) {
            addToGroup(document, activeGroup)
            problem.range?.let { range ->
                document.sessions[activeGroup]?.controller?.setSelection(range.start, range.end)
            }
            emit(WorkbenchEffect.FocusDocument(document.documentId))
        } else {
            pendingProblem = problem
            openFile(path)
        }
    }
    publish()
}

internal fun WorkbenchViewModel.moveProblem(direction: Int) {
    if (problems.isEmpty())
        return

    val current = selectedProblemId
    val index = problems.indexOfFirst { it.id == current }
    val next = when {
        index < 0 -> if (direction > 0) 0 else problems.lastIndex
        else -> (index + direction).coerceIn(0, problems.lastIndex)
    }
    openProblem(problems[next].id)
}
