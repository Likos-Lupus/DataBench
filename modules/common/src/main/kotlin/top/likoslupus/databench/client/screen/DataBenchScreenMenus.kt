package top.likoslupus.databench.client.screen

import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.widget.PopupMenuItem
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionRegistry
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.ToolWindowId
import top.likoslupus.databench.presentation.workbench.ToolWindowZone
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent

internal fun DataBenchScreen.showMainMenu(x: Int, y: Int) {
    val state = viewModel.state
    fun action(id: ActionId, separator: Boolean = false): PopupMenuItem =
        item(id, state, separatorBefore = separator)

    val file = listOf(
        action(ActionIds.FILE_NEW),
        action(ActionIds.DATAPACK_NEW),
        action(ActionIds.FILE_SAVE_ALL, separator = true),
        action(ActionIds.FILE_REVERT),
        action(ActionIds.TAB_CLOSE, separator = true),
    )
    val edit = listOf(
        action(ActionIds.EDITOR_UNDO),
        action(ActionIds.EDITOR_REDO),
        action(ActionIds.EDITOR_CUT, separator = true),
        action(ActionIds.EDITOR_COPY),
        action(ActionIds.EDITOR_PASTE),
        action(ActionIds.EDITOR_SELECT_ALL),
        action(ActionIds.EXTEND_SELECTION),
        action(ActionIds.SHRINK_SELECTION),
        action(ActionIds.SURROUND),
        action(ActionIds.EDITOR_FIND, separator = true),
        action(ActionIds.EDITOR_REPLACE),
        action(ActionIds.EDITOR_FIND_NEXT),
        action(ActionIds.EDITOR_FIND_PREVIOUS),
        action(ActionIds.EDITOR_COMPLETE, separator = true),
        action(ActionIds.EDITOR_SMART_COMPLETE),
        action(ActionIds.EDITOR_CONTEXT_ACTIONS),
        action(ActionIds.EDITOR_REFORMAT),
        action(ActionIds.REFACTOR_THIS),
        action(ActionIds.EDITOR_DELETE_LINE, separator = true),
        action(ActionIds.EDITOR_DUPLICATE),
        action(ActionIds.EDITOR_JOIN_LINES),
        action(ActionIds.EDITOR_INDENT),
        action(ActionIds.EDITOR_UNINDENT),
        action(ActionIds.EDITOR_ADD_CARET_ABOVE, separator = true),
        action(ActionIds.EDITOR_ADD_CARET_BELOW),
        action(ActionIds.EDITOR_SELECT_NEXT_OCCURRENCE),
        action(ActionIds.EDITOR_CLEAR_CARETS),
        action(ActionIds.EDITOR_FOLD, separator = true),
        action(ActionIds.EDITOR_UNFOLD),
        action(ActionIds.EDITOR_COLLAPSE_ALL),
        action(ActionIds.EDITOR_EXPAND_ALL),
    )
    val view = listOf(
        action(ActionIds.TOOLWINDOW_PROJECT),
        action(ActionIds.TOOLWINDOW_STRUCTURE),
        action(ActionIds.TOOLWINDOW_DATAPACK),
        action(ActionIds.TOOLWINDOW_PROBLEMS, separator = true),
        action(ActionIds.TOOLWINDOW_RUN),
        action(ActionIds.CONSOLE),
        action(ActionIds.NOTIFICATIONS),
        action(ActionIds.TOOLWINDOW_SEARCH_RESULTS),
        action(ActionIds.VIEW_TOGGLE_STRIPE_LABELS, separator = true),
        action(ActionIds.VIEW_TOGGLE_BREADCRUMBS),
        action(ActionIds.ZOOM_IN, separator = true),
        action(ActionIds.ZOOM_OUT),
        action(ActionIds.ZOOM_RESET),
        action(ActionIds.VIEW_RESET_LAYOUT, separator = true),
        action(ActionIds.VIEW_HIDE_ALL_WINDOWS, separator = true),
    ).filter { it.actionId in state.actionStates }
    val navigate = listOf(
        action(ActionIds.NAVIGATION_BACK),
        action(ActionIds.NAVIGATION_FORWARD),
        action(ActionIds.NAVIGATION_SEARCH_EVERYWHERE, separator = true),
        action(ActionIds.NAVIGATION_FIND_ACTION),
        action(ActionIds.NAVIGATION_GO_TO_FILE),
        action(ActionIds.GO_TO_SYMBOL),
        action(ActionIds.NAVIGATION_GO_TO_DEFINITION),
        action(ActionIds.NAVIGATION_SHOW_USAGES),
        action(ActionIds.NAVIGATION_FIND_USAGES),
        action(ActionIds.CALL_HIERARCHY),
        action(ActionIds.CALLERS),
        action(ActionIds.CALLEES),
        action(ActionIds.BOOKMARKS),
        action(ActionIds.DOCUMENTATION),
        action(ActionIds.NAVIGATION_RECENT_FILES),
        action(ActionIds.RECENT_LOCATIONS),
        action(ActionIds.PREVIOUS_TAB),
        action(ActionIds.NEXT_TAB),
        action(ActionIds.FIND_TODOS),
        action(ActionIds.RESOURCE_PREVIEW),
        action(ActionIds.NAVIGATION_NEXT_PROBLEM, separator = true),
        action(ActionIds.NAVIGATION_PREVIOUS_PROBLEM),
    ).filter { it.actionId in state.actionStates }
    val run = listOf(
        action(ActionIds.CONSOLE),
        action(ActionIds.DATAPACK_VALIDATE),
        action(ActionIds.DATAPACK_RELOAD),
        action(ActionIds.DATAPACK_RUN_FUNCTION),
    ).filter { it.actionId in state.actionStates }
    val tools = listOf(
        action(ActionIds.SETTINGS_OPEN),
        action(ActionIds.KEYMAP_OPEN),
        action(ActionIds.KEYMAP_RESET, separator = true),
    )

    openPopup(
        x,
        y,
        listOf(
            PopupMenuItem(label = UiText("screen.databench.menu.file"), submenu = file),
            PopupMenuItem(label = UiText("screen.databench.menu.edit"), submenu = edit),
            PopupMenuItem(label = UiText("screen.databench.menu.view"), submenu = view),
            PopupMenuItem(label = UiText("screen.databench.menu.navigate"), submenu = navigate),
            PopupMenuItem(label = UiText("screen.databench.menu.run"), submenu = run),
            PopupMenuItem(label = UiText("screen.databench.menu.tools"), submenu = tools),
        ),
    )
}

