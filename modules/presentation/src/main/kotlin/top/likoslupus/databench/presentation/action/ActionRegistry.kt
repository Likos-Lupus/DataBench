package top.likoslupus.databench.presentation.action

import top.likoslupus.databench.presentation.state.UiText

object ActionRegistry {

    private fun action(
        id: ActionId,
        labelKey: String,
        icon: ActionIcon? = null,
        scope: ActionScope = ActionScope.WORKBENCH,
        descriptionKey: String? = null,
    ): DataBenchAction =
        DataBenchAction(
            id = id,
            label = UiText(labelKey),
            description = descriptionKey?.let(::UiText),
            icon = icon,
            scope = scope,
        )

    val all: List<DataBenchAction> = listOf(
        action(
            ActionIds.WORKSPACE_OPEN,
            "action.databench.workspace.open",
            ActionIcon.WORKSPACE
        ),
        action(
            ActionIds.WORKSPACE_REFRESH,
            "action.databench.workspace.refresh",
            ActionIcon.REFRESH
        ),
        action(
            ActionIds.DATAPACK_NEW,
            "action.databench.datapack.new",
            ActionIcon.NEW,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.DATAPACK_VALIDATE,
            "action.databench.datapack.validate",
            ActionIcon.PROBLEM
        ),
        action(
            ActionIds.DATAPACK_RELOAD,
            "action.databench.datapack.reload",
            ActionIcon.RUN
        ),
        action(
            ActionIds.DATAPACK_RUN_FUNCTION,
            "action.databench.datapack.runFunction",
            ActionIcon.RUN
        ),

        action(
            ActionIds.FILE_OPEN,
            "action.databench.file.open",
            ActionIcon.FILE,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.FILE_NEW,
            "action.databench.file.new",
            ActionIcon.NEW,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.FILE_SAVE,
            "action.databench.file.save",
            ActionIcon.SAVE,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.FILE_SAVE_ALL,
            "action.databench.file.saveAll",
            ActionIcon.SAVE
        ),
        action(
            ActionIds.FILE_REVERT,
            "action.databench.file.revert",
            ActionIcon.REVERT,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.FILE_MOVE,
            "action.databench.file.move",
            ActionIcon.RENAME,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.FILE_RENAME,
            "action.databench.file.rename",
            ActionIcon.RENAME,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.FILE_DELETE,
            "action.databench.file.delete",
            ActionIcon.DELETE,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.FILE_COPY_PATH,
            "action.databench.file.copyPath",
            ActionIcon.FILE,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.FILE_COPY_RESOURCE_ID,
            "action.databench.file.copyResourceId",
            ActionIcon.PACK,
            ActionScope.PROJECT
        ),

        action(
            ActionIds.TAB_CLOSE,
            "action.databench.tab.close",
            ActionIcon.CLOSE,
            ActionScope.TAB
        ),
        action(
            ActionIds.TAB_CLOSE_OTHERS,
            "action.databench.tab.closeOthers",
            ActionIcon.CLOSE,
            ActionScope.TAB
        ),
        action(
            ActionIds.TAB_CLOSE_ALL,
            "action.databench.tab.closeAll",
            ActionIcon.CLOSE,
            ActionScope.TAB
        ),
        action(
            ActionIds.TAB_PIN,
            "action.databench.tab.pin",
            ActionIcon.PIN,
            ActionScope.TAB
        ),
        action(
            ActionIds.EDITOR_SPLIT_RIGHT,
            "action.databench.editor.splitRight",
            ActionIcon.SPLIT,
            ActionScope.EDITOR
        ),

        action(
            ActionIds.EDITOR_UNDO,
            "action.databench.editor.undo",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_REDO,
            "action.databench.editor.redo",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_CUT,
            "action.databench.editor.cut",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_COPY,
            "action.databench.editor.copy",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_PASTE,
            "action.databench.editor.paste",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_SELECT_ALL,
            "action.databench.editor.selectAll",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_CONTEXT_ACTIONS,
            "action.databench.inspection.showContextActions",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_COMPLETE,
            "action.databench.editor.complete",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_SMART_COMPLETE,
            "action.databench.editor.smartComplete",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.EDITOR_REFORMAT,
            "action.databench.editor.reformat",
            null,
            ActionScope.EDITOR
        ),
        action(
            ActionIds.REFACTOR_THIS,
            "action.databench.refactor.this",
            null,
            ActionScope.EDITOR
        ),

        action(
            ActionIds.NAVIGATION_SEARCH_EVERYWHERE,
            "action.databench.navigation.searchEverywhere",
            ActionIcon.SEARCH
        ),
        action(
            ActionIds.NAVIGATION_FIND_ACTION,
            "action.databench.navigation.findAction",
            ActionIcon.SEARCH
        ),
        action(
            ActionIds.NAVIGATION_GO_TO_FILE,
            "action.databench.navigation.goToFile",
            ActionIcon.FILE
        ),
        action(
            ActionIds.NAVIGATION_RECENT_FILES,
            "action.databench.navigation.recentFiles",
            ActionIcon.FILE
        ),
        action(
            ActionIds.NAVIGATION_NEXT_PROBLEM,
            "action.databench.navigation.nextProblem",
            ActionIcon.PROBLEM
        ),
        action(
            ActionIds.NAVIGATION_PREVIOUS_PROBLEM,
            "action.databench.navigation.previousProblem",
            ActionIcon.PROBLEM
        ),
        action(
            ActionIds.NAVIGATION_GO_TO_DEFINITION,
            "action.databench.navigation.goToDefinition",
            ActionIcon.FILE
        ),
        action(
            ActionIds.NAVIGATION_FIND_USAGES,
            "action.databench.navigation.findUsages",
            ActionIcon.SEARCH
        ),

        action(
            ActionIds.TOOLWINDOW_PROJECT,
            "action.databench.toolwindow.project",
            ActionIcon.PROJECT
        ),
        action(
            ActionIds.TOOLWINDOW_STRUCTURE,
            "action.databench.toolwindow.structure",
            ActionIcon.STRUCTURE
        ),
        action(
            ActionIds.TOOLWINDOW_DATAPACK,
            "action.databench.toolwindow.datapack",
            ActionIcon.PACK
        ),
        action(
            ActionIds.TOOLWINDOW_PROBLEMS,
            "action.databench.toolwindow.problems",
            ActionIcon.PROBLEM
        ),
        action(
            ActionIds.TOOLWINDOW_RUN,
            "action.databench.toolwindow.run",
            ActionIcon.RUN
        ),
        action(
            ActionIds.TOOLWINDOW_OUTPUT,
            "action.databench.toolwindow.output",
            ActionIcon.OUTPUT
        ),
        action(
            ActionIds.TOOLWINDOW_SEARCH_RESULTS,
            "action.databench.toolwindow.searchResults",
            ActionIcon.SEARCH
        ),

        action(
            ActionIds.PROJECT_EXPAND_ALL,
            "action.databench.project.expandAll",
            ActionIcon.CHEVRON_DOWN,
            ActionScope.PROJECT
        ),
        action(
            ActionIds.PROJECT_COLLAPSE_ALL,
            "action.databench.project.collapseAll",
            ActionIcon.CHEVRON_RIGHT,
            ActionScope.PROJECT
        ),

        action(
            ActionIds.SETTINGS_OPEN,
            "action.databench.settings.open",
            ActionIcon.SETTINGS
        ),
        action(
            ActionIds.KEYMAP_OPEN,
            "action.databench.keymap.open",
            ActionIcon.SETTINGS
        ),
        action(
            ActionIds.KEYMAP_RESET,
            "action.databench.keymap.reset",
            ActionIcon.REFRESH
        ),
        action(
            ActionIds.VIEW_RESET_LAYOUT,
            "action.databench.view.resetLayout",
            ActionIcon.REFRESH
        ),
        action(
            ActionIds.VIEW_TOGGLE_STRIPE_LABELS,
            "action.databench.view.toggleStripeLabels",
            ActionIcon.STRUCTURE
        ),
        action(
            ActionIds.VIEW_TOGGLE_BREADCRUMBS,
            "action.databench.view.toggleBreadcrumbs",
            ActionIcon.STRUCTURE
        ),
        action(
            ActionIds.VIEW_HIDE_ALL_WINDOWS,
            "action.databench.view.hideAllWindows",
            ActionIcon.CLOSE
        ),

        action(
            ActionIds.DEBUG_THEME_PREVIEW,
            "action.databench.debug.themePreview",
            ActionIcon.SEARCH
        ),
        action(
            ActionIds.DEBUG_ACTION_INSPECTOR,
            "action.databench.debug.actionInspector",
            ActionIcon.SEARCH
        ),
    )

    private val byId: Map<ActionId, DataBenchAction> =
        all.associateBy { it.id }

    fun get(id: ActionId): DataBenchAction? =
        byId[id]

    fun forScope(scope: ActionScope): List<DataBenchAction> =
        all.filter { it.scope == scope }

}
