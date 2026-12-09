package top.likoslupus.databench.minecraft.language

import top.likoslupus.databench.application.language.AnalyzeDocument
import top.likoslupus.databench.application.language.LanguageAnalysisCoordinator
import top.likoslupus.databench.application.language.ProjectIndexRefreshResult
import top.likoslupus.databench.application.language.RefreshProjectIndex
import top.likoslupus.databench.application.language.ScanProjectFiles
import top.likoslupus.databench.application.language.UpdateIndexedDocument
import top.likoslupus.databench.application.port.CodecValidationRequest
import top.likoslupus.databench.application.port.CodecValidationResult
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.IndexUpdateResult
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.presentation.editor.EditorDocumentSession
import top.likoslupus.databench.workspace.minecraft.WorkspaceHandle
import java.util.concurrent.CompletionStage

/**
 * Minecraft-facing composition of the pure language engine for one workspace generation.
 *
 * The session owns no executor; the analysis executor and I/O executor belong to [WorkspaceHandle].
 * Callers may publish immutable results through the existing client executor.
 */
class MinecraftLanguageSession private constructor(
    val workspaceGeneration: Long,
    private val handle: WorkspaceHandle,
    private val profile: MinecraftVersionProfile,
    private val classifier: DataPackFileClassifier,
    private val runtimeData: MinecraftRuntimeLanguageDataProvider,
    private val codecAdapter: MinecraftCodecValidationAdapter,
    val index: ProjectIndex,
    val coordinator: LanguageAnalysisCoordinator,
    private val refresh: RefreshProjectIndex,
    private val documentVersionProvider: (DocumentId) -> Long?,
    private val cancellation: CancellationSource,
) : AutoCloseable {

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
            runtimeGeneration = runtimeData.current()?.generation,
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
        handle.backend.read(path)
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
        handle.backend.read(path)
            .thenCompose { content -> analyzeDiskText(path, content.text) }
            .toCompletableFuture()
            .exceptionally { null }
    }

    fun validateWithCodec(
        path: WorkspacePath,
        session: EditorDocumentSession,
    ): CompletionStage<CodecValidationResult> {
        val runtimeGeneration = runtimeData.current()?.generation
        val stamp = AnalysisStamp.of(
            text = session.text,
            path = path,
            documentId = session.documentId,
            documentVersion = session.documentVersion,
            workspaceGeneration = workspaceGeneration,
            runtimeGeneration = runtimeGeneration,
            profile = profile,
        )
        return codecAdapter.validate(
            CodecValidationRequest(
                stamp = stamp,
                descriptor = classifier.classify(path),
                text = session.text,
            )
        )
    }

    fun start(): CompletionStage<ProjectIndexRefreshResult> =
        runtimeData.capture()
            .thenComposeAsync({ refresh.invoke() }, handle.analysisExecutor)
            .exceptionally { error ->
                ProjectIndexRefreshResult.Rejected(
                    error.message ?: "runtime data capture failed"
                )
            }

    fun refreshNow(): CompletionStage<ProjectIndexRefreshResult> =
        refresh.invoke()

    fun runtimeSnapshot(): RuntimeLanguageSnapshot? =
        runtimeData.current()

    fun invalidateRuntimeData() {
        runtimeData.invalidate()
    }

    fun isCurrent(stamp: AnalysisStamp): Boolean {
        if (stamp.workspaceGeneration != workspaceGeneration) return false
        if (stamp.profile != profile) return false
        if (!handle.isValid()) return false
        if (stamp.runtimeGeneration != null &&
            runtimeData.current()?.generation != stamp.runtimeGeneration
        ) {
            return false
        }
        val documentId = stamp.documentId
        return documentId == null ||
                documentVersionProvider(documentId) == stamp.documentVersion
    }

    override fun close() {
        cancellation.cancel()
        coordinator.close()
        runtimeData.close()
    }

    companion object {

        fun create(
            handle: WorkspaceHandle,
            workspaceGeneration: Long,
            profile: MinecraftVersionProfile = MinecraftVersionProfile.CURRENT_26_1_2,
            documentVersionProvider: (DocumentId) -> Long? = { null },
        ): MinecraftLanguageSession {
            val classifier = DataPackFileClassifier()
            val analyzer = DocumentAnalyzer(
                classifier = classifier
            )
            val index = ProjectIndex(initialWorkspaceGeneration = workspaceGeneration)
            val runtimeData = MinecraftRuntimeLanguageDataProvider(handle.server, profile)
            val commandAdapter = MinecraftBrigadierCommandAdapter(handle.server)
            val codecAdapter = MinecraftCodecValidationAdapter(handle.server)

            val coordinator = LanguageAnalysisCoordinator(
                executor = handle.analysisExecutor,
                analyzeDocument = AnalyzeDocument(analyzer),
                updateIndexedDocument = UpdateIndexedDocument(index),
                commandPort = commandAdapter,
                isCurrent = { stamp ->
                    stamp.workspaceGeneration == workspaceGeneration &&
                            stamp.profile == profile &&
                            handle.isValid() &&
                            (stamp.runtimeGeneration == null ||
                                    runtimeData.current()?.generation == stamp.runtimeGeneration) &&
                            run {
                                val documentId = stamp.documentId
                                documentId == null ||
                                        documentVersionProvider(documentId) == stamp.documentVersion
                            }
                },
            )
            val cancellation = CancellationSource()
            return MinecraftLanguageSession(
                workspaceGeneration = workspaceGeneration,
                handle = handle,
                profile = profile,
                classifier = classifier,
                runtimeData = runtimeData,
                codecAdapter = codecAdapter,
                index = index,
                coordinator = coordinator,
                refresh = RefreshProjectIndex(
                    port = handle.backend,
                    scanner = ScanProjectFiles(handle.backend),
                    coordinator = coordinator,
                    index = index,
                    classifier = classifier,
                    profile = profile,
                    runtimeGeneration = { runtimeData.current()?.generation },
                    cancellation = cancellation.token,
                ),
                documentVersionProvider = documentVersionProvider,
                cancellation = cancellation,
            )
        }

    }

}
