package top.likoslupus.databench.language.editing

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.document.TextEdit
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.json.*
import top.likoslupus.databench.language.schema.*
import top.likoslupus.databench.language.semantic.SymbolKind

data class OutlineItem(
    val name: String,
    val range: TextRange,
    val depth: Int,
    val detail: String = "",
)

data class Intention(
    val id: String,
    val label: String,
    val edit: TextEdit? = null,
    val create: WorkspacePath? = null,
    val destructive: Boolean = false,
)

object ResourceEditing {

    private val classifier = DataPackFileClassifier()
    private val schemas = SchemaRegistry.current()

    internal fun json(
        path: WorkspacePath,
        text: String,
        cancellation: CancellationToken = CancellationToken.NONE,
    ): JsonSyntaxTree? {
        val stamp = AnalysisStamp.of(text, path, null, 0, 0, null, MinecraftVersionProfile.current)
        val request = ParseRequest(stamp, classifier.classify(path), text, cancellation)
        val parsed = JsonDocumentParser().parse(request) as? ParseResult.Parsed
        return (parsed?.document as? ParsedDocument.Json)?.tree
    }

    fun outline(path: WorkspacePath, text: String): List<OutlineItem> =
        ResourceOutline.build(path, text).items

    fun selections(path: WorkspacePath, text: String, offset: Int): List<TextRange> {
        if (offset !in 0..text.length || text.isEmpty()) return emptyList()
        val caret = TextBoundaries.normalizeToCodePoint(text, offset)
        val ranges = ArrayList<TextRange>()
        fun include(range: TextRange) {
            if (range.isEmpty || caret !in range.start..range.end) return
            val previous = ranges.lastOrNull()
            if (previous != null &&
                (range.start > previous.start ||
                        range.end < previous.end ||
                        range == previous)
            )
                return
            ranges += range
        }

        fun word(inside: TextRange) {
            if (caret !in inside.start..inside.end) return
            val word = TextBoundaries.wordRange(text, caret)
            if (word.start < inside.start || word.end > inside.end) return
            val first = text[word.start]
            if (first.isLetterOrDigit() || first == '_' || first.isHighSurrogate()) include(word)
        }
        if (classifier.classify(path).language == LanguageId.JSON) {
            fun visit(node: JsonNode) {
                node.childNodes()
                        .firstOrNull { caret in it.range || caret == it.range.end }
                        ?.let(::visit)
                if ((node is JsonStringNode && node.terminated) ||
                    (node is JsonKeyNode && node.terminated)
                ) {
                    if (node.range.length >= 2) {
                        val inner = TextRange(node.range.start + 1, node.range.end - 1)
                        if ('\\' !in text.substring(inner.start, inner.end)) word(inner)
                        include(inner)
                    }
                }
                include(node.range)
            }
            json(path, text)?.root?.let(::visit)
        } else {
            val lines = LineIndex.of(text)
            val line = lines.lineOf(caret)
            val start = lines.lineStart(line)
            val end = lines.lineContentEnd(line)
            if (caret <= end) {
                var left = caret
                var right = caret
                while (left > start && !text[left - 1].isWhitespace()) left--
                while (right < end && !text[right].isWhitespace()) right++
                val token = TextRange(left, right)
                word(token)
                include(token)
                include(trimmed(text, TextRange(start, end)))
                include(TextRange(start, end))
            }
            include(TextRange(start, lines.lineEndIncludingEol(line)))
            fun blank(at: Int) =
                (lines.lineStart(at) until lines.lineContentEnd(at)).all { text[it].isWhitespace() }
            if (!blank(line)) {
                var first = line
                var last = line
                while (first > 0 && !blank(first - 1)) first--
                while (last + 1 < lines.lineCount && !blank(last + 1)) last++
                include(TextRange(lines.lineStart(first), lines.lineEndIncludingEol(last)))
            }
        }
        include(TextRange(0, text.length))
        return ranges
    }

    private fun trimmed(text: String, range: TextRange): TextRange {
        var start = range.start
        var end = range.end
        while (start < end && text[start].isWhitespace()) start++
        while (end > start && text[end - 1].isWhitespace()) end--
        return TextRange(start, end)
    }

    fun format(path: WorkspacePath, text: String, indent: String, eol: String): String? {
        if (!validStyle(indent, eol)) return null
        if (text.isBlank()) return text
        if (classifier.classify(path).language == LanguageId.MCFUNCTION)
            return formatCommands(text, eol)
        val tree = json(path, text) ?: return null
        if (tree.issues.isNotEmpty()) return null
        val result = render(text, listOf(tree.root ?: return null), indent, eol, "") ?: return null
        return if (text.endsWith('\n') || text.endsWith('\r')) result + eol else result
    }

