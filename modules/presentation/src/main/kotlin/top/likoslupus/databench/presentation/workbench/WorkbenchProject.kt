package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.application.workspace.FileOperationResult
import top.likoslupus.databench.core.workspace.model.FileEntry
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.state.WorkspaceUiState

fun WorkbenchViewModel.createFile(
    packId: PackId,
    relativePath: String,
    onResult: (UiMessage?) -> Unit = {},
) {
    if (invalidated) {
        onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
        return
    }

    busy = true
    publish()
    useCases.createFile.invoke(packId, relativePath)
            .whenComplete { result, error ->
                onClient {
                    busy = false
                    val message = when {
                        error != null ->
                            WorkspaceMessages.error(error.asWorkspaceErrorOrIo())

                        result == null ->
                            WorkspaceMessages.error(
                                WorkspaceError.Io("empty create result")
                            )

                        else -> when (result) {
                            is FileOperationResult.Created -> {
                                logOutput(
                                    "File",
                                    UiText(
                                        "output.databench.file.created",
                                        result.path.toString()
                                    ),
                                )
                                refreshAfterCreate(result.path)
                                languageEvents?.projectFileChanged(result.path)
                                null
                            }

                            is FileOperationResult.Failure -> {
                                val failure = WorkspaceMessages.error(result.error)
                                reportProblem(result.error, null)
                                failure
                            }

                            else -> WorkspaceMessages.error(WorkspaceError.Io("unexpected create result"))
                        }
                    }
                    publish()
                    onResult(message)
                }
            }
}

fun WorkbenchViewModel.createDataPack(name: String, description: String) {
    if (invalidated || busy)
        return

    busy = true
    publish()
    useCases.createDataPack
            .invoke(name, description)
            .whenComplete { result, error ->
                onClient {
                    busy = false
                    val failure = when {
                        error != null -> error.asWorkspaceErrorOrIo()
                        result == null -> WorkspaceError.Io("empty create pack result")
                        result is FileOperationResult.Failure -> result.error
                        else -> null
                    }
                    if (failure != null) {
                        reportProblem(failure, null)
                        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(failure)))
                        publish()
                    } else {
                        val path = (result as? FileOperationResult.Created)?.path
                        logOutput(
                            "Data Pack",
                            UiText(
                                "output.databench.datapack.created",
                                path?.toString() ?: name
                            ),
                        )
                        refreshWorkspace(path)
                    }
                }
            }
}

fun WorkbenchViewModel.renameFile(
    source: WorkspacePath,
    targetRelativePath: String,
    onResult: (UiMessage?) -> Unit = {},
) {
    if (invalidated) {
        onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
        return
    }

    busy = true
    publish()
    useCases.renameFile
            .invoke(source, targetRelativePath)
            .whenComplete { result, error ->
                onClient {
                    busy = false
                    val message = when {
                        error != null -> WorkspaceMessages.error(error.asWorkspaceErrorOrIo())
                        result == null -> WorkspaceMessages.error(
                            WorkspaceError.Io("empty rename result")
                        )

                        else -> when (result) {
                            is FileOperationResult.Renamed -> {
                                documents.values
                                        .filter { it.path == result.source }
                                        .forEach { document ->
                                            document.path = result.target
                                            document.sessions.values.forEach {
                                                it.updatePath(result.target)
                                            }
                                        }
                                refreshDirectory(result.target.parent())
                                languageEvents?.projectFileRenamed(result.source, result.target)
                                documents.values
                                        .filter { it.path == result.target }
                                        .forEach { notifyLanguage(it) }
                                logOutput(
                                    "File",
                                    UiText(
                                        "output.databench.file.renamed",
                                        result.source.toString(),
                                        result.target.toString(),
                                    ),
                                )
                                null
                            }

                            is FileOperationResult.Failure -> {
                                val failure = WorkspaceMessages.error(result.error)
                                reportProblem(result.error, source)
                                failure
                            }

                            else -> WorkspaceMessages.error(WorkspaceError.Io("unexpected rename result"))
                        }
                    }
                    publish()
                    onResult(message)
                }
            }
}

