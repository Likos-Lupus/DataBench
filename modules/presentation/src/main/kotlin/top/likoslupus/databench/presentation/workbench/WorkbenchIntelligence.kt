package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextEdit
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.completion.CompletionEngine
import top.likoslupus.databench.language.completion.CompletionItem
import top.likoslupus.databench.language.completion.CompletionRequest
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.presentation.editor.EditorAnalysis
import top.likoslupus.databench.presentation.editor.EditorViewModel
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.ProblemUiState
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Executor

class LanguageServices(
    val worker: Executor,
    val index: () -> IndexSnapshot,
    val runtime: () -> RuntimeLanguageSnapshot?,
    val refresh: () -> Unit,
    val suggestions: (CompletionRequest) -> CompletionStage<List<CompletionItem>>,
)

internal data class EditorPosition(
    val view: EditorViewModel,
    val version: Long = view.documentVersion,
    val caret: Int = view.controller.selection.caret,
    val anchor: Int = view.controller.selection.anchor,
) {

    fun matches(active: EditorViewModel?) =
        active === view && version == view.documentVersion &&
                caret == view.controller.selection.caret &&
                anchor == view.controller.selection.anchor

    fun triggersCompletionAfter(previous: EditorPosition?): Boolean {
        if (previous == null || previous.view !== view || previous.version == version) return false
        if (caret <= previous.caret || view.controller.selections.selections.size != 1) return false
        val character = view.text.getOrNull(caret - 1) ?: return false
        return character.isLetterOrDigit() || character in "_:/.#@ \"{[(,"
    }

}

internal fun Diagnostic.problemText(): UiText {
    val key = "diagnostic.databench.$code"
    val fallback = UiText.literal(message)
    return when (code) {
        "schema.missing-required", "schema.unknown-property", "schema.duplicate-property" ->
            UiText(key, details["property"] ?: return fallback)

        "schema.no-matching-union" -> UiText(key)
        "reference.unresolved-resource" -> {
            val target = details["target"] ?: return fallback
            val registry = details["registry"]
            if (registry != null) UiText(
                "diagnostic.databench.registry",
                registry,
                target,
            ) else UiText(key, target)
        }

        "function.unused",
        "reference.unresolved-function",
        "reference.unresolved-tag",
        "reference.ambiguous" ->
            UiText(key, details["target"] ?: return fallback)

        else -> fallback
    }
}