    fun formatSelection(
        path: WorkspacePath,
        text: String,
        selection: TextRange,
        indent: String,
        eol: String,
    ): TextEdit? {
        if (selection.isEmpty || selection.end > text.length || !validStyle(indent, eol))
            return null
        if (selection.length == text.length)
            return format(path, text, indent, eol)?.let { TextEdit(selection, it) }
        val lines = LineIndex.of(text)
        if (classifier.classify(path).language == LanguageId.MCFUNCTION) {
            val first = lines.lineOf(selection.start)
            val last = lines.lineOf(selection.end - 1)
            if (selection.start != lines.lineStart(first)) return null
            if (selection.end != lines.lineContentEnd(last) &&
                selection.end != lines.lineEndIncludingEol(last)
            )
                return null
            if (first > 0 && continued(lines, text, first - 1) || continued(lines, text, last))
                return null
            return TextEdit(
                selection,
                formatCommands(text.substring(selection.start, selection.end), eol)
            )
        }
        val range = trimmed(text, selection)
        if (range.isEmpty) return null
        val tree = json(path, text) ?: return null
        if (tree.issues.isNotEmpty()) return null
        val nodes = selectedNodes(tree.root ?: return null, range) ?: return null
        val start = lines.lineStart(lines.lineOf(range.start))
        val prefix = text.substring(start, range.start).takeWhile { it == ' ' || it == '\t' }
        return TextEdit(range, render(text, nodes, indent, eol, prefix) ?: return null)
    }

    private fun selectedNodes(node: JsonNode, range: TextRange): List<JsonNode>? {
        if (node.range == range &&
            (node is JsonObjectNode ||
                    node is JsonArrayNode ||
                    node is JsonPropertyNode)
        ) {
            return listOf(node)
        }
        val children = node.childNodes()
        val first = children.indexOfFirst { range.start in it.range }
        if (first < 0) return null
        val child = children[first]
        if (range.end <= child.range.end) return selectedNodes(child, range)
        if (node is JsonPropertyNode || child.range.start != range.start) return null
        val last = children.indexOfFirst { it.range.end == range.end }
        return if (last > first) children.subList(first, last + 1) else null
    }

    private fun validStyle(indent: String, eol: String): Boolean =
        indent.length <= 32 &&
                indent.all { it == ' ' || it == '\t' } &&
                (eol == "\n" ||
                        eol == "\r" ||
                        eol == "\r\n")

    private fun continued(lines: LineIndex, text: String, line: Int): Boolean =
        lines.lineText(text, line).trimEnd().endsWith('\\')

    private fun formatCommands(text: String, eol: String): String {
        val output = ArrayList<String>()
        var continuation = false
        for (line in text.lineSequence()) {
            val next = line.trimEnd().endsWith('\\')
            val normalized = when {
                continuation || next -> line
                line.isBlank() -> ""
                else -> line.trimStart(' ', '\t')
            }
            if (continuation || normalized.isNotEmpty() || output.lastOrNull() != "")
                output += normalized
            continuation = next
        }
        return output.joinToString(eol)
    }

    private fun render(
        text: String,
        nodes: List<JsonNode>,
        indent: String,
        eol: String,
        prefix: String,
    ): String? {
        val out = StringBuilder()
        val limit = 8 * 1024 * 1024
        if (prefix.length > limit) return null
        fun newline(depth: Int): Boolean {
            if (out.length + eol.length + prefix.length + depth * indent.length > limit)
                return false
            out.append(eol).append(prefix)
            repeat(depth) { out.append(indent) }
            return true
        }

        fun write(node: JsonNode, depth: Int): Boolean {
            if (node is JsonPropertyNode) {
                out.append(node.key.raw).append(": ")
                return write(node.value ?: return false, depth)
            }
            if (node !is JsonObjectNode && node !is JsonArrayNode) {
                out.append(text, node.range.start, node.range.end)
                return out.length <= limit
            }
            val obj = node is JsonObjectNode
            out.append(if (obj) '{' else '[')
            val children = node.childNodes()
            children.forEachIndexed { index, child ->
                if (index != 0) out.append(',')
                if (!newline(depth + 1) || !write(child, depth + 1)) return false
            }
            if (children.isNotEmpty() && !newline(depth)) return false
            out.append(if (obj) '}' else ']')
            return out.length <= limit
        }
        nodes.forEachIndexed { index, node ->
            if (index > 0) {
                out.append(',')
                if (!newline(0)) return null
            }
            if (!write(node, 0)) return null
        }
        return out.toString()
    }

