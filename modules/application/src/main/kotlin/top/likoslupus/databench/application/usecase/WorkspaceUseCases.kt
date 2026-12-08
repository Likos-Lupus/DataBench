package top.likoslupus.databench.application.usecase

import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.workspace.*
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.*
import java.nio.charset.StandardCharsets
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionException
import java.util.concurrent.CompletionStage

class ListDataPacks(
    private val port: WorkspacePort,
) {

    fun invoke(): CompletionStage<WorkspaceSnapshot> =
        port.listRoot()
                .handle { entries, error ->
                    if (error != null) throw error
                    WorkspaceSnapshot(entries)
                }

}

class OpenWorkspace(
    private val listDataPacks: ListDataPacks,
) {

    fun invoke(): CompletionStage<WorkspaceSnapshot> =
        listDataPacks.invoke()

}

class RefreshWorkspace(
    private val listDataPacks: ListDataPacks,
    private val port: WorkspacePort,
) {

    fun invoke(loadedDirectories: Set<WorkspacePath>): CompletionStage<WorkspaceRefreshResult> =
        listDataPacks
                .invoke()
                .handle { snapshot, error ->
                    if (error != null) {
                        WorkspaceRefreshResult(
                            root = emptyList(),
                            directories = emptyMap(),
                            errors = emptyMap(),
                            rootError = error.asWorkspaceErrorOrIo(),
                        )
                    } else {
                        WorkspaceRefreshResult(
                            root = snapshot.entries,
                            directories = emptyMap(),
                            errors = emptyMap(),
                        )
                    }
                }
                .thenCompose { initial ->
                    if (initial.rootError != null) {
                        return@thenCompose CompletableFuture.completedFuture(initial)
                    }
                    var stage: CompletionStage<WorkspaceRefreshResult> =
                        CompletableFuture.completedFuture(initial)
                    loadedDirectories
                            .sortedBy { it.toString() }
                            .forEach { path ->
                                stage = stage.thenCompose { current ->
                                    port.list(path)
                                            .handle { entries, error ->
                                                if (error == null) {
                                                    current.copy(
                                                        directories = current.directories + (path to entries)
                                                    )
                                                } else {
                                                    current.copy(
                                                        errors = current.errors + (path to error.asWorkspaceErrorOrIo())
                                                    )
                                                }
                                            }
                                }
                            }
                    stage
                }

}

class ListDirectory(
    private val port: WorkspacePort,
) {

    fun invoke(path: WorkspacePath): CompletionStage<List<FileEntry>> =
        port.list(path)

}

class OpenDocument(
    private val port: WorkspacePort,
) {

    fun invoke(path: WorkspacePath): CompletionStage<OpenDocumentResult> =
        when {
            !WorkspacePathRules.isEditableTextFile(path) ->
                CompletableFuture.completedFuture(
                    OpenDocumentResult.Failed(WorkspaceError.NotAFile("unsupported text file: $path"))
                )

            else -> port
                    .read(path)
                    .handle { content, error ->
                        when {
                            error != null -> OpenDocumentResult.Failed(error.asWorkspaceErrorOrIo())
                            else -> OpenDocumentResult.Opened(
                                OpenedDocument(
                                    path = content.path,
                                    text = content.text,
                                    stamp = content.stamp,
                                    readOnly = content.readOnly,
                                )
                            )

                        }
                    }
        }

}

class RevertDocument(
    private val openDocument: OpenDocument,
) {

    fun invoke(path: WorkspacePath): CompletionStage<OpenDocumentResult> =
        openDocument.invoke(path)

}