class WorkbenchIntelligence internal constructor(
    private val model: WorkbenchViewModel,
) {

    var services: LanguageServices? = null
    var translate: ((UiText) -> String)? = null
    var snippets: () -> List<LiveSnippet> = { emptyList() }
    private var expansions = emptyMap<CompletionItem, SnippetExpansion>()
    private var snippet: SnippetSession? = null

    internal val index get() = services?.index?.invoke()

    internal val runtime get() = services?.runtime?.invoke()

    private val engine by lazy { CompletionEngine() }
    val inspections = ProjectInspections(model)
    private var inspected: InspectionRevision? = null
    private var pending: InspectionRevision? = null
    private var liveJob: CancellationSource? = null

    private class FileDiagnostics(val entry: FileIndexEntry, val issues: List<Diagnostic>) {

        var problems: List<ProblemUiState>? = null
    }

    private var live = mutableMapOf<WorkspacePath, FileDiagnostics>()
    private val awaiting = mutableSetOf<WorkspacePath>()
    private var indexing = false
    private var observed: EditorPosition? = null
    private var completionPosition: EditorPosition? = null
    private var request: CancellationSource? = null
    private var hover: CancellationSource? = null
    private var triggerAt: Long? = null
    private var focused = false

    var items: List<CompletionItem> = emptyList()
        private set

    var documentation: String? = null
        private set

    var selected = 0
        private set

    internal fun diagnostics(path: WorkspacePath) = live[path]?.issues.orEmpty()

    fun tick(editorFocused: Boolean, now: Long) {
        val api = services ?: return
        if (model.invalidated) return
        val snapshot = api.index()
        val runtime = api.runtime()
        inspections.tick(api, snapshot, runtime)
        updateLive(api, snapshot, runtime)
        focused = editorFocused
        val view = model.activeEditor
        val previous = observed
        if (snippet?.active(view) != true) snippet = null
        if (!editorFocused || view == null) {
            dismiss()
            observed = null
            return
        }
        if (previous == null || !previous.matches(view)) {
            if (completionPosition?.matches(view) != true) dismiss()
            clearHover()
            val position = EditorPosition(view)
            observed = position
            val delay = view.settings.completionDelay
            if (snippet == null && delay > 0 && position.triggersCompletionAfter(previous)) {
                triggerAt = now + delay
            }
        }
        if ((triggerAt ?: Long.MAX_VALUE) <= now) complete(smart = false, automatic = true)
    }

    internal fun fileProblems(path: WorkspacePath): List<ProblemUiState> {
        val file = live[path] ?: return emptyList()
        return file.problems ?: file.issues.sortedBy { it.range?.start ?: -1 }.map {
            it.problem(file.entry, model.nextProblemId++)
        }.also { file.problems = it }
    }

    internal fun analyzing(path: WorkspacePath): Boolean =
        !model.invalidated && services != null && (indexing || pending != null || path in awaiting)

    internal fun documentOpened(path: WorkspacePath, text: String) {
        val entry = index?.files?.get(path) ?: return
        if (entry.contentHash != AnalysisStamp.contentHash(text)) documentChanged(path)
    }

    internal fun documentChanged(path: WorkspacePath) {
        live.remove(path)
        model.problems.removeAll { it.source.startsWith("Runtime:") && it.path == path }
        if (services != null) awaiting += path
        inspections.changed()
    }

    internal fun invalidate() {
        dismiss()
        liveJob?.cancel()
        liveJob = null
        pending = null
        inspected = null
        awaiting.clear()
        indexing = false
        live.clear()
        inspections.invalidate()
    }

    internal fun pluginsChanged() {
        dismiss()
        snippet = null
        live.clear()
        index?.let { snapshot ->
            val order = runtime?.enabledPacks?.workspacePackOrder
            for (doc in model.documents.values) {
                for (view in doc.sessions.values) view.setAnalysis(
                    snapshot.files[doc.path],
                    snapshot,
                    emptyList(),
                    order,
                )
            }
        }
        inspections.changed()
        refreshFile()
        model.publish()
    }

    internal fun refreshFile() {
        liveJob?.cancel()
        pending = null
        inspected = null
        val api = services ?: return
        updateLive(api, api.index(), api.runtime())
    }

    private fun updateLive(
        api: LanguageServices,
        snapshot: IndexSnapshot,
        runtime: RuntimeLanguageSnapshot?,
    ) {
        val revision = InspectionRevision(snapshot, runtime)
        if (pending == revision ||
            inspected == revision ||
            snapshot.workspaceGeneration != model.generation
        )
            return
        liveJob?.cancel()
        if (snapshot.status == IndexStatus.INDEXING) {
            pending = null
            if (!indexing) {
                indexing = true
                model.publish()
            }
            return
        }
        val cancel = CancellationSource()
        pending = revision
        liveJob = cancel
        indexing = false
        val plugins = model.plugins
        val documents = model.documents.values.associate { doc ->
            doc.path to (doc.documentId to doc.session.document.snapshot())
        }
        val stage = runCatching {
            CompletableFuture.supplyAsync({
                val grouped = plugins.inspect(snapshot, runtime, cancel.token).asSequence()
                        .filter { snapshot.files[it.path]?.accepts(it) == true }
                        .groupBy { it.path }
                        .mapValuesTo(HashMap()) { (path, issues) ->
                            FileDiagnostics(snapshot.files.getValue(path), issues)
                        }
                val prepared = documents.mapValues { (path, document) ->
                    cancel.token.throwIfCancelled()
                    val entry = snapshot.files[path] ?: return@mapValues EditorAnalysis.EMPTY
                    val (id, source) = document
                    if (entry.isEditorBacked && (entry.stamp.documentId != id ||
                                entry.documentVersion != source.version)
                    ) return@mapValues null
                    if (entry.contentHash != AnalysisStamp.contentHash(source.text)) return@mapValues null
                    EditorAnalysis.of(
                        source.version,
                        entry.lines ?: LineIndex.of(source.text),
                        entry,
                        snapshot,
                        grouped[path]?.issues.orEmpty(),
                        runtime?.enabledPacks?.workspacePackOrder,
                    )
                }
                grouped to prepared
            }, api.worker)
        }.getOrElse { CompletableFuture.failedFuture(it) }
        stage.whenComplete { results, error ->
            model.onClient {
                if (cancel.isCancelled || liveJob !== cancel || model.invalidated) return@onClient
                pending = null
                liveJob = null
                if (api !== services) return@onClient
                if (revision != InspectionRevision(api.index(), api.runtime())) return@onClient
                inspected = revision
                if (error != null) {
                    awaiting.clear()
                    model.logOutput(
                        "Analysis",
                        UiText.literal(error.message.orEmpty()),
                        MessageSeverity.ERROR,
                    )
                } else {
                    val (grouped, prepared) = results
                    val stale = model.documents.values.mapNotNullTo(hashSetOf()) { doc ->
                        val input = documents[doc.path] ?: return@mapNotNullTo null
                        val current = doc.documentId == input.first &&
                                doc.session.documentVersion == input.second.version &&
                                prepared[doc.path] != null
                        doc.path.takeUnless { current }
                    }
                    awaiting.retainAll(stale)
                    stale.forEach(grouped::remove)
                    live = grouped
                    for (doc in model.documents.values) {
                        if (doc.path in stale) continue
                        val entry = snapshot.files[doc.path]
                        val analysis = prepared[doc.path]
                        for (view in doc.sessions.values) {
                            if (analysis != null) view.installAnalysis(snapshot, analysis)
                            else view.setAnalysis(
                                entry,
                                snapshot,
                                diagnostics(doc.path),
                                runtime?.enabledPacks?.workspacePackOrder,
                            )
                        }
                    }
                    model.refreshNavigation(snapshot)
                }
                model.publish()
            }
        }
    }

    fun complete(smart: Boolean, automatic: Boolean = false) {
        dismiss()
        val api = services ?: return
        val view = model.activeEditor ?: return
        if (model.invalidated ||
            view.controller.readOnly ||
            view.controller.selections.selections.size != 1
        )
            return
        val position = EditorPosition(view)
        val cancel = CancellationSource()
        request = cancel
        completionPosition = position
        val query = CompletionRequest(
            view.text,
            position.caret,
            view.path,
            api.index(),
            api.runtime(),
            smart,
            cancel.token,
        )
        val extra = runCatching { api.suggestions(query) }.getOrElse {
            CompletableFuture.completedFuture(emptyList())
        }
        val eol = view.controller.preferredEol
        val included = model.plugins.snippets.toList()
        val configured = snippets
        val load = { included + configured() }
        extra.exceptionally { emptyList() }.thenApplyAsync(
            {
                cancel.token.throwIfCancelled()
                SnippetLookup.complete(engine, query, it, eol, load)
            },
            api.worker,
        )
                .whenComplete { result, error ->
                    model.onClient {
                        if (cancel.isCancelled ||
                            model.invalidated ||
                            !position.matches(model.activeEditor) ||
                            query.runtime?.generation != api.runtime()?.generation ||
                            !focused && automatic
                        ) return@onClient
                        items = result?.items.orEmpty()
                        expansions = result?.expansions.orEmpty()
                        selected = 0
                        if (!automatic && (error != null || items.isEmpty())) {
                            val message = UiMessage(UiText("message.databench.no_suggestions"))
                            model.emit(WorkbenchEffect.ShowMessage(message))
                        }
                    }
                }
    }

    fun showDocumentation(offset: Int, explicit: Boolean = false) {
        clearHover()
        val api = services ?: return
        val view = model.activeEditor ?: return
        val position = EditorPosition(view)
        val cancel = CancellationSource()
        hover = cancel
        val query = CompletionRequest(
            view.text,
            offset,
            view.path,
            api.index(),
            api.runtime(),
            cancellation = cancel.token,
        )
        val detail = diagnostics(view.path).firstOrNull { issue ->
            val range = issue.range
            issue.path == view.path && range != null && offset in range.start..range.end
        }?.let { translate?.invoke(it.problemText()) ?: it.message }
        runCatching { CompletableFuture.supplyAsync({ engine.documentation(query) }, api.worker) }
                .getOrNull()?.whenComplete { text, _ ->
                    model.onClient {
                        if (!cancel.isCancelled &&
                            position.matches(model.activeEditor) &&
                            !model.invalidated
                        ) {
                            val value = listOfNotNull(detail, text).joinToString("\n").takeIf {
                                it.isNotBlank()
                            }
                            if (explicit && value != null) {
                                model.emit(
                                    WorkbenchEffect.Review(
                                        UiText("action.databench.editor.documentation"),
                                        value.lines()
                                    )
                                )
                            } else documentation = value
                        }
                    }
                }
    }

    fun clearHover() {
        hover?.cancel()
        hover = null
        documentation = null
    }

    fun move(delta: Int) {
        if (items.isNotEmpty()) selected = Math.floorMod(selected + delta, items.size)
    }

    fun commit(index: Int = selected): Boolean {
        val item = items.getOrNull(index) ?: return false
        val position = completionPosition ?: return false
        val expansion = expansions[item]
        dismiss()
        val view = position.view
        if (model.invalidated ||
            !position.matches(model.activeEditor) ||
            item.range.end > view.text.length ||
            view.controller.readOnly ||
            view.controller.selections.selections.size != 1
        ) return false
        if (view.documentSession.readOnly || model.refactoring.applying) return false
        if (!model.replaceRange(item.range, item.insertText, item.caretOffset)) return false
        snippet = null
        if (expansion != null) {
            val active = SnippetSession(view, item.range.start, expansion)
            active.select()
            if (!active.finished) snippet = active
            model.syncEditorState()
            model.refreshStatus()
        }
        observed = EditorPosition(view)
        return true
    }

    fun moveSnippet(view: EditorViewModel, backward: Boolean): Boolean {
        val active = snippet ?: return false
        if (model.invalidated || model.refactoring.applying || model.activeEditor !== view ||
            active.view !== view || !active.advance(backward)
        ) {
            snippet = null
            return false
        }
        if (active.finished) snippet = null
        dismiss()
        observed = EditorPosition(view)
        return true
    }

    fun cancelSnippet(view: EditorViewModel): Boolean {
        if (snippet?.view !== view) return false
        snippet = null
        return true
    }

    fun dismiss() {
        expansions = emptyMap()
        triggerAt = null
        request?.cancel()
        request = null
        completionPosition = null
        items = emptyList()
        clearHover()
    }

}

internal fun WorkbenchViewModel.replaceRange(
    range: TextRange,
    text: String,
    caret: Int = text.length,
): Boolean {
    val editor = activeEditor ?: return false
    if (invalidated || range.end > editor.text.length || editor.controller.readOnly) return false
    if (!editor.controller.applyBulkEdits(listOf(TextEdit(range, text)))) return false
    editor.setCaret((range.start + caret).coerceIn(0, editor.text.length))
    editor.afterMutation()
    syncEditorState()
    publish()
    emit(WorkbenchEffect.FocusDocument(editor.documentId))
    return true
}
