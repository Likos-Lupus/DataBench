package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.language.api.DefaultLexicalHighlighter
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.api.TokenKind
import top.likoslupus.databench.language.api.TokenSpan
import top.likoslupus.databench.language.json.JsonLexer
import top.likoslupus.databench.language.mcfunction.McFunctionLexer
import top.likoslupus.databench.language.structure.StructureAnalyzer

class McFunctionLexerTest {

    private val lexer = McFunctionLexer()

    @Test
    fun nestedCommandsSelectorsCoordinatesAndSnbtHaveSeparateTokens() {
        val line =
            "execute as @e[type=minecraft:pig,distance=2..4] positioned ~1 ^ ^-0.5 run function #demo:foo {item:'a,b',ok:true,n:3L}"
        val tokens = lexer.tokenize(line, 0)
        assertWellFormed(tokens, 0, line.length)
        assertToken(line, tokens, "function", TokenKind.COMMAND)
        assertToken(line, tokens, "run", TokenKind.KEYWORD)
        assertToken(line, tokens, "type", TokenKind.PROPERTY_NAME)
        assertToken(line, tokens, "minecraft:pig", TokenKind.RESOURCE_LOCATION)
        assertToken(line, tokens, "..", TokenKind.OPERATOR)
        assertToken(line, tokens, "~", TokenKind.COORDINATE)
        assertToken(line, tokens, "-0.5", TokenKind.NUMBER)
        assertToken(line, tokens, "#demo:foo", TokenKind.TAG)
        assertToken(line, tokens, "item", TokenKind.PROPERTY_NAME)
        assertToken(line, tokens, "'a,b'", TokenKind.STRING)
        assertToken(line, tokens, "true", TokenKind.BOOLEAN)
        assertToken(line, tokens, "3L", TokenKind.NUMBER)
        assertEquals(1, lexer.tokenize("say run function foo", 0).count {
            it.kind == TokenKind.COMMAND
        })
    }

    @Test
    fun macroTokensInStringAndResourceFragmentsRespectLineMarkerAndUtf16Offsets() {
        val line = "  \$tellraw @s {text:'😀 $(name)',color:$(color)}"
        val tokens = lexer.tokenize(line, 25)
        assertWellFormed(tokens, 25, line.length)
        assertEquals(
            listOf("$(name)", "$(color)"),
            tokens.filter { it.kind == TokenKind.MACRO_PARAMETER }
                    .map { line.substring(it.range.start - 25, it.range.end - 25) },
        )
        assertFalse(lexer.tokenize("say $(name)", 0).any { it.kind == TokenKind.MACRO_PARAMETER })
        assertTrue(lexer.tokenize("\$say $(na", 0).any {
            it.kind == TokenKind.INVALID_OR_INCOMPLETE
        })
    }

    @Test
    fun emptyAndWhitespaceLinesProduceNoSpans() {
        assertTrue(lexer.tokenize("", 0).isEmpty())
        assertTrue(lexer.tokenize("   ", 0).isEmpty())
    }

    @Test
    fun commandRootAndArguments() {
        val line = "give @s minecraft:stone 3"
        val tokens = lexer.tokenize(line, 0)

        assertEquals(TokenKind.COMMAND, tokens.first().kind)
        assertEquals("give", line.substring(tokens.first().range.start, tokens.first().range.end))
        assertToken(line, tokens, "minecraft:stone", TokenKind.RESOURCE_LOCATION)
        assertToken(line, tokens, "@s", TokenKind.SELECTOR)
        assertToken(line, tokens, "3", TokenKind.NUMBER)
        assertWellFormed(tokens, 0, line.length)
    }

    @Test
    fun fullLineCommentsOnly() {
        val comment = lexer.tokenize("# hello", 0)
        assertEquals(1, comment.size)
        assertEquals(TokenKind.COMMENT, comment.single().kind)

        val indented = lexer.tokenize("  # hello", 0)
        assertEquals(TokenKind.DEFAULT, indented.first().kind)
        assertEquals(TokenKind.COMMENT, indented.last().kind)

        val inline = lexer.tokenize("say hi # not a comment", 0)
        assertFalse(inline.any { it.kind == TokenKind.COMMENT })
    }

