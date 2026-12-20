package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.presentation.action.ActionAvailability
import top.likoslupus.databench.presentation.action.ActionContext
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.state.WorkspaceUiState

private val fileClassifier = DataPackFileClassifier()

internal fun resourceId(path: WorkspacePath): String? {
    val descriptor = fileClassifier.classify(path)
    val id = descriptor.resourceId ?: return null
    return if (descriptor.isTag) "#$id" else id
}

internal fun WorkbenchViewModel.currentContext(): ActionContext =
    ActionContext(
        selectedPath = actionPath(),
        activeDocumentId = activeDocument()?.documentId,
        activePath = activeDocument()?.path,
        editorFocused = !projectFocused && activeEditor != null,
    )

internal fun WorkbenchViewModel.actionAvailability(
    id: ActionId,
    context: ActionContext,
): ActionAvailability {
    if (!plugins.contains(id)) return availability(false)
    val extension = plugins.actions[id]
    if (extension != null &&
        (invalidated || !runCatching { extension.available(context) }.getOrDefault(false))
    ) {
        return availability(false)
    }
    val valid = workspaceState is WorkspaceUiState.Ready
    val selected = context.selectedPath?.let(tree::entry)
    val active = activeDocument()
    val activeView = active?.sessions?.get(activeGroup)
    val editorReady = activeView != null
    val group = groups.getValue(activeGroup)
    val target = context.selectedPath
    val selectedWritable = canWrite && target != null && !busy && when {
        active?.path == target -> !active.readOnly
        else -> selected != null && !selected.readOnly && !selected.isDirectory
    }

    return when (id) {
        ActionIds.WORKSPACE_OPEN ->
            ActionAvailability.ENABLED

        ActionIds.WORKSPACE_REFRESH ->
            availability(!invalidated && !busy)

        ActionIds.DATAPACK_NEW ->
            availability(canWrite && valid && !busy && !invalidated)

        ActionIds.DATAPACK_VALIDATE,
        ActionIds.DATAPACK_RELOAD,
        ActionIds.DATAPACK_RUN_FUNCTION -> runtime.availability(id, valid && !busy && !invalidated)

        ActionIds.CALLERS,
        ActionIds.CALLEES ->
            availability(
                valid && editorReady && intelligence.index != null &&
                        active.name.endsWith(".mcfunction")
            )

        ActionIds.COPY_RESOURCE ->
            availability(
                valid && selectedWritable && refactoring.service != null &&
                        resourceId(target) != null
            )

        ActionIds.RENAME_RESOURCE,
        ActionIds.MOVE_RESOURCE,
        ActionIds.SAFE_DELETE,
        ActionIds.INLINE_FUNCTION,
        ActionIds.RENAME_MACRO,
        ActionIds.RENAME_NAMESPACE,
        ActionIds.RENAME_OBJECTIVE,
        ActionIds.EXTRACT_FUNCTION -> {
            if (!canWrite || !valid || busy || !editorReady || active.readOnly ||
                refactoring.service == null
            ) {
                return availability(false)
            }

            val applicable = when (id) {
                ActionIds.INLINE_FUNCTION -> active.name.endsWith(".mcfunction")
                ActionIds.RENAME_MACRO -> {
                    val parameters = intelligence.index?.files?.get(active.path)?.macroParameters
                    val caret = activeView.controller.selection.caret
                    parameters?.any { it.valid && caret in it.range.start..it.range.end } == true
                }

                ActionIds.EXTRACT_FUNCTION ->
                    !activeView.controller.selection.normalizedRange().isEmpty

                else -> true
            }
            availability(applicable && resourceId(active.path) != null)
        }

        ActionIds.FILE_OPEN ->
            availability(
                selected != null && !selected.isDirectory
            )

        ActionIds.FILE_NEW -> {
            val writable = target?.let {
                tree.entry(WorkspacePath.packRoot(it.packId))?.readOnly == false
            }
                ?: (writablePack() != null)
            availability(canWrite && valid && writable && !busy)
        }

        ActionIds.FILE_SAVE ->
            availability(
                editorReady && !active.readOnly && !busy
                        && activeView.isDirty
            )

        ActionIds.FILE_SAVE_ALL ->
            availability(canWrite && valid && !invalidated && !busy)

        ActionIds.FILE_REVERT ->
            availability(valid && editorReady && !busy)

        ActionIds.FILE_MOVE,
        ActionIds.FILE_RENAME ->
            availability(
                valid && selectedWritable
                        && WorkspacePathRules.validateRename(target) == null
            )

        ActionIds.FILE_DELETE ->
            availability(
                valid && selectedWritable
                        && WorkspacePathRules.validateDelete(target) == null
            )

        ActionIds.FILE_COPY_PATH ->
            availability(context.selectedPath != null || context.activePath != null)

        ActionIds.FILE_COPY_RESOURCE_ID ->
            availability((target ?: context.activePath)?.let(::resourceId) != null)

        ActionIds.TAB_CLOSE ->
            availability(context.activeDocumentId != null)

        ActionIds.PREVIOUS_TAB,
        ActionIds.NEXT_TAB,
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

        ActionIds.EDITOR_CUT ->
            availability(
                editorReady &&
                        !active.readOnly &&
                        !activeView.controller.selection.isEmpty
            )

        ActionIds.EDITOR_COPY ->
            availability(
                editorReady
                        && activeView.controller.selection.normalizedRange().length > 0
            )

        ActionIds.EDITOR_PASTE ->
            availability(editorReady && !active.readOnly)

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
            availability(intelligence.inspections.hasVisibleProblems())

        ActionIds.NAVIGATION_GO_TO_DEFINITION ->
            availability(
                editorReady && valid && (intelligence.index != null ||
                        activeView.commandAt(activeView.controller.selection.caret) != null)
            )

        ActionIds.NAVIGATION_SHOW_USAGES,
        ActionIds.NAVIGATION_FIND_USAGES,
        ActionIds.CALL_HIERARCHY,
        ActionIds.DOCUMENTATION,
        ActionIds.REFACTOR_THIS ->
            availability(editorReady && valid && intelligence.index != null)

        ActionIds.EXTEND_SELECTION, ActionIds.SHRINK_SELECTION, ActionIds.RESOURCE_PREVIEW ->
            availability(editorReady && intelligence.services != null)

        ActionIds.SURROUND -> availability(
            editorReady && !active.readOnly &&
                    !activeView.controller.selection.isEmpty && active.name.endsWith(".mcfunction")
        )

        ActionIds.RECENT_LOCATIONS -> availability(locations.isNotEmpty())
        ActionIds.NAVIGATION_BACK, ActionIds.NAVIGATION_FORWARD -> {
            val direction = if (id == ActionIds.NAVIGATION_BACK) {
                HistoryDirection.BACK
            } else {
                HistoryDirection.FORWARD
            }
            availability(
                valid && !busy && !invalidated && navigationHistory.next(direction) != null
            )
        }

        ActionIds.FIND_TODOS -> availability(intelligence.index != null)
        ActionIds.BOOKMARK -> availability(editorReady)
        ActionIds.BOOKMARKS -> availability(bookmarks.isNotEmpty())
        ActionIds.GO_TO_SYMBOL -> availability(intelligence.index != null)

        ActionIds.EDITOR_CONTEXT_ACTIONS,
        ActionIds.EDITOR_COMPLETE,
        ActionIds.EDITOR_SMART_COMPLETE,
        ActionIds.EDITOR_REFORMAT ->
            availability(valid && editorReady && !active.readOnly && intelligence.services != null)

        ActionIds.PROJECT_EXPAND_ALL,
        ActionIds.PROJECT_COLLAPSE_ALL ->
            availability(valid)

        else -> ActionAvailability.ENABLED
    }
}

internal fun availability(enabled: Boolean): ActionAvailability =
    if (enabled) ActionAvailability.ENABLED
    else ActionAvailability(false, UiText("message.databench.action.unavailable"))
