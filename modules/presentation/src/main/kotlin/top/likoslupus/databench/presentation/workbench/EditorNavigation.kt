package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.Selection
import top.likoslupus.databench.language.editing.ResourceEditing
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.state.UiText

internal class SelectionHistory(
    var position: EditorPosition,
    val steps: ArrayDeque<Selection> = ArrayDeque(),
)

internal fun WorkbenchViewModel.expandSelection() {
    val view = activeEditor ?: return
    val position = EditorPosition(view)
    val selection = view.controller.selection
    val history =
        selectionHistory?.takeIf { it.position.matches(view) } ?: SelectionHistory(position)
    val offset = history.steps.firstOrNull()?.caret ?: selection.caret
    val source = view.text
    val path = view.path
    background({
        ResourceEditing.selections(path, source, offset).firstOrNull {
            it.start <= selection.start &&
                    it.end >= selection.end &&
                    it.length > selection.end - selection.start
        }
    }) { next ->
        if (next == null ||
            !position.matches(activeEditor) ||
            view.controller.selection != selection
        )
            return@background
        history.steps.addLast(selection)
        view.setSelection(next.start, next.end)
        history.position = EditorPosition(view)
        selectionHistory = history
        refreshStatus()
        emit(WorkbenchEffect.FocusDocument(view.documentId))
    }
}

internal fun WorkbenchViewModel.shrinkSelection() {
    val view = activeEditor ?: return
    val history = selectionHistory?.takeIf { it.position.matches(view) } ?: return
    val previous = history.steps.removeLastOrNull() ?: return
    view.setSelection(previous.anchor, previous.caret)
    history.position = EditorPosition(view)
    refreshStatus()
    emit(WorkbenchEffect.FocusDocument(view.documentId))
}

internal fun WorkbenchViewModel.cycleTab(delta: Int) {
    val group = groups.getValue(activeGroup)
    if (group.documents.isEmpty()) return
    val next = Math.floorMod(group.documents.indexOf(group.activeId) + delta, group.documents.size)
    activate(group.documents[next], group.id)
}

internal fun WorkbenchViewModel.rememberLocation() {
    val view = activeEditor ?: return
    val lines = view.controller.lineIndex()
    val selection = view.controller.selection
    val line = lines.lineOf(selection.caret)
    val name = "${view.path.fileName}:${line + 1}"
    val last = locations.peekFirst()
    if (last?.path == view.path && last.title == name) locations.removeFirst()
    val start = lines.lineStart(line)
    val text = view.text.substring(start, minOf(start + 120, lines.lineContentEnd(line))).trim()
    locations.addFirst(
        SearchResult(
            SearchResultKind.RECENT,
            name,
            text.ifBlank { view.path.toString() },
            path = view.path,
            icon = ActionIcon.RECENT,
            range = selection.normalizedRange(),
        )
    )
    if (locations.size > 50) locations.removeLast()
}

internal fun WorkbenchViewModel.surroundCommand() {
    val view = activeEditor ?: return
    val position = EditorPosition(view)
    val range = view.controller.selection.normalizedRange()
    val command = view.text.substring(range.start, range.end)
    if (command.isBlank() ||
        command.trimStart().startsWith('#') ||
        command.trimEnd().endsWith('\\') ||
        command.any { it == '\n' || it == '\r' }
    ) return alert("message.databench.select_lines")
    val line = view.controller.lineIndex()
    val row = line.lineOf(range.start)
    if (view.text.substring(line.lineStart(row), range.start).isNotBlank() ||
        view.text.substring(range.end, line.lineContentEnd(row)).isNotBlank()
    ) return alert("message.databench.select_lines")
    val prefixes =
        listOf("execute as @a at @s run ", "execute at @s run ", "execute if entity @s run ")
    emit(WorkbenchEffect.Choose(prefixes.map { prefix ->
        WorkbenchEffect.Choice(UiText.literal(prefix + "…"), ActionIcon.CODE) {
            if (position.matches(activeEditor) &&
                range == view.controller.selection.normalizedRange()
            ) {
                replaceRange(
                    range,
                    command.takeWhile(Char::isWhitespace) + prefix + command.trimStart()
                )
            } else alert("message.databench.stale")
        }
    }))
}

internal fun WorkbenchViewModel.previewResource() {
    val view = activeEditor ?: return
    val position = EditorPosition(view)
    val text = view.text
    val path = view.path
    background({
        ResourceEditing.outline(path, text).map { item ->
            val indent = "  ".repeat(item.depth.coerceAtMost(12))
            val detail = if (item.detail.isBlank()) "" else "   ${item.detail}"
            "$indent${item.name}$detail"
        }
    }) { preview ->
        if (!position.matches(activeEditor)) return@background
        emit(WorkbenchEffect.Review(UiText.literal(path.toString()), preview.ifEmpty {
            text.lines().take(200)
        }))
    }
}
