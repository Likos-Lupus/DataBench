package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionAvailability
import top.likoslupus.databench.presentation.action.ActionContext
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.state.WorkspaceUiState

internal fun resourceId(path: WorkspacePath): String? {
    val relative = path.relative
    if (relative.size < 3 || relative[0] != "data")
        return null

    val namespace = relative[1]
    val type = relative[2]
    val name = relative.drop(3).joinToString("/").substringBeforeLast('.')
    if (name.isEmpty())
        return null

    return "$namespace:$type/$name"
}

internal fun WorkbenchViewModel.currentContext(): ActionContext =
    ActionContext(
        selectedPath = tree.selectedPath,
        activeDocumentId = activeDocument()?.documentId,
        activePath = activeDocument()?.path,
        editorFocused = activeEditor != null,
    )

internal fun WorkbenchViewModel.actionAvailability(
    id: ActionId,
    context: ActionContext,
): ActionAvailability {
    val valid = workspaceState is WorkspaceUiState.Ready
    val selected = context.selectedPath?.let(tree::entry)
    val active = activeDocument()
    val activeView = active?.sessions?.get(activeGroup)
    val anyDirty = documents.values.any(::isDirty)
    val writable = writablePack() != null
    val selectedPackWritable = selected?.path?.let { path ->
        tree.entry(WorkspacePath.packRoot(path.packId))?.readOnly == false
    } ?: writable
    val editorReady = activeView != null
    val group = groups.getValue(activeGroup)
    val selectedWritable = selected != null && !selected.readOnly && !selected.isDirectory
    val canResource = (context.selectedPath ?: context.activePath)?.let(::resourceId) != null
    val unavailable = ActionAvailability(false, UiText("message.databench.action.unavailable"))

    return when (id) {
        ActionIds.WORKSPACE_OPEN ->
            ActionAvailability.ENABLED

        ActionIds.WORKSPACE_REFRESH ->
            availability(!invalidated && !busy)

        ActionIds.DATAPACK_NEW ->
            availability(valid && !busy && !invalidated)

        ActionIds.DATAPACK_VALIDATE,
        ActionIds.DATAPACK_RELOAD,
        ActionIds.DATAPACK_RUN_FUNCTION ->
            ActionAvailability(
                false,
                UiText("message.databench.action.runtime_unavailable"),
            )

        ActionIds.FILE_OPEN ->
            availability(
                selected != null && !selected.isDirectory
            )

        ActionIds.FILE_NEW ->
            availability(valid && selectedPackWritable)

        ActionIds.FILE_SAVE ->
            availability(
                editorReady
                        && !active.readOnly
                        && activeView.isDirty
            )

        ActionIds.FILE_SAVE_ALL ->
            availability(valid && !invalidated)

        ActionIds.FILE_REVERT ->
            availability(valid && editorReady)

        ActionIds.FILE_MOVE,
        ActionIds.FILE_RENAME ->
            availability(
                valid
                        && selectedWritable
                        && WorkspacePathRules.validateRename(selected.path) == null
            )

        ActionIds.FILE_DELETE ->
            availability(
                valid
                        && selectedWritable
                        && WorkspacePathRules.validateDelete(selected.path) == null
            )

        ActionIds.FILE_COPY_PATH ->
            availability(context.selectedPath != null || context.activePath != null)

        ActionIds.FILE_COPY_RESOURCE_ID ->
            availability(canResource)

        ActionIds.TAB_CLOSE ->
            availability(context.activeDocumentId != null)

        ActionIds.TAB_CLOSE_OTHERS ->
            availability(group.documents.size > 1)

        ActionIds.TAB_CLOSE_ALL ->
            availability(documents.isNotEmpty())

        ActionIds.TAB_PIN ->
            availability(context.activeDocumentId != null)

        ActionIds.EDITOR_SPLIT_RIGHT ->
            availability(context.activeDocumentId != null)

        ActionIds.EDITOR_UNDO ->
            availability(editorReady && activeView.controller.canUndo)

        ActionIds.EDITOR_REDO ->
            availability(editorReady && activeView.controller.canRedo)

        ActionIds.EDITOR_CUT,
        ActionIds.EDITOR_COPY ->
            availability(
                editorReady
                        && activeView.controller.selection.normalizedRange().length > 0
            )

        ActionIds.EDITOR_PASTE ->
            availability(editorReady)

        ActionIds.EDITOR_SELECT_ALL,
        ActionIds.EDITOR_FIND,
        ActionIds.EDITOR_REPLACE,
        ActionIds.EDITOR_FIND_NEXT,
        ActionIds.EDITOR_FIND_PREVIOUS,
        ActionIds.EDITOR_ADD_CARET_ABOVE,
        ActionIds.EDITOR_ADD_CARET_BELOW,
        ActionIds.EDITOR_SELECT_NEXT_OCCURRENCE,
        ActionIds.EDITOR_CLEAR_CARETS,
        ActionIds.EDITOR_FOLD,
        ActionIds.EDITOR_UNFOLD,
        ActionIds.EDITOR_COLLAPSE_ALL,
        ActionIds.EDITOR_EXPAND_ALL ->
            availability(editorReady)

        ActionIds.EDITOR_DELETE_LINE,
        ActionIds.EDITOR_DUPLICATE,
        ActionIds.EDITOR_JOIN_LINES,
        ActionIds.EDITOR_INDENT,
        ActionIds.EDITOR_UNINDENT ->
            availability(editorReady && !active.readOnly)

        ActionIds.NAVIGATION_SEARCH_EVERYWHERE,
        ActionIds.NAVIGATION_FIND_ACTION,
        ActionIds.NAVIGATION_GO_TO_FILE,
        ActionIds.NAVIGATION_RECENT_FILES,
        ActionIds.SETTINGS_OPEN,
        ActionIds.KEYMAP_OPEN,
        ActionIds.KEYMAP_RESET,
        ActionIds.VIEW_RESET_LAYOUT,
        ActionIds.VIEW_TOGGLE_STRIPE_LABELS,
        ActionIds.VIEW_TOGGLE_BREADCRUMBS,
        ActionIds.VIEW_HIDE_ALL_WINDOWS,
        ActionIds.DEBUG_THEME_PREVIEW,
        ActionIds.DEBUG_ACTION_INSPECTOR ->
            ActionAvailability.ENABLED

        ActionIds.NAVIGATION_NEXT_PROBLEM,
        ActionIds.NAVIGATION_PREVIOUS_PROBLEM ->
            availability(problems.isNotEmpty())

        ActionIds.NAVIGATION_GO_TO_DEFINITION,
        ActionIds.NAVIGATION_FIND_USAGES ->
            unavailable

        ActionIds.EDITOR_CONTEXT_ACTIONS,
        ActionIds.EDITOR_COMPLETE,
        ActionIds.EDITOR_SMART_COMPLETE,
        ActionIds.EDITOR_REFORMAT,
        ActionIds.REFACTOR_THIS ->
            unavailable

        ActionIds.PROJECT_EXPAND_ALL,
        ActionIds.PROJECT_COLLAPSE_ALL ->
            availability(valid)

        else -> ActionAvailability.ENABLED
    }
}

internal fun availability(enabled: Boolean): ActionAvailability =
    if (enabled) ActionAvailability.ENABLED
    else ActionAvailability(false, UiText("message.databench.action.unavailable"))
