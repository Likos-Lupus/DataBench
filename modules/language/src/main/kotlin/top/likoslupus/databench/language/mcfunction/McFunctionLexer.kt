package top.likoslupus.databench.language.mcfunction

import top.likoslupus.databench.language.api.*

class McFunctionLexer : LineLexer {

    override val languageId: LanguageId = LanguageId.MCFUNCTION

    override fun tokenize(line: String, lineStartOffset: Int): List<TokenSpan> {
        val first = line.indexOfFirst { !it.isWhitespace() }
        if (first < 0) return emptyList()
        if (line[first] == '#') return buildList {
            if (first > 0) add(span(lineStartOffset, 0, first, TokenKind.DEFAULT))
            add(span(lineStartOffset, first, line.length, TokenKind.COMMENT))
        }
        val tokens = ArrayList<TokenSpan>()
        val macro = line[first] == '$'
        val containers = ArrayDeque<Char>()
        var index = first
        var root: String? = null
        var key = false

        fun emit(end: Int, kind: TokenKind) {
            if (end > index) tokens += span(lineStartOffset, index, end, kind)
            index = end
        }

        fun placeholder() {
            var end = index + 2
            while (end < line.length && (line[end].isLetterOrDigit() || line[end] == '_')) end++
            if (end > index + 2 && line.getOrNull(end) == ')')
                emit(end + 1, TokenKind.MACRO_PARAMETER)
            else emit(end, TokenKind.INVALID_OR_INCOMPLETE)
        }

        fun quoted(quote: Char) {
            var cursor = index + 1
            while (cursor < line.length) {
                when {
                    line[cursor] == quote -> {
                        emit(cursor + 1, TokenKind.STRING)
                        return
                    }

                    macro && line.startsWith("$(", cursor) -> {
                        emit(cursor, TokenKind.STRING)
                        placeholder()
                        cursor = index
                    }

                    line[cursor] == '\\' -> {
                        emit(cursor, TokenKind.STRING)
                        cursor = line.codePointEndAt(cursor + 1)
                        emit(cursor, TokenKind.ESCAPE_SEQUENCE)
                    }

                    else -> cursor = line.codePointEndAt(cursor)
                }
            }
            emit(line.length, TokenKind.STRING)
        }

        if (macro) emit(index + 1, TokenKind.KEYWORD)
        if (line.getOrNull(index) == '/') emit(index + 1, TokenKind.PUNCTUATION)
        while (index < line.length) {
            val ch = line[index]
            if (ch.isWhitespace()) {
                index++
                continue
            }
            val property = key && containers.lastOrNull() == '{'
            key = false
            when {
                macro && line.startsWith("$(", index) -> {
                    if (root == null) root = ""
                    placeholder()
                }

                ch == '"' || ch == '\'' -> quoted(ch)
                ch == '@' -> {
                    var end = index + 1
                    while (end < line.length && line[end].isLetterOrDigit()) end++
                    emit(end, TokenKind.SELECTOR)
                }

                ch in "{}[](),:;" -> {
                    when (ch) {
                        '{', '[' -> containers.addLast(ch)
                        '}', ']' -> containers.removeLastOrNull()
                    }
                    key = ch == ',' || ch == '{'
                    emit(index + 1, TokenKind.PUNCTUATION)
                }

                ch == '~' || ch == '^' -> emit(index + 1, TokenKind.COORDINATE)
                ch in "+-*/%<>!" && line.getOrNull(index + 1) == '=' || line.startsWith(
                    "><",
                    index
                ) ->
                    emit(index + 2, TokenKind.OPERATOR)

                ch in "=<>!" -> emit(index + 1, TokenKind.OPERATOR)
                line.startsWith("..", index) -> emit(index + 2, TokenKind.OPERATOR)
                else -> {
                    var end = index + 1
                    while (end < line.length) {
                        val next = line[end]
                        if (next.isWhitespace() ||
                            next in "{}[](),;~^=<>!\"" ||
                            property && next == ':' ||
                            macro && line.startsWith("$(", end) ||
                            line.startsWith("..", end) && (ch.isDigit() || ch == '-')
                        ) break
                        end++
                    }
                    val word = line.substring(index, end)
                    val kind = when {
                        root == null && containers.isEmpty() -> {
                            root = word.removePrefix("minecraft:")
                            TokenKind.COMMAND
                        }

                        property && line.getOrNull(end) == ':' ||
                                containers.isNotEmpty() && line.getOrNull(end) == '=' ->
                            TokenKind.PROPERTY_NAME

                        word == "true" || word == "false" -> TokenKind.BOOLEAN
                        NUMBER.matches(word) -> TokenKind.NUMBER
                        word.startsWith('#') &&
                                TAG.matches(word) &&
                                (':' in word || root in TAG_COMMANDS) ->
                            TokenKind.TAG

                        RESOURCE_LOCATION.matches(word) -> TokenKind.RESOURCE_LOCATION
                        containers.isEmpty() &&
                                word == "run" &&
                                (root == "execute" || root == "return") -> {
                            root = null
                            TokenKind.KEYWORD
                        }

                        containers.isEmpty() && word in KEYWORDS[root].orEmpty() ->
                            TokenKind.KEYWORD

                        else -> TokenKind.DEFAULT
                    }
                    emit(end, kind)
                }
            }
        }
        return tokens
    }

    private companion object {

        val NUMBER =
            Regex("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)(?:[eE][+-]?[0-9]+)?[bBsSlLfFdD]?")
        val RESOURCE_LOCATION = Regex("[a-z0-9_.-]+:[a-z0-9_./-]+")
        val TAG = Regex("#(?:[a-z0-9_.-]+:)?[a-z0-9_./-]+")
        val TAG_COMMANDS = setOf("function", "schedule", "execute", "clear", "locate", "fill")
        val KEYWORDS = mapOf(
            "execute" to setOf(
                "align",
                "anchored",
                "as",
                "at",
                "facing",
                "if",
                "in",
                "on",
                "positioned",
                "rotated",
                "store",
                "summon",
                "unless",
                "entity",
                "block",
                "blocks",
                "biome",
                "data",
                "dimension",
                "function",
                "items",
                "loaded",
                "predicate",
                "score",
                "matches",
                "result",
                "success",
                "storage",
                "eyes",
                "feet",
            ),
            "scoreboard" to setOf(
                "objectives",
                "players",
                "add",
                "remove",
                "modify",
                "setdisplay",
                "get",
                "list",
                "operation",
                "set",
                "enable",
                "reset",
                "display",
                "numberformat",
                "displayname",
            ),
            "data" to setOf(
                "get",
                "modify",
                "merge",
                "remove",
                "append",
                "insert",
                "prepend",
                "set",
                "from",
                "string",
                "value",
                "block",
                "entity",
                "storage",
            ),
            "function" to setOf("with", "entity", "storage", "block"),
            "schedule" to setOf("function", "append", "replace", "clear"),
            "return" to setOf("fail"),
            "effect" to setOf("give", "clear"),
            "tag" to setOf("add", "list", "remove"),
            "bossbar" to setOf("add", "get", "list", "remove", "set"),
            "advancement" to setOf(
                "grant",
                "revoke",
                "everything",
                "only",
                "from",
                "through",
                "until",
            ),
            "loot" to setOf("give", "insert", "replace", "spawn", "loot", "fish", "kill", "mine"),
            "item" to setOf("modify", "replace", "entity", "block", "with", "from"),
            "setblock" to setOf("destroy", "keep", "replace", "strict"),
            "fill" to setOf("destroy", "hollow", "keep", "outline", "replace", "strict"),
        )

    }

}
