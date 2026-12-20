package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.semantic.ReferenceResolution
import top.likoslupus.databench.language.semantic.SymbolDeclaration
import top.likoslupus.databench.language.semantic.SymbolId
import top.likoslupus.databench.language.semantic.SymbolKind
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.editor.*
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.state.SearchResultsUiState
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

internal fun WorkbenchViewModel.showResults(
    results: List<SearchResult>,
    query: NavigationQuery? = null,
) {
    navigation?.let { it.ticket++ }
    navigation = query
    searchResultsState = SearchResultsUiState(query?.label.orEmpty(), results)
    updateLayout(ToolWindowManager.show(layout, ToolWindowId.SEARCH_RESULTS))
}

fun WorkbenchViewModel.showFunctionCalls(incoming: Boolean) =
    navigateSymbol(if (incoming) ActionIds.CALLERS else ActionIds.CALLEES)

fun WorkbenchViewModel.navigateEditor(link: EditorTarget) {
    if (invalidated || refactoring.applying) return
    if (link is CommandWikiLink) {
        if (activeEditor?.commandAt(link.range.start) == link)
            emit(WorkbenchEffect.OpenCommandWiki(link))
        return
    }
    if (link !is EditorLink) return
    when (link.action) {
        EditorNavigation.DEFINITION -> navigateSymbol(ActionIds.NAVIGATION_GO_TO_DEFINITION, link)
        EditorNavigation.USAGES -> navigateSymbol(ActionIds.NAVIGATION_SHOW_USAGES, link)
    }
}

internal fun WorkbenchViewModel.navigateSymbol(action: ActionId, link: EditorLink? = null) {
    val view = activeEditor ?: return
    if (link == null && action == ActionIds.NAVIGATION_GO_TO_DEFINITION) {
        view.commandAt(view.controller.selection.caret)?.let {
            emit(WorkbenchEffect.OpenCommandWiki(it))
            return
        }
    }
    val index = intelligence.index ?: return
    val entry = index.files[view.path]
    if (entry == null || entry.stamp.workspaceGeneration != index.workspaceGeneration ||
        entry.isEditorBacked && (entry.stamp.documentId != view.documentId ||
                entry.documentVersion != view.documentVersion) ||
        !entry.isEditorBacked && entry.contentHash != AnalysisStamp.contentHash(view.text)
    ) {
        emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.warning("message.databench.stale")))
        return
    }
    val direction = when (action) {
        ActionIds.CALLERS -> CallDirection.INCOMING
        ActionIds.CALLEES -> CallDirection.OUTGOING
        else -> CallDirection.BOTH
    }
    if (direction != CallDirection.BOTH) {
        val function = entry.declarations.firstOrNull { it.kind == SymbolKind.FUNCTION }
            ?: return alert("message.databench.no_definition")
        showResults(emptyList(), NavigationQuery(function.symbolId, function.path, true, direction))
        refreshNavigation(index)
        return
    }
    val caret = view.controller.selection.caret
    val goTo = action == ActionIds.NAVIGATION_GO_TO_DEFINITION
    fun matches(range: TextRange, symbol: SymbolId) =
        if (link != null) {
            range == link.range && symbol == link.symbol
        } else caret in range.start..range.end

    val ref = entry.references.firstOrNull { matches(it.navigationRange, it.symbolId) }
    val own = entry.declarations.firstOrNull { !it.range.isEmpty && matches(it.range, it.symbolId) }
        ?: entry.declarations.firstOrNull {
            it.range.isEmpty &&
                    (matches(it.range, it.symbolId) || link == null && !goTo)
        }
    if (link != null && ref == null && own == null) return alert("message.databench.stale")
    val order = intelligence.runtime?.enabledPacks?.workspacePackOrder
    val resolution = ref?.let { index.referenceResolution(it, order) }
    val target = when (resolution) {
        is ReferenceResolution.Resolved -> resolution.declaration
        null -> own
        else -> null
    }
    if (goTo && ref != null) {
        when (resolution) {
            is ReferenceResolution.Resolved ->
                executeSearchResult(index.location(resolution.declaration))

            is ReferenceResolution.Ambiguous -> emit(
                WorkbenchEffect.ShowLocations(
                    UiText("editor.databench.definitions", ref.targetText),
                    link,
                    resolution.candidates.map { index.location(it) },
                )
            )

            else -> alert("message.databench.no_definition")
        }
        return
    }
    val id = target?.symbolId ?: ref?.symbolId ?: return alert("message.databench.no_definition")
    if (goTo || action == ActionIds.NAVIGATION_SHOW_USAGES) {
        val declaration =
            target ?: (resolution as? ReferenceResolution.Ambiguous)?.candidates?.firstOrNull()
            ?: return alert("message.databench.no_definition")
        val count = index.usageCount(declaration, order)
        val name =
            (if (declaration.isTag) "#" else "") + id.value.removePrefix("tag:").substringAfter(':')
        if (count == 0) {
            emit(WorkbenchEffect.ShowMessage(UiMessage(UiText("editor.databench.no_usages", name))))
            return
        }
        val references = index.usages(declaration, order, USAGE_LIMIT)
        val paths = references.mapTo(hashSetOf()) { it.path }
        val opened = documents.values.filter {
            it.path in paths &&
                    index.files[it.path]?.contentHash == AnalysisStamp.contentHash(it.session.text)
        }.associate { it.path to it.session.text }
        val results = references.map {
            index.location(it.path, it.navigationRange, opened[it.path])
        }
        val amount = if (count > USAGE_LIMIT) "$USAGE_LIMIT / $count" else count.toString()
        val position = EditorPosition(view)
        emit(
            WorkbenchEffect.ShowLocations(
                UiText("editor.databench.usage_title", name, amount),
                link,
                results,
            ) {
                if (invalidated || !position.matches(activeEditor)) return@ShowLocations
                navigateSymbol(ActionIds.NAVIGATION_FIND_USAGES, link)
            })
        return
    }
    showResults(emptyList(), NavigationQuery(id, target?.path, action == ActionIds.CALL_HIERARCHY))
    refreshNavigation(index)
}

