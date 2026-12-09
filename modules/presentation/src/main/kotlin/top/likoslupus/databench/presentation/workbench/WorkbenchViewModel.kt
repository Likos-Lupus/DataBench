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
import top.likoslupus.databench.presentation.search.SearchEverywhereModel
import top.likoslupus.databench.presentation.search.SearchMode
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.settings.EditorSettings
import top.likoslupus.databench.presentation.settings.WorkbenchSettings
import top.likoslupus.databench.presentation.settings.WorkbenchSettingsStore
import top.likoslupus.databench.presentation.state.*
import java.util.*
import java.util.concurrent.CompletionException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

class WorkbenchViewModel(
    val generation: Long,
    internal val clientExecutor: Executor,
    internal val clipboard: Clipboard,
    internal val useCases: WorkbenchUseCases,
    initialSettings: WorkbenchSettings = WorkbenchSettings(),
    internal val settingsStore: WorkbenchSettingsStore? = null,
    val workspaceName: String = "Workspace",
) : ActionDispatcher {

    internal class OpenDocumentState(
        var path: WorkspacePath,
        var stamp: FileStamp,
        var readOnly: Boolean,
        var pinned: Boolean = false,
        val session: EditorDocumentSession,
    ) {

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
    internal var layout: ToolWindowLayoutState = settings.layout
    internal var editorSettings: EditorSettings = settings.editor
    internal var uiScale: Float = settings.uiScale
    internal var keymap: KeymapConfig = settings.keymap
    internal var editorSplitEnabled: Boolean = settings.editorSplitEnabled
    internal var editorSplitFraction: Double = settings.editorSplitFraction
    internal var activeGroup: EditorGroupId = EditorGroupId.PRIMARY
    internal var workspaceState: WorkspaceUiState = WorkspaceUiState.Loading
    internal var projectFilter: String = ""
    internal var busy: Boolean = false
    internal var treeScrollRow: Int = 0
    internal var invalidated: Boolean = false
    internal var revision: Long = 0L
    internal var lastDirty: MutableMap<DocumentId, Boolean> = HashMap()
    internal var nextProblemId: Long = 1L
    internal var nextOutputId: Long = 1L
    internal var selectedProblemId: Long? = null
    internal var pendingProblem: ProblemUiState? = null
    internal var searchState: SearchUiState = SearchUiState()
    internal var notificationState: ToastUiState? = null
    internal var outputState: OutputUiState = OutputUiState()
    internal var searchResultsState: SearchResultsUiState = SearchResultsUiState()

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

    fun selectedEntry(): FileEntry? =
        tree.selectedPath?.let(tree::entry)

    fun entry(path: WorkspacePath): FileEntry? =
        tree.entry(path)

    fun editorFor(documentId: DocumentId, group: EditorGroupId): EditorViewModel? =
        documents[documentId]?.sessions?.get(group)

    fun documentVersion(documentId: DocumentId): Long? =
        documents[documentId]?.session?.documentVersion

    internal fun notifyLanguage(document: OpenDocumentState) {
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

            WorkbenchIntent.CollapseAll -> {
                tree.rows().mapNotNull { it.path }.forEach(tree::collapse)
                publish()
            }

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
                publish()
                activeEditor?.let { notifyLanguage(it) }
            }

            is WorkbenchIntent.UpdateEditorSettings -> {
                editorSettings = intent.settings.normalized()
                applyEditorSettings()
                persistSettings()
                publish()
            }

            is WorkbenchIntent.SetUiScale -> {
                uiScale = intent.scale.coerceIn(
                    WorkbenchSettings.MIN_UI_SCALE,
                    WorkbenchSettings.MAX_UI_SCALE,
                )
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
        invalidated = true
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
        activeGroup = group
        layout = ToolWindowManager.autoHideUnpinned(layout, null)
        persistSettings()
        publish()
    }

    fun refreshStatus() {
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

    fun search(query: String, mode: SearchMode): List<SearchResult> {
        val actions = state.actionStates.values.toList()
        val files = tree.rows()
                .mapNotNull { it.path }
                .filter { path -> tree.entry(path)?.isDirectory == false }
        return SearchEverywhereModel.search(query, mode, actions, files, recentPaths.toList())
    }

    fun executeSearchResult(result: SearchResult) {
        result.actionId?.let {
            performAction(it)
            return
        }
        result.path?.let(::openFile)
    }

    fun actionForGesture(gesture: KeyGesture): ActionId? {
        val actions = KeymapDefaults.bindings.keys + keymap.overrides.keys
        return actions.firstOrNull { keymap.bindingFor(it) == gesture }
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

    fun resetLayout() {
        updateLayout(ToolWindowLayoutState())
    }

    override fun performAction(actionId: ActionId) {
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
        when (actionId) {
            ActionIds.WORKSPACE_OPEN -> {
                updateLayout(ToolWindowManager.show(layout, ToolWindowId.PROJECT))
            }

            ActionIds.WORKSPACE_REFRESH ->
                refreshWorkspace()

            ActionIds.DATAPACK_NEW ->
                emit(WorkbenchEffect.OpenNewDataPack)

            ActionIds.FILE_OPEN ->
                selectedEntry()?.path?.let(::openFile)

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

            ActionIds.FILE_RENAME ->
                selectedEntry()?.path?.let {
                    emit(WorkbenchEffect.OpenPathInput(PathInputMode.RENAME, it))
                }

            ActionIds.FILE_MOVE ->
                selectedEntry()?.path?.let {
                    emit(WorkbenchEffect.OpenPathInput(PathInputMode.MOVE, it))
                }

            ActionIds.FILE_DELETE ->
                selectedEntry()?.path?.let(::requestDelete)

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

            ActionIds.PROJECT_COLLAPSE_ALL -> {
                tree.rows().mapNotNull { it.path }.forEach(tree::collapse)
                publish()
            }

            ActionIds.SETTINGS_OPEN,
            ActionIds.KEYMAP_OPEN ->
                emit(WorkbenchEffect.OpenSettings)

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
        val path = selectedEntry()?.path ?: activeDocument()?.path ?: return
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

    private fun updateLayout(next: ToolWindowLayoutState) {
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
        settingsStore?.save(settings)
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
