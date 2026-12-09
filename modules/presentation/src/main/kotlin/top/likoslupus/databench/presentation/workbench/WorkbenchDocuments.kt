package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.application.workspace.DocumentSaveResult
import top.likoslupus.databench.application.workspace.DocumentToSave
import top.likoslupus.databench.application.workspace.OpenDocumentResult
import top.likoslupus.databench.application.workspace.SaveAllResult
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.editor.EditorDocumentSession
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

internal fun WorkbenchViewModel.saveAll() {
    val dirty = documents.values.filter(::isDirty)
    if (dirty.isEmpty()) {
        emit(
            WorkbenchEffect.ShowMessage(
                UiMessage(UiText("message.databench.save.nothing"), MessageSeverity.INFO)
            )
        )
        return
    }
    saveDocuments(dirty)
}

internal fun WorkbenchViewModel.saveDocuments(targets: List<WorkbenchViewModel.OpenDocumentState>) {
    if (busy || invalidated)
        return

    busy = true
    publish()
    val toSave = targets
            .sortedBy { it.path.toString() }
            .map { document ->
                DocumentToSave(
                    documentId = document.documentId,
                    path = document.path,
                    text = document.session.text,
                    stamp = document.stamp,
                    readOnly = document.readOnly,
                    dirty = isDirty(document),
                )
            }
    useCases.saveAllDocuments
            .invoke(toSave)
            .whenComplete { result, error ->
                onClient {
                    busy = false
                    if (error != null || result == null) {
                        val failure = error.asWorkspaceErrorOrIo()
                        reportProblem(failure, null)
                        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(failure)))
                    } else {
                        applySaveAll(result)
                    }
                    publish()
                }
            }
}

internal fun WorkbenchViewModel.applySaveAll(result: SaveAllResult) {
    val failures = ArrayList<String>()
    result.outcomes.forEach { outcome ->
        val document = documents[outcome.documentId]
            ?: return@forEach

        when (val save = outcome.result) {
            is DocumentSaveResult.Saved -> {
                document.stamp = save.stamp
                document.session.markSaved(outcome.text)
                notifyLanguage(document)
            }

            is DocumentSaveResult.ReadOnly -> {
                emit(
                    WorkbenchEffect.ShowMessage(
                        WorkspaceMessages.warning(
                            "message.databench.save.read_only",
                            outcome.path.toString(),
                        )
                    )
                )
            }

            is DocumentSaveResult.Conflict -> {
                failures += outcome.path.toString()
                reportProblem(WorkspaceError.Conflict(), outcome.path)
                emit(
                    WorkbenchEffect.ShowMessage(
                        WorkspaceMessages.error(WorkspaceError.Conflict())
                    )
                )
                logOutput(
                    "Save",
                    UiText("output.databench.save.conflict", outcome.path.toString()),
                    MessageSeverity.ERROR,
                )
            }

            is DocumentSaveResult.Failure -> {
                failures += outcome.path.toString()
                reportProblem(save.error, outcome.path)
                emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(save.error)))
                logOutput(
                    "Save",
                    UiText("output.databench.save.failed", outcome.path.toString()),
                    MessageSeverity.ERROR,
                )
            }
        }
    }

    val skipped = result.skippedReadOnlyCount
    if (failures.isEmpty()) {
        emit(
            WorkbenchEffect.ShowMessage(
                WorkspaceMessages.info(
                    "message.databench.save.done",
                    result.savedCount.toString(),
                    skipped.toString(),
                )
            )
        )
        if (result.savedCount > 0) {
            logOutput(
                "Save",
                UiText(
                    "output.databench.save.done",
                    result.savedCount.toString(),
                    skipped.toString(),
                ),
            )
        }
    } else {
        emit(
            WorkbenchEffect.ShowMessage(
                WorkspaceMessages.warning(
                    "message.databench.save.partial",
                    result.savedCount.toString(),
                    skipped.toString(),
                    failures.joinToString(", "),
                )
            )
        )
    }
}