class SaveDocument(
    private val port: WorkspacePort,
) {

    fun invoke(
        path: WorkspacePath,
        text: String,
        expected: FileStamp,
        readOnly: Boolean,
    ): CompletionStage<DocumentSaveResult> =
        when {
            readOnly ->
                CompletableFuture.completedFuture(DocumentSaveResult.ReadOnly(path))

            else -> port
                    .write(
                        path = path,
                        content = text.toByteArray(StandardCharsets.UTF_8),
                        expected = expected
                    )
                    .handle { result, error ->
                        when {
                            error != null -> DocumentSaveResult.Failure(
                                path,
                                error.asWorkspaceErrorOrIo()
                            )

                            else -> when (result) {
                                is WriteResult.Success ->
                                    DocumentSaveResult.Saved(path, result.stamp)

                                is WriteResult.Conflict ->
                                    DocumentSaveResult.Conflict(path, result.current)

                                is WriteResult.Failure ->
                                    DocumentSaveResult.Failure(path, result.error)

                                null -> DocumentSaveResult.Failure(
                                    path,
                                    WorkspaceError.Io("empty write result")
                                )
                            }
                        }
                    }
        }

}

class SaveAllDocuments(
    private val saveDocument: SaveDocument,
) {

    fun invoke(documents: List<DocumentToSave>): CompletionStage<SaveAllResult> {
        val ordered = documents
                .filter { it.dirty }
                .sortedBy { it.path.toString() }
        val outcomes = ArrayList<DocumentSaveOutcome>(ordered.size)
        var stage: CompletionStage<Unit> = CompletableFuture.completedFuture(Unit)

        ordered.forEach { document ->
            stage = stage.thenCompose {
                if (document.readOnly) {
                    outcomes += DocumentSaveOutcome(
                        documentId = document.documentId,
                        path = document.path,
                        text = document.text,
                        result = DocumentSaveResult.ReadOnly(document.path),
                    )
                    CompletableFuture.completedFuture(Unit)
                } else {
                    saveDocument.invoke(
                        path = document.path,
                        text = document.text,
                        expected = document.stamp,
                        readOnly = false,
                    ).handle { result, error ->
                        val resolved = result ?: DocumentSaveResult.Failure(
                            document.path,
                            error.asWorkspaceErrorOrIo(),
                        )
                        outcomes += DocumentSaveOutcome(
                            documentId = document.documentId,
                            path = document.path,
                            text = document.text,
                            result = resolved,
                        )
                    }
                }
            }
        }

        return stage.thenApply { SaveAllResult(outcomes.toList()) }
    }

}

class CreateFile(
    private val port: WorkspacePort,
    private val profile: MinecraftVersionProfile = MinecraftVersionProfile.CURRENT_26_1_2,
) {

    fun invoke(
        packId: PackId,
        relativePath: String,
    ): CompletionStage<FileOperationResult> {
        val path = WorkspacePath.parse(packId, relativePath)
            ?: return failed(WorkspaceError.PathRejected("invalid path: $relativePath"))
        WorkspacePathRules.validateNewFile(path)?.let {
            return failed(WorkspaceError.PathRejected(it))
        }
        val content = NewFileTemplates.contentFor(path, profile)
                .toByteArray(StandardCharsets.UTF_8)
        return port.create(path, content)
                .handle { result, error ->
                    if (error != null) {
                        FileOperationResult.Failure(error.asWorkspaceErrorOrIo())
                    } else {
                        when (result) {
                            is WriteResult.Success -> FileOperationResult.Created(
                                path,
                                result.stamp
                            )

                            is WriteResult.Conflict -> FileOperationResult.Failure(
                                WorkspaceError.AlreadyExists("file already exists")
                            )

                            is WriteResult.Failure -> FileOperationResult.Failure(result.error)
                            null -> FileOperationResult.Failure(WorkspaceError.Io("empty create result"))
                        }
                    }
                }
    }

    private fun failed(error: WorkspaceError): CompletionStage<FileOperationResult> =
        CompletableFuture.completedFuture(FileOperationResult.Failure(error))

}

