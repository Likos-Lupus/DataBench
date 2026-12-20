package top.likoslupus.databench.language.editing

import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.api.TokenKind
import top.likoslupus.databench.language.api.TokenSpan
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.json.*

enum class BreadcrumbKind {

    SECTION,
    COMMAND,
    MACRO_PARAMETER,
    PROPERTY,
    ELEMENT,

}

data class ResourceBreadcrumb(val label: String, val range: TextRange, val kind: BreadcrumbKind)

class ResourceOutline private constructor(
    val path: WorkspacePath,
    private val source: String,
    val items: List<OutlineItem>,
    private val scalars: List<Scalar> = emptyList(),
    private val scopes: List<Scope> = emptyList(),
) {

    private data class Scope(val item: Int, val end: Int, val parent: Int, val kind: BreadcrumbKind)

    private data class Scalar(val row: Int, val range: TextRange, val key: Boolean)

    private data class Change(val start: Int, val end: Int, val shift: Int)

    fun breadcrumbs(
        offset: Int,
        commandTokens: List<TokenSpan> = emptyList(),
    ): List<ResourceBreadcrumb> {
        if (offset !in 0..source.length) return emptyList()
        if (path.fileName?.endsWith(".mcfunction", ignoreCase = true) == true) {
            return commandBreadcrumbs(offset, commandTokens)
        }
        val chain = ArrayList<ResourceBreadcrumb>()
        var node = scopes.binarySearchBy(offset) { items[it.item].range.start }.let {
            if (it < 0)
                -it - 2
            else it
        }
        while (node >= 0 && chain.size < MAX_BREADCRUMBS) {
            val scope = scopes[node]
            if (offset <= scope.end) {
                val item = items[scope.item]
                val range = if (scope.kind == BreadcrumbKind.ELEMENT &&
                    source.getOrNull(item.range.start) in listOf('{', '[')
                ) {
                    TextRange(item.range.start, minOf(item.range.end, item.range.start + 1))
                } else item.range
                chain += ResourceBreadcrumb(label(item.name).ifEmpty { "\"\"" }, range, scope.kind)
            }
            node = scope.parent
        }
        chain.reverse()
        return chain
    }

    private fun commandBreadcrumbs(offset: Int, tokens: List<TokenSpan>): List<ResourceBreadcrumb> =
        buildList {
            val last = items.binarySearchBy(offset) { it.range.start }.let {
                if (it < 0) -it - 2 else it
            }
            if (items.size < LIMIT || offset <= items.last().range.end) {
                for (i in last downTo 0) {
                    val heading = items[i]
                    if (heading.name.startsWith('#')) {
                        add(ResourceBreadcrumb(heading.name, heading.range, BreadcrumbKind.SECTION))
                        break
                    }
                }
            }
            for (token in tokens) {
                val range = token.range
                if (range.start > offset || range.end > source.length) break
                val kind = when {
                    token.kind == TokenKind.COMMAND -> BreadcrumbKind.COMMAND
                    token.kind == TokenKind.MACRO_PARAMETER && offset <= range.end ->
                        BreadcrumbKind.MACRO_PARAMETER

                    else -> continue
                }
                if (size == MAX_BREADCRUMBS) removeAt(0)
                add(
                    ResourceBreadcrumb(label(source.substring(range.start, range.end)), range, kind)
                )
            }
        }

    private fun label(text: String): String {
        val cut = TextBoundaries.normalizeToCodePoint(text, minOf(text.length, 120))
        return text.substring(0, cut).replace('\n', ' ').replace('\r', ' ').replace('\t', ' ') +
                if (cut == text.length) "" else "…"
    }

    private fun change(text: String, cancel: CancellationToken): Change {
        var start = 0
        while (start < minOf(source.length, text.length) && source[start] == text[start]) {
            if (start % 8192 == 0) cancel.throwIfCancelled()
            start++
        }
        val shift = text.length - source.length
        var end = source.length
        while (end > start && end + shift > start && source[end - 1] == text[end + shift - 1]) {
            if (end % 8192 == 0) cancel.throwIfCancelled()
            end--
        }
        return Change(start, end, shift)
    }

    private fun commands(text: String, change: Change, cancel: CancellationToken): ResourceOutline {
        var start = change.start
        while (start > 0 && !text[start - 1].isEol()) start--
        var end = change.end
        while (end < source.length &&
            (!source.isLineStart(end) || !text.isLineStart(end + change.shift))
        ) end++
        val updated = buildList {
            for (item in items) {
                if (item.range.isEmpty || item.range.start < start) add(item) else break
            }
            // The first hidden row may enter the visible set after deleting a heading at the cap.
            if (items.size == LIMIT) {
                scanCommands(text, start, text.length, cancel)
                return@buildList
            }
            val shift = change.shift
            scanCommands(text, start, end + shift, cancel)
            for (item in items) {
                if (size == LIMIT) break
                if (item.range.isEmpty || item.range.start < end) continue
                add(if (shift == 0) item else item.copy(range = item.range.shifted(shift)))
            }
        }
        return ResourceOutline(path, text, updated)
    }

    private fun scalarUpdate(
        text: String,
        change: Change,
        cancel: CancellationToken,
    ): ResourceOutline? {
        if (text.length > JsonDocumentParser.DEFAULT_MAX_INPUT_CHARACTERS) return null
        val slot = scalars.firstOrNull {
            change.start >= it.range.start && change.end <= it.range.end
        } ?: return null
        val start = slot.range.start
        val end = slot.range.end + change.shift
        if (end <= start) return null
        val raw = text.substring(start, end)
        val tree = ResourceEditing.json(path, raw, cancel) ?: return null
        val value = tree.root ?: return null
        if (tree.issues.isNotEmpty() || value.range != tree.range || !value.scalar()) return null
        if (slot.key && value !is JsonStringNode) return null

        fun adjust(range: TextRange): TextRange =
            when {
                change.shift == 0 || range.end <= start -> range
                range.start >= slot.range.end -> range.shifted(change.shift)
                else -> TextRange(range.start, range.end + change.shift)
            }

        val updated = items.mapIndexed { index, item ->
            val range = adjust(item.range)
            when {
                index == slot.row && slot.key ->
                    item.copy(name = (value as JsonStringNode).value ?: raw, range = range)

                index == slot.row && item.range != slot.range ->
                    item.copy(detail = detail(text, value.range.shifted(start)))

                range === item.range -> item
                else -> item.copy(range = range)
            }
        }
        val slots = if (change.shift == 0) scalars else scalars.map {
            val range = adjust(it.range)
            if (range === it.range) it else it.copy(range = range)
        }
        val updatedScopes = if (change.shift == 0) scopes else scopes.map {
            if (it.end < slot.range.end) it else it.copy(end = it.end + change.shift)
        }
        return ResourceOutline(path, text, updated, slots, updatedScopes)
    }

    companion object {

        private const val LIMIT = 2000
        private const val MAX_BREADCRUMBS = 16
        private val classifier = DataPackFileClassifier()

        fun build(
            path: WorkspacePath,
            text: String,
            previous: ResourceOutline? = null,
            cancellation: CancellationToken = CancellationToken.NONE,
        ): ResourceOutline {
            cancellation.throwIfCancelled()
            val descriptor = classifier.classify(path)
            if (previous != null && previous.path == path) {
                if (previous.source == text) return previous
                val change = previous.change(text, cancellation)
                when (descriptor.language) {
                    LanguageId.MCFUNCTION -> return previous.commands(text, change, cancellation)
                    LanguageId.JSON ->
                        previous.scalarUpdate(text, change, cancellation)?.let { return it }

                    else -> Unit
                }
            }
            val scalars = mutableListOf<Scalar>()
            val scopes = mutableListOf<Scope>()
            val rows = buildList {
                descriptor.resourceId?.let {
                    add(OutlineItem(it, TextRange.caret(0), 0, descriptor.kind.name.lowercase()))
                }
                when (descriptor.language) {
                    LanguageId.MCFUNCTION -> scanCommands(text, 0, text.length, cancellation)
                    LanguageId.JSON -> {
                        val tree = ResourceEditing.json(path, text, cancellation)
                        cancellation.throwIfCancelled()
                        tree?.root?.let { visit(it, 0, text, scalars, scopes, -1, cancellation) }
                        if (tree?.issues?.isNotEmpty() == true) scalars.clear()
                    }

                    else -> Unit
                }
            }
            return ResourceOutline(path, text, rows, scalars, scopes)
        }

        private fun MutableList<OutlineItem>.scanCommands(
            text: String,
            from: Int,
            to: Int,
            cancel: CancellationToken,
        ) {
            var offset = from
            while (offset < to && size < LIMIT) {
                cancel.throwIfCancelled()
                var start = offset
                while (offset < to && !text[offset].isEol()) offset++
                var end = offset
                while (start < end && text[start].isWhitespace()) start++
                while (end > start && text[end - 1].isWhitespace()) end--
                if (start < end) {
                    val section = text[start] == '#'
                    if (section || text.command(start, end, "function ") ||
                        text.command(start, end, "scoreboard objectives add ")
                    ) {
                        val limit =
                            TextBoundaries.normalizeToCodePoint(text, minOf(end, start + 160))
                        add(
                            OutlineItem(
                                text.substring(start, limit), TextRange(start, end), if (section)
                                    0
                                else 1
                            )
                        )
                    }
                }
                if (offset < to &&
                    text[offset++] == '\r' &&
                    offset < to &&
                    text[offset] == '\n'
                )
                    offset++
            }
        }

        private fun MutableList<OutlineItem>.visit(
            node: JsonNode,
            depth: Int,
            text: String,
            slots: MutableList<Scalar>,
            scopes: MutableList<Scope>,
            parent: Int,
            cancel: CancellationToken,
        ) {
            cancel.throwIfCancelled()
            when (node) {
                is JsonObjectNode -> for (property in node.properties) {
                    if (size >= LIMIT) break
                    val key = property.key
                    val value = property.value
                    val detail = when (value) {
                        is JsonArrayNode -> "[" + value.elements.size + "]"
                        is JsonObjectNode -> "{" + value.properties.size + "}"
                        null -> ""
                        else -> detail(text, value.range)
                    }
                    slots += Scalar(size, key.range, true)
                    if (value != null && value.scalar()) slots += Scalar(size, value.range, false)
                    val scope = scopes.size
                    scopes += Scope(size, property.range.end, parent, BreadcrumbKind.PROPERTY)
                    add(OutlineItem(key.value ?: key.raw, key.range, depth, detail))
                    if (value != null) visit(value, depth + 1, text, slots, scopes, scope, cancel)
                }

                is JsonArrayNode -> for ((index, element) in node.elements.withIndex()) {
                    if (size >= LIMIT) break
                    if (element.scalar()) slots += Scalar(size, element.range, false)
                    val scope = scopes.size
                    scopes += Scope(size, element.range.end, parent, BreadcrumbKind.ELEMENT)
                    add(OutlineItem("[$index]", element.range, depth))
                    visit(element, depth + 1, text, slots, scopes, scope, cancel)
                }

                else -> Unit
            }
        }

        private fun detail(text: String, range: TextRange): String =
            text.substring(
                range.start,
                TextBoundaries.normalizeToCodePoint(text, minOf(range.end, range.start + 80))
            )

        private fun TextRange.shifted(by: Int) =
            TextRange(start + by, end + by)

        private fun String.command(start: Int, end: Int, prefix: String) =
            end - start > prefix.length && startsWith(prefix, start)

        private fun Char.isEol() =
            this == '\r' || this == '\n'

        private fun String.isLineStart(at: Int) =
            at == 0 || this[at - 1].isEol()

        private fun JsonNode.scalar() =
            this is JsonStringNode ||
                    this is JsonNumberNode ||
                    this is JsonBooleanNode ||
                    this is JsonNullNode

    }

}
