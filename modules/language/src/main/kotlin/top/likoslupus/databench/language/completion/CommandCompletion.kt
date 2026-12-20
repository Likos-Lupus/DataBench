package top.likoslupus.databench.language.completion

import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.DefaultLexicalHighlighter
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.semantic.SymbolKind

data class CommandCursor(
    val start: Int,
    val prefix: String,
    val range: TextRange,
) {

    companion object {

        fun at(request: CompletionRequest): CommandCursor? {
            if (!request.validOffset) return null
            val language = DefaultLexicalHighlighter.languageFor(request.path.fileName.orEmpty())
            if (language != LanguageId.MCFUNCTION) return null
            val text = request.text
            val offset = request.offset
            var start = offset
            while (start > 0 && text[start - 1] !in "\r\n") {
                if (offset - start >= 32_768) return null
                start--
            }
            while (start < offset && text[start].isWhitespace()) start++
            if (text.getOrNull(start) == '#' || text.getOrNull(start) == '$') return null
            var left = offset
            while (left > start && !text[left - 1].isWhitespace()) left--
            var right = offset
            while (right < text.length &&
                (text[right].isLetterOrDigit() || text[right] in "#@_.:/-")
            ) right++
            return CommandCursor(start, text.substring(start, offset), TextRange(left, right))
        }

    }

}

internal object CommandCompletion : CompletionProvider {

    private val examples = mapOf(
        "function" to "function <name> [<arguments> | with <source>]",
        "execute" to "execute <subcommand> … run <command>",
        "return" to "return <value> | return run <command>",
        "schedule" to "schedule function <function> <time> [append|replace]",
        "scoreboard" to "scoreboard (objectives|players) <operation> …",
        "summon" to "summon <entity> [<position>] [<nbt>]",
        "give" to "give <targets> <item> [<count>]",
        "enchant" to "enchant <targets> <enchantment> [<level>]",
        "setblock" to "setblock <position> <block> [destroy|keep|replace]",
        "say" to "say <message>",
    )
    private val snippets =
        listOf("execute as @a at @s run ", "schedule function ", "scoreboard objectives add ")
    private val spaces = Regex("\\s+")

    override fun complete(request: CompletionRequest): Sequence<CompletionItem> {
        val cursor = CommandCursor.at(request) ?: return emptySequence()
        val words = context(request, cursor) ?: return emptySequence()
        if (words.isNotEmpty())
            return expected(words)?.complete(request, cursor.range) ?: emptySequence()
        val tree = request.runtime?.commandTree
        val roots = if (tree?.captured == true) tree.rootCommands else examples.keys
        return sequence {
            for (name in roots) {
                val usage = tree?.usage?.get(name) ?: examples[name] ?: name
                yield(
                    CompletionItem(
                        name,
                        name,
                        cursor.range,
                        CompletionKind.COMMAND,
                        "command",
                        usage,
                        70,
                        "commands",
                    )
                )
            }
            if (!request.smart) {
                for (snippet in snippets) {
                    val name = snippet.substringBefore(' ')
                    if (name !in roots) continue
                    yield(
                        CompletionItem(
                            snippet.trimEnd(),
                            snippet,
                            cursor.range,
                            CompletionKind.SNIPPET,
                            "live template",
                            examples.getValue(name),
                            25,
                            "templates",
                        )
                    )
                }
            }
        }
    }

    override fun documentation(request: CompletionRequest): String? {
        val cursor = CommandCursor.at(request) ?: return null
        val words = context(request, cursor) ?: return null
        val token = request.text.substring(cursor.range.start, cursor.range.end)
        val root = words.firstOrNull() ?: token
        val usage = request.runtime?.commandTree?.usage?.get(root) ?: examples[root]
        val target = expected(words)
        val resolved = target?.documentation(request, cursor.range, token)
        val argument = target?.kind?.name?.lowercase()?.replace('_', ' ') ?: target?.registry
        return listOfNotNull(resolved ?: argument, usage).joinToString(" · ").ifEmpty { null }
    }

    private fun context(request: CompletionRequest, cursor: CommandCursor): List<String>? {
        val preceding = request.text.substring(cursor.start, cursor.range.start).trimEnd()
        if (preceding.isEmpty()) return emptyList()
        val tree = request.runtime?.commandTree
        var words = preceding.split(spaces)
        while (words.isNotEmpty()) {
            val root = words.first()
            if (tree?.captured == true && root !in tree.rootCommands) return null
            if (root != "execute" && root != "return") break
            val run = words.indexOf("run")
            if (run < 0) break
            words = words.subList(run + 1, words.size)
        }
        return words
    }

    private fun expected(words: List<String>): ExpectedResource? {
        val root = words.firstOrNull() ?: return null
        val last = words.last()
        val count = words.size
        val previous = words.getOrNull(count - 2)
        val condition = root == "execute" && (previous == "if" || previous == "unless")
        return when {
            root == "function" && count == 1 ||
                    root == "schedule" && count == 2 && last == "function" ||
                    condition && last == "function" ->
                ExpectedResource(SymbolKind.FUNCTION, tags = true)

            condition && last == "predicate" ->
                ExpectedResource(SymbolKind.PREDICATE, "minecraft:predicate")

            root == "scoreboard" && isObjective(words) ||
                    root == "execute" && count >= 4 && words[count - 2] == "score" ->
                ExpectedResource(SymbolKind.SCOREBOARD_OBJECTIVE)

            root == "give" && count == 2 -> ExpectedResource(registry = "minecraft:item")
            root == "clear" && count == 2 ->
                ExpectedResource(registry = "minecraft:item", tags = true)

            root == "summon" && count == 1 -> ExpectedResource(registry = "minecraft:entity_type")
            root == "setblock" && count == 4 -> ExpectedResource(registry = "minecraft:block")
            root == "enchant" && count == 2 ->
                ExpectedResource(SymbolKind.ENCHANTMENT, "minecraft:enchantment")

            root == "recipe" && count == 3 -> ExpectedResource(SymbolKind.RECIPE)
            root == "advancement" && count == 4 && last != "everything" ->
                ExpectedResource(SymbolKind.ADVANCEMENT)

            root == "loot" && last == "loot" && count > 1 ->
                ExpectedResource(SymbolKind.LOOT_TABLE, "minecraft:loot_table")

            else -> null
        }
    }

    private fun isObjective(words: List<String>): Boolean {
        if (words.size < 3) return false
        val action = words[2]
        return when (words[1]) {
            "objectives" -> when (action) {
                "modify", "remove" -> words.size == 3
                "setdisplay" -> words.size == 4
                else -> false
            }

            "players" -> when (action) {
                "add", "enable", "get", "remove", "reset", "set" -> words.size == 4
                "operation" -> words.size == 4 || words.size == 7
                else -> false
            }

            else -> false
        }
    }

}
