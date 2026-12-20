package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.editor.IndentationMode
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.editing.BreadcrumbKind
import top.likoslupus.databench.language.editing.Intention
import top.likoslupus.databench.language.editing.ResourceEditing
import top.likoslupus.databench.language.editing.ResourceOutline
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.search.SearchResult
import top.likoslupus.databench.presentation.search.SearchResultKind
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText
import java.util.concurrent.CompletableFuture
import java.util.concurrent.RejectedExecutionException

internal fun WorkbenchViewModel.alert(key: String, vararg args: String) {
    emit(WorkbenchEffect.ShowMessage(WorkspaceMessages.warning(key, *args)))
}

internal fun <T> WorkbenchViewModel.background(task: () -> T, deliver: (T) -> Unit) {
    val worker = intelligence.services?.worker ?: return
    runCatching { CompletableFuture.supplyAsync(task, worker) }.getOrElse {
        alert("message.databench.busy")
        return
    }.whenComplete { result, error ->
        onClient {
            if (invalidated) return@onClient
            if (error == null) deliver(result)
            else emit(
                WorkbenchEffect.ShowMessage(
                    UiMessage(UiText.literal(error.message.orEmpty()), MessageSeverity.ERROR)
                )
            )
        }
    }
}

data class EditorBreadcrumb(
    val document: DocumentId,
    val version: Long,
    val path: WorkspacePath,
    val range: TextRange,
    val label: String,
    val icon: ActionIcon,
)

internal class OutlineState {

    data class Revision(
        val document: DocumentId,
        val version: Long,
        val path: WorkspacePath,
        val visible: Boolean,
    )

    var revision: Revision? = null
    var active: CancellationSource? = null
    var snapshot: ResourceOutline? = null
    var caret = -1
    var breadcrumbs = emptyList<EditorBreadcrumb>()

    fun clear() {
        active?.cancel()
        active = null
        revision = null
        snapshot = null
        caret = -1
        breadcrumbs = emptyList()
    }

}

fun WorkbenchViewModel.editorBreadcrumbs(): List<EditorBreadcrumb> {
    val view = activeEditor ?: return emptyList()
    val source = outline.snapshot ?: return emptyList()
    val revision = outline.revision ?: return emptyList()
    if (outline.active != null ||
        view.documentId != revision.document ||
        view.path != revision.path ||
        view.documentVersion != revision.version ||
        layout.navigationBar == NavigationBarPosition.HIDDEN
    ) return emptyList()
    val caret = view.controller.selection.caret
    if (caret == outline.caret) return outline.breadcrumbs
    val tokens = if (view.language == LanguageId.MCFUNCTION) {
        val index = view.controller.lineIndex()
        val line = index.lineOf(caret)
        if (index.lineContentLength(line) <= 32_768) view.tokensForLine(line) else emptyList()
    } else emptyList()
    outline.breadcrumbs = source.breadcrumbs(caret, tokens).map {
        val icon = when (it.kind) {
            BreadcrumbKind.SECTION -> ActionIcon.BOOKMARK
            BreadcrumbKind.COMMAND -> ActionIcon.CODE
            BreadcrumbKind.MACRO_PARAMETER -> ActionIcon.FUNCTION
            BreadcrumbKind.PROPERTY -> ActionIcon.JSON
            BreadcrumbKind.ELEMENT -> ActionIcon.STRUCTURE
        }
        EditorBreadcrumb(view.documentId, revision.version, revision.path, it.range, it.label, icon)
    }
    outline.caret = caret
    return outline.breadcrumbs
}

fun WorkbenchViewModel.openEditorBreadcrumb(target: EditorBreadcrumb) {
    val view = activeEditor ?: return
    if (invalidated || refactoring.applying) return
    if (view.documentId != target.document ||
        view.documentVersion != target.version ||
        view.path != target.path ||
        target.range.end > view.text.length
    ) return alert("message.databench.stale")
    rememberLocation()
    view.reveal(target.range.start)
    view.setSelection(target.range.start, target.range.end)
    refreshStatus()
    emit(WorkbenchEffect.FocusDocument(view.documentId))
}