class CreateDataPack(
    private val port: WorkspacePort,
    private val profile: MinecraftVersionProfile = MinecraftVersionProfile.CURRENT_26_1_2,
) {

    fun invoke(
        name: String,
        description: String,
    ): CompletionStage<FileOperationResult> {
        val packId = PackId.parse(name)
            ?: return failed(WorkspaceError.PathRejected("invalid data pack name: $name"))
        if (!PACK_NAME.matches(name)) {
            return failed(WorkspaceError.PathRejected("invalid data pack name: $name"))
        }

        val metadata = NewFileTemplates
                .packMcmeta(
                    profile = profile,
                    description = description.trim().ifEmpty { packId.value },
                )
                .toByteArray(StandardCharsets.UTF_8)
        val path = WorkspacePath.packRoot(packId)
        return port
                .createPack(packId, metadata)
                .handle { result, error ->
                    when {
                        error != null -> FileOperationResult.Failure(error.asWorkspaceErrorOrIo())
                        else -> when (result) {
                            is WriteResult.Success ->
                                FileOperationResult.Created(path, result.stamp)

                            is WriteResult.Conflict ->
                                FileOperationResult.Failure(WorkspaceError.AlreadyExists("data pack already exists"))

                            is WriteResult.Failure ->
                                FileOperationResult.Failure(result.error)

                            null -> FileOperationResult.Failure(WorkspaceError.Io("empty create pack result"))
                        }
                    }
                }
    }

    private fun failed(error: WorkspaceError): CompletionStage<FileOperationResult> =
        CompletableFuture.completedFuture(FileOperationResult.Failure(error))

    private companion object {

        val PACK_NAME = Regex("[a-z0-9_.-]+")

    }

}

class RenameFile(
    private val port: WorkspacePort,
) {

    fun invoke(
        source: WorkspacePath,
        targetRelativePath: String,
    ): CompletionStage<FileOperationResult> {
        val target = WorkspacePath.parse(source.packId, targetRelativePath)
            ?: return failed(WorkspaceError.PathRejected("invalid path: $targetRelativePath"))
        WorkspacePathRules.validateRename(source)?.let {
            return failed(WorkspaceError.PathRejected(it))
        }
        WorkspacePathRules.validateRename(target)?.let {
            return failed(WorkspaceError.PathRejected(it))
        }
        WorkspacePathRules.validateNewFile(target)?.let {
            return failed(WorkspaceError.PathRejected(it))
        }
        return port
                .read(source)
                .thenCompose { content ->
                    port.rename(source, target, content.stamp)
                }
                .handle { result, error ->
                    when {
                        error != null -> FileOperationResult.Failure(error.asWorkspaceErrorOrIo())
                        else -> {
                            when (result) {
                                is WriteResult.Success ->
                                    FileOperationResult.Renamed(
                                        source = source,
                                        target = target,
                                        stamp = result.stamp,
                                    )

                                is WriteResult.Conflict ->
                                    FileOperationResult.Failure(
                                        WorkspaceError.Conflict("file changed on disk")
                                    )

                                is WriteResult.Failure ->
                                    FileOperationResult.Failure(result.error)

                                null -> FileOperationResult.Failure(WorkspaceError.Io("empty rename result"))
                            }
                        }
                    }
                }
    }

    private fun failed(error: WorkspaceError): CompletionStage<FileOperationResult> =
        CompletableFuture.completedFuture(FileOperationResult.Failure(error))

}

class DeleteFile(
    private val port: WorkspacePort,
) {

    fun invoke(path: WorkspacePath): CompletionStage<FileOperationResult> =
        port
                .read(path)
                .thenCompose { content ->
                    port.delete(path, content.stamp)
                }
                .handle { result, error ->
                    when {
                        error != null -> FileOperationResult.Failure(error.asWorkspaceErrorOrIo())
                        else -> when (result) {
                            is WriteResult.Success ->
                                FileOperationResult.Deleted(path)

                            is WriteResult.Conflict ->
                                FileOperationResult.Failure(WorkspaceError.Conflict("file changed on disk"))

                            is WriteResult.Failure ->
                                FileOperationResult.Failure(result.error)

                            null -> FileOperationResult.Failure(WorkspaceError.Io("empty delete result"))
                        }
                    }
                }

}

private fun Throwable.asWorkspaceErrorOrIo(): WorkspaceError {
    val cause = (this as? CompletionException)?.cause ?: this
    return cause.asWorkspaceError()
}
