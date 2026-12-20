package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.EditorSelectionSet
import top.likoslupus.databench.core.document.Selection
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.editor.EditorViewModel
import top.likoslupus.databench.presentation.search.SearchResult

internal enum class HistoryDirection {

    BACK,
    FORWARD,

}

internal data class EditorLocation(
    val path: WorkspacePath,
    val group: EditorGroupId,
    val selections: EditorSelectionSet?,
    val contentHash: Long?,
    val documentId: DocumentId? = null,
    val scrollLine: Int = 0,
    val scrollSegment: Int = 0,
    val scrollX: Int = 0,
) {

    constructor(view: EditorViewModel) : this(
        view.path,
        view.group,
        view.controller.selections,
        AnalysisStamp.contentHash(view.text),
        view.documentId,
        view.scrollLine,
        view.scrollSegment,
        view.scrollX,
    )

    constructor(path: WorkspacePath, group: EditorGroupId, result: SearchResult) : this(
        path,
        group,
        result.range?.let { EditorSelectionSet.single(Selection(it.start, it.end)) },
        result.contentHash,
    )

    fun restore(view: EditorViewModel) {
        selections?.let { view.controller.setSelections(it) }
        if (documentId != null) {
            view.scrollLine = scrollLine
            view.scrollSegment = scrollSegment
            view.scrollX = scrollX
        }
    }

}

internal data class OpenRequest(
    val ticket: Long,
    val group: EditorGroupId,
    val destination: EditorLocation?,
    val direction: HistoryDirection?,
)

internal class NavigationHistory {

    private val back = ArrayDeque<EditorLocation>()
    private val forward = ArrayDeque<EditorLocation>()

    private fun stack(direction: HistoryDirection) =
        if (direction == HistoryDirection.BACK) back else forward

    fun next(direction: HistoryDirection) =
        stack(direction).lastOrNull()

    fun discard(request: OpenRequest) {
        val source = stack(request.direction ?: return)
        if (source.lastOrNull() === request.destination) source.removeLast()
    }

    fun record(request: OpenRequest, view: EditorViewModel?) {
        val destination = request.destination ?: return
        discard(request)
        if (view != null && view.group == request.group &&
            (view.documentId == destination.documentId || view.path == destination.path) &&
            (destination.selections == null || view.controller.selections == destination.selections)
        ) return
        if (request.direction == null) forward.clear()
        if (view == null) return
        val target = if (request.direction == HistoryDirection.BACK) forward else back
        val origin = EditorLocation(view)
        if (target.lastOrNull() != origin) target.addLast(origin)
        if (target.size > 100) target.removeFirst()
    }

}

internal fun WorkbenchViewModel.traverseHistory(direction: HistoryDirection) {
    val location = navigationHistory.next(direction) ?: return
    val path = location.documentId?.let { documents[it]?.path } ?: location.path
    openFile(path, location, direction)
}

internal fun WorkbenchViewModel.prepareNavigation(request: OpenRequest, text: String): Boolean {
    val destination = request.destination ?: return true
    val hash = destination.contentHash
    if (hash != null && hash != AnalysisStamp.contentHash(text) ||
        destination.selections?.selections?.any { it.normalizedRange().end > text.length } == true
    ) {
        navigationHistory.discard(request)
        alert("message.databench.stale")
        publish()
        return false
    }
    navigationHistory.record(request, activeEditor)
    return true
}
