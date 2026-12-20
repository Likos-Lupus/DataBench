package top.likoslupus.databench.application.runtime

import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.semantic.ResourceId
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

interface RuntimeServer {

    fun context(): CompletionStage<RuntimeContextSnapshot>

    fun reloadPacks(): CompletionStage<Unit>

    fun execute(target: FunctionTarget): CompletionStage<FunctionExecutionResult>

}

class FunctionTarget private constructor(val path: WorkspacePath, val id: ResourceId) {

    companion object {

        fun from(path: WorkspacePath): FunctionTarget? {
            val descriptor = DataPackFileClassifier().classify(path)
            if (descriptor.kind != ResourceKind.FUNCTION || descriptor.isTag ||
                path.fileName?.endsWith(".mcfunction") != true
            ) return null
            val id = ResourceId.parse(descriptor.resourceId ?: return null) ?: return null
            if (id.path.split('/').any { it.isEmpty() || it == "." || it == ".." }) return null
            if (path.relativeString() != "data/${id.namespace}/function/${id.path}.mcfunction")
                return null
            return FunctionTarget(path, id)
        }

    }

}

class RuntimeWorkflow(
    private val server: RuntimeServer,
    private val index: () -> IndexSnapshot,
    private val validateSaved: (PackId?) -> CompletionStage<ValidationResult>,
    private val refreshAfterReload: () -> CompletionStage<Unit>,
    private val isCurrent: () -> Boolean,
) : MinecraftRuntimePort, AutoCloseable {

    private val busy = AtomicBoolean()
    private val closed = AtomicBoolean()
    private val pending = ConcurrentHashMap.newKeySet<CompletableFuture<*>>()

    override fun context(): CompletionStage<RuntimeContextSnapshot> =
        guarded { server.context() }

    override fun validate(pack: PackId?): CompletionStage<ValidationResult> =
        exclusive({ ValidationResult(false, listOf(it)) }) { validateSaved(pack) }

    override fun reload(): CompletionStage<ReloadResult> =
        exclusive(::reloadFailure) {
            server.reloadPacks().thenCompose {
                ensureCurrent()
                refreshAfterReload().handle { _, error ->
                    if (error == null)
                        ReloadResult(
                            true,
                            listOf("Data packs reloaded. Runtime data and index refreshed.")
                        )
                    else ReloadResult(
                        false,
                        listOf(
                            "Data packs reloaded, but refreshing the index failed.",
                            reason(error)
                        ),
                    )
                }
            }
        }

    override fun runFunction(path: WorkspacePath): CompletionStage<FunctionExecutionResult> =
        exclusive({ message ->
            val diagnostic = Diagnostic(
                path,
                null,
                DiagnosticSeverity.ERROR,
                "runtime.function",
                message,
                "Function",
            )
            FunctionExecutionResult(false, listOf(message), listOf(diagnostic))
        }) {
            val target = requireNotNull(FunctionTarget.from(path)) {
                "Select a valid function file."
            }
            server.execute(target)
        }

    private fun reloadFailure(message: String): ReloadResult {
        val ids = Regex("[a-z0-9_.-]+:[a-z0-9_./-]+").findAll(message).map { it.value }.toSet()
        val matches = if (ids.isEmpty()) emptyList() else index().files.values.filter {
            it.descriptor.resourceId in ids
        }
        val matched = matches.singleOrNull()
        val diagnostics = if (matched == null) emptyList() else listOf(
            Diagnostic(
                matched.path,
                null,
                DiagnosticSeverity.ERROR,
                "runtime.reload",
                message,
                "Reload",
                details = mapOf("location" to "inferred from resource ID"),
            ),
        )
        return ReloadResult(false, listOf(message), diagnostics)
    }

    private fun <T> exclusive(
        failed: (String) -> T,
        block: () -> CompletionStage<T>,
    ): CompletionStage<T> {
        if (!busy.compareAndSet(false, true)) {
            return CompletableFuture.completedFuture(
                failed("A runtime operation is already in progress.")
            )
        }
        return guarded(block).handle { result, error ->
            busy.set(false)
            if (error == null) result else failed(reason(error))
        }
    }

    private fun <T> guarded(block: () -> CompletionStage<T>): CompletionStage<T> {
        val completion = CompletableFuture<T>()
        pending += completion
        val task = try {
            ensureCurrent()
            block()
        } catch (error: Exception) {
            pending.remove(completion)
            completion.completeExceptionally(error)
            return completion
        }
        task.whenComplete { result, error ->
            pending.remove(completion)
            when {
                error != null -> completion.completeExceptionally(error)
                closed.get() || !isCurrent() ->
                    completion.completeExceptionally(IllegalStateException("Workspace closed."))

                else -> completion.complete(result)
            }
        }
        return completion
    }

    private fun ensureCurrent() {
        check(!closed.get() && isCurrent()) { "Workspace closed." }
    }

    override fun close() {
        closed.set(true)
        pending.forEach { it.completeExceptionally(IllegalStateException("Workspace closed.")) }
        pending.clear()
    }

}

internal fun reason(error: Throwable): String =
    generateSequence(error) { it.cause }.take(8).mapNotNull { it.message }.lastOrNull()
        ?: error.javaClass.simpleName
