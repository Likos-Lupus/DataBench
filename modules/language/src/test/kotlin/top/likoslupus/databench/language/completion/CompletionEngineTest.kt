package top.likoslupus.databench.language.completion

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.mcfunction.CommandArgumentAnalysis
import top.likoslupus.databench.language.mcfunction.CommandArgumentKind
import top.likoslupus.databench.language.mcfunction.CommandArgumentRole
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.runtime.CommandTreeSnapshot
import top.likoslupus.databench.language.runtime.EnabledPackSnapshot
import top.likoslupus.databench.language.runtime.RegistrySnapshot
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import top.likoslupus.databench.language.schema.ObjectSchema
import top.likoslupus.databench.language.schema.ResourceSchemaKey
import top.likoslupus.databench.language.schema.SchemaRegistry
import top.likoslupus.databench.language.schema.StringSchema
import java.util.concurrent.CancellationException

class CompletionEngineTest {

    private val engine = CompletionEngine()
    private val profile = MinecraftVersionProfile.current
    private val function = "pack/data/test/function/caller.mcfunction"
    private val tag = "pack/data/test/tags/function/run.json"
    private val advancement = "pack/data/test/advancement/a.json"
    private val recipe = "pack/data/test/recipe/a.json"

    @Test
    fun macroParametersUseCurrentEditorTextAndExcludeCommentsAndMalformedPlaceholders() {
        val req =
            request("# \$say $(noise)\r\nsay $(fake)\r\n\$say $(first) $(bad-key) $(first)\r\n\$say '$(fi|xx)'")
        assertEquals(req.text.replace("fixx", "first"), apply(req, engine.complete(req).single()))
        val partial = request("\$say $(name)\n\$say $(n|")
        assertEquals(
            "\$say $(name)\n\$say $(name)",
            apply(partial, engine.complete(partial).single())
        )
        assertTrue(engine.documentation(request("\$say $(na|me)"))!!.contains("$(name)"))
        assertTrue(engine.complete(request("\$say $(name)\nsay $(n|")).isEmpty())
    }

    @Test
    fun macroCallKeysExcludeSiblingsAndNestedValuesAndPreserveAnExistingColon() {
        val target = WorkspacePath.parseFull("pack/data/test/function/hello.mcfunction")!!
        val text = "\$say $(person) $(amount) $(person) $(bad-key)"
        val analyzer = DocumentAnalyzer()
        val stamp = AnalysisStamp.of(text, target, null, 1, 1, null, profile)
        val entry =
            analyzer.analyze(ParseRequest(stamp, analyzer.classify(target), text)).fileEntry!!
        assertEquals(listOf("person", "amount"), entry.macroParameterNames.toList())
        assertTrue(entry.issues.any { it.code == "mcfunction.macro.invalid-name" })
        val macros = IndexSnapshot.of(5, 1, mapOf(target to entry))
        fun call(marked: String) =
            request("execute as @s run function test:hello $marked").copy(index = macros)

        val req = call("{person:{nested:'a,b'}, am|t: 4}")
        assertTrue(apply(req, engine.complete(req).single()).endsWith("amount: 4}"))
        assertTrue(engine.complete(call("{|, amount:3}")).single().insertText == "person: ")
        assertTrue(engine.complete(call("{person:{|}}")).isEmpty())
        assertTrue(
            engine.documentation(request("function test:hel|lo").copy(index = macros))!!
                    .contains("$(person), $(amount)")
        )
    }

    @Test
    fun commandRootsUseFunctionVisibleCommandsAndLiveUsage() {
        val runtime = runtime()
        val visible = engine.complete(request("s|").copy(runtime = runtime))
        assertEquals(listOf("say"), visible.map { it.label })
        assertEquals("say <text>", engine.documentation(request("sa|y").copy(runtime = runtime)))
        assertTrue(engine.complete(request("execute run |").copy(runtime = runtime)).isEmpty())
        assertTrue(engine.complete(request("  # fun|")).isEmpty())
        assertTrue(engine.complete(request("  \$function test:|")).isEmpty())
        assertTrue(engine.complete(request("say function test:|")).isEmpty())
    }

    @Test
    fun functionCompletionReplacesOnlyTheTokenAndPreservesCrlfAndUnicode() {
        val request = request("say 好😀\r\n    execute as @s run function test:t|ock {n:1}")
        val function = engine.complete(request).single { it.kind == CompletionKind.FUNCTION }
        assertEquals(
            "say 好😀\r\n    execute as @s run function test:tick {n:1}",
            apply(request, function)
        )
        assertTrue(function.documentation.contains("addon/data/test/function/tick.mcfunction"))
        assertEquals("execute as @s run function test:t", CommandCursor.at(request)?.prefix)
        assertTrue(
            engine.documentation(request("function test:ti|ck"))!!
                    .contains("tick.mcfunction")
        )
    }

