package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.presentation.state.*
import java.util.concurrent.CompletableFuture

internal data class InspectionRevision(
    val revision: Long,
    val generation: Long,
    val runtime: Long?,
) {

    constructor(index: IndexSnapshot, runtime: RuntimeLanguageSnapshot?) :
            this(index.revision, index.workspaceGeneration, runtime?.generation)

}

internal fun FileIndexEntry.accepts(issue: Diagnostic): Boolean =
    (issue.stamp == null || issue.stamp == stamp) &&
            (issue.range?.end ?: 0) <= (lines?.length ?: Int.MAX_VALUE)

internal fun Diagnostic.problem(entry: FileIndexEntry, id: Long): ProblemUiState =
    ProblemUiState(
        id,
        ProblemSeverity.valueOf(severity.name),
        problemText(),
        code,
        path,
        range,
        "IDE:$source",
        contentHash = entry.contentHash,
    ).located(entry.lines)

private fun ProblemUiState.located(lines: LineIndex?): ProblemUiState {
    val offset = range?.start ?: return this
    if (lines == null || line != null) return this
    return copy(line = lines.lineOf(offset) + 1, column = lines.columnOf(offset) + 1)
}

class ProjectInspections internal constructor(
    private val model: WorkbenchViewModel,
) {

    private var tab = ProblemsTab.FILE
    private var progress = InspectionProgress()
    private var project = emptyList<ProblemUiState>()
    private var revision: InspectionRevision? = null
    private var job: CancellationSource? = null
    private val collapsed = ProblemsTab.entries.associateWith { mutableSetOf<WorkspacePath>() }
    private val selection = mutableMapOf<ProblemsTab, ProblemUiState>()

    fun command(command: ProblemsCommand) {
        if (model.invalidated) return
        when (command) {
            ProblemsCommand.FILE -> tab = ProblemsTab.FILE
            ProblemsCommand.PROJECT_ERRORS -> {
                tab = ProblemsTab.PROJECT_ERRORS
                if (!progress.running &&
                    progress.phase !in setOf(InspectionPhase.COMPLETE, InspectionPhase.PARTIAL)
                ) {
                    request()
                }
            }

            ProblemsCommand.REFRESH -> {
                if (tab == ProblemsTab.FILE) model.intelligence.refreshFile() else request()
            }

            ProblemsCommand.CANCEL -> if (progress.running) reset(InspectionPhase.CANCELLED)
        }
        model.publish()
    }

    fun toggle(path: WorkspacePath) {
        val groups = collapsed.getValue(tab)
        if (!groups.add(path)) groups.remove(path)
        model.publish()
    }

    internal fun select(problem: ProblemUiState) {
        selection[tab] = problem
        problem.path?.let { collapsed.getValue(tab).remove(it) }
    }

    internal fun state(): ProblemsUiState {
        val view = model.activeEditor
        val path = view?.path
        val file = if (view == null) emptyList() else {
            val live = model.intelligence.fileProblems(view.path)
            val runtime = model.problems.filter {
                it.path == path && it.source.startsWith("Runtime:")
            }
            if (runtime.isEmpty() && live.none { it.range != null && it.line == null }) live
            else (live + runtime).map { it.located(view.controller.lineIndex()) }
                    .sortedWith(compareBy({ it.range?.start ?: -1 }, { it.severity }))
        }
        val visible = if (tab == ProblemsTab.FILE) file else project
        val id = selection[tab]?.let { selected ->
            visible.firstOrNull { item ->
                if (item.id == selected.id) return@firstOrNull true
                item.path == selected.path
                        && item.contentHash == selected.contentHash
                        && item.range == selected.range
                        && item.source == selected.source
                        && item.detail == selected.detail
                        && item.message == selected.message
                        && item.severity == selected.severity
            }?.id
        }
        return ProblemsUiState(
            items = visible,
            selectedId = id,
            tab = tab,
            filePath = path,
            fileCount = file.size,
            projectCount = project.size,
            collapsed = collapsed.getValue(tab).toSet(),
            analyzingFile = path != null && model.intelligence.analyzing(path),
            inspection = progress,
        )
    }

    internal fun hasVisibleProblems(): Boolean {
        if (tab == ProblemsTab.PROJECT_ERRORS) return project.isNotEmpty()
        val path = model.activeEditor?.path ?: return false
        return model.intelligence.fileProblems(path).isNotEmpty() ||
                model.problems.any { it.path == path && it.source.startsWith("Runtime:") }
    }

    internal fun invalidate() {
        reset(InspectionPhase.IDLE)
        selection.clear()
        collapsed.values.forEach { it.clear() }
    }

    internal fun changed() {
        if (progress.phase == InspectionPhase.IDLE || progress.phase == InspectionPhase.CANCELLED) {
            return
        }
        val pending = tab == ProblemsTab.PROJECT_ERRORS || progress.running
        reset(if (pending) InspectionPhase.WAITING else InspectionPhase.IDLE)
    }

    private fun reset(phase: InspectionPhase) {
        job?.cancel()
        job = null
        revision = null
        project = emptyList()
        progress = InspectionProgress(phase)
    }

    private fun request() {
        val api = model.intelligence.services
        if (api == null || !model.plugins.hasInspections) {
            reset(InspectionPhase.UNAVAILABLE)
            return
        }
        reset(InspectionPhase.WAITING)
        if (api.index().status in setOf(IndexStatus.IDLE, IndexStatus.FAILED)) {
            runCatching { api.refresh() }.onFailure {
                progress = InspectionProgress(InspectionPhase.FAILED, failure = it.message)
                return
            }
        }
        tick(api, api.index(), api.runtime())
    }

    internal fun tick(
        api: LanguageServices,
        snapshot: IndexSnapshot,
        runtime: RuntimeLanguageSnapshot?,
    ) {
        val current = InspectionRevision(snapshot, runtime)
        if (revision != null && revision != current) {
            changed()
            model.publish()
        }
        if (progress.phase != InspectionPhase.WAITING) return
        if (!model.plugins.hasInspections) {
            reset(InspectionPhase.UNAVAILABLE)
            model.publish()
            return
        }
        if (snapshot.workspaceGeneration != model.generation ||
            snapshot.status == IndexStatus.FAILED
        ) {
            reset(InspectionPhase.FAILED)
            model.publish()
            return
        }
        if (snapshot.status == IndexStatus.INDEXING || snapshot.status == IndexStatus.IDLE) return
        if (model.documents.values.any { doc ->
                val stamp = snapshot.files[doc.path]?.stamp
                doc.session.isDirty && stamp != null && (stamp.documentId != doc.documentId ||
                        stamp.documentVersion != doc.session.documentVersion)
            }) return
        revision = current
        val cancel = CancellationSource()
        job = cancel
        val total = snapshot.files.size
        progress = InspectionProgress(InspectionPhase.INSPECTING, 0, total)
        model.publish()
        val plugins = model.plugins
        val task = runCatching {
            CompletableFuture.supplyAsync(
                {
                    val failed = linkedSetOf<String>()
                    val errors = plugins.inspect(snapshot, runtime, cancel.token) { failed.add(it) }
                            .filter { it.severity == DiagnosticSeverity.ERROR }
                            .groupBy { it.path }
                    val problems = ArrayList<ProblemUiState>()
                    val interval = (total / 20).coerceAtLeast(1)
                    snapshot.files.values.forEachIndexed { i, entry ->
                        cancel.token.throwIfCancelled()
                        errors[entry.path]?.filter(entry::accepts)
                                ?.sortedBy { it.range?.start ?: -1 }
                                ?.forEach { issue ->
                                    problems += issue.problem(entry, 0)
                                }
                        if ((i + 1) % interval == 0 && i + 1 < total) model.onClient {
                            if (job === cancel && !model.invalidated) {
                                progress = progress.copy(processed = i + 1)
                                model.publish()
                            }
                        }
                    }
                    problems to failed
                },
                api.worker,
            )
        }.getOrElse { CompletableFuture.failedFuture(it) }
        task.whenComplete { result, error ->
            model.onClient {
                if (model.invalidated || job !== cancel || cancel.isCancelled) return@onClient
                job = null
                if (api !== model.intelligence.services ||
                    current != InspectionRevision(api.index(), api.runtime())
                ) {
                    changed()
                } else if (error != null) {
                    progress = InspectionProgress(
                        InspectionPhase.FAILED,
                        failure = (error.cause ?: error).message,
                    )
                } else {
                    val (issues, failed) = result
                    project = issues.map { it.copy(id = model.nextProblemId++) }
                    val phase = when {
                        failed.isNotEmpty() -> InspectionPhase.FAILED
                        snapshot.status == IndexStatus.PARTIAL -> InspectionPhase.PARTIAL
                        else -> InspectionPhase.COMPLETE
                    }
                    progress = InspectionProgress(phase, total, total, failed.takeIf {
                        it.isNotEmpty()
                    }?.joinToString())
                }
                model.publish()
            }
        }
    }

}
