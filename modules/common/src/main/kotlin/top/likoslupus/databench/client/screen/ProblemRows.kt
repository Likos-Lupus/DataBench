package top.likoslupus.databench.client.screen

import top.likoslupus.databench.client.widget.ToolWindowRow
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.state.*

internal object ProblemRows {

    private const val PREFIX = "screen.databench.problems."

    fun build(state: ProblemsUiState): List<ToolWindowRow> =
        buildList {
            if (state.tab == ProblemsTab.FILE) {
                val path = state.filePath
                if (path == null) {
                    add(status("openFile"))
                    return@buildList
                }
                addGroup(path, state.items.filter { it.path == path }, state)
                if (state.analyzingFile) add(status("analyzing", ActionIcon.RECENT))
                else if (state.items.isEmpty()) add(status("cleanFile", ActionIcon.SUCCESS))
                return@buildList
            }

            val progress = state.inspection
            when (progress.phase) {
                InspectionPhase.IDLE -> add(status("start"))
                InspectionPhase.WAITING -> add(status("waiting", ActionIcon.RECENT))
                InspectionPhase.INSPECTING -> add(
                    ToolWindowRow(
                        UiText(
                            PREFIX + "inspecting",
                            progress.processed.toString(),
                            progress.total.toString(),
                        ),
                        icon = ActionIcon.RECENT,
                        enabled = false,
                    )
                )

                InspectionPhase.CANCELLED -> add(status("cancelled"))
                InspectionPhase.UNAVAILABLE -> add(status("unavailable", ActionIcon.WARNING))
                InspectionPhase.FAILED ->
                    add(status("failed", ActionIcon.ERROR).copy(detail = progress.failure))

                InspectionPhase.PARTIAL -> add(status("partial", ActionIcon.WARNING))
                InspectionPhase.COMPLETE -> if (state.items.isEmpty()) add(
                    ToolWindowRow(
                        UiText(PREFIX + "cleanProject", progress.total.toString()),
                        icon = ActionIcon.SUCCESS,
                        enabled = false,
                    )
                )
            }
            for ((path, entries) in state.items.groupBy { it.path }) {
                if (path != null) addGroup(path, entries, state)
            }
        }

    private fun status(key: String, icon: ActionIcon = ActionIcon.INFO) =
        ToolWindowRow(UiText(PREFIX + key), icon = icon, enabled = false)

    private fun MutableList<ToolWindowRow>.addGroup(
        path: WorkspacePath,
        entries: List<ProblemUiState>,
        state: ProblemsUiState,
    ) {
        val name = path.fileName ?: path.packId.value
        val countKey = when {
            state.tab == ProblemsTab.FILE -> if (entries.size == 1) "oneProblem" else "count"
            else -> if (entries.size == 1) "oneError" else "errors"
        }
        add(
            ToolWindowRow(
                label = UiText.literal(name),
                detail = path.parent()?.toString(),
                enabled = entries.isNotEmpty(),
                problemGroup = path,
                collapsed = path in state.collapsed,
                suffix = UiText(PREFIX + countKey, entries.size.toString()),
            )
        )
        if (path in state.collapsed) return
        for (entry in entries) {
            val location = entry.line?.let { line ->
                ":" + line + (entry.column?.let { ":${it}" } ?: "")
            }
            add(
                ToolWindowRow(
                    label = entry.message,
                    severity = MessageSeverity.valueOf(entry.severity.name),
                    detail = listOfNotNull(
                        entry.source.removePrefix("IDE:"),
                        entry.detail
                    ).joinToString("  "),
                    id = entry.id,
                    suffix = location?.let { UiText.literal(it) },
                )
            )
        }
    }

}
