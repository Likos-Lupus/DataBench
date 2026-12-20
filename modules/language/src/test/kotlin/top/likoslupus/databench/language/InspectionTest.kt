package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.diagnostics.DiagnosticSeverity
import top.likoslupus.databench.language.diagnostics.InspectionSettings
import top.likoslupus.databench.language.diagnostics.Inspections
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.index.IndexStatus
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.runtime.CommandTreeSnapshot
import top.likoslupus.databench.language.runtime.EnabledPackSnapshot
import top.likoslupus.databench.language.runtime.RegistrySnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot

class InspectionTest {

    private val analyzer = DocumentAnalyzer()
    private val profile = MinecraftVersionProfile.current

    private fun entry(
        file: String,
        text: String,
        commands: Map<Int, CommandLineAnalysis> = emptyMap(),
    ): FileIndexEntry {
        val path = requireNotNull(WorkspacePath.parseFull("pack/$file"))
        val stamp = AnalysisStamp.of(text, path, null, 3, 1, 7, profile)
        return requireNotNull(
            analyzer.analyze(ParseRequest(stamp, analyzer.classify(path), text), commands).fileEntry
        )
    }

    private fun index(vararg files: FileIndexEntry, status: IndexStatus = IndexStatus.READY) =
        IndexSnapshot.of(1, 1, files.associateBy { it.path }, status)

    @Test
    fun reportsBrigadierErrorsAtTheTokenUsingAbsoluteUtf16Ranges() {
        val text = "# 🧭\r\n  execute bad input"
        val entry = entry(
            "data/demo/function/start.mcfunction",
            text,
            mapOf(1 to CommandLineAnalysis.Invalid(emptyList(), 7, "Unexpected argument")),
        )
        val error = Inspections.inspect(index(entry)).single()
        assertEquals("command.invalid", error.code)
        assertEquals(TextRange(text.indexOf("bad"), text.indexOf("bad") + 3), error.range)
        assertEquals("Brigadier", error.source)
        assertEquals(3L, error.documentVersion)
    }

    @Test
    fun tagsSkipOptionalReferencesAndIncompleteIndexes() {
        val tag = entry(
            "data/demo/tags/function/tick.json",
            """{"values":["demo:missing","#demo:other",{"id":"demo:optional","required":false}]}"""
        )
        val issues = Inspections.inspect(index(tag))
        assertEquals(
            listOf("reference.unresolved-function", "reference.unresolved-tag"),
            issues.map { it.code }
        )
        assertEquals(tag.references.take(2).map { it.range }, issues.map { it.range })
        assertTrue(Inspections.inspect(index(tag, status = IndexStatus.INDEXING)).isEmpty())
        val settings = InspectionSettings(
            suppressed = mapOf(tag.path to setOf("reference.unresolved-tag")),
            severity = mapOf("reference.unresolved-function" to DiagnosticSeverity.ERROR),
        )
        assertEquals(
            DiagnosticSeverity.ERROR,
            Inspections.inspect(index(tag), settings = settings).single().severity
        )
    }

    @Test
    fun jsonAndSchemaDiagnosticsKeepInsertionPointsAndRelatedLocations() {
        val invalid = entry("data/demo/recipe/bad.json", """{"type":""")
        val duplicate =
            entry("data/demo/recipe/duplicate.json", """{"type":"demo:a","type":false}""")
        val missing = entry("data/demo/recipe/missing.json", "{}")
        val issues = Inspections.inspect(index(invalid, duplicate, missing))
        assertTrue(issues.any { it.path == invalid.path && it.code.startsWith("json.") })
        assertEquals(1, issues.single { it.code == "schema.duplicate-property" }.related.size)
        assertTrue(issues.any { it.path == duplicate.path && it.code == "schema.expected-string" })
        val field = issues.single {
            it.path == missing.path && it.code == "schema.missing-required"
        }
        assertEquals(TextRange.caret(1), field.range)
        assertEquals("/type", field.details["pointer"])
    }

    @Test
    fun packChecksPreserveMinorVersionsAndComponentDescriptions() {
        val format = profile.dataPackFormat
        val major = format.major
        fun codes(content: String) =
            Inspections.inspect(index(entry("pack.mcmeta", content))).map { it.code }

        val valid =
            """{"pack":{"description":["a","b"],"min_format":$major,"max_format":$major},"filter":{}}"""
        assertTrue(codes(valid).isEmpty())

        val nextMinor = "[$major,${format.minor + 1}]"
        assertEquals(
            listOf("pack.incompatible"),
            codes("""{"pack":{"description":"a","min_format":$nextMinor,"max_format":${major + 1}}}""")
        )
        assertEquals(
            listOf("pack.invalid-format"),
            codes("""{"pack":{"description":"a","min_format":${major + 1},"max_format":$major}}""")
        )
        assertEquals(
            listOf("pack.missing-format"),
            codes("""{"pack":{"description":"a","min_format":$major}}""")
        )
    }

    @Test
    fun registryChecksRequireTheMatchingRuntimeSnapshot() {
        val type = "minecraft:recipe_serializer"
        val recipe = entry("data/demo/recipe/craft.json", """{"type":"mod:unknown"}""")
        fun runtime(generation: Long) =
            RuntimeLanguageSnapshot.of(
                generation,
                profile.minecraftVersion,
                profile.dataPackFormat,
                mapOf(type to RegistrySnapshot.of(type, listOf("mod:craft"))),
                EnabledPackSnapshot.UNKNOWN,
                CommandTreeSnapshot.UNKNOWN,
                0L,
            )
        assertTrue(Inspections.inspect(index(recipe), runtime(8)).isEmpty())
        assertEquals(
            "reference.unresolved-resource",
            Inspections.inspect(index(recipe), runtime(7)).single().code
        )
    }

    @Test
    fun unusedWarningRequiresCompleteStaticAnalysisAndDisappearsWithTagUsage() {
        val file = "data/demo/function/init.mcfunction"
        val function =
            entry(file, "say hello", mapOf(0 to CommandLineAnalysis.Parsed(emptyList(), 9)))
        assertEquals("function.unused", Inspections.inspect(index(function)).single().code)
        assertTrue(Inspections.inspect(index(entry(file, "say hello"))).isEmpty())
        val tag = entry("data/minecraft/tags/function/load.json", """{"values":["demo:init"]}""")
        assertTrue(Inspections.inspect(index(function, tag)).isEmpty())
    }

}