fun WorkbenchViewModel.deleteFile(
    path: WorkspacePath,
    onResult: (UiMessage?) -> Unit = {},
) {
    if (invalidated) {
        onResult(WorkspaceMessages.error(WorkspaceError.WorkspaceClosed()))
        return
    }

    busy = true
    publish()
    useCases.deleteFile
            .invoke(path)
            .whenComplete { result, error ->
                onClient {
                    busy = false
                    val message = when {
                        error != null ->
                            WorkspaceMessages.error(error.asWorkspaceErrorOrIo())

                        result == null ->
                            WorkspaceMessages.error(
                                WorkspaceError.Io("empty delete result")
                            )

                        else -> when (result) {
                            is FileOperationResult.Deleted -> {
                                documents.values
                                        .filter { it.path == path }
                                        .map { it.documentId }
                                        .forEach(::removeDocument)
                                refreshDirectory(path.parent())
                                languageEvents?.projectFileRemoved(path)
                                logOutput(
                                    "File",
                                    UiText("output.databench.file.deleted", path.toString()),
                                )
                                null
                            }

                            is FileOperationResult.Failure -> {
                                val failure = WorkspaceMessages.error(result.error)
                                reportProblem(result.error, path)
                                failure
                            }

                            else -> WorkspaceMessages.error(WorkspaceError.Io("unexpected delete result"))
                        }
                    }
                    publish()
                    onResult(message)
                }
            }
}


internal fun WorkbenchViewModel.requestDelete(path: WorkspacePath) {
    emit(
        WorkbenchEffect.RequestConfirmation(
            ConfirmationRequest(
                kind = ConfirmationKind.DELETE_FILE,
                title = UiText("screen.databench.delete.title"),
                message = UiText("screen.databench.delete.message", path.toString()),
                confirmLabel = UiText("screen.databench.delete"),
                dangerous = true,
                path = path,
            )
        )
    )
}

internal fun WorkbenchViewModel.refreshWorkspace(preferredSelection: WorkspacePath? = null) {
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
                        reportProblem(
                            failure ?: WorkspaceError.Io("empty workspace result"),
                            null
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

                    val selected = preferredSelection ?: tree.selectedPath
                    tree.setRoot(result.root)
                    result.directories.forEach { (path, entries) ->
                        tree.setChildren(path, entries)
                    }
                    tree.select(selected?.takeIf { tree.entry(it) != null })
                    workspaceState = WorkspaceUiState.Ready(result.root.size)
                    publish()
                    result.errors.forEach { (path, directoryError) ->
                        reportProblem(directoryError, path)
                        emit(
                            WorkbenchEffect.ShowMessage(
                                WorkspaceMessages.error(directoryError)
                            )
                        )
                    }
                    logOutput(
                        "Workspace",
                        UiText(
                            "output.databench.workspace.refreshed",
                            result.root.size.toString()
                        ),
                    )
                    publish()
                }
            }
}

internal fun WorkbenchViewModel.toggleDirectory(path: WorkspacePath) {
    val needsChildren = tree.toggle(path)
    publish()
    if (needsChildren) {
        loadDirectory(path)
    }
}

internal fun WorkbenchViewModel.expandAll() {
    tree.rows()
            .mapNotNull { it.path }
            .filter { tree.entry(it)?.isDirectory == true }
            .forEach { path ->
                if (tree.expand(path)) {
                    loadDirectory(path, publishAfter = false)
                }
            }
    publish()
}

internal fun WorkbenchViewModel.loadDirectory(path: WorkspacePath, publishAfter: Boolean = true) {
    tree.setLoading(path, true)
    if (publishAfter) publish()
    useCases.listDirectory
            .invoke(path)
            .whenComplete { entries, error ->
                onClient {
                    if (invalidated)
                        return@onClient

                    val failure = error.asWorkspaceErrorOrIoOrNull()
                    if (failure != null) {
                        tree.setLoading(path, false)
                        reportProblem(failure, path)
                        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(failure)))
                    } else {
                        tree.setChildren(path, entries.orEmpty())
                    }
                    publish()
                }
            }
}

internal fun WorkbenchViewModel.refreshAfterCreate(path: WorkspacePath) {
    val parent = path.parent()
        ?: return

    if (tree.entry(parent) == null) {
        refreshWorkspace(path)
    } else {
        refreshDirectory(parent)
    }
}

internal fun WorkbenchViewModel.refreshDirectory(path: WorkspacePath?) {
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
                        reportProblem(failure, path)
                        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.error(failure)))
                    } else {
                        tree.setChildren(path, entries.orEmpty())
                        publish()
                    }
                }
            }
}


internal fun WorkbenchViewModel.writablePack(): FileEntry? {
    val selected = tree.selectedPath?.let(tree::entry)

    if (selected != null) {
        val root = tree.entry(WorkspacePath.packRoot(selected.path.packId))
        if (root != null && !root.readOnly) {
            return root
        }
    }

    activeDocument()?.let { tab ->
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


internal fun WorkbenchViewModel.initialNewPath(): String {
    val selected = selectedEntry()
    if (selected != null) {
        val base = if (selected.isDirectory) {
            selected.path.relative
        } else {
            selected.path.relative.dropLast(1)
        }
        val prefix = base.joinToString("/")
        return if (prefix.isEmpty()) {
            "data/example/function/new.mcfunction"
        } else {
            "$prefix/new.mcfunction"
        }
    }
    return "data/example/function/new.mcfunction"
}
