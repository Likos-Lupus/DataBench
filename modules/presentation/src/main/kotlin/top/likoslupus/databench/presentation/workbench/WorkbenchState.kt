package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionRegistry
import top.likoslupus.databench.presentation.action.ActionUiState
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.editor.EditorViewModel
import top.likoslupus.databench.presentation.project.ProjectTreeFilter
import top.likoslupus.databench.presentation.state.*

internal fun WorkbenchViewModel.buildState(): WorkbenchUiState {
    val allRows = tree.rows()
    val filteredRows = ProjectTreeFilter.filter(allRows, projectFilter)
    val actionStates = buildActionStates()
    val active = activeDocument()
    val activeView = active?.sessions?.get(activeGroup)
    val status = buildStatus(active, activeView)
    val dataPack = buildDataPack(active)
    val problemState = intelligence.inspections.state()
    val layout =
        if (ActionIds.CONSOLE in actionStates) this.layout else this.layout.withoutConsole()
    val toolWindows = ToolWindowId.entries.filter { it.actionId in actionStates }.map { id ->
        val zone = layout.zoneOf(id)
        val zoneLayout = zone?.let(layout::zone)
        ToolWindowUiState(
            id = id,
            zone = zone ?: ToolWindowManager.defaultZoneFor(id),
            open = zoneLayout != null && id in zoneLayout.windows,
            active = zoneLayout?.open == id,
            pinned = zoneLayout?.pinned ?: true,
            maximized = zoneLayout?.maximized == true && zoneLayout.open == id,
            badge = when (id) {
                ToolWindowId.PROBLEMS -> problemState.errorCount
                        .takeIf { it > 0 }

                else -> null
            },
        )
    }

    val duplicateNames = documents.values.groupingBy { it.name }.eachCount()
    return WorkbenchUiState(
        generation = generation,
        workspaceName = workspaceName,
        workspace = workspaceState,
        project = ProjectTreeUiState(
            rows = filteredRows,
            selectedPath = tree.selectedPath,
            scrollRow = treeScrollRow,
            filter = projectFilter,
            totalRows = allRows.size,
        ),
        tabs = documents.values.map { document ->
            EditorTabUiState(
                documentId = document.documentId,
                path = document.path,
                name = if ((duplicateNames[document.name] ?: 0) > 1) {
                    val parent = document.path.parent()?.fileName
                    if (parent != null && parent != document.name) {
                        "${document.name} ($parent)"
                    } else {
                        "${document.name} (${document.path.packId.value})"
                    }
                } else {
                    document.name
                },
                dirty = document.session.isDirty,
                readOnly = document.readOnly,
                pinned = document.pinned,
                group = groups.entries.firstOrNull { document.documentId in it.value.documents }?.key
                    ?: EditorGroupId.PRIMARY,
            )
        },
        activeDocumentId = groups.getValue(activeGroup).activeId,
        editorGroups = groups.values.map { group ->
            EditorGroupUiState(
                id = group.id,
                tabs = group.documents.toList(),
                activeDocumentId = group.activeId,
            )
        },
        activeGroup = activeGroup,
        editorSplitEnabled = editorSplitEnabled,
        editorSplitFraction = editorSplitFraction,
        layout = layout,
        toolWindows = toolWindows,
        actions = WorkbenchActionState(
            canRefresh = actionStates[ActionIds.WORKSPACE_REFRESH]?.enabled == true,
            canSaveAll = actionStates[ActionIds.FILE_SAVE_ALL]?.enabled == true,
            canRevert = actionStates[ActionIds.FILE_REVERT]?.enabled == true,
            canCreateFile = actionStates[ActionIds.FILE_NEW]?.enabled == true,
            canRename = actionStates[ActionIds.FILE_RENAME]?.enabled == true,
            canDelete = actionStates[ActionIds.FILE_DELETE]?.enabled == true,
        ),
        actionStates = actionStates,
        editor = editorSettings,
        uiScale = uiScale,
        dataPack = dataPack,
        problems = problemState,
        notifications = notifications,
        showNotifications = settings.showNotifications,
        run = RunUiState(
            summary = runtime.summary,
            lastValidation = runtime.lastValidation,
            lastReload = runtime.lastReload,
            running = runtime.running,
            output = runtime.output,
            packs = runtime.snapshot?.packs.orEmpty(),
            actions = listOfNotNull(
                actionStates[ActionIds.DATAPACK_VALIDATE],
                actionStates[ActionIds.DATAPACK_RELOAD],
                actionStates[ActionIds.DATAPACK_RUN_FUNCTION],
            ),
        ),
        search = searchState,
        searchResults = searchResultsState,
        structure = structure,
        status = status,
        recentFiles = recentPaths.map(::RecentFileUiState),
        notification = notificationState,
        busy = busy,
        revision = revision,
    )
}

