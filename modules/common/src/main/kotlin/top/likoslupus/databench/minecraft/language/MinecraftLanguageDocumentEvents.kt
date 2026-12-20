package top.likoslupus.databench.minecraft.language

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.language.LanguageAnalysisEvents
import top.likoslupus.databench.presentation.language.LanguageDocumentState
import java.util.concurrent.ConcurrentHashMap

/**
 * Bridges document lifecycle events from the workbench to the language session.
 *
 * Repeated notifications for the same document version are ignored, so caret movement and other
 * non-textual editor intents do not schedule another parse. A newer version supersedes older work
 * inside [top.likoslupus.databench.application.language.LanguageAnalysisCoordinator].
 */
class MinecraftLanguageDocumentEvents(
    private val session: WorkspaceLanguageSession,
) : LanguageAnalysisEvents {

    private val lastVersions = ConcurrentHashMap<DocumentId, Pair<WorkspacePath, Long>>()

    override fun documentChanged(document: LanguageDocumentState) {
        val key = document.path to document.version
        val previous = lastVersions.put(document.documentId, key)
        if (previous == key) return
        session.analyzeDocumentSnapshot(
            documentId = document.documentId,
            path = document.path,
            version = document.version,
            text = document.text,
        ).toCompletableFuture().exceptionally { null }
    }

    override fun documentClosed(
        documentId: DocumentId,
        path: WorkspacePath,
        wasDirty: Boolean,
    ) {
        lastVersions.remove(documentId)
        session.closeEditorDocument(documentId, path)
    }

    override fun projectFileChanged(path: WorkspacePath) {
        session.reindexDiskFile(path)
    }

    override fun projectFileRemoved(path: WorkspacePath) {
        session.forgetPath(path)
    }

    override fun projectFileRenamed(
        source: WorkspacePath,
        target: WorkspacePath,
    ) {
        session.forgetPath(source)
        session.reindexDiskFile(target)
    }

    override fun runtimeChanged() =
        lastVersions.clear()

    override fun workspaceInvalidated() {
        lastVersions.clear()
        session.coordinator.cancelAll()
        session.index.invalidateWorkspace(session.workspaceGeneration)
    }

}