    @Test
    fun distinctNamespacesAndTagsRespectTheArgumentKind() {
        val labels = engine.complete(request("function te|")).map { it.label }
        assertTrue("test:tick" in labels)
        assertTrue("test:" in labels)
        assertFalse("test:craft" in labels)
        val tags = engine.complete(request("function #test:|"))
        assertEquals(listOf("#test:load"), tags.filter { it.kind == CompletionKind.TAG }.map {
            it.label
        })
        assertTrue(tags.none { it.kind == CompletionKind.FUNCTION })
        assertTrue(engine.complete(request("function te|").copy(smart = true)).none {
            it.kind == CompletionKind.NAMESPACE
        })
        assertTrue(engine.complete(request("recipe give @a test:|")).any {
            it.label == "test:craft"
        })
    }

    @Test
    fun objectiveCompletionIgnoresDeclarationsAtTheCaret() {
        val objective = engine.complete(request("scoreboard players add @s co|"))
        assertEquals("count", objective.single().label)
        assertTrue(engine.complete(request("scoreboard objectives add co|")).isEmpty())
    }

    @Test
    fun runtimeReplacementsExposeOnlyEntriesAndTagsForTheExpectedRegistry() {
        val query = request("give @s ad|").copy(runtime = runtime())
        val modded = engine.complete(query).single { it.kind == CompletionKind.REGISTRY }
        assertEquals("addon:ore", modded.label)
        assertTrue(modded.detail.contains("mod · addon"))
        val tagged = engine.complete(request("clear @a #a|").copy(runtime = runtime()))
        assertTrue(tagged.any { it.label == "#addon:ores" && it.detail.contains("1 entries") })
        assertTrue(engine.complete(query.copy(runtime = runtime("different:ore"))).none {
            it.label == modded.label
        })
        val vanilla = engine.documentation(request("give @s st|one").copy(runtime = runtime()))
        assertTrue(vanilla!!.contains("vanilla"))
    }

    @Test
    fun requiredKeysRankFirstWithoutDuplicatingSiblingsOrColons() {
        val insertion = request("""{"display":{}, |}""", advancement)
        val entries = engine.complete(insertion)
        assertEquals("criteria", entries.first().label)
        assertFalse(entries.any { it.label == "display" })
        assertEquals("""{"display":{}, "criteria": {}}""", apply(insertion, entries.first()))
        val inKey = request("""{"cr|ta": {}}""", advancement)
        assertEquals("""{"criteria": {}}""", apply(inKey, engine.complete(inKey).single()))
        assertEquals("criteria", engine.complete(insertion.copy(smart = true)).single().label)
        val missing = request("""{"pack":{"des|""", "pack/pack.mcmeta")
        assertEquals(
            """{"pack":{"description": """,
            apply(missing, engine.complete(missing).single())
        )
        assertTrue(
            engine.documentation(
                request("""{"pack":{"des|cription":"Name"}}""", "pack/pack.mcmeta")
            )!!
                    .contains("text component")
        )
    }

    @Test
    fun nestedSchemaFollowsArraysUnionsAndTypedReferences() {
        val req = request("""{"values":[{"id":"#te|st:bad"}]}""", tag)
        val nested = engine.complete(req).single { it.kind == CompletionKind.TAG }
        assertEquals("""{"values":[{"id":"#test:load"}]}""", apply(req, nested))
        val prop = request("""{"values":[{"id":"test:tick", "re|"}]}""", tag)
        assertEquals("required", engine.complete(prop).single().label)
        val bool = request("""{"values":[{"required": fa|}]}""", tag)
        assertEquals("false", engine.complete(bool).single().insertText)
        val recipes =
            engine.complete(request("""{"rewards":{"recipes":["test:|"]}}""", advancement))
        assertEquals(
            listOf("test:craft"),
            recipes.filter { it.kind == CompletionKind.RESOURCE }.map { it.label })
        val funcs = engine.complete(request("""{"rewards":{"function":"#te|"}}""", advancement))
        assertTrue(funcs.isEmpty())
    }

