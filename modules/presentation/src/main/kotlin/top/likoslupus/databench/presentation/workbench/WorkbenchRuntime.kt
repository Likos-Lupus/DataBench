package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.application.runtime.*
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.presentation.action.*
import top.likoslupus.databench.presentation.state.*
import java.util.concurrent.CompletableFuture

class WorkbenchRuntime internal constructor(
    private val model: WorkbenchViewModel,
) {

    private var port: MinecraftRuntimePort? = null
    internal var snapshot: RuntimeContextSnapshot? = null
    internal var summary: UiText? = null

    internal var lastValidation: RuntimeSummaryUiState? = null
        private set

    internal var lastReload: RuntimeSummaryUiState? = null
        private set

    internal var running = false
    internal var output = emptyList<String>()

    fun connect(runtime: MinecraftRuntimePort) {
        port = runtime
        refresh()
    }

    private fun refresh() {
        port?.context()?.whenComplete { value, error ->
            model.onClient {
                if (model.invalidated) return@onClient
                if (value?.workspaceGeneration == model.generation) snapshot = value
                if (error != null)
                    model.logOutput(
                        "Runtime",
                        UiText.literal(error.message.orEmpty()),
                        MessageSeverity.ERROR,
                    )
                model.publish()
            }
        }
    }

    private fun function() =
        model.actionPath()?.takeIf { FunctionTarget.from(it) != null }

    internal fun availability(id: ActionId, ready: Boolean): ActionAvailability {
        val available = when (id) {
            ActionIds.DATAPACK_RUN_FUNCTION ->
                snapshot?.canRunFunctions == true && function() != null

            ActionIds.DATAPACK_RELOAD -> snapshot?.canReload == true
            else -> port != null
        }
        if (available) return availability(ready && !running)
        val key = if (id == ActionIds.DATAPACK_RUN_FUNCTION && function() == null)
            "message.databench.select_function"
        else "message.databench.runtime_permission"
        return ActionAvailability(false, UiText(key))
    }

    internal fun request(id: ActionId) =
        with(model) {
            val target = if (id == ActionIds.DATAPACK_RUN_FUNCTION) function() else actionPath()
            val dirty = documents.values.filter(::isDirty)
            val title = ActionRegistry.get(id)?.label ?: return@with
            val versions = dirty.associate { it.documentId to it.session.documentVersion }
            val targetName = when (id) {
                ActionIds.DATAPACK_RUN_FUNCTION -> target?.toString()
                ActionIds.DATAPACK_VALIDATE -> target?.packId?.value
                else -> workspaceName
            }
            val review = WorkbenchEffect.Review(
                title,
                listOfNotNull(targetName) + dirty.map { it.path.toString() },
                apply = {
                    if (busy ||
                        invalidated ||
                        running ||
                        versions != documents.values.filter(::isDirty)
                                .associate { it.documentId to it.session.documentVersion }
                    ) alert("message.databench.stale")
                    else if (dirty.isEmpty()) start(id, target)
                    else saveDocuments(dirty) {
                        if (documents.values.any(::isDirty)) alert("message.databench.stale")
                        else start(id, target)
                    }
                },
                danger = id != ActionIds.DATAPACK_VALIDATE,
                notice = when (id) {
                    ActionIds.DATAPACK_RUN_FUNCTION -> UiText("screen.databench.run.notice")
                    ActionIds.DATAPACK_RELOAD -> UiText("screen.databench.reload.notice")
                    else -> null
                },
            )
            when {
                dirty.isEmpty() && id == ActionIds.DATAPACK_VALIDATE -> start(id, target)
                dirty.isEmpty() -> emit(review)
                else -> emit(WorkbenchEffect.Choose(buildList {
                    add(
                        WorkbenchEffect.Choice(
                            UiText("action.databench.save_then_run"),
                            ActionIcon.SAVE
                        ) {
                            emit(review.copy(title = UiText("action.databench.save_then_run")))
                        })
                    if (id == ActionIds.DATAPACK_VALIDATE) add(
                        WorkbenchEffect.Choice(
                            UiText("action.databench.validate_saved"),
                            ActionIcon.CHECK
                        ) {
                            start(id, target)
                        }
                    )
                }))
            }
        }

    private fun start(id: ActionId, target: WorkspacePath?) =
        with(model) {
            val adapter = port ?: return@with
            if (invalidated || busy || running) return@with
            if (id == ActionIds.DATAPACK_RUN_FUNCTION && target == null) return@with
            running = true
            output = emptyList()
            summary = UiText("screen.databench.working")
            updateLayout(ToolWindowManager.show(layout, ToolWindowId.RUN))
            val stage = try {
                when (id) {
                    ActionIds.DATAPACK_VALIDATE -> adapter.validate(target?.packId)
                    ActionIds.DATAPACK_RELOAD -> adapter.reload()
                    else -> adapter.runFunction(requireNotNull(target))
                }
            } catch (error: Exception) {
                CompletableFuture.failedFuture<RuntimeResult>(error)
            }
            stage.whenComplete { result, error ->
                onClient {
                    if (invalidated) return@onClient
                    running = false
                    val success = result?.success == true
                    val outcome = if (success) {
                        UiText("message.databench.runtime_success")
                    } else {
                        UiText("message.databench.runtime_failed")
                    }
                    summary = outcome
                    output = result?.output ?: listOf(error?.message.orEmpty())
                    recordSummary(id, target, result)
                    val detail = output.take(4).joinToString("\n").take(2048)
                    logOutput(
                        "Runtime",
                        outcome,
                        if (success) MessageSeverity.INFO else MessageSeverity.ERROR,
                        detail,
                    )
                    problems.removeAll { it.source.startsWith("Runtime:") }
                    val dirtyPaths =
                        documents.values.filter(::isDirty).mapTo(hashSetOf()) { it.path }
                    for (diagnostic in result?.diagnostics.orEmpty()) {
                        problems += runtimeProblem(
                            nextProblemId++,
                            diagnostic,
                            diagnostic.path in dirtyPaths,
                        )
                    }
                    if (id == ActionIds.DATAPACK_RELOAD && success) {
                        refresh()
                        refreshWorkspace()
                        languageEvents?.runtimeChanged()
                        documents.values.forEach(::notifyLanguage)
                    }
                    publish()
                }
            }
            Unit
        }

    private fun recordSummary(id: ActionId, target: WorkspacePath?, result: RuntimeResult?) {
        val success = result?.success == true
        val reason = if (success) null else output.firstOrNull { it.isNotBlank() }
                ?.lineSequence()?.firstOrNull()?.take(240)?.let { UiText.literal(it) }
        when (id) {
            ActionIds.DATAPACK_VALIDATE -> {
                val label = if (success) "screen.databench.datapack.validation_passed"
                else "screen.databench.datapack.validation_failed"
                val counts = (result as? ValidationResult)?.takeIf {
                    it.checkedFiles > 0 || success
                }?.let {
                    UiText(
                        "screen.databench.datapack.validation_counts",
                        it.checkedFiles.toString(),
                        it.codecChecks.toString(),
                        it.diagnostics.count { issue -> issue.severity == DiagnosticSeverity.ERROR }
                                .toString(),
                        it.diagnostics.count { issue ->
                            issue.severity == DiagnosticSeverity.WARNING
                        }.toString(),
                    )
                }
                lastValidation = RuntimeSummaryUiState(
                    success,
                    UiText(label, target?.packId?.value ?: model.workspaceName),
                    counts ?: reason,
                )
            }

            ActionIds.DATAPACK_RELOAD -> {
                val label = if (success) "screen.databench.datapack.reload_passed"
                else "screen.databench.datapack.reload_failed"
                lastReload = RuntimeSummaryUiState(success, UiText(label), reason)
            }
        }
    }

    private fun runtimeProblem(id: Long, issue: Diagnostic, dirty: Boolean): ProblemUiState {
        val location = issue.details["location"]
        val label = when {
            location?.startsWith("inferred") == true ->
                "message.databench.runtime_location_inferred"

            location == "file only" || issue.range == null ->
                "message.databench.runtime_location_file"

            dirty -> "message.databench.runtime_location_unsaved"
            else -> null
        }
        return ProblemUiState(
            id,
            ProblemSeverity.valueOf(issue.severity.name),
            if (label == null) issue.problemText() else UiText(label, issue.message),
            issue.code,
            issue.path,
            issue.range.takeIf { label == null },
            "Runtime:${issue.source}",
        )
    }

}