internal fun DataBenchScreen.showStripeMenu(id: ToolWindowId, x: Int, y: Int) {
    val state = viewModel.state
    val zone = state.layout.zoneOf(id) ?: ToolWindowZone.LEFT_TOP
    val toggleNames = PopupMenuItem(
        label = UiText("screen.databench.toolwindow.showNames"),
        icon = if (state.layout.showStripeLabels) ActionIcon.CHECK else null,
        onSelected = { viewModel.dispatch(WorkbenchIntent.ToggleStripeLabels) },
    )
    val windows = state.layout.windowsFor(zone).map { item(it.actionId, state) }
    val moves = ToolWindowZone.entries.map { target ->
        PopupMenuItem(
            label = UiText(moveLabelKey(target)),
            enabled = target != zone,
            reason = if (target == zone) UiText("screen.databench.toolwindow.move.current") else null,
            onSelected = {
                viewModel.dispatch(WorkbenchIntent.MoveToolWindow(id, target))
            },
        )
    }
    openPopup(
        x, y,
        buildList {
            addAll(listOf(toggleNames))
            addAll(windows)
            addAll(moves)
        }
    )
}

internal fun moveLabelKey(zone: ToolWindowZone): String =
    when (zone) {
        ToolWindowZone.LEFT_TOP -> "screen.databench.move.leftTop"
        ToolWindowZone.LEFT_BOTTOM -> "screen.databench.move.leftBottom"
        ToolWindowZone.BOTTOM_LEFT -> "screen.databench.move.bottomLeft"
        ToolWindowZone.BOTTOM_RIGHT -> "screen.databench.move.bottomRight"
        ToolWindowZone.RIGHT_TOP -> "screen.databench.move.rightTop"
        ToolWindowZone.RIGHT_BOTTOM -> "screen.databench.move.rightBottom"
    }

internal fun DataBenchScreen.showProjectContext(path: WorkspacePath?, x: Int, y: Int) {
    if (path != null) viewModel.dispatch(WorkbenchIntent.SelectPath(path))
    val state = viewModel.state
    val entry = path?.let(viewModel::entry)
    val ids = buildList {
        if (entry?.isDirectory == false) {
            if (path.fileName?.endsWith(".mcfunction") == true) add(ActionIds.DATAPACK_RUN_FUNCTION)
            add(ActionIds.FILE_OPEN)
            add(ActionIds.FILE_RENAME)
            add(ActionIds.COPY_RESOURCE)
            add(ActionIds.FILE_MOVE)
            add(ActionIds.FILE_DELETE)
            add(ActionIds.FILE_COPY_PATH)
            add(ActionIds.FILE_COPY_RESOURCE_ID)
        } else if (entry != null) {
            if (entry.path.isPackRoot) add(ActionIds.DATAPACK_NEW)
            add(ActionIds.FILE_NEW)
            add(ActionIds.FILE_COPY_PATH)
            add(ActionIds.PROJECT_EXPAND_ALL)
            add(ActionIds.PROJECT_COLLAPSE_ALL)
        } else {
            add(ActionIds.DATAPACK_NEW)
        }
        add(ActionIds.WORKSPACE_REFRESH)
    }
    openPopup(
        x, y,
        ids.mapIndexed { index, id ->
            item(
                id,
                state,
                separatorBefore = index == 3 || index == ids.lastIndex,
            )
        },
    )
}

