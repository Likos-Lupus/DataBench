package top.likoslupus.databench.presentation.workbench

import top.likoslupus.databench.core.document.LineEndings
import top.likoslupus.databench.core.document.TextBoundaries
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.DefaultLexicalHighlighter
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.completion.CompletionEngine
import top.likoslupus.databench.language.completion.CompletionItem
import top.likoslupus.databench.language.completion.CompletionKind
import top.likoslupus.databench.language.completion.CompletionRequest
import top.likoslupus.databench.presentation.editor.EditorViewModel

class LiveSnippet private constructor(
    val prefix: String,
    val language: LanguageId,
    val description: String,
    internal val expansion: SnippetExpansion,
) {

    companion object {

        private val validPrefix = Regex("[A-Za-z_][A-Za-z0-9_.-]{0,63}")

        fun parse(
            prefix: String,
            body: String,
            language: LanguageId = LanguageId.MCFUNCTION,
            description: String = "",
        ): LiveSnippet? {
            if (language == LanguageId.PLAIN_TEXT || !validPrefix.matches(prefix)) return null
            if (body.isBlank() || body.length > 8192 || description.length > 200) return null
            if (body.any { it.isISOControl() && it !in "\r\n\t" } ||
                description.any { it.isISOControl() })
                return null
            if (TextBoundaries.sanitize(body) != body ||
                TextBoundaries.sanitize(description) != description
            )
                return null
            val source = LineEndings.normalize(body, "\n")
            val text = StringBuilder()
            val fields = linkedMapOf<Int, TextRange>()
            var cursor = 0
            while (cursor < source.length) {
                val c = source[cursor++]
                if (c != '$' || cursor == source.length) {
                    text.append(c)
                    continue
                }
                val number: String
                val default: String
                when (source[cursor]) {
                    '$' -> {
                        text.append('$')
                        cursor++
                        continue
                    }

                    '{' -> {
                        val end = source.indexOf('}', cursor + 1)
                        if (end < 0) return null
                        val inside = source.substring(cursor + 1, end)
                        number = inside.substringBefore(':')
                        default = inside.substringAfter(':', "")
                        if (default.any { it in "\n{" } || number == "0" && ':' in inside)
                            return null
                        cursor = end + 1
                    }

                    in '0'..'9' -> {
                        val start = cursor
                        while (cursor < source.length && source[cursor] in '0'..'9') cursor++
                        number = source.substring(start, cursor)
                        default = ""
                    }

                    else -> {
                        text.append('$')
                        continue
                    }
                }
                val id = number.toIntOrNull() ?: return null
                if (id !in 0..32 || number != id.toString() || id in fields) return null
                fields[id] = TextRange(text.length, text.length + default.length)
                text.append(default)
            }
            if (text.isBlank()) return null
            fields.putIfAbsent(0, TextRange.caret(text.length))
            return LiveSnippet(
                prefix,
                language,
                description,
                SnippetExpansion(text.toString(), fields),
            )
        }

    }

}

internal data class SnippetExpansion(val text: String, val fields: Map<Int, TextRange>) {

    fun indent(prefix: String, eol: String): SnippetExpansion? {
        if ('\n' !in text) return this
        val extra = prefix.length + eol.length - 1
        if (text.length + text.count { it == '\n' } * extra > 16384) return null
        fun shifted(offset: Int): Int {
            var result = offset
            for (i in 0 until offset) if (text[i] == '\n') result += extra
            return result
        }
        return SnippetExpansion(
            text.replace("\n", eol + prefix),
            fields.mapValues { (_, range) -> TextRange(shifted(range.start), shifted(range.end)) },
        )
    }

}

