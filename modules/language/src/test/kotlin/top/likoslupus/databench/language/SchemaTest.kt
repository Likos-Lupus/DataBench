package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceFileDescriptor
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.schema.ResourceSchemaKey
import top.likoslupus.databench.language.schema.SchemaId
import top.likoslupus.databench.language.schema.SchemaRegistry
import top.likoslupus.databench.language.schema.SchemaValidator
import java.util.concurrent.CancellationException

class SchemaRegistryTest {

    private val registry = SchemaRegistry.current()

    @Test
    fun onlyExplicitlySupportedResourceTypesHaveSchemas() {
        val keys = registry.supportedKeys()
        assertTrue(keys.contains(ResourceSchemaKey(ResourceKind.PACK_METADATA, false)))
        assertTrue(keys.contains(ResourceSchemaKey(ResourceKind.FUNCTION, true)))
        assertTrue(keys.contains(ResourceSchemaKey(ResourceKind.ADVANCEMENT, false)))
        assertTrue(keys.contains(ResourceSchemaKey(ResourceKind.RECIPE, false)))
        assertTrue(keys.contains(ResourceSchemaKey(ResourceKind.LOOT_TABLE, false)))
        assertTrue(keys.contains(ResourceSchemaKey(ResourceKind.PREDICATE, false)))
        assertTrue(keys.contains(ResourceSchemaKey(ResourceKind.ITEM_MODIFIER, false)))
        assertFalse(keys.contains(ResourceSchemaKey(ResourceKind.ENCHANTMENT, false)))
        assertFalse(keys.contains(ResourceSchemaKey(ResourceKind.UNKNOWN, false)))
    }

    @Test
    fun unknownResourcePathGetsNoSchema() {
        val descriptor = DataPackFileClassifier().classify(
            WorkspacePath.parse(
                requireNotNull(PackId.parse("pack")),
                "assets/demo/lang/en_us.json"
            )!!
        )
        assertEquals(ResourceKind.UNKNOWN, descriptor.kind)
        assertNull(registry.definitionFor(descriptor))
    }

    @Test
    fun everyDefinitionCarriesProvenance() {
        registry.allDefinitions().forEach { definition ->
            assertTrue(definition.provenance.source.isNotBlank())
            assertTrue(definition.provenance.version.isNotBlank())
            assertTrue(definition.provenance.license.isNotBlank())
        }
    }

    @Test
    fun schemaIdsAreUnique() {
        val ids = registry.allDefinitions().map { it.id.value }
        assertEquals(ids.size, ids.toSet().size)
    }

}

class SchemaValidatorTest {

    private val analyzer = DocumentAnalyzer()
    private val registry = SchemaRegistry.current()

    @Test
    fun validPackMetadataPasses() {
        val json = """
            {
              "pack": {
                "description": "Demo",
                "min_format": [101, 1],
                "max_format": [101, 1]
              }
            }
        """.trimIndent()
        val analysis = analyze(json, "pack.mcmeta")
        assertTrue(analysis.schemaViolations.isEmpty(), analysis.schemaViolations.toString())
    }

    @Test
    fun missingRequiredPropertyReportsInsertionPointInsideObject() {
        val json = """{"pack":{}}"""
        val analysis = analyze(json, "pack.mcmeta")
        val violation = analysis.schemaViolations.firstOrNull {
            it.code == "schema.missing-required"
        }
        assertNotNull(violation)
        assertEquals("/pack/description", violation!!.path.pointer())
        assertNotNull(violation.range)
        assertEquals(0, violation.range!!.length)
        assertEquals(json.indexOf('}'), violation.range.start)
    }

    @Test
    fun wrongPropertyTypeIsReportedWithValueRange() {
        val json = """{"pack":[]}"""
        val analysis = analyze(json, "pack.mcmeta")
        assertTrue(analysis.schemaViolations.any { it.code == "schema.expected-object" })
    }