    @Test
    fun stringsAndEscapesAreNonOverlapping() {
        val line = """say "a b\nc" ok"""
        val tokens = lexer.tokenize(line, 0)
        val stringText = tokens
                .filter { it.kind == TokenKind.STRING }
                .joinToString("") { line.substring(it.range.start, it.range.end) }
        val escapes = tokens.filter { it.kind == TokenKind.ESCAPE_SEQUENCE }

        assertTrue(stringText.contains("\"a b"))
        assertEquals(
            "\\n",
            line.substring(escapes.single().range.start, escapes.single().range.end)
        )
        assertWellFormed(tokens, 0, line.length)
    }

    @Test
    fun unterminatedStringTolerated() {
        val line = "say \"abc"
        val tokens = lexer.tokenize(line, 0)
        assertTrue(tokens.any { it.kind == TokenKind.STRING })
        assertWellFormed(tokens, 0, line.length)
    }

    @Test
    fun unicodeAndSurrogatePairsStayInStringSpans() {
        val line = "say \"中文😀\""
        val tokens = lexer.tokenize(line, 100)
        assertTrue(tokens.any { it.kind == TokenKind.STRING })
        assertWellFormed(tokens, 100, line.length)
    }

    @Test
    fun tabsAreDefaultGapsAndPunctuationIsVisible() {
        val line = "\t{\"a\": 1}"
        val tokens = lexer.tokenize(line, 0)
        assertTrue(tokens.any { it.kind == TokenKind.PUNCTUATION })
        assertWellFormed(tokens, 0, line.length)
    }

    @Test
    fun lineStartOffsetsAreAbsolute() {
        val line = "say hi"
        val tokens = lexer.tokenize(line, 50)
        assertEquals(50, tokens.first().range.start)
        assertEquals(53, tokens.first().range.end)
    }

    private fun assertToken(
        line: String,
        tokens: List<TokenSpan>,
        text: String,
        kind: TokenKind,
    ) {
        val index = line.indexOf(text)
        assertTrue(
            tokens.any {
                it.kind == kind &&
                        it.range.start == index &&
                        it.range.end == index + text.length
            },
            "missing $kind for $text",
        )
    }

}

class LanguageDetectionTest {

    @Test
    fun detectsKnownExtensions() {
        assertEquals(
            LanguageId.MCFUNCTION,
            DefaultLexicalHighlighter.languageFor("tick.mcfunction")
        )
        assertEquals(LanguageId.JSON, DefaultLexicalHighlighter.languageFor("data.json"))
        assertEquals(LanguageId.JSON, DefaultLexicalHighlighter.languageFor("pack.mcmeta"))
        assertEquals(LanguageId.PLAIN_TEXT, DefaultLexicalHighlighter.languageFor("readme.txt"))
        assertEquals(LanguageId.PLAIN_TEXT, DefaultLexicalHighlighter.languageFor("Makefile"))
    }

}

class JsonLexerTest {

    private val lexer = JsonLexer()

    @Test
    fun propertyNamesStringsNumbersLiteralsAndPunctuation() {
        val line = """{"name": "value", "n": -1.5e3, "ok": true, "none": null}"""
        val tokens = lexer.tokenize(line, 0)

        assertToken(line, tokens, "\"name\"", TokenKind.PROPERTY_NAME)
        assertToken(line, tokens, "\"value\"", TokenKind.STRING)
        assertToken(line, tokens, "-1.5e3", TokenKind.NUMBER)
        assertToken(line, tokens, "true", TokenKind.BOOLEAN)
        assertToken(line, tokens, "null", TokenKind.NULL_LITERAL)
        assertTrue(tokens.any { it.kind == TokenKind.PUNCTUATION })
        assertWellFormed(tokens, 0, line.length)
    }