internal class SnippetLookup private constructor(
    val items: List<CompletionItem>,
    val expansions: Map<CompletionItem, SnippetExpansion>,
) {

    companion object {

        private val defaults = mapOf(
            "execute" to "execute as \${1:@a} at \${2:@s} run $0",
            "schedule" to "schedule function \${1:demo:tick} \${2:1s} $0",
            "scoreboard" to "scoreboard objectives add \${1:points} \${2:dummy}$0",
        ).mapValues { (prefix, body) -> checkNotNull(LiveSnippet.parse(prefix, body)).expansion }

        fun complete(
            engine: CompletionEngine,
            request: CompletionRequest,
            extra: List<CompletionItem>,
            eol: String,
            load: () -> List<LiveSnippet>,
        ): SnippetLookup {
            val expansions = linkedMapOf<CompletionItem, SnippetExpansion>()
            val language = DefaultLexicalHighlighter.languageFor(request.path.fileName.orEmpty())
            val context =
                if (!request.smart && language != LanguageId.PLAIN_TEXT) context(request) else null
            if (context != null) {
                val (range, indentation) = context
                val snippets = try {
                    load()
                } catch (_: Exception) {
                    emptyList()
                }
                for (snippet in snippets.take(128)) {
                    request.cancellation.throwIfCancelled()
                    if (snippet.language != language) continue
                    val expansion = snippet.expansion.indent(indentation, eol) ?: continue
                    val item = CompletionItem(
                        snippet.prefix,
                        expansion.text,
                        range,
                        CompletionKind.SNIPPET,
                        snippet.description,
                        expansion.text.take(500),
                        75,
                        "user-templates",
                    )
                    expansions[item] = expansion
                }
            }
            val items = engine.complete(request, extra + expansions.keys).map { item ->
                val template = if (item.kind == CompletionKind.SNIPPET &&
                    item.provider == "templates"
                ) {
                    defaults[item.label.substringBefore(' ')]
                } else null
                if (template == null) item else item.copy(
                    insertText = template.text,
                    caretOffset = template.text.length,
                )
                        .also { expansions[it] = template }
            }
            return SnippetLookup(items, expansions)
        }

        private fun context(request: CompletionRequest): Pair<TextRange, String>? {
            if (!request.validOffset) return null
            val text = request.text
            val offset = request.offset
            val first = text.lastIndexOfAny(charArrayOf('\n', '\r'), offset - 1) + 1
            if (offset - first > 320) return null
            var start = first
            while (start < offset && text[start] in " \t") start++
            if (start - first > 256) return null
            var end = start
            while (end < text.length && (text[end].isLetterOrDigit() || text[end] in "_-.")) {
                if (end - start >= 64) return null
                end++
            }
            if (offset > end) return null
            var rest = end
            while (rest < text.length && text[rest] in " \t") rest++
            if (rest < text.length && text[rest] !in "\r\n") return null
            var previous = first - 1
            if (previous > 0 && text[previous] == '\n' && text[previous - 1] == '\r') previous--
            while (previous > 0 && text[previous - 1] in " \t") previous--
            if (previous > 0 && text[previous - 1] == '\\') return null
            return TextRange(start, end) to text.substring(first, start)
        }

    }

}

internal class SnippetSession(
    val view: EditorViewModel,
    start: Int,
    expansion: SnippetExpansion,
) {

    private val ranges = expansion.fields.mapValuesTo(linkedMapOf()) { (_, range) ->
        TextRange(start + range.start, start + range.end)
    }
    private val order = ranges.keys.filter { it != 0 }.sorted() + 0
    private val path = view.path
    private var snapshot = view.text
    private var current = 0

    val finished get() = order[current] == 0

    fun select() {
        val field = ranges.getValue(order[current])
        view.reveal(field.start)
        view.reveal(field.end)
        view.setSelection(field.start, field.end)
    }

    fun active(editor: EditorViewModel?): Boolean {
        if (editor !== view ||
            view.path != path ||
            view.controller.readOnly ||
            view.documentSession.readOnly ||
            view.controller.selections.selections.size != 1
        ) return false
        val field = ranges.getValue(order[current])
        val selection = view.controller.selection
        val delta = view.text.length - snapshot.length
        return selection.start >= field.start && selection.end <= field.end + delta
    }

    fun advance(backward: Boolean): Boolean {
        if (finished || !active(view)) return false
        val id = order[current]
        val field = ranges.getValue(id)
        val text = view.text
        val delta = text.length - snapshot.length
        if (snapshot !== text) {
            if (!text.regionMatches(0, snapshot, 0, field.start) ||
                !text.regionMatches(
                    field.end + delta,
                    snapshot,
                    field.end,
                    snapshot.length - field.end,
                )
            ) return false
            var after = false
            for (entry in ranges.entries) {
                val range = entry.value
                if (entry.key == id) {
                    entry.setValue(TextRange(range.start, range.end + delta))
                    after = true
                } else if (after) {
                    entry.setValue(TextRange(range.start + delta, range.end + delta))
                }
            }
            snapshot = text
        }
        current = if (backward) (current - 1).coerceAtLeast(0) else current + 1
        select()
        return true
    }

}