internal fun WorkbenchViewModel.buildActionStates(): Map<ActionId, ActionUiState> {
    val context = currentContext()
    val contributions = plugins.actions
    val actions = ActionRegistry.all.filter { plugins.contains(it.id) } +
            contributions.values.map { it.action }.filter { ActionRegistry.get(it.id) == null }
    return actions.associate { action ->
        action.id to ActionUiState(
            action = action,
            shortcut = keymap.bindingFor(action.id)?.displayName,
            availability = actionAvailability(action.id, context),
        )
    }
}

internal fun WorkbenchViewModel.buildStatus(
    active: WorkbenchViewModel.OpenDocumentState?,
    view: EditorViewModel?,
): StatusBarUiState {
    val index = view?.controller?.lineIndex()
    val selections = view?.controller?.selections
    val documentText = view?.text
    val caret = (selections?.primary?.caret ?: 0)
            .coerceIn(0, documentText?.length ?: 0)
    val caretLineIndex = index?.lineOf(caret) ?: 0
    val line = caretLineIndex + 1
    val lineStart = index?.lineStart(caretLineIndex) ?: 0
    val column = documentText?.codePointCount(lineStart, caret)?.plus(1) ?: 1
    val path = active?.path
    val language = when {
        view == null -> null
        view.language == top.likoslupus.databench.language.api.LanguageId.MCFUNCTION ->
            "mcfunction"

        view.language == top.likoslupus.databench.language.api.LanguageId.JSON -> "JSON"
        else -> path?.fileName
                ?.substringAfterLast('.', "")
                ?.uppercase()
                ?.ifEmpty { null }
    }
    val lineEndings = when (view?.controller?.preferredEol) {
        "\r\n" -> "CRLF"
        else -> "LF"
    }
    return StatusBarUiState(
        workspaceName = workspaceName,
        packName = path?.packId?.value,
        line = line,
        column = column,
        selectionLength = selections?.totalSelectionLength ?: 0,
        selectionCount = selections?.selections?.size ?: 0,
        language = language,
        lineEndings = lineEndings,
        readOnly = active?.readOnly ?: true,
        dirty = active?.let(::isDirty) ?: false,
        server = if (workspaceState is WorkspaceUiState.Invalidated) "Disconnected" else serverName,
        indexing = intelligence.index?.let { snapshot ->
            UiText(
                "status.databench.indexing.${snapshot.status.name.lowercase()}",
                snapshot.files.size.toString()
            )
        } ?: UiText("status.databench.indexing.unavailable"),
        busy = busy,
    )
}

internal fun WorkbenchViewModel.buildDataPack(
    active: WorkbenchViewModel.OpenDocumentState?,
): DataPackUiState? {
    val path = actionPath()
        ?: active?.path
        ?: return null
    val root = tree.entry(WorkspacePath.packRoot(path.packId))
        ?: return null
    return DataPackUiState(
        name = root.name,
        path = root.path,
        kind = root.packKind,
        readOnly = root.readOnly,
        description = root.description,
        supportedFormats = root.supportedFormats,
        compatible = root.compatible,
        metadataError = root.metadataError,
        enabled = runtime.snapshot?.packs?.firstOrNull {
            it.workspacePackId == path.packId.value
        }?.enabled ?: root.enabled,
    )
}
