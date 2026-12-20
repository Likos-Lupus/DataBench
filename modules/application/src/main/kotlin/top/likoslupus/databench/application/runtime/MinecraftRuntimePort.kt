package top.likoslupus.databench.application.runtime

import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.diagnostics.Diagnostic
import java.util.concurrent.CompletionStage

interface MinecraftRuntimePort {

    fun context(): CompletionStage<RuntimeContextSnapshot>

    fun validate(pack: PackId? = null): CompletionStage<ValidationResult>

    fun reload(): CompletionStage<ReloadResult>

    fun runFunction(path: WorkspacePath): CompletionStage<FunctionExecutionResult>

}

data class RuntimeContextSnapshot(
    val workspaceGeneration: Long,
    val runtimeGeneration: Long?,
    val minecraftVersion: String,
    val packs: List<RuntimePack>,
    val canReload: Boolean,
    val canRunFunctions: Boolean,
)

data class RuntimePack(
    val runtimeId: String,
    val workspacePackId: String?,
    val enabled: Boolean,
    val order: Int?,
    val compatible: Boolean,
)

sealed interface RuntimeResult {

    val success: Boolean
    val output: List<String>
    val diagnostics: List<Diagnostic>

}

data class ValidationResult(
    override val success: Boolean,
    override val output: List<String>,
    override val diagnostics: List<Diagnostic> = emptyList(),
    val checkedFiles: Int = 0,
    val codecChecks: Int = 0,
) : RuntimeResult

data class ReloadResult(
    override val success: Boolean,
    override val output: List<String>,
    override val diagnostics: List<Diagnostic> = emptyList(),
) : RuntimeResult

data class FunctionExecutionResult(
    override val success: Boolean,
    override val output: List<String>,
    override val diagnostics: List<Diagnostic> = emptyList(),
    val returnValue: Int? = null,
) : RuntimeResult
