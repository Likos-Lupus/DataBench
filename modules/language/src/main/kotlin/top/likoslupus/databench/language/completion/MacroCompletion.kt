package top.likoslupus.databench.language.completion

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.DefaultLexicalHighlighter
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.api.TokenKind
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.mcfunction.McFunctionLexer
import top.likoslupus.databench.language.mcfunction.isMacroParameterName
import top.likoslupus.databench.language.semantic.ResourceId
import top.likoslupus.databench.language.semantic.SymbolId

internal fun CompletionRequest.macroTarget(id: SymbolId): FileIndexEntry? {
    val candidates = index.declarations(id)
    val target = candidates.singleOrNull() ?: run {
        val order = runtime?.enabledPacks?.workspacePackOrder ?: return null
        candidates.filter { it.packId in order }.maxByOrNull { order.indexOf(it.packId) }
            ?: return null
    }
    return index.files[target.path]?.takeIf { it.macroParameters.isNotEmpty() }
}

internal object MacroCompletion : CompletionProvider {

    private val lexer = McFunctionLexer()

    override fun complete(request: CompletionRequest): Sequence<CompletionItem> {
        val start = startOfCommand(request) ?: return emptySequence()
        val text = request.text
        if (text[start] == '$') {
            val range = placeholder(request, start) ?: return emptySequence()
            val closed = text.getOrNull(range.end) == ')'
            return localParameters(request, range).map { name ->
                CompletionItem(
                    name,
                    if (closed) name else "$name)",
                    range,
                    CompletionKind.ARGUMENT,
                    "macro",
                    "$($name) · " + request.path.fileName,
                    110,
                    "macro",
                )
            }
        }
        val prefix = text.substring(start, request.offset)
        if ("function" !in prefix || '{' !in prefix) return emptySequence()
        val tokens = lexer.tokenize(prefix, start)
        val command = tokens.lastOrNull { it.kind == TokenKind.COMMAND } ?: return emptySequence()
        if (text.substring(command.range.start, command.range.end) != "function")
            return emptySequence()
        val brace = prefix.indexOf('{', command.range.end - start) + start
        if (brace !in command.range.end until request.offset) return emptySequence()
        val id = ResourceId.parse(text.substring(command.range.end, brace).trim())
            ?: return emptySequence()
        val target = request.macroTarget(SymbolId.function(id)) ?: return emptySequence()
        return keys(request, brace, target)
    }

    override fun documentation(request: CompletionRequest): String? {
        val start = startOfCommand(request) ?: return null
        if (request.text[start] != '$') return null
        val range = placeholder(request, start) ?: return null
        val name = request.text.substring(range.start, range.end)
        if (!isMacroParameterName(name)) return null
        return "$($name) · " + request.path.fileName
    }

    private fun startOfCommand(request: CompletionRequest): Int? {
        val language = DefaultLexicalHighlighter.languageFor(request.path.fileName.orEmpty())
        if (language != LanguageId.MCFUNCTION) return null
        var start = request.offset
        while (start > 0 && request.text[start - 1] !in "\r\n") {
            if (request.offset - start >= LIMIT) return null
            start--
        }
        while (start < request.offset && request.text[start].isWhitespace()) start++
        return start.takeIf { it < request.offset && request.text[it] != '#' }
    }

    private fun placeholder(request: CompletionRequest, start: Int): TextRange? {
        val text = request.text
        var left = request.offset
        while (left > start && (text[left - 1].isLetterOrDigit() || text[left - 1] == '_')) left--
        if (left < start + 3 || !text.startsWith("$(", left - 2)) return null
        var right = request.offset
        while (right < text.length && (text[right].isLetterOrDigit() || text[right] == '_')) right++
        return TextRange(left, right)
    }

    private fun localParameters(request: CompletionRequest, current: TextRange): Sequence<String> =
        sequence {
            val text = request.text
            var cursor = 0
            while (cursor < text.length) {
                request.cancellation.throwIfCancelled()
                while (cursor < text.length && text[cursor].isWhitespace()) cursor++
                if (cursor >= text.length) break
                val macro = text[cursor++] == '$'
                while (cursor < text.length && text[cursor] !in "\r\n") {
                    if (cursor % 4096 == 0) request.cancellation.throwIfCancelled()
                    if (!macro || !text.startsWith("$(", cursor)) {
                        cursor++
                        continue
                    }
                    cursor += 2
                    val nameStart = cursor
                    while (cursor < text.length && text[cursor] !in ")\r\n") cursor++
                    if (text.getOrNull(cursor) != ')' || nameStart == current.start) continue
                    val name = text.substring(nameStart, cursor)
                    if (isMacroParameterName(name)) yield(name)
                }
            }
        }.distinct()

    private fun keys(
        request: CompletionRequest,
        brace: Int,
        target: FileIndexEntry,
    ): Sequence<CompletionItem> {
        val text = request.text
        var end = request.offset
        while (end < text.length && text[end] !in "\r\n" && end - brace < LIMIT) end++
        if (end - brace >= LIMIT) return emptySequence()
        val tokens = lexer.tokenize(text.substring(brace, end), brace)
        val used = mutableSetOf<String>()
        var depth = 0
        var keyStart = -1
        var current: TextRange? = null
        var hasColon = false
        fun readKey(stop: Int, colon: Boolean) {
            if (keyStart < 0) return
            var start = keyStart
            while (start < stop && text[start].isWhitespace()) start++
            var last = stop
            while (last > start && text[last - 1].isWhitespace()) last--
            val key = text.substring(start, last)
            if (request.offset in keyStart..stop && (key.isEmpty() || isMacroParameterName(key))) {
                current = TextRange(minOf(start, request.offset), maxOf(last, request.offset))
                hasColon = colon
            } else if (colon) used += key.trim('"', '\'')
            keyStart = -1
        }
        for (token in tokens) {
            if (token.kind != TokenKind.PUNCTUATION) continue
            val offset = token.range.start
            when (text[offset]) {
                '[', '{' -> if (++depth == 1) keyStart = offset + 1
                ']', '}' -> {
                    if (depth == 1) readKey(offset, false)
                    if (--depth == 0) break
                }

                ':' -> if (depth == 1) readKey(offset, true)
                ',' -> if (depth == 1) {
                    readKey(offset, false)
                    keyStart = offset + 1
                }
            }
        }
        if (depth == 1) readKey(end, false)
        val range = current ?: return emptySequence()
        return target.macroParameterNames.asSequence().filterNot { it in used }.map { name ->
            val key = if (name.all { it.code < 128 }) name else "\"$name\""
            CompletionItem(
                name,
                if (hasColon) key else "$key: ",
                range,
                CompletionKind.PROPERTY,
                "macro",
                "$($name) · " + target.path,
                110,
                "macro",
            )
        }
    }

    private const val LIMIT = 32_768

}
