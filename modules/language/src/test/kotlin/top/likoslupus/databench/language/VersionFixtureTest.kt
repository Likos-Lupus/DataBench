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
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.mcfunction.CommandArgumentAnalysis
import top.likoslupus.databench.language.mcfunction.CommandArgumentKind
import top.likoslupus.databench.language.mcfunction.CommandArgumentRole
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.schema.SchemaRegistry
import top.likoslupus.databench.language.semantic.SymbolKind

class VersionFixtureTest {

    private val version = System.getProperty("databench.expectedVersion", "26.1.2")
    private val profile = MinecraftVersionProfile.current
    private val classifier = DataPackFileClassifier()

    private fun request(file: String, path: String): ParseRequest {
        val content =
            requireNotNull(javaClass.getResource("/minecraft/$version/$file")).readText().trimEnd()
        val workspacePath = requireNotNull(WorkspacePath.parseFull("demo/$path"))
        val stamp = AnalysisStamp.of(content, workspacePath, null, 0, 1, 0, profile)
        return ParseRequest(stamp, classifier.classify(workspacePath), content)
    }

    @Test
    fun metadataExamplesMatchTargetFormat() {
        val request = request("pack.mcmeta", "pack.mcmeta")
        val definition = requireNotNull(SchemaRegistry.current().definitionFor(request.descriptor))
        assertEquals(version, classifier.profile.minecraftVersion)
        assertEquals(version, definition.provenance.version)
        assertEquals(request.text, definition.schema.documentation?.examples?.single())
        assertTrue(DocumentAnalyzer().analyze(request).schemaViolations.isEmpty())
    }

    @Test
    fun functionArgumentsFollowTargetCommandShape() {
        val request = request("main.mcfunction", "data/demo/function/main.mcfunction")
        val target = "demo:tick"
        val range = TextRange(request.text.indexOf(target), request.text.length)
        val argument = CommandArgumentAnalysis(
            name = "name",
            kind = CommandArgumentKind.FUNCTION_OR_TAG,
            role = CommandArgumentRole.REFERENCE,
            relativeRange = range,
            text = target,
            acceptsTag = true,
        )
        val command = CommandLineAnalysis.Parsed(listOf(argument), cursor = range.end)
        val analysis = DocumentAnalyzer().analyze(request, mapOf(0 to command))
        val reference = analysis.references.single()
        assertEquals(SymbolKind.FUNCTION, reference.expectedKinds.single())
        assertEquals(range, reference.range)
    }

}
