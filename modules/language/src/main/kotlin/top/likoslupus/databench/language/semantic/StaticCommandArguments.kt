package top.likoslupus.databench.language.semantic

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.TokenKind
import top.likoslupus.databench.language.mcfunction.CommandArgumentAnalysis
import top.likoslupus.databench.language.mcfunction.CommandArgumentKind
import top.likoslupus.databench.language.mcfunction.CommandArgumentRole
import top.likoslupus.databench.language.mcfunction.McFunctionLexer

internal object StaticCommandArguments {

    private val lexer = McFunctionLexer()
    private val roots = setOf("function", "schedule", "execute", "return", "scoreboard")
    private val playerActions = setOf("get", "set", "add", "remove", "enable", "reset", "operation")
    private val objective = Regex("[a-zA-Z0-9_.+-]+")

    fun extract(text: String): List<CommandArgumentAnalysis> {
        if (text.length > 32_768 || text.endsWith('\\') || "$(" in text) return emptyList()
        val first = text.indexOfFirst { it.isWhitespace() }
        if (first < 0 || text.substring(0, first).removePrefix("minecraft:") !in roots)
            return emptyList()
        val words = words(text)
        val result = mutableListOf<CommandArgumentAnalysis>()
        fun word(i: Int) =
            words.getOrNull(i)?.let { text.substring(it.start, it.end) }

        fun argument(
            i: Int,
            kind: CommandArgumentKind,
            role: CommandArgumentRole = CommandArgumentRole.REFERENCE,
        ) {
            val value = word(i) ?: return
            val tags = kind == CommandArgumentKind.FUNCTION_OR_TAG
            if (kind == CommandArgumentKind.OBJECTIVE) {
                if (!objective.matches(value)) return
            } else if (ResourceId.parse(if (tags) value.removePrefix("#") else value) == null)
                return
            result += CommandArgumentAnalysis(
                kind.name,
                kind,
                role,
                words[i],
                value,
                acceptsTag = tags,
            )
        }

        var i = 0
        while (i < words.size) {
            when (word(i)?.removePrefix("minecraft:")) {
                "return" -> if (word(i + 1) == "run") i += 2 else break
                "execute" -> {
                    i++
                    while (i < words.size && word(i) != "run") {
                        when (word(i)) {
                            "as", "at", "in", "align", "anchored", "on", "summon" -> i += 2
                            "if", "unless" -> {
                                when (word(i + 1)) {
                                    "function" ->
                                        argument(i + 2, CommandArgumentKind.FUNCTION_OR_TAG)

                                    "predicate" -> argument(i + 2, CommandArgumentKind.PREDICATE)
                                    "entity", "dimension" -> Unit
                                    else -> return result
                                }
                                i += 3
                            }

                            else -> return result
                        }
                    }
                    i++
                }

                "function" -> {
                    argument(i + 1, CommandArgumentKind.FUNCTION_OR_TAG)
                    break
                }

                "schedule" -> {
                    if (word(i + 1) == "function")
                        argument(i + 2, CommandArgumentKind.FUNCTION_OR_TAG)
                    break
                }

                "scoreboard" -> {
                    val action = word(i + 2)
                    when (word(i + 1)) {
                        "objectives" -> when (action) {
                            "add" ->
                                argument(
                                    i + 3,
                                    CommandArgumentKind.OBJECTIVE,
                                    CommandArgumentRole.DECLARATION,
                                )

                            "remove", "modify" -> argument(i + 3, CommandArgumentKind.OBJECTIVE)
                            "setdisplay" -> argument(i + 4, CommandArgumentKind.OBJECTIVE)
                        }

                        "players" -> if (action in playerActions) {
                            argument(i + 4, CommandArgumentKind.OBJECTIVE)
                            if (action == "operation")
                                argument(i + 7, CommandArgumentKind.OBJECTIVE)
                        }
                    }
                    break
                }

                else -> break
            }
        }
        return result
    }

    private fun words(text: String): List<TextRange> {
        val words = mutableListOf<TextRange>()
        var start = 0
        var end = 0
        var depth = 0
        for ((range, kind) in lexer.tokenize(text, 0)) {
            if (depth == 0 && range.start > end) {
                words += TextRange(start, end)
                start = range.start
            }
            if (kind == TokenKind.PUNCTUATION) when (text[range.start]) {
                '[', '{' -> depth++
                ']', '}' -> if (--depth < 0) return emptyList()
            }
            end = range.end
        }
        if (depth != 0) return emptyList()
        words += TextRange(start, end)
        return words
    }

}