internal fun DataBenchScreen.showTabContext(documentId: DocumentId, x: Int, y: Int) {
    viewModel.dispatch(WorkbenchIntent.ActivateDocument(documentId))
    val state = viewModel.state
    val ids = listOf(
        ActionIds.TAB_PIN,
        ActionIds.FILE_SAVE,
        ActionIds.FILE_REVERT,
        ActionIds.TAB_CLOSE,
        ActionIds.TAB_CLOSE_OTHERS,
        ActionIds.TAB_CLOSE_ALL,
        ActionIds.FILE_COPY_PATH,
        ActionIds.EDITOR_SPLIT_RIGHT,
    )
    openPopup(
        x, y,
        ids.mapIndexed { index, id ->
            item(id, state, separatorBefore = index == 3)
        },
    )
}

internal fun DataBenchScreen.showEditorContext(x: Int, y: Int) {
    val state = viewModel.state
    val ids = listOf(
        ActionIds.EDITOR_CONTEXT_ACTIONS,
        ActionIds.NAVIGATION_GO_TO_DEFINITION,
        ActionIds.NAVIGATION_SHOW_USAGES,
        ActionIds.NAVIGATION_FIND_USAGES,
        ActionIds.CALLERS,
        ActionIds.CALLEES,
        ActionIds.REFACTOR_THIS,
        ActionIds.EDITOR_REFORMAT,
        ActionIds.BOOKMARK,
        ActionIds.EDITOR_UNDO,
        ActionIds.EDITOR_REDO,
        ActionIds.EDITOR_CUT,
        ActionIds.EDITOR_COPY,
        ActionIds.EDITOR_PASTE,
        ActionIds.EDITOR_SELECT_ALL,
        ActionIds.EDITOR_FIND,
        ActionIds.EDITOR_REPLACE,
        ActionIds.EDITOR_DELETE_LINE,
        ActionIds.EDITOR_DUPLICATE,
        ActionIds.EDITOR_JOIN_LINES,
        ActionIds.EDITOR_FOLD,
        ActionIds.EDITOR_UNFOLD,
        ActionIds.FILE_SAVE,
        ActionIds.FILE_REVERT,
    ).filter { it in state.actionStates }
    openPopup(
        x,
        y,
        ids.map { id ->
            item(
                id,
                state,
                separatorBefore = id in setOf(
                    ActionIds.EDITOR_UNDO,
                    ActionIds.EDITOR_CUT,
                    ActionIds.EDITOR_FIND,
                ),
            )
        },
    )
}

internal fun DataBenchScreen.showTabOverflow(group: EditorGroupId, x: Int, y: Int) {
    val state = viewModel.state
    val groupState = state.editorGroups.firstOrNull { it.id == group }
        ?: return

    val tabs = groupState.tabs.mapNotNull { id ->
        state.tabs.firstOrNull { it.documentId == id }
    }
    val items = tabs.map { tab ->
        PopupMenuItem(
            label = UiText.literal(tab.name),
            icon = IconRenderer.fileIcon(tab.path.fileName.orEmpty()),
            shortcut = if (tab.dirty) {
                Component.translatable("status.databench.modified").string
            } else {
                null
            },
            onSelected = {
                viewModel.dispatch(WorkbenchIntent.ActivateGroup(group))
                viewModel.dispatch(WorkbenchIntent.ActivateDocument(tab.documentId))
            },
        )
    }
    if (items.isEmpty())
        return

    openPopup(x, y, items)
}

internal fun item(
    id: ActionId,
    state: WorkbenchUiState,
    separatorBefore: Boolean = false,
): PopupMenuItem {
    val action = state.actionStates[id]
    return PopupMenuItem(
        label = action?.action?.label ?: ActionRegistry.get(id)?.label ?: UiText.literal(id.value),
        actionId = id,
        icon = action?.action?.icon,
        enabled = action?.enabled ?: false,
        reason = action?.availability?.reason,
        shortcut = action?.shortcut,
        separatorBefore = separatorBefore,
    )
}

internal fun DataBenchScreen.showRefactorings() {
    val ids = listOf(
        ActionIds.RENAME_RESOURCE,
        ActionIds.MOVE_RESOURCE,
        ActionIds.RENAME_NAMESPACE,
        ActionIds.RENAME_OBJECTIVE,
        ActionIds.RENAME_MACRO,
        ActionIds.COPY_RESOURCE,
        ActionIds.EXTRACT_FUNCTION,
        ActionIds.INLINE_FUNCTION,
        ActionIds.SAFE_DELETE,
    )
    openPopup(width / 2 - 90, height / 2 - 70, ids.map { item(it, viewModel.state) })
}