private const val USAGE_LIMIT = 100

private fun IndexSnapshot.location(declaration: SymbolDeclaration): SearchResult =
    location(declaration.path, declaration.range)

private fun IndexSnapshot.location(
    path: WorkspacePath,
    range: TextRange,
    text: String? = null,
): SearchResult {
    val file = files[path]
    val lines = file?.lines
    val suffix = if (lines == null) {
        ""
    } else {
        ":${lines.lineOf(range.start) + 1}:${lines.columnOf(range.start) + 1}"
    }
    val preview = if (text != null && lines != null && lines.length == text.length) {
        val line = lines.lineOf(range.start)
        text.substring(
            maxOf(lines.lineStart(line), range.start - 48),
            minOf(lines.lineContentEnd(line), range.start + 80)
        )
                .trim().replace('\t', ' ')
    } else null
    return SearchResult(
        SearchResultKind.SYMBOLS,
        path.fileName.orEmpty() + suffix,
        preview ?: path.parent()?.toString(),
        path = path,
        range = range,
        contentHash = file?.contentHash,
        icon = if (path.fileName?.endsWith(".mcfunction") == true) {
            ActionIcon.FUNCTION
        } else {
            ActionIcon.JSON
        },
    )
}

internal fun WorkbenchViewModel.findTodoItems() {
    val index = intelligence.index ?: return alert("message.databench.busy")
    showResults(emptyList(), NavigationQuery())
    refreshNavigation(index)
}

internal fun WorkbenchViewModel.refreshNavigation(index: IndexSnapshot) {
    val query = navigation ?: return
    val api = intelligence.services ?: return
    val ticket = ++query.ticket
    val order = api.runtime()?.enabledPacks?.workspacePackOrder
    val opened = documents.values.associate { it.path to it.session.text }
    val versions = documents.values.associate { it.documentId to it.session.documentVersion }
    val search =
        ProjectSearch(index, query, order, opened, api.worker, useCases.openDocument::invoke) {
            query.ticket != ticket || api.index().revision != index.revision
        }
    search.run().whenComplete { results, error ->
        onClient {
            if (invalidated || navigation !== query || query.ticket != ticket ||
                api.index().revision != index.revision ||
                api.index().workspaceGeneration != index.workspaceGeneration
            ) return@onClient
            if (documents.values.any { versions[it.documentId] != it.session.documentVersion } ||
                documents.size != versions.size
            ) return@onClient
            if (error != null) return@onClient alert("message.databench.busy")
            query.cache = search.cache
            searchResultsState = SearchResultsUiState(query.label, results)
            publish()
        }
    }
}

internal fun WorkbenchViewModel.toggleBookmark() {
    val view = activeEditor ?: return
    val caret = view.controller.selection.caret
    val index = view.controller.lineIndex()
    val line = index.lineOf(caret)
    val key = view.path to line
    if (bookmarks.remove(key) == null) {
        if (bookmarks.size >= 256) bookmarks.remove(bookmarks.keys.first())
        bookmarks[key] = SearchResult(
            SearchResultKind.FILE,
            "${view.path.fileName}:${line + 1}",
            view.path.toString(),
            path = view.path,
            icon = ActionIcon.BOOKMARK,
            range = TextRange.caret(caret),
        )
    }
    publish()
    emit(
        WorkbenchEffect.ShowMessage(
            UiMessage(
                UiText("message.databench.bookmarks", bookmarks.size.toString())
            )
        )
    )
}