    @Test
    fun escapesInsideStringsAndPropertyNames() {
        val line = """{"a\nb": "c\"d"}"""
        val tokens = lexer.tokenize(line, 0)
        assertEquals(2, tokens.count { it.kind == TokenKind.ESCAPE_SEQUENCE })
        assertTrue(tokens.count { it.kind == TokenKind.PROPERTY_NAME } >= 1)
        assertWellFormed(tokens, 0, line.length)
    }

    @Test
    fun incompleteStringTolerated() {
        val line = """{"a": "unterminated"""
        val tokens = lexer.tokenize(line, 0)
        assertTrue(tokens.any { it.kind == TokenKind.STRING })
        assertWellFormed(tokens, 0, line.length)
    }

    @Test
    fun commentsAreNotJsonComments() {
        val line = "// not a json comment"
        val tokens = lexer.tokenize(line, 0)
        assertFalse(tokens.any { it.kind == TokenKind.COMMENT })
    }

    @Test
    fun cjkAndEmojiInsideStrings() {
        val line = """{"键": "值😀"}"""
        val tokens = lexer.tokenize(line, 0)
        assertWellFormed(tokens, 0, line.length)
        assertTrue(tokens.any { it.kind == TokenKind.PROPERTY_NAME })
        assertTrue(tokens.any { it.kind == TokenKind.STRING })
    }

    @Test
    fun lineStartOffsetsAreAbsolute() {
        val tokens = lexer.tokenize("true", 20)
        assertEquals(20, tokens.single().range.start)
        assertEquals(24, tokens.single().range.end)
    }

    private fun assertToken(
        line: String,
        tokens: List<TokenSpan>,
        text: String,
        kind: TokenKind,
    ) {
        val index = line.indexOf(text)
        assertTrue(
            tokens.any {
                it.kind == kind &&
                        it.range.start == index &&
                        it.range.end == index + text.length
            },
            "missing $kind for $text",
        )
    }

}

class StructureAnalyzerTest {

    @Test
    fun bracketsInsideStringsAreIgnored() {
        val text = """say "{" """.trimIndent()
        val structure = StructureAnalyzer.analyze(text, LanguageId.MCFUNCTION)
        assertTrue(structure.bracketPairs.isEmpty())
        assertTrue(structure.foldRegions.isEmpty())
    }

    @Test
    fun nestedMultilineRegionsAreDetected() {
        val text = """
            {
              "a": [
                1,
                2
              ]
            }
        """.trimIndent()
        val structure = StructureAnalyzer.analyze(text, LanguageId.JSON)

        assertEquals(2, structure.foldRegions.size)
        assertEquals(0, structure.foldRegions.first().startLine)
        assertEquals(2, structure.bracketPairs.size)
    }

    @Test
    fun commentBracketsAreIgnoredInMcFunction() {
        val text = "# {\nsay hi"
        val structure = StructureAnalyzer.analyze(text, LanguageId.MCFUNCTION)
        assertTrue(structure.bracketPairs.isEmpty())
    }

    @Test
    fun protectedOffsetsCoverStringsAndComments() {
        val text = "say \"hello\"\n# comment"
        assertTrue(StructureAnalyzer.isProtectedOffset(text, 6, LanguageId.MCFUNCTION))
        assertFalse(StructureAnalyzer.isProtectedOffset(text, 2, LanguageId.MCFUNCTION))
        assertTrue(StructureAnalyzer.isProtectedOffset(text, 15, LanguageId.MCFUNCTION))
    }

}

internal fun assertWellFormed(tokens: List<TokenSpan>, lineStart: Int, lineLength: Int) {
    var previousEnd = lineStart
    tokens.forEach { token ->
        assertTrue(token.range.start >= lineStart, "token before line start: $token")
        assertTrue(token.range.end <= lineStart + lineLength, "token after line end: $token")
        assertTrue(token.range.start >= previousEnd, "overlapping or unsorted token: $token")
        previousEnd = token.range.end
    }
}