    @Test
    fun advancementRequiresCriteria() {
        val json = """{"display":{}}"""
        val analysis = analyze(json, "data/demo/advancement/a.json")
        assertTrue(analysis.schemaViolations.any { it.code == "schema.missing-required" })
    }

    @Test
    fun functionTagEntriesAreTypedFunctionReferences() {
        val json = """{"values":["demo:foo","#demo:group"]}"""
        val analysis = analyze(json, "data/demo/tags/function/load.json")
        assertTrue(analysis.schemaViolations.isEmpty(), analysis.schemaViolations.toString())
        assertEquals(2, analysis.references.size)
        assertEquals("demo:foo", analysis.references[0].target?.id?.canonical)
        assertFalse(analysis.references[0].isTag)
        assertEquals("demo:group", analysis.references[1].target?.id?.canonical)
        assertTrue(analysis.references[1].isTag)
    }

    @Test
    fun invalidResourceIdInTagIsSemanticIssue() {
        val json = """{"values":["Bad Id"]}"""
        val analysis = analyze(json, "data/demo/tags/function/load.json")
        assertTrue(analysis.issues.any { it.code == "semantic.invalid-resource-id" })
    }

    @Test
    fun recipeSerializerIdentifierIsValidatedAsResourceId() {
        val json = """{"type":"not a resource"}"""
        val analysis = analyze(json, "data/demo/recipe/r.json")
        assertTrue(analysis.schemaViolations.any { it.code == "schema.invalid-registry-id" })
    }

    @Test
    fun unknownResourceTypeReceivesNoSemanticValidation() {
        val json = """{"anything": true}"""
        val analysis = analyze(json, "assets/demo/lang/en_us.json")
        assertTrue(analysis.schemaViolations.isEmpty())
        assertTrue(analysis.references.isEmpty())
    }

    @Test
    fun unionReportsSingleFailureWhenNoAlternativeMatches() {
        val json = """{"pack":{"description":5}}"""
        val analysis = analyze(json, "pack.mcmeta")
        val unionFailures = analysis.schemaViolations.filter {
            it.code == "schema.no-matching-union"
        }
        assertEquals(1, unionFailures.size)
        assertEquals("/pack/description", unionFailures.single().path.pointer())
        assertFalse(
            analysis.schemaViolations.any {
                it.code == "schema.expected-string" || it.code == "schema.expected-object"
            }
        )
    }

    @Test
    fun cancelledValidationStopsWithoutThrowingOutOfParserPath() {
        val json = """{"values":["demo:foo"]}"""
        val request = request(json, "data/demo/tags/function/load.json")
        val source = CancellationSource()
        source.cancel()
        val parsed = analyzer.parse(request)
        assertTrue(parsed is ParseResult.Parsed)
        val tree = (parsed as ParseResult.Parsed).document
                .let { it as ParsedDocument.Json }
                .tree
        val definition = registry.definition(
            SchemaId("databench:function_tag")
        )!!
        assertThrows(CancellationException::class.java) {
            SchemaValidator().validate(definition, tree, registry, source.token)
        }
    }

    @Test
    fun schemaValidatorIsDeterministic() {
        val json = """{"values":[1,2,3]}"""
        val path = "data/demo/tags/function/load.json"
        val first = analyze(json, path).schemaViolations
        val second = analyze(json, path).schemaViolations
        assertEquals(first, second)
    }

    private fun analyze(text: String, path: String) =
        analyzer.analyze(request(text, path))

    private fun request(text: String, path: String): ParseRequest {
        val workspacePath = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            path,
        )!!
        val stamp = AnalysisStamp.of(
            text = text,
            path = workspacePath,
            documentId = DocumentId("doc"),
            documentVersion = 1,
            workspaceGeneration = 1,
            runtimeGeneration = null,
            profile = MinecraftVersionProfile.current,
        )
        return ParseRequest(stamp, DataPackFileClassifier().classify(workspacePath), text)
    }

}

class ParseCacheTest {

