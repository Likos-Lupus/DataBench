package top.likoslupus.databench.tooling

import top.likoslupus.databench.application.workspace.NewFileTemplates
import top.likoslupus.databench.core.document.TextEdit
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.completion.CompletionEngine
import top.likoslupus.databench.language.completion.CompletionRequest
import top.likoslupus.databench.language.editing.ResourceEditing
import top.likoslupus.databench.language.schema.SchemaRegistry
import top.likoslupus.databench.language.semantic.SymbolId

internal class LanguageFeatures(
    private val project: PackProject,
    private val uri: (WorkspacePath) -> String,
    private val canRename: Boolean,
    private val canCreate: Boolean,
    private val canConfirm: Boolean,
) {

    private val completion = CompletionEngine(schemas = SchemaRegistry.forProfile(project.profile))

    fun request(method: String, path: WorkspacePath, params: JsonObject): Any? {
        val source = project.source(path)
        val entry = project.index.files.getValue(path)
        if (method == "textDocument/formatting")
            return format(path, source, params["options"].obj())
        if (method == "textDocument/codeAction") return actions(path, source, params)
        val offset = source.offset(params["position"].obj())
        val request = CompletionRequest(source.text, offset, path, project.index, project.runtime)
        val reference = entry.references.firstOrNull {
            !it.dynamic && offset in it.range.start..it.range.end
        }
        val symbol = reference?.symbolId ?: entry.declarations.firstOrNull {
            offset in it.range.start..it.range.end
        }?.symbolId
        return when (method) {
            "textDocument/completion" -> completion.complete(request).mapIndexed { i, item ->
                mapOf(
                    "label" to item.label,
                    "detail" to item.detail,
                    "documentation" to item.documentation,
                    "sortText" to i.toString().padStart(4, '0'),
                    "textEdit" to source.edit(TextEdit(item.range, item.insertText)),
                )
            }

            "textDocument/hover" -> {
                val info = completion.documentation(request) ?: symbol?.value ?: return null
                mapOf("contents" to mapOf("kind" to "plaintext", "value" to info))
            }

            "textDocument/definition" -> symbol?.let(::declarations).orEmpty()
            "textDocument/references" -> {
                if (symbol == null) return emptyList<JsonObject>()
                val include = params["context"].obj()["includeDeclaration"] == true
                buildList {
                    if (include) addAll(declarations(symbol))
                    for (references in project.index.referencesByFile.values) {
                        for (ref in references) {
                            if (ref.symbolId == symbol && !ref.dynamic) {
                                add(location(ref.path, ref.range))
                            }
                        }
                    }
                }
            }

            "textDocument/rename" -> {
                require(canRename) {
                    "The client must support documentChanges and rename resource operations"
                }
                val declaration =
                    symbol?.let { project.index.declarations(it).singleOrNull() } ?: return null
                rename(declaration.path, params.string("newName"))
            }

            else -> error("Unknown feature")
        }
    }

    private fun location(path: WorkspacePath, range: TextRange) =
        mapOf("uri" to uri(path), "range" to project.source(path).range(range))

    private fun declarations(symbol: SymbolId) =
        project.index.declarations(symbol).map { location(it.path, it.range) }

    private fun format(path: WorkspacePath, source: Source, options: JsonObject): List<JsonObject> {
        val indent = if (options["insertSpaces"] == true) {
            " ".repeat(options.integer("tabSize").coerceIn(1, 16))
        } else {
            "\t"
        }
        val result = ResourceEditing.format(path, source.text, indent, source.lines.preferredEol)
        if (result == null || result == source.text) return emptyList()
        return listOf(source.edit(TextEdit(TextRange(0, source.text.length), result)))
    }

    private fun actions(path: WorkspacePath, source: Source, params: JsonObject): List<JsonObject> {
        val start = source.offset(params["range"].obj()["start"].obj())
        val only = params["context"]?.obj()?.get("only") as? List<*>
        if (only != null && "quickfix" !in only) return emptyList()
        val intentions =
            ResourceEditing.intentions(path, source.text, start, project.index, project.diagnostics)
        return intentions.mapNotNull { action ->
            val edit = action.edit
            val create = action.create
            val changes = when {
                edit != null -> mapOf("changes" to mapOf(uri(path) to listOf(source.edit(edit))))
                create != null && canCreate -> {
                    val target = uri(create)
                    val initial = NewFileTemplates.contentFor(create, project.profile)
                    mapOf(
                        "documentChanges" to listOf(
                            mapOf("kind" to "create", "uri" to target),
                            mapOf(
                                "textDocument" to mapOf("uri" to target, "version" to null),
                                "edits" to listOf(
                                    Source("").edit(
                                        TextEdit(TextRange.caret(0), initial)
                                    )
                                ),
                            ),
                        )
                    )
                }

                else -> return@mapNotNull null
            }
            mapOf(
                "title" to (action.id + " " + action.label),
                "kind" to "quickfix",
                "edit" to changes,
            )
        }
    }

    private fun rename(path: WorkspacePath, newName: String): JsonObject {
        val preview = project.rename(path, newName)
        require(preview.warnings.isEmpty() || canConfirm) { preview.warnings.first() }
        val annotation =
            if (preview.warnings.isEmpty()) emptyMap() else mapOf("annotationId" to "review")
        val changes = buildList<JsonObject> {
            for ((file, edits) in preview.textEdits) {
                val source = project.source(file)
                add(
                    mapOf(
                        "textDocument" to mapOf("uri" to uri(file), "version" to source.version),
                        "edits" to edits.map { source.edit(it) + annotation },
                    )
                )
            }
            for ((from, to) in preview.moves) {
                add(
                    mapOf(
                        "kind" to "rename",
                        "oldUri" to uri(from),
                        "newUri" to uri(to),
                    ) + annotation
                )
            }
        }
        return buildMap {
            put("documentChanges", changes)
            if (annotation.isNotEmpty()) {
                put(
                    "changeAnnotations",
                    mapOf(
                        "review" to mapOf(
                            "label" to "Review incomplete references",
                            "needsConfirmation" to true,
                            "description" to preview.warnings.joinToString("\n").take(2048),
                        )
                    ),
                )
            }
        }
    }

    companion object {

        val methods = setOf(
            "textDocument/completion",
            "textDocument/hover",
            "textDocument/definition",
            "textDocument/references",
            "textDocument/rename",
            "textDocument/formatting",
            "textDocument/codeAction",
        )

    }

}
