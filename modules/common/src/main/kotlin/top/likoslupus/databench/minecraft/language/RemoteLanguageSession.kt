package top.likoslupus.databench.minecraft.language

import top.likoslupus.databench.application.language.*
import top.likoslupus.databench.application.port.CodecValidationRequest
import top.likoslupus.databench.application.port.CodecValidationResult
import top.likoslupus.databench.application.port.MinecraftCodecValidationPort
import top.likoslupus.databench.application.remote.RemoteWorkspacePort
import top.likoslupus.databench.application.runtime.*
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.protocol.RemoteCapability
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executor

class RemoteLanguageSession(
    override val workspace: RemoteWorkspacePort,
    override val workspaceGeneration: Long,
    worker: Executor,
    version: (DocumentId) -> Long?,
) : WorkspaceLanguageSession(), MinecraftRuntimePort {

    override val profile = MinecraftVersionProfile.current
    override val classifier = DataPackFileClassifier()
    private val cancellation = CancellationSource()
    override val index = ProjectIndex(workspaceGeneration)
    override val coordinator = LanguageAnalysisCoordinator(
        worker,
        AnalyzeDocument(DocumentAnalyzer(classifier, inferCommandReferences = true)),
        UpdateIndexedDocument(index),
        isCurrent = { stamp ->
            val id = stamp.documentId
            !cancellation.isCancelled && stamp.workspaceGeneration == workspaceGeneration &&
                    (id == null || version(id) == stamp.documentVersion)
        },
    )
    private val refresh = RefreshProjectIndex(
        workspace,
        ScanProjectFiles(workspace),
        coordinator,
        index,
        classifier,
        profile,
        cancellation = cancellation.token,
    )
    private val validator = ValidateSavedPacks(
        workspace,
        workspaceGeneration,
        coordinator,
        object : MinecraftCodecValidationPort {
            override fun validate(
                request: CodecValidationRequest,
            ): CompletionStage<CodecValidationResult> =
                CompletableFuture.completedFuture(
                    CodecValidationResult.Unsupported("Remote codec unavailable")
                )
        },
        worker,
        cancellation.token,
        profile,
    )

    fun refreshNow() =
        refresh.invoke()

    override fun runtimeSnapshot() = null

    override fun context(): CompletionStage<RuntimeContextSnapshot> =
        CompletableFuture.completedFuture(
            RuntimeContextSnapshot(
                workspaceGeneration,
                null,
                profile.minecraftVersion,
                emptyList(),
                RemoteCapability.RELOAD in workspace.capabilities,
                false,
            )
        )

    override fun validate(pack: PackId?) =
        validator.validate(pack, null)

    override fun reload(): CompletionStage<ReloadResult> =
        workspace.reload().thenApply { success ->
            if (success) refreshNow()
            ReloadResult(
                success,
                listOf(if (success) "Remote data packs reloaded" else "Remote reload failed")
            )
        }

    override fun runFunction(path: WorkspacePath): CompletionStage<FunctionExecutionResult> =
        CompletableFuture.completedFuture(
            FunctionExecutionResult(false, listOf("Remote execution unavailable"))
        )

    override fun close() {
        cancellation.cancel()
        coordinator.close()
    }

}
