package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.structure.StructureAnalyzer
import kotlin.random.Random

class IncrementalStructureTest {

    @Test
    fun repairsCrossLinePairsAfterQuotesNewlinesAndSkippedVersions() {
        val rng = Random(884)
        for (language in listOf(LanguageId.JSON, LanguageId.MCFUNCTION)) {
            val doc = EditorDocument("{\r\n\"a\": [\n1,\r2]\n}\n# ignored []\r\n")
            val cache = StructureAnalyzer.Cache(doc)
            repeat(400) { step ->
                val start = rng.nextInt(doc.length + 1)
                val end = minOf(doc.length, start + rng.nextInt(4))
                val token =
                    listOf("\r", "\n", "\r\n", "]", "{", "\"", "#", "[]", "a", "}", "").random(rng)
                doc.replace(TextRange(start, end), token)
                if (step % 13 == 0) doc.insert(0, "[\n")
                assertEquals(
                    StructureAnalyzer.analyze(doc.snapshot().text, language),
                    cache.analyze(language),
                    "$language step $step",
                )
            }
            doc.reset("say {}")
            assertEquals(1, cache.analyze(LanguageId.MCFUNCTION).bracketPairs.size)
        }
    }

}
