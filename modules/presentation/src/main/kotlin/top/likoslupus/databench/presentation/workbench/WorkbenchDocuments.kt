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

internal fun WorkbenchViewModel.saveDocuments(
    targets: List<WorkbenchViewModel.OpenDocumentState>,
    afterSave: (() -> Unit)? = null,
) {
    if (busy || invalidated) {
        alert("message.databench.busy")
        return
    }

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
                    if (invalidated) return@onClient
                    busy = false
                    if (error != null || result == null) {
                        val failure = error.asWorkspaceErrorOrIo()
                        reportProblem(failure, null)
                        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(failure)))
                    } else {
                        applySaveAll(result)
                        if (result.allSucceeded &&
                            result.skippedReadOnlyCount == 0 &&
                            targets.none(::isDirty)
                        ) {
                            afterSave?.invoke()
                        }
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
                checkpoint(document)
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
                emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(save.error)))
                logOutput(
                    "Save",
                    UiText("output.databench.save.failed", outcome.path.toString()),
                    MessageSeverity.ERROR,
                    WorkspaceMessages.error(save.error).detail,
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

internal fun WorkbenchViewModel.openFile(
    path: WorkspacePath,
    destination: EditorLocation? = null,
    direction: HistoryDirection? = null,
) {
    val group = if (editorSplitEnabled) destination?.group ?: activeGroup else EditorGroupId.PRIMARY
    val request = OpenRequest(++navigationSequence, group, destination, direction)
    val existing = documents.values.firstOrNull { it.path == path }
    if (existing != null) {
        if (!prepareNavigation(request, existing.session.text)) return
        projectFocused = false
        addToGroup(existing, group)
        destination?.restore(existing.sessions.getValue(group))
        publish()
        emit(WorkbenchEffect.FocusDocument(existing.documentId))
        reviewDraft(existing)
        return
    }

    if (opening.put(path, request) != null) return
    publish()
    useCases.openDocument
            .invoke(path)
            .whenComplete { result, error ->
                onClient {
                    val pending = opening.remove(path) ?: return@onClient
                    if (invalidated) return@onClient
                    val failure = when {
                        error != null -> error.asWorkspaceErrorOrIo()
                        result == null -> WorkspaceError.Io("empty open result")
                        result is OpenDocumentResult.Failed ->
                            result.error

                        else -> null
                    }
                    if (failure != null || result == null) {
                        val resolved = failure ?: WorkspaceError.Io("empty open result")
                        if (pending.ticket == navigationSequence &&
                            resolved is WorkspaceError.NotFound
                        ) {
                            navigationHistory.discard(pending)
                        }
                        reportProblem(resolved, path)
                        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(resolved)))
                        publish()
                        return@onClient
                    }

                    val opened = (result as OpenDocumentResult.Opened).document
                    if (pending.ticket == navigationSequence &&
                        !prepareNavigation(pending, opened.text)
                    )
                        return@onClient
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
                    val targetGroup =
                        if (editorSplitEnabled) pending.group else EditorGroupId.PRIMARY
                    val previousGroup = activeGroup
                    val previousTab = groups.getValue(targetGroup).activeId
                    addToGroup(document, targetGroup)
                    notifyLanguage(document)
                    if (pending.ticket != navigationSequence) {
                        if (previousTab != null) groups.getValue(targetGroup).activeId = previousTab
                        activeGroup = previousGroup
                        publish()
                        return@onClient
                    }
                    projectFocused = false
                    documentSession.views[activeGroup]?.let {
                        pending.destination?.restore(it)
                        it.setSettings(editorSettings)
                        it.ensureDerived()
                    }
                    rememberRecent(document.path)
                    publish()
                    emit(WorkbenchEffect.FocusDocument(document.documentId))
                    reviewDraft(document)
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
    intelligence.index?.let { snapshot ->
        view.setAnalysis(
            snapshot.files[document.path],
            snapshot,
            intelligence.diagnostics.filter { it.path == document.path },
            intelligence.runtime?.enabledPacks?.workspacePackOrder,
        )
    }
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
    navigationSequence++
    projectFocused = false
    if (documentId !in groups.getValue(group).documents) {
        addToGroup(document, group)
    } else {
        groups.getValue(group).activeId = documentId
        activeGroup = group
    }
    publish()
    emit(WorkbenchEffect.FocusDocument(documentId))
    reviewDraft(document)
}

fun WorkbenchViewModel.saveBeforeClose(request: ConfirmationRequest, close: () -> Unit) {
    val targets = when (request.kind) {
        ConfirmationKind.CLOSE_DOCUMENT -> listOfNotNull(request.documentId?.let(documents::get))
        ConfirmationKind.CLOSE_WORKBENCH -> documents.values.filter(::isDirty)
        else -> return
    }
    saveDocuments(targets) {
        if (invalidated) return@saveDocuments
        if (request.kind == ConfirmationKind.CLOSE_DOCUMENT) {
            request.documentId?.let(::removeDocument)
        } else if (documents.values.any(::isDirty)) {
            return@saveDocuments
        }
        close()
    }
}

internal fun WorkbenchViewModel.closeDocument(documentId: DocumentId) {
    val document = documents[documentId]
        ?: return

    val group = groups.getValue(activeGroup)
    if (documentId in group.documents &&
        groups.values.any {
            it !== group && documentId in it.documents
        }
    ) {
        group.detach(documentId)
        document.session.closeView(group.id)
        if (group.documents.isEmpty()) {
            activeGroup = groups.values.first { it !== group }.id
            if (group.id == EditorGroupId.PRIMARY) unsplit()
            else {
                editorSplitEnabled = false
                persistSettings()
            }
        }
        publish()
        activeDocument()?.let { emit(WorkbenchEffect.FocusDocument(it.documentId)) }
        return
    }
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

private fun WorkbenchViewModel.GroupState.detach(documentId: DocumentId) {
    val index = documents.indexOf(documentId)
    if (index < 0) return
    documents.removeAt(index)
    if (activeId == documentId) activeId = documents.getOrNull(index) ?: documents.lastOrNull()
}

internal fun WorkbenchViewModel.removeDocument(documentId: DocumentId) {
    val document = documents[documentId]
        ?: return
    val wasDirty = isDirty(document)
    if (!invalidated) forgetDraft(document)
    documents.remove(documentId)
    languageVersions.remove(documentId)
    languageEvents?.documentClosed(documentId, document.path, wasDirty)

    groups.values.forEach { it.detach(documentId) }
    lastDirty.remove(documentId)
    if (groups.getValue(EditorGroupId.SECONDARY).documents.isEmpty()) {
        editorSplitEnabled = false
        activeGroup = EditorGroupId.PRIMARY
    } else if (groups.getValue(EditorGroupId.PRIMARY).documents.isEmpty()) {
        unsplit()
    }
    persistSettings()
    publish()
    activeDocument()?.let { emit(WorkbenchEffect.FocusDocument(it.documentId)) }
}

internal fun WorkbenchViewModel.closeOthers(documentId: DocumentId) {
    val group = groups.getValue(activeGroup)
    val keep = documents[documentId]
    val removable = group.documents
            .filter { it != documentId }
            .mapNotNull(documents::get)
            .filterNot { it.pinned }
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
        group.detach(document.documentId)
        document.session.closeView(group.id)
        val inOtherGroup = groups.entries.any { (id, other) ->
            id != group.id && document.documentId in other.documents
        }
        if (!inOtherGroup) {
            if (!invalidated) forgetDraft(document)
            documents.remove(document.documentId)
            lastDirty.remove(document.documentId)
            languageVersions.remove(document.documentId)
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
    lastDirty.clear()
    languageVersions.clear()
    closed.forEach { document ->
        if (!invalidated) forgetDraft(document)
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
    val selected = activeDocument()?.documentId ?: secondary.activeId
    secondary.documents.forEach { id ->
        documents[id]?.let { document ->
            val oldView = document.sessions[EditorGroupId.SECONDARY]
            val transfer = EditorGroupId.PRIMARY !in document.sessions
            addToGroup(document, EditorGroupId.PRIMARY)
            if (transfer && oldView != null) {
                val selection = oldView.controller.selection
                val primary = document.sessions.getValue(EditorGroupId.PRIMARY)
                primary.setSelection(selection.anchor, selection.caret)
                primary.scrollLine = oldView.scrollLine
                primary.scrollX = oldView.scrollX
            }
        }
        documents[id]?.session?.closeView(EditorGroupId.SECONDARY)
    }
    secondary.documents.clear()
    secondary.activeId = null
    activeGroup = EditorGroupId.PRIMARY
    if (selected != null) groups.getValue(activeGroup).activeId = selected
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

internal fun WorkbenchViewModel.revertDocument(
    documentId: DocumentId,
    confirmed: Boolean,
    after: (() -> Unit)? = null,
) {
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

                    try {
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
                        document.session.readOnly = refactoring.applying || opened.readOnly
                        document.session.reload(opened.text)
                        forgetDraft(document)
                        logOutput(
                            "File",
                            UiText("output.databench.file.reverted", document.path.toString()),
                        )
                        notifyLanguage(document)
                        publish()
                    } finally {
                        after?.invoke()
                    }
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
        if (!invalidated) forgetDraft(document)
        document.session.revertToBaseline()
    }
    lastDirty.clear()
    documents.values.forEach { notifyLanguage(it) }
    publish()
}