    @Test
    fun schemaRegistryAndVersionDriveCompletion() {
        val req = request("""{"type":"addon:|"}""", recipe).copy(runtime = runtime(), smart = true)
        assertEquals("\"addon:mix\"", engine.complete(req).single().insertText)
        assertTrue(engine.complete(req.copy(runtime = runtime(version = "other"))).isEmpty())
        val unsupported =
            request("""{"type":"addon:|"}""", "pack/other.json").copy(runtime = runtime())
        assertTrue(engine.complete(unsupported).isEmpty())
        val schema = ObjectSchema(
            properties = mapOf(
                "kind" to StringSchema(
                    enumValues = setOf("rare", "common")
                )
            )
        )
        val original = SchemaRegistry.current().allDefinitions().first {
            it.resourceKind == ResourceKind.RECIPE
        }
        val custom = SchemaRegistry.of(
            profile,
            listOf(original.copy(schema = schema)),
            mapOf(ResourceSchemaKey(ResourceKind.RECIPE, false) to original.id),
        )
        val enumRequest = request("""{"kind": "ra|"}""", recipe)
        assertEquals(
            "\"rare\"",
            CompletionEngine(schemas = custom).complete(enumRequest).single().insertText
        )
    }

    @Test
    fun rankingDeduplicatesEquivalentEditsIndependentlyOfRegistrationOrder() {
        val req = request("pa|", "pack/test.txt")
        val one =
            CompletionItem("path", "path", TextRange(0, 2), CompletionKind.ARGUMENT, priority = 5)
        val two = one.copy(label = "pack", insertText = "pack")
        val preferred = one.copy(provider = "better", priority = 20)
        val unrelated = one.copy(label = "other", insertText = "other", priority = 100)
        val providers = listOf(
            CompletionProvider { sequenceOf(one, two, unrelated) },
            CompletionProvider { sequenceOf(preferred) },
        )
        val results = CompletionEngine(providers).complete(req)
        assertEquals(listOf(preferred, two), results)
        assertEquals(results, CompletionEngine(providers.reversed()).complete(req))
        assertEquals(results, CompletionEngine().complete(req, listOf(two, preferred, one)))
    }

    @Test
    fun cancellationDuringProviderIterationCannotPublishPartialResults() {
        val cancelled = CancellationSource()
        val provider = CompletionProvider {
            sequence {
                yield(CompletionItem("test", "test", TextRange.caret(0), CompletionKind.ARGUMENT))
                cancelled.cancel()
            }
        }
        val req = request("|").copy(cancellation = cancelled.token)
        assertThrows(CancellationException::class.java) {
            CompletionEngine(listOf(provider)).complete(req)
        }
        assertThrows(CancellationException::class.java) { engine.documentation(req) }
    }

    private fun runtime(modded: String = "addon:ore", version: String = profile.minecraftVersion) =
        RuntimeLanguageSnapshot.of(
            1,
            version,
            profile.dataPackFormat,
            listOf(
                RegistrySnapshot.of(
                    "minecraft:item",
                    listOf("minecraft:stone", modded),
                    mapOf("addon:ores" to listOf(modded)),
                ),
                RegistrySnapshot.of("minecraft:recipe_serializer", listOf("addon:mix")),
            ).associateBy { it.id },
            EnabledPackSnapshot.UNKNOWN,
            CommandTreeSnapshot.of(
                listOf("say", "give", "clear"),
                3,
                usage = mapOf("say" to "say <text>"),
            ),
            0,
        )

    private fun request(marked: String, file: String = function) =
        CompletionRequest(
            marked.replace("|", ""),
            marked.indexOf('|'),
            WorkspacePath.parseFull(file)!!,
            index,
            null,
        )

    private fun apply(request: CompletionRequest, item: CompletionItem) =
        request.text.replaceRange(item.range.start, item.range.end, item.insertText)

    private val index by lazy {
        val analyzer = DocumentAnalyzer()
        val entries = listOf(
            "addon/data/test/function/tick.mcfunction" to "say hello",
            "pack/data/test/tags/function/load.json" to """{"values":["test:tick"]}""",
            "pack/data/test/recipe/craft.json" to """{"type":"addon:mix"}""",
            function to "scoreboard objectives add count dummy",
        ).map { (file, text) ->
            val path = WorkspacePath.parseFull(file)!!
            val stamp = AnalysisStamp.of(text, path, null, 1, 1, null, profile)
            val req = ParseRequest(stamp, DataPackFileClassifier().classify(path), text)
            val args = if (file != function) emptyMap() else mapOf(
                0 to CommandLineAnalysis.Parsed(
                    listOf(
                        CommandArgumentAnalysis(
                            "objective",
                            CommandArgumentKind.OBJECTIVE,
                            CommandArgumentRole.DECLARATION,
                            TextRange(26, 31),
                            "count",
                        )
                    ),
                    text.length,
                )
            )
            analyzer.analyze(req, args).fileEntry!!
        }
        IndexSnapshot.of(1, 1, entries.associateBy { it.path })
    }

}
