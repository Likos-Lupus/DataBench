package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.editor.Clipboard
import top.likoslupus.databench.core.editor.EditorCommand
import top.likoslupus.databench.core.workspace.ProjectTreeModel
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.presentation.action.ActionDispatcher
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.editor.EditorDocumentSession
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.editor.EditorViewModel
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.keymap.KeymapConfig
import top.likoslupus.databench.presentation.keymap.KeymapDefaults
import top.likoslupus.databench.presentation.language.LanguageAnalysisEvents
import top.likoslupus.databench.presentation.language.LanguageDocumentState
import top.likoslupus.databench.presentation.plugin.DataBenchPlugin
import top.likoslupus.databench.presentation.plugin.PluginManager
import top.likoslupus.databench.presentation.project.ProjectTreeFilter
import top.likoslupus.databench.presentation.search.SearchEverywhereModel
import top.likoslupus.databench.presentation.search.SearchMode
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.settings.EditorSettings
import top.likoslupus.databench.presentation.settings.WorkbenchSettings
import top.likoslupus.databench.presentation.settings.WorkbenchSettingsStore
import top.likoslupus.databench.presentation.state.*
import java.util.*
import java.util.concurrent.*
import kotlin.math.round

class WorkbenchViewModel(
    val generation: Long,
    internal val clientExecutor: Executor,
    internal val clipboard: Clipboard,
    internal val useCases: WorkbenchUseCases,
    initialSettings: WorkbenchSettings = WorkbenchSettings(),
    internal val settingsStore: WorkbenchSettingsStore? = null,
    val workspaceName: String = "Workspace",
    val serverName: String = "Integrated",
    internal val canWrite: Boolean = true,
    internal val recovery: DocumentRecovery? = null,
    installedPlugins: List<DataBenchPlugin> = emptyList(),
) : ActionDispatcher {

    internal class OpenDocumentState(
        var path: WorkspacePath,
        var stamp: FileStamp,
        var readOnly: Boolean,
        var pinned: Boolean = false,
        val session: EditorDocumentSession,
    ) {

        var checkpoint: RecoveryCheckpoint? = null
        var reviewed = false
        var recoveryFailed = false

        val documentId: DocumentId
            get() = session.documentId

        val sessions: MutableMap<EditorGroupId, EditorViewModel>
            get() = session.views

        val name: String
            get() = path.fileName ?: path.packId.value

    }

    internal data class GroupState(
        val id: EditorGroupId,
        val documents: MutableList<DocumentId> = ArrayList(),
        var activeId: DocumentId? = null,
    )

    internal val tree = ProjectTreeModel()
    internal val filteredTree = ProjectTreeFilter.Cache()
    internal val treeExpansion = ProjectTreeExpansion(this)
    internal val documents = LinkedHashMap<DocumentId, OpenDocumentState>()
    internal val groups =
        linkedMapOf(
            EditorGroupId.PRIMARY to GroupState(EditorGroupId.PRIMARY),
            EditorGroupId.SECONDARY to GroupState(EditorGroupId.SECONDARY),
        )
    internal val effects = ArrayDeque<WorkbenchEffect>()
    internal val observers = CopyOnWriteArrayList<(WorkbenchUiState) -> Unit>()
    internal val problems = ArrayList<ProblemUiState>()
    internal val recentPaths = ArrayList<WorkspacePath>()
    internal var settings: WorkbenchSettings = initialSettings.normalized()
    internal var layout: ToolWindowLayoutState = settings.layout.withConsole()
    internal var editorSettings: EditorSettings = settings.editor
    internal var uiScale: Float = settings.uiScale
    internal var keymap: KeymapConfig = settings.keymap
    internal var editorSplitEnabled: Boolean = settings.editorSplitEnabled
    internal var editorSplitFraction: Double = settings.editorSplitFraction
    internal var activeGroup: EditorGroupId = EditorGroupId.PRIMARY
    internal var workspaceState: WorkspaceUiState = WorkspaceUiState.Loading
    internal var projectFilter: String = ""
    internal var projectFocused = false
    internal val opening = mutableMapOf<WorkspacePath, OpenRequest>()
    internal var navigationSequence = 0L

    internal var busy: Boolean = false
        get() = field || opening.isNotEmpty()

    internal var treeScrollRow: Int = 0
    internal var invalidated: Boolean = false
    internal var revision: Long = 0L
    internal var lastDirty: MutableMap<DocumentId, Boolean> = HashMap()
    internal var nextProblemId: Long = 1L
    internal var nextNotificationId: Long = 1L
    internal var searchState: SearchUiState = SearchUiState()
    internal var notificationState: ToastUiState? = null
    internal var notifications = NotificationsUiState()
    val plugins = PluginManager(installedPlugins, settings.disabledPlugins) { id, error ->
        System.getLogger("DataBench.Plugins")
                .log(System.Logger.Level.WARNING, "Plugin $id failed", error)
    }
    val console = ConsoleSession()
    internal var searchResultsState: SearchResultsUiState = SearchResultsUiState()

    val refactoring = WorkbenchRefactoring(this)
    val runtime = WorkbenchRuntime(this)
    val intelligence = WorkbenchIntelligence(this)
    internal val languageVersions = ConcurrentHashMap<DocumentId, Long>()
    internal var structure = emptyList<SearchResult>()
    internal var navigation: NavigationQuery? = null
    internal val navigationHistory = NavigationHistory()
    internal val outline = OutlineState()
    internal val locations = ArrayDeque<SearchResult>()
    internal var selectionHistory: SelectionHistory? = null
    internal val bookmarks = LinkedHashMap<Pair<WorkspacePath, Int>, SearchResult>()

    var state: WorkbenchUiState = buildState()
        private set

    var languageEvents: LanguageAnalysisEvents? = null

    val activeEditor: EditorViewModel?
        get() = activeDocument()?.sessions?.get(activeGroup)

    init {
        settings.recentFiles.forEach { raw ->
            WorkspacePath.parseFull(raw)?.let { recentPaths += it }
        }
    }

    internal fun actionPath(): WorkspacePath? =
        if (projectFocused) tree.selectedPath else activeDocument()?.path ?: tree.selectedPath

    fun focusProject() {
        navigationSequence++
        if (projectFocused) return
        projectFocused = true
        publish()
    }

    fun selectedEntry(): FileEntry? =
        tree.selectedPath?.let(tree::entry)

    fun entry(path: WorkspacePath): FileEntry? =
        tree.entry(path)

    fun editorFor(documentId: DocumentId, group: EditorGroupId): EditorViewModel? =
        documents[documentId]?.sessions?.get(group)

    fun documentVersion(documentId: DocumentId): Long? =
        languageVersions[documentId]

    internal fun notifyLanguage(document: OpenDocumentState) {
        val previous = languageVersions.put(document.documentId, document.session.documentVersion)
        if (previous == null) intelligence.documentOpened(document.path, document.session.text)
        else if (previous != document.session.documentVersion)
            intelligence.documentChanged(document.path)
        languageEvents?.documentChanged(
            LanguageDocumentState(
                documentId = document.documentId,
                path = document.path,
                version = document.session.documentVersion,
                text = document.session.text,
            )
        )
    }

    internal fun notifyLanguage(view: EditorViewModel) {
        val previous = languageVersions.put(view.documentId, view.documentVersion)
        if (previous != null && previous != view.documentVersion)
            intelligence.documentChanged(view.path)
        languageEvents?.documentChanged(
            LanguageDocumentState(
                documentId = view.documentId,
                path = view.path,
                version = view.documentVersion,
                text = view.text,
            )
        )
    }

    fun activeEditorFor(group: EditorGroupId): EditorViewModel? =
        groups.getValue(group).activeId?.let(documents::get)?.sessions?.get(group)

    fun writablePackId(): PackId? =
        writablePack()?.path?.packId

    fun addObserver(observer: (WorkbenchUiState) -> Unit) {
        observers += observer
    }

    fun removeObserver(observer: (WorkbenchUiState) -> Unit) {
        observers -= observer
    }

    fun pollEffects(): List<WorkbenchEffect> {
        val result = effects.toList()
        effects.clear()
        return result
    }

    fun dispatch(intent: WorkbenchIntent) {
        if (refactoring.applying && intent != WorkbenchIntent.WorkspaceInvalidated) return
        if (invalidated && !isAllowedWhenInvalidated(intent)) {
            emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed())))
            return
        }
        when (intent) {
            WorkbenchIntent.RefreshWorkspace -> refreshWorkspace()
            is WorkbenchIntent.ScrollTree -> {
                treeScrollRow = intent.row.coerceAtLeast(0)
                publish()
            }

            is WorkbenchIntent.SelectPath -> {
                navigationSequence++
                projectFocused = true
                tree.select(intent.path)
                publish()
            }

            is WorkbenchIntent.ToggleDirectory ->
                toggleDirectory(intent.path)

            is WorkbenchIntent.OpenFile ->
                openFile(intent.path)

            is WorkbenchIntent.ActivateDocument ->
                activate(intent.documentId, activeGroup)

            is WorkbenchIntent.CloseDocument ->
                closeDocument(intent.documentId)

            is WorkbenchIntent.ConfirmCloseDocument ->
                removeDocument(intent.documentId)

            WorkbenchIntent.SaveAll ->
                saveAll()

            is WorkbenchIntent.RevertDocument ->
                revertDocument(intent.documentId, confirmed = false)

            is WorkbenchIntent.ConfirmRevertDocument ->
                revertDocument(intent.documentId, confirmed = true)

            is WorkbenchIntent.CreateFile ->
                createFile(intent.packId, intent.relativePath)

            is WorkbenchIntent.RenameFile ->
                renameFile(intent.source, intent.targetRelativePath)

            is WorkbenchIntent.DeleteFile ->
                deleteFile(intent.path)

            is WorkbenchIntent.ConfirmDeleteFile ->
                deleteFile(intent.path)

            is WorkbenchIntent.CreateDataPack ->
                createDataPack(intent.name, intent.description)

            WorkbenchIntent.DiscardAll ->
                discardAll()

            WorkbenchIntent.WorkspaceInvalidated ->
                invalidate()

            is WorkbenchIntent.PerformAction ->
                performAction(intent.actionId)

            is WorkbenchIntent.ShowToolWindow ->
                updateLayout(ToolWindowManager.show(layout, intent.id))

            is WorkbenchIntent.HideToolWindow ->
                updateLayout(ToolWindowManager.hide(layout, intent.id))

            is WorkbenchIntent.HideToolWindowZone ->
                updateLayout(ToolWindowManager.hideZone(layout, intent.zone))

            WorkbenchIntent.HideAllToolWindows ->
                updateLayout(ToolWindowManager.hideAll(layout))

            WorkbenchIntent.RestoreAllToolWindows ->
                updateLayout(ToolWindowManager.restoreAll(layout))

            is WorkbenchIntent.ToggleToolWindowMaximized ->
                updateLayout(ToolWindowManager.toggleMaximized(layout, intent.id))

            is WorkbenchIntent.ToggleToolWindowPin ->
                updateLayout(ToolWindowManager.togglePin(layout, intent.zone))

            is WorkbenchIntent.SetZoneFraction ->
                updateLayout(ToolWindowManager.setFraction(layout, intent.zone, intent.fraction))

            is WorkbenchIntent.SetZoneSplitFraction ->
                updateLayout(
                    ToolWindowManager.setSplitFraction(
                        layout,
                        intent.zone,
                        intent.fraction
                    )
                )

            is WorkbenchIntent.SetSideSplitFraction ->
                updateLayout(layout.copy(sideSplitFraction = intent.fraction))

            is WorkbenchIntent.SetStripeLabels ->
                updateLayout(layout.copy(showStripeLabels = intent.visible))

            is WorkbenchIntent.SetNavigationBar ->
                updateLayout(layout.copy(navigationBar = intent.position))

            is WorkbenchIntent.SetStripeWidth ->
                updateLayout(ToolWindowManager.setStripeWidth(layout, intent.anchor, intent.width))

            is WorkbenchIntent.MoveToolWindow ->
                updateLayout(ToolWindowManager.moveTo(layout, intent.id, intent.zone))

            WorkbenchIntent.ToggleStripeLabels ->
                updateLayout(ToolWindowManager.toggleShowLabels(layout))

            WorkbenchIntent.CycleNavigationBar ->
                updateLayout(ToolWindowManager.cycleNavigationBar(layout))

            is WorkbenchIntent.SetProjectFilter -> {
                projectFilter = intent.query
                treeScrollRow = 0
                publish()
            }

            WorkbenchIntent.ExpandAll ->
                expandAll()

            WorkbenchIntent.CollapseAll -> collapseProject()

            is WorkbenchIntent.PinDocument ->
                togglePin(intent.documentId)

            is WorkbenchIntent.CloseOtherDocuments ->
                closeOthers(intent.documentId)

            WorkbenchIntent.CloseAllDocuments ->
                closeAll()

            is WorkbenchIntent.SplitRight ->
                splitRight(intent.documentId)

            WorkbenchIntent.Unsplit ->
                unsplit()

            is WorkbenchIntent.SetEditorSplitFraction -> {
                editorSplitFraction = intent.fraction.coerceIn(0.25, 0.75)
                persistSettings()
                publish()
            }

            is WorkbenchIntent.ActivateGroup ->
                activateGroup(intent.group)

            is WorkbenchIntent.ApplyEditorIntent -> {
                activeEditor?.apply(intent.intent)
                activeDocument()?.let { checkpoint(it) }
                activeEditor?.let { notifyLanguage(it) }
                publish()
            }

            is WorkbenchIntent.UpdateEditorSettings -> {
                editorSettings = intent.settings.normalized()
                applyEditorSettings()
                persistSettings()
                publish()
            }

            is WorkbenchIntent.SetUiScale -> {
                if (!intent.scale.isFinite()) return
                val next = intent.scale.coerceIn(
                    WorkbenchSettings.MIN_UI_SCALE,
                    WorkbenchSettings.MAX_UI_SCALE,
                )
                if (next == uiScale) return
                uiScale = next
                persistSettings()
                publish()
            }

            is WorkbenchIntent.OpenProblem ->
                openProblem(intent.problemId)

            WorkbenchIntent.NextProblem ->
                moveProblem(1)

            WorkbenchIntent.PreviousProblem ->
                moveProblem(-1)
        }
    }

    fun syncEditorState() {
        var changed = false
        documents.values.forEach { document ->
            checkpoint(document)
            if (languageVersions[document.documentId] != document.session.documentVersion) {
                notifyLanguage(document)
                changed = true
            }
            val dirty = document.session.isDirty
            if (lastDirty[document.documentId] != dirty) {
                lastDirty[document.documentId] = dirty
                changed = true
            }
        }
        if (changed) publish()
    }

    fun invalidate() {
        if (invalidated) return
        documents.values.forEach { document ->
            if (document.recoveryFailed) document.checkpoint = null
            checkpoint(document)
        }
        recovery?.close()
        invalidated = true
        outline.clear()
        structure = emptyList()
        treeExpansion.cancel()
        refactoring.cancel()
        plugins.close()
        console.clear()
        intelligence.invalidate()
        languageVersions.clear()
        languageEvents?.workspaceInvalidated()
        workspaceState = WorkspaceUiState.Invalidated
        documents.values.forEach { document ->
            document.readOnly = true
            document.session.readOnly = true
            document.sessions.values.forEach { it.controller.readOnly = true }
        }
        busy = false
        publish()
        emit(
            WorkbenchEffect.ShowMessage(
                WorkspaceMessages.warning("message.databench.workspace.invalidated")
            )
        )
    }

    fun focusEditor(group: EditorGroupId) {
        if (group == EditorGroupId.SECONDARY && !editorSplitEnabled) return
        navigationSequence++
        val next = ToolWindowManager.autoHideUnpinned(layout, null)
        if (activeGroup == group && !projectFocused && layout == next) return
        activeGroup = group
        projectFocused = false
        if (next != layout) {
            layout = next
            persistSettings()
        }
        publish()
    }

    fun refreshStatus() {
        rememberLocation()
        publish()
    }

    private fun isAllowedWhenInvalidated(intent: WorkbenchIntent): Boolean =
        when (intent) {
            WorkbenchIntent.DiscardAll,
            WorkbenchIntent.WorkspaceInvalidated,
            WorkbenchIntent.CollapseAll,
            is WorkbenchIntent.PerformAction,
            is WorkbenchIntent.ScrollTree,
            is WorkbenchIntent.SelectPath,
            is WorkbenchIntent.ActivateDocument,
            is WorkbenchIntent.CloseDocument,
            is WorkbenchIntent.ConfirmCloseDocument,
            is WorkbenchIntent.ActivateGroup,
            is WorkbenchIntent.ApplyEditorIntent,
            is WorkbenchIntent.UpdateEditorSettings,
            is WorkbenchIntent.SetUiScale,
            is WorkbenchIntent.ShowToolWindow,
            is WorkbenchIntent.HideToolWindow,
            is WorkbenchIntent.HideToolWindowZone,
            WorkbenchIntent.HideAllToolWindows,
            WorkbenchIntent.RestoreAllToolWindows,
            is WorkbenchIntent.ToggleToolWindowMaximized,
            is WorkbenchIntent.ToggleToolWindowPin,
            is WorkbenchIntent.SetZoneFraction,
            is WorkbenchIntent.SetZoneSplitFraction,
            is WorkbenchIntent.SetSideSplitFraction,
            is WorkbenchIntent.SetStripeLabels,
            is WorkbenchIntent.SetNavigationBar,
            is WorkbenchIntent.SetStripeWidth,
            is WorkbenchIntent.MoveToolWindow,
            WorkbenchIntent.ToggleStripeLabels,
            WorkbenchIntent.CycleNavigationBar,
            is WorkbenchIntent.SetProjectFilter,
            is WorkbenchIntent.PinDocument,
            is WorkbenchIntent.CloseOtherDocuments,
            WorkbenchIntent.CloseAllDocuments,
            is WorkbenchIntent.OpenProblem,
            WorkbenchIntent.NextProblem,
            WorkbenchIntent.PreviousProblem -> true

            else -> false
        }

    fun requestCloseWorkbench() {
        if (documents.values.none { isDirty(it) }) return
        emit(
            WorkbenchEffect.RequestConfirmation(
                ConfirmationRequest(
                    kind = ConfirmationKind.CLOSE_WORKBENCH,
                    title = UiText("screen.databench.unsaved"),
                    message = UiText("screen.databench.unsaved.all"),
                    confirmLabel = UiText("screen.databench.unsaved.discard_all"),
                    dangerous = true,
                )
            )
        )
    }

    fun search(
        query: String,
        mode: SearchMode,
        translate: ((UiText) -> String)? = null,
    ): List<SearchResult> {
        val actions = state.actionStates.values.toList()
        val files = tree.rows()
                .mapNotNull { it.path }
                .filter { path -> tree.entry(path)?.isDirectory == false }
        return SearchEverywhereModel.search(
            query,
            mode,
            actions,
            (files + intelligence.index?.files?.keys.orEmpty()).distinct(),
            recentPaths.toList(),
            intelligence.index,
            intelligence.runtime,
            translate,
        )
    }

    fun executeSearchResult(result: SearchResult) {
        result.actionId?.let {
            performAction(it)
            return
        }
        result.path?.let { path ->
            if (invalidated || refactoring.applying) return
            openFile(path, EditorLocation(path, activeGroup, result))
        }
        if (result.path == null && result.kind == SearchResultKind.REGISTRY) {
            clipboard.write(result.title)
            emit(
                WorkbenchEffect.ShowMessage(
                    UiMessage(
                        UiText("message.databench.copy.resourceId", result.title)
                    )
                )
            )
        }
    }

    fun actionForGesture(gesture: KeyGesture): ActionId? {
        val actions = keymap.overrides.keys + KeymapDefaults.bindings.keys
        return actions.firstOrNull { it in state.actionStates && keymap.bindingFor(it) == gesture }
    }

    fun setKeymapBinding(
        action: ActionId,
        gesture: KeyGesture
    ) {
        keymap = keymap.withBinding(action, gesture)
        persistSettings()
        publish()
    }

    fun clearKeymapBinding(action: ActionId) {
        keymap = keymap.withoutBinding(action)
        persistSettings()
        publish()
    }

    fun resetKeymap(action: ActionId) {
        keymap = keymap.reset(action)
        persistSettings()
        publish()
    }

    fun resetAllKeymap() {
        keymap = keymap.resetAll()
        persistSettings()
        publish()
    }

    fun configurePlugins(disabled: Set<String>) {
        if (invalidated || disabled == plugins.disabled) return
        plugins.configure(disabled)
        settings = settings.copy(disabledPlugins = plugins.disabled)
        if (!plugins.contains(ActionIds.CONSOLE)) {
            layout = ToolWindowManager.hide(layout, ToolWindowId.CONSOLE)
            console.clear()
        }
        val query = navigation
        if (query != null && (query.hierarchy && !plugins.contains(ActionIds.CALL_HIERARCHY) ||
                    query.symbol == null && !plugins.contains(ActionIds.FIND_TODOS))
        ) {
            query.ticket++
            navigation = null
            searchResultsState = SearchResultsUiState()
            layout = ToolWindowManager.hide(layout, ToolWindowId.SEARCH_RESULTS)
        }
        intelligence.pluginsChanged()
        persistSettings()
        publish()
    }

    fun configureNotifications(enabled: Boolean) {
        settings = settings.copy(showNotifications = enabled)
        if (!enabled) notificationState = null
        persistSettings()
        publish()
    }

    fun clearNotifications() {
        notifications = NotificationsUiState()
        notificationState = null
        publish()
    }

    fun markNotificationsRead() {
        notifications = notifications.copy(unread = 0)
        notificationState = null
        publish()
    }

    fun resetLayout() {
        updateLayout(ToolWindowLayoutState())
    }

    override fun performAction(actionId: ActionId) {
        if (refactoring.applying) return
        val available = actionAvailability(actionId, currentContext())
        if (!available.enabled) {
            emit(
                WorkbenchEffect.ShowMessage(
                    UiMessage(
                        available.reason ?: UiText("message.databench.action.disabled"),
                        MessageSeverity.WARNING,
                    )
                )
            )
            return
        }
        plugins.actions[actionId]?.let { extension ->
            try {
                extension.perform(this)
            } catch (error: Exception) {
                alert("message.databench.operation_error", error.message.orEmpty())
            }
            return
        }
        when (actionId) {
            ActionIds.NOTIFICATIONS -> {
                markNotificationsRead()
                emit(WorkbenchEffect.OpenNotifications)
            }

            ActionIds.WORKSPACE_OPEN -> {
                updateLayout(ToolWindowManager.show(layout, ToolWindowId.PROJECT))
            }

            ActionIds.WORKSPACE_REFRESH -> {
                intelligence.services?.refresh?.invoke()
                refreshWorkspace()
            }

            ActionIds.DATAPACK_NEW ->
                emit(WorkbenchEffect.OpenNewDataPack)

            ActionIds.FILE_OPEN ->
                selectedEntry()?.path?.let { openFile(it) }

            ActionIds.FILE_NEW -> {
                val pack = writablePackId() ?: return
                emit(WorkbenchEffect.OpenNewFile(pack, initialNewPath()))
            }

            ActionIds.FILE_SAVE ->
                activeDocument()?.let { saveDocuments(listOf(it)) }

            ActionIds.FILE_SAVE_ALL ->
                saveAll()

            ActionIds.FILE_REVERT ->
                activeDocument()?.let { revertDocument(it.documentId, false) }

            ActionIds.FILE_RENAME, ActionIds.FILE_MOVE, ActionIds.FILE_DELETE -> {
                val path = actionPath() ?: return
                if (refactoring.service != null && resourceId(path) != null) {
                    refactoring.request(
                        when (actionId) {
                            ActionIds.FILE_MOVE -> ActionIds.MOVE_RESOURCE
                            ActionIds.FILE_DELETE -> ActionIds.SAFE_DELETE
                            else ->
                                if (projectFocused) {
                                    ActionIds.RENAME_RESOURCE
                                } else {
                                    ActionIds.FILE_RENAME
                                }
                        },
                        path,
                    )
                } else if (actionId == ActionIds.FILE_DELETE) requestDelete(path)
                else emit(
                    WorkbenchEffect.OpenPathInput(
                        if (actionId == ActionIds.FILE_RENAME) {
                            PathInputMode.RENAME
                        } else {
                            PathInputMode.MOVE
                        },
                        path,
                    )
                )
            }

            ActionIds.FILE_COPY_PATH ->
                copyPath(false)

            ActionIds.FILE_COPY_RESOURCE_ID ->
                copyPath(true)

            ActionIds.TAB_CLOSE ->
                activeDocument()?.let { closeDocument(it.documentId) }

            ActionIds.TAB_CLOSE_OTHERS ->
                activeDocument()?.let { closeOthers(it.documentId) }

            ActionIds.TAB_CLOSE_ALL ->
                closeAll()

            ActionIds.TAB_PIN ->
                activeDocument()?.let { togglePin(it.documentId) }

            ActionIds.EDITOR_SPLIT_RIGHT ->
                activeDocument()?.let { splitRight(it.documentId) }

            ActionIds.EDITOR_UNDO ->
                dispatchEditor(EditorCommand.Undo)

            ActionIds.EDITOR_REDO ->
                dispatchEditor(EditorCommand.Redo)

            ActionIds.EDITOR_CUT ->
                dispatchEditor(EditorCommand.Cut)

            ActionIds.EDITOR_COPY ->
                dispatchEditor(EditorCommand.Copy)

            ActionIds.EDITOR_PASTE ->
                dispatchEditor(EditorCommand.Paste)

            ActionIds.EDITOR_SELECT_ALL ->
                dispatchEditor(EditorCommand.SelectAll)

            ActionIds.EDITOR_FIND ->
                activeEditor?.openFind(replace = false).also { publish() }

            ActionIds.EDITOR_REPLACE ->
                activeEditor?.openFind(replace = true).also { publish() }

            ActionIds.EDITOR_FIND_NEXT ->
                activeEditor?.findNext().also { publish() }

            ActionIds.EDITOR_FIND_PREVIOUS ->
                activeEditor?.findPrevious().also { publish() }

            ActionIds.EDITOR_DELETE_LINE ->
                dispatchEditor(EditorCommand.DeleteLine)

            ActionIds.EDITOR_DUPLICATE ->
                dispatchEditor(EditorCommand.DuplicateLineOrSelection)

            ActionIds.EDITOR_JOIN_LINES ->
                dispatchEditor(EditorCommand.JoinLines)

            ActionIds.EDITOR_INDENT ->
                dispatchEditor(EditorCommand.IndentSelection)

            ActionIds.EDITOR_UNINDENT ->
                dispatchEditor(EditorCommand.UnindentSelection)

            ActionIds.EDITOR_ADD_CARET_ABOVE ->
                dispatchEditor(EditorCommand.AddCaretAbove)

            ActionIds.EDITOR_ADD_CARET_BELOW ->
                dispatchEditor(EditorCommand.AddCaretBelow)

            ActionIds.EDITOR_SELECT_NEXT_OCCURRENCE ->
                dispatchEditor(EditorCommand.SelectNextOccurrence)

            ActionIds.EDITOR_CLEAR_CARETS ->
                dispatchEditor(EditorCommand.ClearSecondaryCarets)

            ActionIds.EDITOR_FOLD ->
                activeEditor?.foldAtCaret().also { publish() }

            ActionIds.EDITOR_UNFOLD ->
                activeEditor?.unfoldAtCaret().also { publish() }

            ActionIds.EDITOR_COLLAPSE_ALL ->
                activeEditor?.collapseAll().also { publish() }

            ActionIds.EDITOR_EXPAND_ALL ->
                activeEditor?.expandAll().also { publish() }

            ActionIds.NAVIGATION_SEARCH_EVERYWHERE ->
                emit(WorkbenchEffect.OpenSearch(SearchMode.ALL))

            ActionIds.NAVIGATION_FIND_ACTION ->
                emit(WorkbenchEffect.OpenSearch(SearchMode.ACTIONS))

            ActionIds.NAVIGATION_GO_TO_FILE ->
                emit(WorkbenchEffect.OpenSearch(SearchMode.FILES))

            ActionIds.NAVIGATION_RECENT_FILES ->
                emit(WorkbenchEffect.OpenSearch(SearchMode.RECENT))

            ActionIds.NAVIGATION_NEXT_PROBLEM ->
                moveProblem(1)

            ActionIds.NAVIGATION_PREVIOUS_PROBLEM ->
                moveProblem(-1)

            ActionIds.PROJECT_EXPAND_ALL ->
                expandAll()

            ActionIds.PROJECT_COLLAPSE_ALL -> collapseProject()

            ActionIds.SETTINGS_OPEN -> emit(WorkbenchEffect.OpenSettings)
            ActionIds.KEYMAP_OPEN -> emit(WorkbenchEffect.OpenKeymap)
            ActionIds.EDITOR_COMPLETE -> intelligence.complete(false)
            ActionIds.EDITOR_SMART_COMPLETE -> intelligence.complete(true)
            ActionIds.DOCUMENTATION -> activeEditor?.let {
                intelligence.showDocumentation(it.controller.selection.caret, explicit = true)
            }

            ActionIds.NAVIGATION_GO_TO_DEFINITION,
            ActionIds.NAVIGATION_SHOW_USAGES,
            ActionIds.NAVIGATION_FIND_USAGES -> navigateSymbol(actionId)

            ActionIds.GO_TO_SYMBOL -> emit(WorkbenchEffect.OpenSearch(SearchMode.SYMBOLS))
            ActionIds.EXTEND_SELECTION -> expandSelection()
            ActionIds.SHRINK_SELECTION -> shrinkSelection()
            ActionIds.SURROUND -> surroundCommand()
            ActionIds.PREVIOUS_TAB -> cycleTab(-1)
            ActionIds.NEXT_TAB -> cycleTab(1)
            ActionIds.RECENT_LOCATIONS -> showResults(locations.toList())
            ActionIds.NAVIGATION_BACK -> traverseHistory(HistoryDirection.BACK)
            ActionIds.NAVIGATION_FORWARD -> traverseHistory(HistoryDirection.FORWARD)
            ActionIds.RESOURCE_PREVIEW -> previewResource()
            ActionIds.BOOKMARK -> toggleBookmark()
            ActionIds.BOOKMARKS -> showResults(bookmarks.values.toList())
            ActionIds.EDITOR_REFORMAT -> formatEditor()
            ActionIds.EDITOR_CONTEXT_ACTIONS -> contextActions()
            ActionIds.COPY_RESOURCE -> actionPath()?.let { refactoring.request(actionId, it) }
            ActionIds.REFACTOR_THIS -> emit(WorkbenchEffect.ShowRefactorings)
            ActionIds.DATAPACK_VALIDATE,
            ActionIds.DATAPACK_RELOAD,
            ActionIds.DATAPACK_RUN_FUNCTION ->
                runtime.request(actionId)

            ActionIds.RENAME_RESOURCE,
            ActionIds.MOVE_RESOURCE,
            ActionIds.SAFE_DELETE,
            ActionIds.INLINE_FUNCTION,
            ActionIds.RENAME_MACRO,
            ActionIds.RENAME_NAMESPACE,
            ActionIds.RENAME_OBJECTIVE,
            ActionIds.EXTRACT_FUNCTION ->
                activeDocument()?.let { refactoring.request(actionId, it.path) }

            ActionIds.ZOOM_IN, ActionIds.ZOOM_OUT, ActionIds.ZOOM_RESET -> {
                val step = when (actionId) {
                    ActionIds.ZOOM_IN -> 1
                    ActionIds.ZOOM_OUT -> -1
                    else -> 0
                }
                val scale = if (step == 0) 1f else (round(uiScale * 10) + step) / 10
                dispatch(WorkbenchIntent.SetUiScale(scale))
            }

            ActionIds.VIEW_RESET_LAYOUT -> {
                resetLayout()
            }

            ActionIds.VIEW_TOGGLE_STRIPE_LABELS ->
                updateLayout(ToolWindowManager.toggleShowLabels(layout))

            ActionIds.VIEW_TOGGLE_BREADCRUMBS ->
                updateLayout(ToolWindowManager.cycleNavigationBar(layout))

            ActionIds.VIEW_HIDE_ALL_WINDOWS ->
                updateLayout(ToolWindowManager.toggleAll(layout))

            ActionIds.KEYMAP_RESET -> {
                keymap = keymap.resetAll()
                persistSettings()
                emit(
                    WorkbenchEffect.ShowMessage(
                        UiMessage(UiText("message.databench.keymap.reset"), MessageSeverity.INFO)
                    )
                )
                publish()
            }

            ActionIds.DEBUG_THEME_PREVIEW ->
                emit(WorkbenchEffect.OpenThemePreview)

            ActionIds.DEBUG_ACTION_INSPECTOR ->
                emit(WorkbenchEffect.OpenActionInspector)

            else -> ToolWindowId.forAction(actionId)?.let { id ->
                if (layout.isVisible(id)) {
                    updateLayout(ToolWindowManager.hide(layout, id))
                } else {
                    updateLayout(ToolWindowManager.show(layout, id))
                }
            } ?: Unit
        }
    }

    private fun dispatchEditor(command: EditorCommand) {
        val editor = activeEditor ?: return
        editor.execute(command)
        syncEditorState()
        publish()
    }

    internal fun applyEditorSettings() {
        documents.values.forEach { document ->
            document.sessions.values.forEach { it.setSettings(editorSettings) }
        }
    }

    private fun copyPath(resourceId: Boolean) {
        val path = actionPath() ?: return
        val text = if (resourceId) resourceId(path) ?: return else path.toString()
        clipboard.write(text)
        emit(
            WorkbenchEffect.ShowMessage(
                UiMessage(
                    UiText(
                        if (resourceId) "message.databench.copy.resourceId"
                        else "message.databench.copy.path",
                        text,
                    ),
                    MessageSeverity.INFO,
                )
            )
        )
    }

    internal fun updateLayout(next: ToolWindowLayoutState) {
        layout = next.normalized()
        persistSettings()
        publish()
    }

    internal fun persistSettings() {
        settings = settings.copy(
            layout = layout,
            keymap = keymap,
            editor = editorSettings,
            editorSplitEnabled = editorSplitEnabled,
            editorSplitFraction = editorSplitFraction,
            recentFiles = recentPaths.map { it.toString() },
            uiScale = uiScale,
        ).normalized()
        try {
            settingsStore?.save(settings)
        } catch (_: RejectedExecutionException) {
            if (!invalidated) alert("message.databench.busy")
        }
    }

    internal fun publish() {
        revision++
        state = buildState()
        observers.forEach { observer ->
            runCatching { observer(state) }
        }
    }

    internal fun emit(effect: WorkbenchEffect) {
        effects += effect
    }

    internal fun onClient(action: () -> Unit) {
        clientExecutor.execute(action)
    }

    internal fun Throwable?.asWorkspaceErrorOrIoOrNull(): WorkspaceError? {
        if (this == null)
            return null

        val cause = (this as? CompletionException)?.cause ?: this
        return cause.asWorkspaceError()
    }

    internal fun Throwable?.asWorkspaceErrorOrIo(): WorkspaceError =
        asWorkspaceErrorOrIoOrNull() ?: WorkspaceError.Io("empty operation result")

    companion object {

        internal const val MAX_RECENT_FILES = 20

    }

}
