package top.likoslupus.databench.minecraft.language

import top.likoslupus.databench.application.language.LanguageAnalysisCoordinator
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.IndexUpdateResult
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import java.util.concurrent.CompletionStage

abstract class WorkspaceLanguageSession : AutoCloseable {

    abstract val workspaceGeneration: Long
    abstract val index: ProjectIndex
    abstract val coordinator: LanguageAnalysisCoordinator
    protected abstract val workspace: WorkspacePort
    protected abstract val profile: MinecraftVersionProfile
    protected abstract val classifier: DataPackFileClassifier

    abstract fun runtimeSnapshot(): RuntimeLanguageSnapshot?

    fun analyzeDocumentSnapshot(
        documentId: DocumentId?,
        path: WorkspacePath,
        version: Long,
        text: String,
    ): CompletionStage<IndexUpdateResult> {
        val stamp = AnalysisStamp.of(
            text = text,
            path = path,
            documentId = documentId,
            documentVersion = version,
            workspaceGeneration = workspaceGeneration,
            runtimeGeneration = runtimeSnapshot()?.generation,
            profile = profile,
        )
        return coordinator.analyzeAndIndex(
            ParseRequest(
                stamp = stamp,
                descriptor = classifier.classify(path),
                text = text,
            )
        )
    }

    fun analyzeDiskText(
        path: WorkspacePath,
        text: String,
    ): CompletionStage<IndexUpdateResult> =
        analyzeDocumentSnapshot(
            documentId = null,
            path = path,
            version = 0,
            text = text,
        )

    fun reindexDiskFile(path: WorkspacePath) {
        coordinator.cancel(path)
        workspace.read(path)
                .thenCompose { content -> analyzeDiskText(path, content.text) }
                .toCompletableFuture()
                .exceptionally {
                    index.remove(path, workspaceGeneration)
                    null
                }
    }

    fun forgetPath(path: WorkspacePath) {
        coordinator.cancel(path)
        index.remove(path, workspaceGeneration)
    }

    fun closeEditorDocument(
        documentId: DocumentId,
        path: WorkspacePath,
    ) {
        coordinator.cancel(documentId)
        index.remove(path, workspaceGeneration)
        workspace.read(path)
                .thenCompose { content -> analyzeDiskText(path, content.text) }
                .toCompletableFuture()
                .exceptionally { null }
    }

}
