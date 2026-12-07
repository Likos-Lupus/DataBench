package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.application.workspace.*
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.editor.Clipboard
import top.likoslupus.databench.core.workspace.ProjectTreeModel
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.presentation.editor.EditorSession
import top.likoslupus.databench.presentation.state.*
import java.util.*
import java.util.concurrent.CompletionException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor

class WorkbenchViewModel(
    val generation: Long,
    private val clientExecutor: Executor,
    private val clipboard: Clipboard,
    private val useCases: WorkbenchUseCases,
) {

    private data class OpenTab(
        val documentId: DocumentId,
        var path: WorkspacePath,
        val session: EditorSession,
        var stamp: FileStamp,
        var readOnly: Boolean,
    ) {

        val name: String
            get() = path.fileName ?: path.packId.value

    }

    private val tree = ProjectTreeModel()
    private val tabs = ArrayList<OpenTab>()
    private val effects = ArrayDeque<WorkbenchEffect>()
    private val observers = CopyOnWriteArrayList<(WorkbenchUiState) -> Unit>()

    private var activeId: DocumentId? = null
    private var workspaceState: WorkspaceUiState = WorkspaceUiState.Loading
    private var busy: Boolean = false
    private var treeScrollRow: Int = 0
    private var invalidated: Boolean = false
    private var revision: Long = 0L
    private var lastDirty: MutableMap<DocumentId, Boolean> = HashMap()

    var state: WorkbenchUiState = buildState()
        private set

    val activeEditor: EditorSession?
        get() = activeTab()?.session

    fun selectedEntry(): FileEntry? =
        tree.selectedPath?.let(tree::entry)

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
                activate(intent.documentId)

            is WorkbenchIntent.CloseDocument ->
                closeDocument(intent.documentId)

            is WorkbenchIntent.ConfirmCloseDocument ->
                removeTab(intent.documentId)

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

            WorkbenchIntent.DiscardAll ->
                discardAll()

            WorkbenchIntent.WorkspaceInvalidated ->
                invalidate()
        }
    }

    fun syncEditorState() {
        val active = activeTab() ?: return
        val dirty = active.session.isDirty
        if (lastDirty[active.documentId] != dirty) {
            lastDirty[active.documentId] = dirty
            publish()
        }
    }

    fun invalidate() {
        if (invalidated) return
        invalidated = true
        workspaceState = WorkspaceUiState.Invalidated
        tabs.forEach { it.readOnly = true }
        busy = false
        publish()
        emit(
            WorkbenchEffect.ShowMessage(
                WorkspaceMessages.warning("message.databench.workspace.invalidated")
            )
        )
    }

    private fun isAllowedWhenInvalidated(intent: WorkbenchIntent): Boolean =
        when (intent) {
            WorkbenchIntent.DiscardAll,
            WorkbenchIntent.WorkspaceInvalidated -> true

            is WorkbenchIntent.ScrollTree,
            is WorkbenchIntent.SelectPath,
            is WorkbenchIntent.ActivateDocument,
            is WorkbenchIntent.CloseDocument,
            is WorkbenchIntent.ConfirmCloseDocument -> true

            else -> false
        }

    fun discardAll() {
        tabs.forEach { it.session.discard() }
        lastDirty.clear()
        publish()
    }

    fun requestCloseWorkbench() {
        if (tabs.none { it.session.isDirty }) return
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

    fun createFile(
        packId: PackId,
        relativePath: String,
        onResult: (UiMessage?) -> Unit = {},
    ) {
        if (invalidated) {
            onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
            return
        }

        useCases.createFile.invoke(packId, relativePath).whenComplete { result, error ->
            onClient {
                if (invalidated) {
                    onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
                    return@onClient
                }

                when (result) {
                    is FileOperationResult.Created -> {
                        refreshAfterCreate(result.path)
                        onResult(null)
                        openFile(result.path)
                    }

                    is FileOperationResult.Failure ->
                        onResult(WorkspaceMessages.error(result.error))

                    is FileOperationResult.Renamed,
                    is FileOperationResult.Deleted,
                    null -> onResult(
                        WorkspaceMessages.error(
                            error.asWorkspaceErrorOrIo()
                        )
                    )
                }
            }
        }
    }

    fun renameFile(
        source: WorkspacePath,
        targetRelativePath: String,
        onResult: (UiMessage?) -> Unit = {},
    ) {
        if (invalidated) {
            onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
            return
        }

        useCases.renameFile
                .invoke(source, targetRelativePath)
                .whenComplete { result, error ->
                    onClient {
                        if (invalidated) {
                            onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
                            return@onClient
                        }

                        when (result) {
                            is FileOperationResult.Renamed -> {
                                tabs.firstOrNull { it.path == source }?.let { tab ->
                                    tab.path = result.target
                                    tab.stamp = result.stamp
                                }
                                refreshDirectory(source.parent())
                                if (source.parent() != result.target.parent()) {
                                    refreshDirectory(result.target.parent())
                                }
                                tree.select(result.target)
                                onResult(null)
                                publish()
                            }

                            is FileOperationResult.Failure -> onResult(
                                WorkspaceMessages.error(
                                    result.error
                                )
                            )

                            is FileOperationResult.Created,
                            is FileOperationResult.Deleted,
                            null -> onResult(WorkspaceMessages.error(error.asWorkspaceErrorOrIo()))
                        }
                    }
                }
    }

    fun deleteFile(
        path: WorkspacePath,
        onResult: (UiMessage?) -> Unit = {},
    ) {
        if (invalidated) {
            onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
            return
        }

        useCases.deleteFile
                .invoke(path)
                .whenComplete { result, error ->
                    onClient {
                        if (invalidated) {
                            onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
                            return@onClient
                        }

                        when (result) {
                            is FileOperationResult.Deleted -> {
                                tabs.firstOrNull { it.path == path }
                                        ?.let { removeTab(it.documentId) }
                                refreshDirectory(path.parent())
                                onResult(null)
                                publish()
                            }

                            is FileOperationResult.Failure -> onResult(
                                WorkspaceMessages.error(
                                    result.error
                                )
                            )

                            is FileOperationResult.Created,
                            is FileOperationResult.Renamed,
                            null -> onResult(WorkspaceMessages.error(error.asWorkspaceErrorOrIo()))
                        }
                    }
                }
    }

    private fun refreshWorkspace() {
        if (invalidated || busy)
            return

        busy = true
        publish()
        val loaded = tree.loadedDirectories()
        useCases.refreshWorkspace
                .invoke(loaded)
                .whenComplete { result, error ->
                    onClient {
                        if (invalidated)
                            return@onClient

                        busy = false
                        val failure = error.asWorkspaceErrorOrIoOrNull() ?: result?.rootError
                        if (failure != null || result == null) {
                            workspaceState = WorkspaceUiState.Failed(
                                failure ?: WorkspaceError.Io("empty workspace result")
                            )
                            publish()
                            emit(
                                WorkbenchEffect.ShowMessage(
                                    WorkspaceMessages.error(
                                        failure ?: WorkspaceError.Io("empty workspace result")
                                    )
                                )
                            )
                            return@onClient
                        }

                        val selected = tree.selectedPath
                        tree.setRoot(result.root)
                        result.directories.forEach { (path, entries) ->
                            tree.setChildren(path, entries)
                        }
                        tree.select(selected?.takeIf { tree.entry(it) != null })
                        workspaceState = WorkspaceUiState.Ready(result.root.size)
                        publish()
                        result.errors.forEach { (_, directoryError) ->
                            emit(
                                WorkbenchEffect.ShowMessage(
                                    WorkspaceMessages.error(directoryError)
                                )
                            )
                        }
                    }
                }
    }

    private fun toggleDirectory(path: WorkspacePath) {
        val needsChildren = tree.toggle(path)
        publish()
        if (needsChildren) {
            loadDirectory(path)
        }
    }

    private fun loadDirectory(path: WorkspacePath) {
        tree.setLoading(path, true)
        publish()
        useCases.listDirectory
                .invoke(path)
                .whenComplete { entries, error ->
                    onClient {
                        if (invalidated)
                            return@onClient

                        val failure = error.asWorkspaceErrorOrIoOrNull()
                        if (failure != null) {
                            tree.setLoading(path, false)
                            emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(failure)))
                        } else {
                            tree.setChildren(path, entries.orEmpty())
                        }
                        publish()
                    }
                }
    }

    private fun refreshAfterCreate(path: WorkspacePath) {
        val parent = path.parent()
            ?: return

        if (tree.entry(parent) == null) {
            refreshWorkspace()
        } else {
            refreshDirectory(parent)
        }
    }

    private fun refreshDirectory(path: WorkspacePath?) {
        if (path == null) {
            refreshWorkspace()
            return
        }

        useCases.listDirectory
                .invoke(path)
                .whenComplete { entries, error ->
                    onClient {
                        if (invalidated)
                            return@onClient

                        val failure = error.asWorkspaceErrorOrIoOrNull()
                        if (failure != null) {
                            emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(failure)))
                        } else {
                            tree.setChildren(path, entries.orEmpty())
                            publish()
                        }
                    }
                }
    }

    private fun openFile(path: WorkspacePath) {
        val existing = tabs.firstOrNull { it.path == path }
        if (existing != null) {
            activeId = existing.documentId
            tree.select(path)
            publish()
            emit(WorkbenchEffect.FocusDocument(existing.documentId))
            return
        }

        if (invalidated) {
            emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed())))
            return
        }

        busy = true
        publish()
        useCases.openDocument
                .invoke(path)
                .whenComplete { result, error ->
                    onClient {
                        if (invalidated)
                            return@onClient

                        busy = false
                        when (result) {
                            is OpenDocumentResult.Opened -> {
                                val alreadyOpen = tabs.firstOrNull { it.path == path }
                                if (alreadyOpen != null) {
                                    activeId = alreadyOpen.documentId
                                } else {
                                    val session = EditorSession(result.document.text, clipboard)
                                    tabs += OpenTab(
                                        documentId = session.documentId,
                                        path = result.document.path,
                                        session = session,
                                        stamp = result.document.stamp,
                                        readOnly = result.document.readOnly,
                                    )
                                    activeId = session.documentId
                                    lastDirty[session.documentId] = false
                                }
                                tree.select(path)
                                publish()
                                emit(WorkbenchEffect.FocusDocument(activeId!!))
                            }

                            is OpenDocumentResult.Failed -> {
                                publish()
                                emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(result.error)))
                            }

                            null -> {
                                publish()
                                emit(
                                    WorkbenchEffect.ShowMessage(
                                        WorkspaceMessages.error(error.asWorkspaceErrorOrIo())
                                    )
                                )
                            }
                        }
                    }
                }
    }

    private fun activate(documentId: DocumentId) {
        val tab = tabs.firstOrNull { it.documentId == documentId }
            ?: return

        activeId = documentId
        tree.select(tab.path)
        publish()
        emit(WorkbenchEffect.FocusDocument(documentId))
    }

    private fun closeDocument(documentId: DocumentId) {
        val tab = tabs.firstOrNull { it.documentId == documentId }
            ?: return

        if (tab.session.isDirty) {
            emit(
                WorkbenchEffect.RequestConfirmation(
                    ConfirmationRequest(
                        kind = ConfirmationKind.CLOSE_DOCUMENT,
                        title = UiText("screen.databench.unsaved"),
                        message = UiText("screen.databench.unsaved.message", listOf(tab.name)),
                        confirmLabel = UiText("screen.databench.unsaved.discard"),
                        dangerous = true,
                        documentId = documentId,
                        path = tab.path,
                    )
                )
            )
            return
        }

        removeTab(documentId)
    }

    private fun removeTab(documentId: DocumentId) {
        val index = tabs.indexOfFirst { it.documentId == documentId }
        if (index < 0)
            return

        tabs.removeAt(index)
        lastDirty.remove(documentId)
        if (activeId == documentId) {
            activeId = tabs.getOrNull(index)?.documentId
                ?: tabs.lastOrNull()?.documentId
        }
        activeId?.let { id ->
            tabs.firstOrNull { it.documentId == id }?.let { tree.select(it.path) }
        }
        publish()
    }

    private fun revertDocument(documentId: DocumentId, confirmed: Boolean) {
        val tab = tabs.firstOrNull { it.documentId == documentId }
            ?: return

        if (tab.session.isDirty && !confirmed) {
            emit(
                WorkbenchEffect.RequestConfirmation(
                    ConfirmationRequest(
                        kind = ConfirmationKind.REVERT_DOCUMENT,
                        title = UiText("screen.databench.revert"),
                        message = UiText("screen.databench.revert.confirm", listOf(tab.name)),
                        confirmLabel = UiText("screen.databench.revert"),
                        dangerous = true,
                        documentId = documentId,
                        path = tab.path,
                    )
                )
            )
            return
        }

        val version = tab.session.documentVersion
        val path = tab.path
        busy = true
        publish()
        useCases.revertDocument
                .invoke(path)
                .whenComplete { result, error ->
                    onClient {
                        if (invalidated)
                            return@onClient

                        busy = false
                        val current = tabs.firstOrNull { it.documentId == documentId }
                        if (current == null) {
                            publish()
                            return@onClient
                        }

                        when (result) {
                            is OpenDocumentResult.Opened -> {
                                if (current.session.documentVersion != version) {
                                    publish()
                                    emit(
                                        WorkbenchEffect.ShowMessage(
                                            WorkspaceMessages.warning(
                                                "message.databench.revert.changed",
                                                current.name,
                                            )
                                        )
                                    )
                                    return@onClient
                                }

                                current.session.reload(result.document.text)
                                current.stamp = result.document.stamp
                                current.readOnly = result.document.readOnly
                                lastDirty[documentId] = false
                                publish()
                            }

                            is OpenDocumentResult.Failed -> {
                                publish()
                                emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(result.error)))
                            }

                            null -> {
                                publish()
                                emit(
                                    WorkbenchEffect.ShowMessage(
                                        WorkspaceMessages.error(error.asWorkspaceErrorOrIo())
                                    )
                                )
                            }
                        }
                    }
                }
    }

    private fun saveAll() {
        if (invalidated || busy)
            return

        val dirtyTabs = tabs.filter { it.session.isDirty }
        if (dirtyTabs.isEmpty()) {
            emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.info("message.databench.save.nothing")))
            return
        }

        busy = true
        publish()
        val documents = dirtyTabs.map { tab ->
            DocumentToSave(
                documentId = tab.documentId,
                path = tab.path,
                text = tab.session.text,
                stamp = tab.stamp,
                readOnly = tab.readOnly,
                dirty = true,
            )
        }
        useCases.saveAllDocuments
                .invoke(documents)
                .whenComplete { result, error ->
                    onClient {
                        if (invalidated)
                            return@onClient

                        busy = false
                        if (result == null) {
                            publish()
                            emit(
                                WorkbenchEffect.ShowMessage(
                                    WorkspaceMessages.error(error.asWorkspaceErrorOrIo())
                                )
                            )
                            return@onClient
                        }

                        applySaveAll(result)
                    }
                }
    }

    private fun applySaveAll(result: SaveAllResult) {
        result.outcomes.forEach { outcome ->
            val tab = tabs.firstOrNull { it.documentId == outcome.documentId }
            when (val saved = outcome.result) {
                is DocumentSaveResult.Saved -> {
                    tab?.stamp = saved.stamp
                    tab?.session?.markSaved(outcome.text)
                    lastDirty[outcome.documentId] = tab?.session?.isDirty ?: false
                }

                is DocumentSaveResult.Conflict -> emit(
                    WorkbenchEffect.ShowMessage(
                        WorkspaceMessages.error(
                            WorkspaceError.Conflict("file changed on disk: ${outcome.path}")
                        )
                    )
                )

                is DocumentSaveResult.Failure -> emit(
                    WorkbenchEffect.ShowMessage(WorkspaceMessages.error(saved.error))
                )

                is DocumentSaveResult.ReadOnly -> emit(
                    WorkbenchEffect.ShowMessage(
                        WorkspaceMessages.warning(
                            "message.databench.save.read_only",
                            outcome.path.toString(),
                        )
                    )
                )
            }
        }
        publish()
        val failedNames = result.outcomes
                .filter {
                    it.result is DocumentSaveResult.Conflict
                            || it.result is DocumentSaveResult.Failure
                }
                .map { it.path.fileName ?: it.path.toString() }
        emit(
            when {
                failedNames.isNotEmpty() -> WorkbenchEffect.ShowMessage(
                    WorkspaceMessages.warning(
                        "message.databench.save.partial",
                        result.savedCount.toString(),
                        result.skippedReadOnlyCount.toString(),
                        failedNames.joinToString(", "),
                    )
                )

                else -> WorkbenchEffect.ShowMessage(
                    WorkspaceMessages.info(
                        "message.databench.save.done",
                        result.savedCount.toString(),
                        result.skippedReadOnlyCount.toString(),
                    )
                )
            }
        )
    }

    private fun activeTab(): OpenTab? =
        activeId?.let { id -> tabs.firstOrNull { it.documentId == id } }

    private fun buildState(): WorkbenchUiState =
        WorkbenchUiState(
            generation = generation,
            workspace = workspaceState,
            project = ProjectTreeUiState(
                rows = tree.rows(),
                selectedPath = tree.selectedPath,
                scrollRow = treeScrollRow,
            ),
            tabs = tabs.map {
                EditorTabUiState(
                    documentId = it.documentId,
                    path = it.path,
                    name = it.name,
                    dirty = it.session.isDirty,
                    readOnly = it.readOnly,
                )
            },
            activeDocumentId = activeId,
            actions = buildActions(),
            busy = busy,
            revision = revision,
        )

    private fun buildActions(): WorkbenchActionState {
        val valid = workspaceState is WorkspaceUiState.Ready
        val selected = tree.selectedPath?.let(tree::entry)
        val active = activeTab()
        return WorkbenchActionState(
            canRefresh = !invalidated
                    && !busy,
            canSaveAll = valid
                    && tabs.any { it.session.isDirty },
            canRevert = valid
                    && active != null,
            canCreateFile = valid
                    && writablePack() != null,
            canRename = valid
                    && selected?.kind == EntryKind.FILE
                    && !selected.readOnly
                    && WorkspacePathRules.validateRename(selected.path) == null,
            canDelete = valid
                    && selected?.kind == EntryKind.FILE
                    && !selected.readOnly
                    && WorkspacePathRules.validateDelete(selected.path) == null,
        )
    }

    private fun writablePack(): FileEntry? {
        val selected = tree.selectedPath?.let(tree::entry)

        if (selected != null) {
            val root = tree.entry(WorkspacePath.packRoot(selected.path.packId))
            if (root != null && !root.readOnly) {
                return root
            }
        }

        activeTab()?.let { tab ->
            val root = tree.entry(WorkspacePath.packRoot(tab.path.packId))
            if (root != null && !root.readOnly) {
                return root
            }
        }

        return tree.rows()
                .asSequence()
                .mapNotNull { it.path }
                .filter { it.isPackRoot }
                .mapNotNull(tree::entry)
                .firstOrNull { !it.readOnly }
    }

    private fun publish() {
        revision++
        state = buildState()
        observers.forEach { observer ->
            runCatching { observer(state) }
        }
    }

    private fun emit(effect: WorkbenchEffect) {
        effects += effect
    }

    private fun onClient(action: () -> Unit) {
        clientExecutor.execute(action)
    }

    private fun Throwable?.asWorkspaceErrorOrIoOrNull(): WorkspaceError? {
        if (this == null)
            return null

        val cause = (this as? CompletionException)?.cause ?: this
        return cause.asWorkspaceError()
    }

    private fun Throwable?.asWorkspaceErrorOrIo(): WorkspaceError =
        asWorkspaceErrorOrIoOrNull() ?: WorkspaceError.Io("empty operation result")

}