internal fun WorkbenchViewModel.openFile(path: WorkspacePath) {
    val existing = documents.values.firstOrNull { it.path == path }
    if (existing != null) {
        addToGroup(existing, activeGroup)
        publish()
        emit(WorkbenchEffect.FocusDocument(existing.documentId))
        return
    }

    busy = true
    publish()
    useCases.openDocument
            .invoke(path)
            .whenComplete { result, error ->
                onClient {
                    if (invalidated) {
                        busy = false
                        return@onClient
                    }
                    busy = false
                    val failure = when {
                        error != null -> error.asWorkspaceErrorOrIo()
                        result == null -> WorkspaceError.Io("empty open result")
                        result is OpenDocumentResult.Failed ->
                            result.error

                        else -> null
                    }
                    if (failure != null || result == null) {
                        val resolved = failure ?: WorkspaceError.Io("empty open result")
                        reportProblem(resolved, path)
                        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(resolved)))
                        publish()
                        return@onClient
                    }

                    val opened = (result as OpenDocumentResult.Opened).document
                    val documentSession = EditorDocumentSession(
                        document = EditorDocument(opened.text),
                        baselineText = opened.text,
                        readOnly = opened.readOnly,
                    )
                    val document = WorkbenchViewModel.OpenDocumentState(
                        path = opened.path,
                        stamp = opened.stamp,
                        readOnly = opened.readOnly,
                        session = documentSession,
                    )
                    documents[document.documentId] = document
                    addToGroup(document, activeGroup)
                    notifyLanguage(document)
                    documentSession.views[EditorGroupId.PRIMARY]?.let {
                        it.setSettings(editorSettings)
                        it.ensureDerived()
                    }
                    rememberRecent(document.path)
                    pendingProblem?.takeIf { it.path == document.path }?.let { problem ->
                        problem.range?.let { range ->
                            documentSession.views[EditorGroupId.PRIMARY]
                                    ?.controller?.setSelection(range.start, range.end)
                        }
                        pendingProblem = null
                    }
                    publish()
                    emit(WorkbenchEffect.FocusDocument(document.documentId))
                }
            }
}

internal fun WorkbenchViewModel.addToGroup(
    document: WorkbenchViewModel.OpenDocumentState,
    group: EditorGroupId
) {
    val view = document.session.view(group, clipboard, document.path)
    view.setSettings(editorSettings)
    view.controller.readOnly = document.session.readOnly || document.readOnly
    view.ensureDerived()
    val groupState = groups.getValue(group)
    if (document.documentId !in groupState.documents) {
        groupState.documents += document.documentId
    }
    groupState.activeId = document.documentId
    activeGroup = group
    lastDirty[document.documentId] = document.session.isDirty
}

internal fun WorkbenchViewModel.activate(documentId: DocumentId, group: EditorGroupId) {
    val document = documents[documentId] ?: return
    if (documentId !in groups.getValue(group).documents) {
        addToGroup(document, group)
    } else {
        groups.getValue(group).activeId = documentId
        activeGroup = group
    }
    publish()
    emit(WorkbenchEffect.FocusDocument(documentId))
}

internal fun WorkbenchViewModel.closeDocument(documentId: DocumentId) {
    val document = documents[documentId]
        ?: return

    if (isDirty(document)) {
        emit(
            WorkbenchEffect.RequestConfirmation(
                ConfirmationRequest(
                    kind = ConfirmationKind.CLOSE_DOCUMENT,
                    title = UiText("screen.databench.unsaved"),
                    message = UiText(
                        "screen.databench.unsaved.message",
                        document.path.toString(),
                    ),
                    confirmLabel = UiText("screen.databench.unsaved.discard"),
                    dangerous = true,
                    documentId = documentId,
                )
            )
        )
    } else {
        removeDocument(documentId)
    }
}

internal fun WorkbenchViewModel.removeDocument(documentId: DocumentId) {
    val document = documents[documentId]
        ?: return
    val wasDirty = isDirty(document)
    documents.remove(documentId)
    languageEvents?.documentClosed(documentId, document.path, wasDirty)

    groups.values.forEach { group ->
        group.documents.remove(documentId)
        if (group.activeId == documentId) {
            group.activeId = group.documents.lastOrNull()
        }
    }
    lastDirty.remove(documentId)
    if (groups.getValue(EditorGroupId.SECONDARY).documents.isEmpty()) {
        editorSplitEnabled = false
        activeGroup = EditorGroupId.PRIMARY
    } else if (groups.getValue(activeGroup).documents.isEmpty()) {
        activeGroup = EditorGroupId.SECONDARY
    }
    persistSettings()
    publish()
}

internal fun WorkbenchViewModel.closeOthers(documentId: DocumentId) {
    val group = groups.getValue(activeGroup)
    val keep = documents[documentId]
    val removable = group.documents
            .filter { it != documentId }
            .mapNotNull(documents::get)
    val dirty = removable.filter(::isDirty)
    if (dirty.isNotEmpty()) {
        emit(
            WorkbenchEffect.ShowMessage(
                WorkspaceMessages.warning(
                    "message.databench.close.dirty_others",
                    dirty.size.toString(),
                )
            )
        )
    }
    removable.filterNot(::isDirty).forEach { document ->
        group.documents.remove(document.documentId)
        val inOtherGroup = groups.entries.any { (id, other) ->
            id != group.id && document.documentId in other.documents
        }
        if (!inOtherGroup) {
            documents.remove(document.documentId)
            languageEvents?.documentClosed(
                document.documentId,
                document.path,
                isDirty(document),
            )
        }
    }
    if (keep != null) group.activeId = keep.documentId
    publish()
}

