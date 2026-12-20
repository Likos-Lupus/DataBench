package top.likoslupus.databench.minecraft.language

import top.likoslupus.databench.application.language.*
import top.likoslupus.databench.application.port.CodecValidationRequest
import top.likoslupus.databench.application.port.CodecValidationResult
import top.likoslupus.databench.application.runtime.MinecraftRuntimePort
import top.likoslupus.databench.application.runtime.RuntimeWorkflow
import top.likoslupus.databench.application.runtime.ValidateSavedPacks
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.minecraft.runtime.IntegratedRuntimeServer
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
    override val workspaceGeneration: Long,
    private val handle: WorkspaceHandle,
    override val profile: MinecraftVersionProfile,
    override val classifier: DataPackFileClassifier,
    private val runtimeData: MinecraftRuntimeLanguageDataProvider,
    private val codecAdapter: MinecraftCodecValidationAdapter,
    override val index: ProjectIndex,
    override val coordinator: LanguageAnalysisCoordinator,
    private val refresh: RefreshProjectIndex,
    private val documentVersionProvider: (DocumentId) -> Long?,
    private val cancellation: CancellationSource,
) : WorkspaceLanguageSession() {

    override val workspace get() = handle.backend

    private fun active() =
        handle.isValid() && !cancellation.isCancelled &&
                index.snapshot().workspaceGeneration == workspaceGeneration

    private val validator = ValidateSavedPacks(
        handle.backend,
        workspaceGeneration,
        coordinator,
        codecAdapter,
        handle.analysisExecutor,
        cancellation.token,
        profile,
    )
    private val workflow = RuntimeWorkflow(
        server = IntegratedRuntimeServer(
            handle.server,
            workspaceGeneration,
            { runtimeData.current()?.generation },
            profile.minecraftVersion,
            ::active,
        ),
        index = index::snapshot,
        validateSaved = { pack -> validator.validate(pack, runtimeData.current()) },
        refreshAfterReload = {
            runtimeData.invalidate()
            start().thenApply { result ->
                when (result) {
                    is ProjectIndexRefreshResult.Rejected -> error(result.reason)
                    is ProjectIndexRefreshResult.Completed -> check(
                        !result.truncated &&
                                result.scanIssues.isEmpty() &&
                                result.failures.isEmpty()
                    ) { "Incomplete index after reload." }
                }
            }
        },
        isCurrent = ::active,
    )

    val runtime: MinecraftRuntimePort get() = workflow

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

    override fun runtimeSnapshot(): RuntimeLanguageSnapshot? =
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
        workflow.close()
        coordinator.close()
        runtimeData.close()
    }

    companion object {

        fun create(
            handle: WorkspaceHandle,
            workspaceGeneration: Long,
            profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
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
