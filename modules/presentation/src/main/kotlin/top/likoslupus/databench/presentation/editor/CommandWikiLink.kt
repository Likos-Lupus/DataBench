package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.TokenKind
import top.likoslupus.databench.language.api.TokenSpan
import top.likoslupus.databench.language.mcfunction.McFunctionLexer
import java.net.URI

@ConsistentCopyVisibility
data class CommandWikiLink private constructor(
    val name: String,
    override val range: TextRange,
) : EditorTarget {

    fun uri(language: String): URI {
        val page = aliases[name] ?: name
        return if (language.startsWith("zh_")) URI.create("https://zh.minecraft.wiki/w/命令/$page")
        else URI.create("https://minecraft.wiki/w/Commands/$page")
    }

    companion object {

        private val aliases = mapOf(
            "tp" to "teleport",
            "xp" to "experience",
            "tell" to "msg",
            "w" to "msg",
            "tm" to "teammsg",
        )
        private val commands = setOf(
            "advancement",
            "attribute",
            "ban",
            "ban-ip",
            "banlist",
            "bossbar",
            "clear",
            "clone",
            "damage",
            "data",
            "datapack",
            "debug",
            "defaultgamemode",
            "deop",
            "dialog",
            "difficulty",
            "effect",
            "enchant",
            "execute",
            "experience",
            "fetchprofile",
            "fill",
            "fillbiome",
            "forceload",
            "function",
            "gamemode",
            "gamerule",
            "give",
            "help",
            "item",
            "jfr",
            "kick",
            "kill",
            "list",
            "locate",
            "loot",
            "me",
            "msg",
            "op",
            "pardon",
            "pardon-ip",
            "particle",
            "perf",
            "place",
            "playsound",
            "publish",
            "random",
            "recipe",
            "reload",
            "return",
            "ride",
            "rotate",
            "save-all",
            "save-off",
            "save-on",
            "say",
            "schedule",
            "scoreboard",
            "seed",
            "setblock",
            "setidletimeout",
            "setworldspawn",
            "spawnpoint",
            "spectate",
            "spreadplayers",
            "stop",
            "stopsound",
            "stopwatch",
            "summon",
            "swing",
            "tag",
            "team",
            "teammsg",
            "teleport",
            "tellraw",
            "tick",
            "time",
            "title",
            "transfer",
            "trigger",
            "version",
            "waypoint",
            "weather",
            "whitelist",
            "worldborder",
        )

        fun inCommand(text: String): List<CommandWikiLink> =
            McFunctionLexer().tokenize(text, 0).mapNotNull { from(text, it) }

        internal fun continuedLine(
            text: String,
            index: LineIndex,
            line: Int,
        ): List<CommandWikiLink>? {
            fun continuationBefore(number: Int): Boolean {
                if (number == 0) return false
                var end = index.lineContentEnd(number - 1)
                val start = index.lineStart(number - 1)
                while (end > start && text[end - 1].isWhitespace()) end--
                return end > start && text[end - 1] == '\\'
            }

            var first = line
            while (continuationBefore(first)) first--
            if (first == line) return null
            val current = index.lineText(text, line).trimStart()
            val joined = buildString {
                for (part in first until line) append(index.lineText(text, part).trim().dropLast(1))
                append(current)
            }
            val offset = index.lineContentEnd(line) - joined.length
            return inCommand(joined).filter { it.range.start >= joined.length - current.length }
                    .map {
                        it.copy(range = TextRange(offset + it.range.start, offset + it.range.end))
                    }
        }

        internal fun from(text: String, token: TokenSpan): CommandWikiLink? {
            if (token.kind != TokenKind.COMMAND) return null
            val range = token.range
            if (text.getOrNull(range.end)?.isWhitespace() == false) return null
            val name = text.substring(range.start, range.end).removePrefix("minecraft:")
            if (name !in commands && name !in aliases) return null
            return CommandWikiLink(name, range)
        }

    }

}
