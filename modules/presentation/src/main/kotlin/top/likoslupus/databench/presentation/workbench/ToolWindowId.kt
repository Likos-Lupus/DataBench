package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds

enum class ToolWindowAnchor {

    LEFT,
    RIGHT,
    BOTTOM,

}

enum class ToolWindowId(
    val key: String,
    val anchor: ToolWindowAnchor,
    val actionId: ActionId,
    val labelKey: String,
    val icon: ActionIcon,
) {

    PROJECT(
        "project",
        ToolWindowAnchor.LEFT,
        ActionIds.TOOLWINDOW_PROJECT,
        "toolwindow.databench.project",
        ActionIcon.PROJECT,
    ),
    STRUCTURE(
        "structure",
        ToolWindowAnchor.LEFT,
        ActionIds.TOOLWINDOW_STRUCTURE,
        "toolwindow.databench.structure",
        ActionIcon.STRUCTURE,
    ),
    DATAPACK(
        "datapack",
        ToolWindowAnchor.RIGHT,
        ActionIds.TOOLWINDOW_DATAPACK,
        "toolwindow.databench.datapack",
        ActionIcon.PACK,
    ),
    PROBLEMS(
        "problems",
        ToolWindowAnchor.BOTTOM,
        ActionIds.TOOLWINDOW_PROBLEMS,
        "toolwindow.databench.problems",
        ActionIcon.PROBLEM,
    ),
    RUN(
        "run",
        ToolWindowAnchor.BOTTOM,
        ActionIds.TOOLWINDOW_RUN,
        "toolwindow.databench.run",
        ActionIcon.RUN,
    ),
    OUTPUT(
        "output",
        ToolWindowAnchor.BOTTOM,
        ActionIds.TOOLWINDOW_OUTPUT,
        "toolwindow.databench.output",
        ActionIcon.OUTPUT,
    ),
    SEARCH_RESULTS(
        "searchResults",
        ToolWindowAnchor.BOTTOM,
        ActionIds.TOOLWINDOW_SEARCH_RESULTS,
        "toolwindow.databench.searchResults",
        ActionIcon.SEARCH,
    );

    companion object {

        fun forAnchor(anchor: ToolWindowAnchor): List<ToolWindowId> =
            entries.filter { it.anchor == anchor }

        fun forAction(actionId: ActionId): ToolWindowId? =
            entries.firstOrNull { it.actionId == actionId }

    }

}
