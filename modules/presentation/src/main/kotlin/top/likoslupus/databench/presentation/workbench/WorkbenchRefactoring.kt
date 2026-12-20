package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.application.refactor.RefactorRequest
import top.likoslupus.databench.application.refactor.RefactoringService
import top.likoslupus.databench.application.refactor.WorkspaceEdit
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.semantic.ReferenceResolution
import top.likoslupus.databench.language.semantic.SymbolKind
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.ActionRegistry
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

class WorkbenchRefactoring internal constructor(
    private val model: WorkbenchViewModel,
) {

    var service: RefactoringService? = null
    private val cancellation = CancellationSource()

    var applying = false
        private set

    internal fun cancel() =
        cancellation.cancel()

    internal fun request(action: ActionId, path: WorkspacePath) =
        with(model) {
            val resource = resourceId(path)?.removePrefix("#")
            val entry = intelligence.index?.files?.get(path)
            val view = activeEditor?.takeIf { it.path == path }
            val selection = view?.controller?.selection?.normalizedRange()
            val position = view?.let(::EditorPosition)
            val title = ActionRegistry.get(action)?.label ?: return@with
            fun prompt(initial: String, make: (String) -> RefactorRequest?) {
                emit(WorkbenchEffect.Input(title, initial) { input ->
                    val request = make(input.trim())
                    when {
                        position != null && !position.matches(activeEditor) ->
                            alert("message.databench.stale")

                        request == null -> alert("error.databench.path")
                        else -> preview(request)
                    }
                })
            }

            val caret = position?.caret
            val macro = entry?.macroParameters?.firstOrNull {
                it.valid &&
                        caret != null &&
                        caret in it.range.start..it.range.end
            }
            val reference = entry?.references?.firstOrNull {
                caret != null && caret in it.range.start..it.range.end
            }
            val objective = entry?.declarations?.firstOrNull {
                it.kind == SymbolKind.SCOREBOARD_OBJECTIVE &&
                        caret != null &&
                        caret in it.range.start..it.range.end
            }?.symbolId ?: reference?.takeIf {
                SymbolKind.SCOREBOARD_OBJECTIVE in it.expectedKinds
            }?.symbolId
            val operation = when {
                action != ActionIds.FILE_RENAME -> action
                macro != null -> ActionIds.RENAME_MACRO
                objective != null -> ActionIds.RENAME_OBJECTIVE
                else -> ActionIds.FILE_RENAME
            }
            when (operation) {
                ActionIds.COPY_RESOURCE -> prompt("${resource}_copy") {
                    RefactorRequest.Copy(path, it)
                }

                ActionIds.INLINE_FUNCTION -> preview(
                    RefactorRequest.Inline(path, caret ?: return@with)
                )

                ActionIds.RENAME_MACRO -> {
                    val name = macro?.name ?: return@with alert("message.databench.no_definition")
                    prompt(name) { RefactorRequest.RenameMacro(path, name, it) }
                }

                ActionIds.FILE_RENAME -> {
                    val target = if (reference == null) {
                        path
                    } else {
                        val resolution = intelligence.index?.referenceResolution(reference)
                        (resolution as? ReferenceResolution.Resolved)?.declaration?.path
                            ?: return@with alert("message.databench.no_definition")
                    }
                    val id = resourceId(target)?.removePrefix("#")
                        ?: return@with alert("message.databench.no_definition")
                    prompt(id) { RefactorRequest.Rename(target, it) }
                }

                ActionIds.SAFE_DELETE -> preview(RefactorRequest.SafeDelete(path))
                ActionIds.MOVE_RESOURCE -> prompt(path.relativeString()) { value ->
                    WorkspacePath.parse(path.packId, value)?.let { RefactorRequest.Move(path, it) }
                }

                ActionIds.RENAME_NAMESPACE -> prompt(path.relative.getOrNull(1).orEmpty()) {
                    RefactorRequest.RenameNamespace(path, it)
                }

                ActionIds.EXTRACT_FUNCTION -> {
                    if (selection == null || selection.isEmpty)
                        return@with alert("message.databench.select_lines")
                    prompt("${entry?.descriptor?.namespace}:extracted") {
                        RefactorRequest.Extract(path, selection, it)
                    }
                }

                ActionIds.RENAME_OBJECTIVE -> {
                    val id = objective ?: return@with alert("message.databench.no_definition")
                    val name = id.value.substringAfter(':')
                    prompt(name) { RefactorRequest.RenameObjective(path, name, it) }
                }

                ActionIds.RENAME_RESOURCE ->
                    prompt(resource.orEmpty()) { RefactorRequest.Rename(path, it) }

                else -> return@with
            }
        }

    private fun preview(request: RefactorRequest) =
        with(model) {
            val api = service ?: return@with
            val index = intelligence.index ?: return@with
            if (busy || invalidated || index.status != IndexStatus.READY)
                return@with alert("message.databench.stale")
            if (documents.values.any(::isDirty)) return@with alert("message.databench.save_first")
            busy = true
            publish()
            api.preview(index, request, cancellation.token).whenComplete { edit, error ->
                onClient {
                    if (invalidated) return@onClient
                    busy = false
                    publish()
                    when {
                        error != null ->
                            alert("message.databench.operation_error", error.message.orEmpty())

                        edit != null -> emit(
                            WorkbenchEffect.Review(
                                UiText("screen.databench.preview"),
                                edit.conflicts + edit.warnings + edit.preview,
                                apply = if (edit.conflicts.isEmpty() &&
                                    edit.affected.isNotEmpty()
                                ) {
                                    { commit(edit) }
                                } else {
                                    null
                                },
                                danger = edit.deleted.isNotEmpty() || edit.conflicts.isNotEmpty(),
                                notice = when {
                                    edit.conflicts.isNotEmpty() ->
                                        UiText(
                                            "refactor.databench.blocked",
                                            edit.conflicts.size.toString()
                                        )

                                    request is RefactorRequest.RenameMacro ->
                                        UiText("refactor.databench.macroNotice")

                                    request is RefactorRequest.Inline ->
                                        UiText("refactor.databench.inlineNotice")

                                    request is RefactorRequest.Copy ->
                                        UiText("refactor.databench.copyNotice")

                                    else ->
                                        UiText(
                                            "refactor.databench.affected",
                                            edit.affected.size.toString()
                                        )
                                },
                            )
                        )
                    }
                }
            }
            Unit
        }

    private fun commit(edit: WorkspaceEdit) =
        with(model) {
            val api = service ?: return@with
            val index = intelligence.index ?: return@with
            if (invalidated ||
                busy ||
                !edit.isCurrent(index, languageVersions) ||
                documents.values.any(::isDirty)
            ) {
                return@with alert("message.databench.stale")
            }
            fun lockEditors(locked: Boolean) {
                applying = locked
                busy = locked
                documents.values.forEach { doc ->
                    doc.session.readOnly = locked || doc.readOnly
                    doc.sessions.values.forEach { it.controller.readOnly = doc.session.readOnly }
                }
            }
            lockEditors(true)
            publish()
            api.apply(edit, cancellation.token).whenComplete { result, error ->
                onClient {
                    if (invalidated) return@onClient
                    val ok = result?.success == true
                    val severity = if (ok) MessageSeverity.INFO else MessageSeverity.ERROR
                    val message = if (ok)
                        UiText("refactor.databench.applied", edit.affected.size.toString())
                    else UiText.literal(result?.message ?: error?.message.orEmpty())
                    logOutput("Refactoring", message, severity)
                    emit(WorkbenchEffect.ShowMessage(UiMessage(message, severity)))
                    if (ok) {
                        val reopen = documents.values.filter {
                            it.path in edit.affected && it.path !in edit.deleted
                        }
                        for (doc in documents.values.toList()) {
                            val original = doc.path
                            if (original in edit.deleted) {
                                removeDocument(doc.documentId)
                                continue
                            }
                            edit.moves[original]?.let { target ->
                                doc.path = target
                                doc.sessions.values.forEach { it.updatePath(target) }
                                languageEvents?.projectFileRenamed(original, target)
                            }
                        }
                        edit.deleted.forEach { languageEvents?.projectFileRemoved(it) }
                        fun refresh() {
                            lockEditors(false)
                            intelligence.services?.refresh?.invoke()
                            refreshWorkspace()
                        }

                        var remaining = reopen.size
                        if (remaining == 0) refresh()
                        for (doc in reopen) {
                            revertDocument(doc.documentId, confirmed = true) {
                                if (--remaining == 0) refresh()
                            }
                        }
                    } else {
                        lockEditors(false)
                        if (result?.partial == true) {
                            emit(
                                WorkbenchEffect.Review(
                                    UiText("screen.databench.error"),
                                    listOf(result.message)
                                )
                            )
                        }
                    }
                    publish()
                }
            }
            Unit
        }

}
