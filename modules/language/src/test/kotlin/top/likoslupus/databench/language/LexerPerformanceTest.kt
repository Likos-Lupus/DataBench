package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.json.JsonLexer
import top.likoslupus.databench.language.mcfunction.McFunctionLexer
import top.likoslupus.databench.language.structure.StructureAnalyzer

class LexerPerformanceTest {

    @Test
    fun tokenizesTenThousandFunctionLines() {
        val lexer = McFunctionLexer()
        var tokenCount = 0
        repeat(10_000) { index ->
            tokenCount += lexer.tokenize(
                """execute as @a[tag=line$index] at @s run say "line $index" # not comment""",
                0,
            ).size
        }
        assertTrue(tokenCount > 50_000)
    }

    @Test
    fun tokenizesLargeJsonObject() {
        val lexer = JsonLexer()
        var tokenCount = 0
        repeat(5_000) { index ->
            tokenCount += lexer.tokenize(
                """{"key$index": [1, 2, 3], "ok": true, "name": "value$index"}""",
                0,
            ).size
        }
        assertTrue(tokenCount > 50_000)
    }

    @Test
    fun analyzesLargeJsonStructure() {
        val text = buildString {
            appendLine("{")
            repeat(5_000) { index ->
                appendLine("""  "key$index": [${index}, ${index + 1}],""")
            }
            appendLine("""  "end": true""")
            appendLine("}")
        }

        val structure = StructureAnalyzer.analyze(text, LanguageId.JSON)
        assertEquals(1, structure.foldRegions.size)
        assertEquals(5_001, structure.bracketPairs.size)
    }

}