fun WorkbenchViewModel.updateStructure() {
    val view = activeEditor
    val visible = layout.isVisible(ToolWindowId.STRUCTURE)
    val semantic = layout.navigationBar != NavigationBarPosition.HIDDEN &&
            view?.language != LanguageId.PLAIN_TEXT
    if (invalidated || view == null || !visible && !semantic) {
        outline.clear()
        if (structure.isNotEmpty()) {
            structure = emptyList()
            publish()
        }
        return
    }
    val worker = intelligence.services?.worker ?: return
    val path = view.path
    val version = OutlineState.Revision(view.documentId, view.documentVersion, path, visible)
    if (outline.revision == version) return
    if (outline.revision?.document != version.document || outline.revision?.path != path)
        outline.clear()
    if ((!visible || outline.snapshot == null) && structure.isNotEmpty()) {
        structure = emptyList()
        publish()
    }
    outline.active?.cancel()
    val cancel = CancellationSource()
    val previous = outline.snapshot
    val text = view.text
    val knownHash = intelligence.index?.files?.get(path)?.takeIf {
        it.stamp.documentId == version.document && it.documentVersion == version.version
    }?.contentHash
    outline.active = cancel
    outline.revision = version
    outline.caret = -1
    outline.breadcrumbs = emptyList()
    val task = try {
        CompletableFuture.supplyAsync(
            {
                val next = ResourceOutline.build(path, text, previous, cancel.token)
                cancel.token.throwIfCancelled()
                if (!visible) return@supplyAsync next to emptyList<SearchResult>()
                val hash = knownHash ?: AnalysisStamp.contentHash(text)
                next to next.items.map {
                    SearchResult(
                        SearchResultKind.SYMBOLS,
                        "  ".repeat(it.depth.coerceAtMost(8)) + it.name,
                        it.detail,
                        path = path,
                        range = it.range,
                        contentHash = hash,
                        icon = ActionIcon.STRUCTURE,
                    )
                }
            },
            worker,
        )
    } catch (_: RejectedExecutionException) {
        outline.clear()
        return
    }
    task.whenComplete { result, error ->
        onClient {
            if (invalidated || cancel.isCancelled || outline.active !== cancel) return@onClient
            outline.active = null
            val editor = activeEditor
            if (editor?.documentId != version.document ||
                editor.documentVersion != version.version ||
                editor.path != path ||
                visible != layout.isVisible(ToolWindowId.STRUCTURE)
            ) {
                outline.revision = null
                return@onClient
            }
            if (error != null) {
                outline.snapshot = null
                if (visible) alert("message.databench.busy")
                return@onClient
            }
            outline.snapshot = result.first
            if (visible) {
                structure = result.second
                publish()
            }
        }
    }
}

internal fun WorkbenchViewModel.formatEditor() {
    val view = activeEditor ?: return
    val position = EditorPosition(view)
    val entire = view.text
    val selection = view.controller.selection.normalizedRange()
    val range = if (selection.isEmpty) TextRange(0, entire.length) else selection
    val indent = if (editorSettings.indentationMode == IndentationMode.TABS) "\t" else " ".repeat(
        editorSettings.tabWidth
    )
    val path = view.path
    val eol = view.controller.preferredEol
    background({ ResourceEditing.formatSelection(path, entire, range, indent, eol) }) { result ->
        when {
            !position.matches(activeEditor) ||
                    selection != view.controller.selection.normalizedRange() ->
                alert("message.databench.stale")

            result == null -> alert("message.databench.cannot_format")
            result.text != entire.substring(result.range.start, result.range.end) -> {
                val caret = (position.caret - result.range.start).coerceIn(0, result.text.length)
                replaceRange(result.range, result.text, caret)
            }
        }
    }
}

private enum class IntentionGroup(val icon: ActionIcon) {

    CORRECTION(ActionIcon.LIGHTBULB),
    CREATE(ActionIcon.NEW),
    INSERT(ActionIcon.CODE),
    REMOVE(ActionIcon.DELETE),

}

private val Intention.group: IntentionGroup
    get() = when {
        destructive -> IntentionGroup.REMOVE
        create != null -> IntentionGroup.CREATE
        id == "insert" -> IntentionGroup.INSERT
        else -> IntentionGroup.CORRECTION
    }

internal fun WorkbenchViewModel.contextActions() {
    val view = activeEditor ?: return
    val position = EditorPosition(view)
    val text = view.text
    val path = view.path
    val snapshot = intelligence.index ?: return
    val diagnostics = intelligence.diagnostics(path)
    val commands = intelligence.runtime?.commandTree?.rootCommands.orEmpty()
    background({
        ResourceEditing.intentions(path, text, position.caret, snapshot, diagnostics, commands)
    }) { actions ->
        if (!position.matches(activeEditor)) return@background
        val ranked = actions.sortedBy { it.group }
        val choices = ranked.mapIndexed { index, fix ->
            val title = UiText("action.databench.fix.${fix.id}", fix.label)
            val apply = {
                if (!position.matches(activeEditor) ||
                    snapshot.revision != intelligence.index?.revision
                ) {
                    alert("message.databench.stale")
                } else {
                    fix.create?.let { target ->
                        createFile(target.packId, target.relativeString()) { problem ->
                            if (problem != null) emit(WorkbenchEffect.ShowMessage(problem))
                        }
                    }
                    fix.edit?.let { replaceRange(it.range, it.text) }
                }
                Unit
            }
            val separator = index > 0 && ranked[index - 1].group != fix.group
            WorkbenchEffect.Choice(title, fix.group.icon, separator) {
                val edit = fix.edit
                if (edit != null &&
                    (fix.destructive ||
                            '\n' in edit.text ||
                            '\n' in text.substring(edit.range.start, edit.range.end))
                ) {
                    emit(
                        WorkbenchEffect.Review(
                            title,
                            listOf(
                                path.toString(),
                                "- " + text.substring(edit.range.start, edit.range.end),
                                "+ " + edit.text,
                            ),
                            apply,
                            fix.destructive,
                        )
                    )
                } else if (fix.create != null) {
                    emit(WorkbenchEffect.Review(title, listOf("+ ${fix.create}"), apply))
                } else apply()
            }
        }
        if (choices.isEmpty()) alert("message.databench.no_fixes")
        else emit(WorkbenchEffect.Choose(choices))
    }
}