    fun intentions(
        path: WorkspacePath,
        text: String,
        offset: Int,
        index: IndexSnapshot,
        issues: List<Diagnostic>,
        knownCommands: Set<String> = emptySet(),
    ): List<Intention> =
        buildList {
            if (offset !in 0..text.length ||
                TextBoundaries.normalizeToCodePoint(text, offset) != offset
            )
                return@buildList
            val file = index.files[path] ?: return@buildList
            if (file.contentHash != AnalysisStamp.contentHash(text)) return@buildList
            val descriptor = file.descriptor
            val tree by lazy { json(path, text)?.takeIf { it.issues.isEmpty() } }
            for (issue in issues) {
                if (issue.path != path || issue.stamp?.matches(file.stamp) == false) continue
                val range = issue.range?.takeIf { it.end <= text.length } ?: continue
                if (offset !in range.start..range.end && issue.code != "schema.missing-required")
                    continue
                when (issue.code) {
                    "schema.missing-required" -> {
                        val obj = tree?.allNodes()?.filterIsInstance<JsonObjectNode>()
                                ?.firstOrNull { it.closeBrace?.start == range.start } ?: continue
                        val key = issue.details["property"] ?: continue
                        if (obj.propertiesNamed(key).isNotEmpty()) continue
                        val field =
                            requiredSchema(path, issue.details["pointer"].orEmpty()) ?: continue
                        val value = field.documentation?.examples?.singleOrNull() ?: when {
                            field is ArraySchema && (field.minItems ?: 0) == 0 -> "[]"
                            field is ObjectSchema && field.required.isEmpty() -> "{}"
                            field is StringSchema && field.enumValues?.size == 1 ->
                                "\"${field.enumValues.single()}\""

                            else -> continue
                        }
                        val comma = if (obj.properties.isEmpty()) "" else ", "
                        add(Intention("required", key, TextEdit(range, "$comma\"$key\": $value")))
                    }

                    "schema.unknown-property" -> {
                        val obj = tree?.allNodes()?.filterIsInstance<JsonObjectNode>()
                                ?.firstOrNull { o -> o.properties.any { it.key.range == range } }
                            ?: continue
                        val i = obj.properties.indexOfFirst { it.key.range == range }
                        val prop = obj.properties[i]
                        val deletion = when {
                            i > 0 -> TextRange(obj.properties[i - 1].range.end, prop.range.end)
                            obj.properties.size > 1 ->
                                TextRange(prop.range.start, obj.properties[1].range.start)

                            else -> prop.range
                        }
                        add(
                            Intention(
                                "remove",
                                prop.key.raw,
                                TextEdit(deletion, ""),
                                destructive = true,
                            )
                        )
                    }

                    "reference.unresolved-function",
                    "reference.unresolved-tag",
                    "reference.unresolved-resource" -> {
                        val ref = file.references.firstOrNull { it.range == range } ?: continue
                        val target = ref.target ?: continue
                        val candidate = index.files.values.singleOrNull {
                            it.descriptor.resourcePath == target.id.path &&
                                    it.descriptor.isTag == ref.isTag &&
                                    it.declarations.any { d -> d.kind in ref.expectedKinds }
                        }?.descriptor?.resourceId
                        val raw = text.substring(range.start, range.end)
                        val string = tree?.nodeAt(range.start) as? JsonStringNode
                        val quoted = string?.range == range && string.value == ref.targetText
                        if (candidate != null && (raw == ref.targetText || quoted)) {
                            val replacement = if (ref.isTag) "#$candidate" else candidate
                            val literal = if (quoted) "\"$replacement\"" else replacement
                            if (literal != raw)
                                add(Intention("namespace", replacement, TextEdit(range, literal)))
                        }
                        if (target.expectedKind !in setOf(
                                SymbolKind.FUNCTION,
                                SymbolKind.FUNCTION_TAG
                            )
                        )
                            continue
                        val suffix = if (ref.isTag) {
                            "tags/function/${target.id.path}.json"
                        } else {
                            "function/${target.id.path}.mcfunction"
                        }
                        val dest =
                            WorkspacePath.parse(path.packId, "data/${target.id.namespace}/$suffix")
                                ?: continue
                        if (dest !in index.files)
                            add(Intention("create", dest.toString(), create = dest))
                    }
                }
            }
            if (descriptor.language == LanguageId.MCFUNCTION) {
                val lines = LineIndex.of(text)
                val line = lines.lineOf(offset)
                val start = lines.lineStart(line)
                val end = lines.lineContentEnd(line)
                if (offset > end) return@buildList
                if (line > 0 && continued(lines, text, line - 1)) return@buildList
                if (continued(lines, text, line)) return@buildList
                val body = trimmed(text, TextRange(start, end))
                if (!body.isEmpty && text[body.start] == '/' && knownCommands.isNotEmpty()) {
                    val command = text.substring(body.start + 1, body.end).substringBefore(' ')
                    if (command in knownCommands && command.matches(Regex("[a-z0-9_.:-]+"))) {
                        add(
                            Intention(
                                "removeSlash",
                                command,
                                TextEdit(TextRange(body.start, body.start + 1), ""),
                            )
                        )
                    }
                }
                if (body.isEmpty) {
                    for (snippet in listOf(
                        "execute as @a at @s run ",
                        "scoreboard objectives add ",
                        "function ",
                    )) {
                        add(
                            Intention("insert", snippet, TextEdit(TextRange.caret(offset), snippet))
                        )
                    }
                }
            }
        }.distinct().sortedBy { it.destructive }

    private fun requiredSchema(path: WorkspacePath, pointer: String): SchemaNode? {
        var schema = schemas.definitionFor(classifier.classify(path))?.schema ?: return null
        for (part in JsonPath.parse(pointer)?.segments.orEmpty()) {
            val name = (part as? JsonPathSegment.Property)?.name ?: return null
            schema = when (val current = schema) {
                is ObjectSchema -> current.properties[name]
                is ArraySchema -> current.items
                else -> null
            } ?: return null
        }
        return schema
    }

}