    @Test
    fun cacheKeyIncludesDocumentVersionContentAndProfile() {
        val path = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/function/a.mcfunction"
        )!!
        val descriptor = DataPackFileClassifier().classify(path)
        val cache = ParseCache(maxEntries = 4)
        val analyzer = DocumentAnalyzer(parseCache = cache)

        val first = request(path, descriptor, "say one", version = 1)
        val second = request(path, descriptor, "say two", version = 2)
        val third = request(path, descriptor, "say one", version = 1)

        analyzer.parse(first)
        analyzer.parse(second)
        assertEquals(2, cache.size())
        analyzer.parse(third)
        assertEquals(2, cache.size())

        val reloaded = first.copy(stamp = first.stamp.copy(runtimeGeneration = 2))
        assertEquals(reloaded.stamp, analyzer.analyze(reloaded).parse.stamp)
    }

    @Test
    fun cacheEvictsLeastRecentlyUsedEntries() {
        val path = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/function/a.mcfunction"
        )!!
        val descriptor = DataPackFileClassifier().classify(path)
        val cache = ParseCache(maxEntries = 2, maxRetainedCharacters = 16)
        val analyzer = DocumentAnalyzer(parseCache = cache)
        val first = request(path, descriptor, "say one", 1)
        val second = request(path, descriptor, "say two", 2)
        val third = request(path, descriptor, "say three", 3)

        analyzer.parse(first)
        analyzer.parse(second)
        assertNotNull(cache.get(first))
        analyzer.parse(third)
        assertNull(cache.get(second))
        assertNotNull(cache.get(first))
        assertNotNull(cache.get(third))
        assertEquals(16, cache.retainedCharacters())
        repeat(50) { analyzer.parse(request(path, descriptor, "say new", it + 4L)) }
        assertEquals(2, cache.size())
        assertEquals(14, cache.retainedCharacters())
    }

    @Test
    fun cacheRetainsBoundedCharacters() {
        val path = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/function/a.mcfunction"
        )!!
        val descriptor = DataPackFileClassifier().classify(path)
        val cache = ParseCache(maxEntries = 10, maxRetainedCharacters = 40)
        val analyzer = DocumentAnalyzer(parseCache = cache)

        repeat(5) { index ->
            analyzer.parse(request(path, descriptor, "x".repeat(20), index.toLong()))
        }
        assertTrue(cache.retainedCharacters() <= 40)
    }

    @Test
    fun unparseableDocumentsAreNotCached() {
        val path = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/function/a.mcfunction"
        )!!
        val descriptor = DataPackFileClassifier().classify(path)
        val cache = ParseCache(maxEntries = 4)
        val analyzer = DocumentAnalyzer(parseCache = cache)
        analyzer.parse(
            request(
                path,
                descriptor,
                "say hi",
                version = 1,
                profile = MinecraftVersionProfile.current,
                documentId = null,
            )
        )
        assertEquals(1, cache.size())
    }

    private fun request(
        path: WorkspacePath,
        descriptor: ResourceFileDescriptor,
        text: String,
        version: Long,
        profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
        documentId: DocumentId? = DocumentId("doc"),
    ): ParseRequest {
        val stamp = AnalysisStamp.of(
            text = text,
            path = path,
            documentId = documentId,
            documentVersion = version,
            workspaceGeneration = 1,
            runtimeGeneration = null,
            profile = profile,
        )
        return ParseRequest(stamp, descriptor, text)
    }

}

class ParserRegistryTest {

    @Test
    fun standardRegistryCoversJsonAndMcFunctionOnly() {
        val registry = ParserRegistry.standard()
        val json = DataPackFileClassifier().classify(path("data/demo/recipe/r.json"))
        val mcfunction = DataPackFileClassifier().classify(path("data/demo/function/f.mcfunction"))
        val text = DataPackFileClassifier().classify(path("readme.txt"))

        assertNotNull(registry.parserFor(json))
        assertNotNull(registry.parserFor(mcfunction))
        assertNull(registry.parserFor(text))
    }

    private fun path(value: String): WorkspacePath =
        WorkspacePath.parse(requireNotNull(PackId.parse("pack")), value)!!

}