internal fun WorkbenchViewModel.closeAll() {
    val groupsToClose = groups.values.toList()
    val dirtyIds = documents.values.filter(::isDirty).map { it.documentId }.toSet()
    if (dirtyIds.isNotEmpty()) {
        emit(
            WorkbenchEffect.ShowMessage(
                WorkspaceMessages.warning(
                    "message.databench.close.dirty_all",
                    dirtyIds.size.toString(),
                )
            )
        )
        return
    }
    val closed = documents.values.toList()
    groupsToClose.forEach {
        it.documents.clear()
        it.activeId = null
    }
    documents.clear()
    closed.forEach { document ->
        languageEvents?.documentClosed(document.documentId, document.path, false)
    }
    editorSplitEnabled = false
    activeGroup = EditorGroupId.PRIMARY
    persistSettings()
    publish()
}

internal fun WorkbenchViewModel.togglePin(documentId: DocumentId) {
    val document = documents[documentId] ?: return
    document.pinned = !document.pinned
    publish()
}

internal fun WorkbenchViewModel.splitRight(documentId: DocumentId) {
    val document = documents[documentId] ?: return
    editorSplitEnabled = true
    addToGroup(document, EditorGroupId.SECONDARY)
    persistSettings()
    publish()
    emit(WorkbenchEffect.FocusDocument(documentId))
}

internal fun WorkbenchViewModel.unsplit() {
    editorSplitEnabled = false
    val secondary = groups.getValue(EditorGroupId.SECONDARY)
    secondary.documents.forEach { id ->
        documents[id]?.let { addToGroup(it, EditorGroupId.PRIMARY) }
        documents[id]?.session?.closeView(EditorGroupId.SECONDARY)
    }
    secondary.documents.clear()
    secondary.activeId = null
    activeGroup = EditorGroupId.PRIMARY
    persistSettings()
    publish()
}

internal fun WorkbenchViewModel.activateGroup(group: EditorGroupId) {
    if (group == EditorGroupId.SECONDARY && !editorSplitEnabled)
        return

    if (groups.getValue(group).documents.isEmpty())
        return

    activeGroup = group
    publish()
    groups.getValue(group).activeId?.let {
        emit(WorkbenchEffect.FocusDocument(it))
    }
}

internal fun WorkbenchViewModel.revertDocument(documentId: DocumentId, confirmed: Boolean) {
    val document = documents[documentId]
        ?: return

    if (isDirty(document) && !confirmed) {
        emit(
            WorkbenchEffect.RequestConfirmation(
                ConfirmationRequest(
                    kind = ConfirmationKind.REVERT_DOCUMENT,
                    title = UiText("screen.databench.revert"),
                    message = UiText(
                        "screen.databench.revert.confirm",
                        document.path.toString(),
                    ),
                    confirmLabel = UiText("screen.databench.revert"),
                    dangerous = true,
                    documentId = documentId,
                )
            )
        )
        return
    }

    val version = document.session.documentVersion
    busy = true
    publish()
    useCases.revertDocument
            .invoke(document.path)
            .whenComplete { result, error ->
                onClient {
                    busy = false
                    if (invalidated)
                        return@onClient

                    val failure = when {
                        error != null -> error.asWorkspaceErrorOrIo()
                        result == null -> WorkspaceError.Io("empty revert result")
                        result is OpenDocumentResult.Failed -> result.error
                        else -> null
                    }
                    if (failure != null || result == null) {
                        reportProblem(
                            failure ?: WorkspaceError.Io("empty revert result"),
                            document.path
                        )
                        emit(
                            WorkbenchEffect.ShowMessage(
                                WorkspaceMessages.error(
                                    failure ?: WorkspaceError.Io("empty revert result")
                                )
                            )
                        )
                        publish()
                        return@onClient
                    }

                    if (document.session.documentVersion != version) {
                        emit(
                            WorkbenchEffect.ShowMessage(
                                WorkspaceMessages.warning(
                                    "message.databench.revert.changed",
                                    document.path.toString(),
                                )
                            )
                        )
                        publish()
                        return@onClient
                    }

                    val opened = (result as OpenDocumentResult.Opened).document
                    document.stamp = opened.stamp
                    document.readOnly = opened.readOnly
                    document.session.readOnly = opened.readOnly
                    document.session.reload(opened.text)
                    logOutput(
                        "File",
                        UiText("output.databench.file.reverted", document.path.toString()),
                    )
                    notifyLanguage(document)
                    publish()
                }
            }
}

internal fun isDirty(document: WorkbenchViewModel.OpenDocumentState): Boolean =
    document.session.isDirty

internal fun WorkbenchViewModel.activeDocument(): WorkbenchViewModel.OpenDocumentState? =
    groups.getValue(activeGroup).activeId?.let(documents::get)
        ?: groups.getValue(activeGroup).documents.lastOrNull()?.let(documents::get)


internal fun WorkbenchViewModel.rememberRecent(path: WorkspacePath) {
    recentPaths.remove(path)
    recentPaths.add(0, path)
    while (recentPaths.size > WorkbenchViewModel.MAX_RECENT_FILES) {
        recentPaths.removeAt(recentPaths.lastIndex)
    }
    persistSettings()
}

fun WorkbenchViewModel.discardAll() {
    documents.values.forEach { document ->
        document.session.revertToBaseline()
    }
    lastDirty.clear()
    documents.values.forEach { notifyLanguage(it) }
    publish()
}
