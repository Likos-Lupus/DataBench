package top.likoslupus.databench.language.editing

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.TextEdit
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.diagnostics.Inspections
import top.likoslupus.databench.language.index.IndexSnapshot

class ResourceEditingTest {

    private val function = path("demo/function/main.mcfunction")
    private val tag = path("demo/tags/function/load.json")
    private val analyzer = DocumentAnalyzer()

    @Test
    fun goldenFormattingPreservesTokensMacrosAndContinuations() {
        for ((file, name, type) in listOf(
            Triple(function, "main", "mcfunction"),
            Triple(tag, "tag", "json")
        )) {
            for (eol in listOf("\n", "\r\n", "\r")) {
                fun fixture(version: String) =
                    checkNotNull(javaClass.getResource("/editing/$name.$version.$type"))
                            .readText().replace("\r\n", "\n").replace("\n", eol)

                val expected = fixture("after")
                assertEquals(expected, ResourceEditing.format(file, fixture("before"), "  ", eol))
                assertEquals(expected, ResourceEditing.format(file, expected, "  ", eol))
            }
        }
    }

    @Test
    fun jsonSelectionNeedsCompleteNodesAndRetainsSurroundingIndentation() {
        val text = "{\r\n\t\"first\": [1,2], \"second\":true,\r\n\t\"literal\":\"[3,4]\"\r\n}"
        val array = checkNotNull(
            ResourceEditing.formatSelection(tag, text, text.rangeOf("[1,2]"), "\t", "\r\n")
        )
        assertEquals(text.replace("[1,2]", "[\r\n\t\t1,\r\n\t\t2\r\n\t]"), text.apply(array))
        val fields = text.rangeOf("\"first\": [1,2], \"second\":true")
        val edit = checkNotNull(ResourceEditing.formatSelection(tag, text, fields, "\t", "\r\n"))
        assertEquals("\"first\": [\r\n\t\t1,\r\n\t\t2\r\n\t],\r\n\t\"second\": true", edit.text)
        for (substring in listOf("[3,4]", "[1,", "1,2]", "\"first\":", "true,\r\n\t\"literal\"")) {
            assertNull(
                ResourceEditing.formatSelection(tag, text, text.rangeOf(substring), "  ", "\n")
            )
        }
        assertNull(ResourceEditing.formatSelection(tag, text.dropLast(1), array.range, "  ", "\n"))
        assertNull(ResourceEditing.format(tag, text, "abc", "\n"))
        assertNull(ResourceEditing.format(tag, text, "\t", ","))
    }

    @Test
    fun functionSelectionRequiresCompleteCommandsAndWholeLineTerminators() {
        val text = "say hello\r\n  execute as @s \\\r\n    run say hello\r\n   say end\r\n"
        fun edit(part: String) =
            ResourceEditing.formatSelection(function, text, text.rangeOf(part), "  ", "\r\n")
        assertNull(edit("run say hello"))
        assertNull(edit("    run say hello"))
        assertNull(edit("  execute as @s \\"))
        assertNull(edit("   say end\r"))
        assertEquals("say end\r\n", edit("   say end\r\n")?.text)
    }

    @Test
    fun selectionTraversesStringPropertyArrayAndObjectInOrder() {
        val text = """{"values":[{"id":"demo:tick"}]}"""
        val levels = ResourceEditing.selections(tag, text, text.indexOf("tick") + 1)
        assertEquals(
            listOf(
                "tick",
                "demo:tick",
                "\"demo:tick\"",
                """"id":"demo:tick"""",
                """{"id":"demo:tick"}""",
                """[{"id":"demo:tick"}]""",
                """"values":[{"id":"demo:tick"}]""",
                text,
            ),
            levels.map { text.substring(it.start, it.end) },
        )
    }

    @Test
    fun commandSelectionTraversesResourceLineAndSectionWithCrLf() {
        val text = "# 加载\r\n  function demo:start\r\n\r\nsay hi"
        val levels = ResourceEditing.selections(function, text, text.indexOf("start") + 2)
        assertEquals(
            listOf(
                "start",
                "demo:start",
                "function demo:start",
                "  function demo:start",
                "  function demo:start\r\n",
                "# 加载\r\n  function demo:start\r\n",
                text,
            ),
            levels.map { text.substring(it.start, it.end) },
        )
        assertTrue(ResourceEditing.selections(function, "", 0).isEmpty())
        assertTrue(ResourceEditing.selections(function, text, -1).isEmpty())
    }

    @Test
    fun outlineReportsRawKeyAndCommandLocations() {
        val json = """{"values":[{"id":"demo:tick"}]}"""
        val rows = ResourceEditing.outline(tag, json)
        assertEquals(listOf("demo:load", "values", "[0]", "id"), rows.map { it.name })
        assertEquals(listOf(0, 0, 1, 2), rows.map { it.depth })
        assertEquals(json.rangeOf("\"id\""), rows.last().range)
        val text =
            "# 🎉\r\nsay hello\r\n  function demo:tick\r\nscoreboard objectives add test dummy"
        val commands = ResourceEditing.outline(function, text)
        assertEquals(
            listOf(
                "demo:main",
                "# 🎉",
                "function demo:tick",
                "scoreboard objectives add test dummy",
            ),
            commands.map { it.name },
        )
        assertEquals(text.rangeOf("function demo:tick"), commands[2].range)
    }

    @Test
    fun slashRemovalRequiresOneKnownRootAndAnIndependentCommand() {
        val text = "say hi\r\n   /say hello /there"
        val commands = setOf("say")
        val index = snapshot(function to text)
        val fix =
            ResourceEditing.intentions(function, text, text.lastIndex, index, emptyList(), commands)
                    .single()
        assertEquals("removeSlash", fix.id)
        assertEquals("say hi\r\n   say hello /there", text.apply(checkNotNull(fix.edit)))
        assertTrue(
            ResourceEditing.intentions(function, text, text.lastIndex, index, emptyList())
                    .isEmpty()
        )
        assertTrue(
            ResourceEditing.intentions(
                function,
                text + "!",
                text.lastIndex,
                index,
                emptyList(),
                commands,
            ).isEmpty()
        )
        for (unsafe in listOf(
            "//say hi",
            "/sayX hi",
            "/ say",
            "# /say hi",
            "\$/say hi",
            "say /say",
            "execute \\\n/say hi",
            "/say hello \\",
            "/say\ttext",
        )) {
            val result = ResourceEditing.intentions(
                function,
                unsafe,
                unsafe.lastIndex,
                snapshot(function to unsafe),
                emptyList(),
                commands,
            )
            assertTrue(result.none { it.id == "removeSlash" }, unsafe)
        }
    }

    @Test
    fun namespaceFixQuotesJsonAndDeclinesAmbiguousTargets() {
        val text = """{"values":["wrong:tick"]}"""
        fun actions(vararg namespaces: String): List<Intention> {
            val candidates = namespaces.map { path("$it/function/tick.mcfunction") to "say hi" }
            val index = snapshot(tag to text, *candidates.toTypedArray())
            return ResourceEditing.intentions(
                tag,
                text,
                text.indexOf("tick"),
                index,
                Inspections.inspect(index),
            )
        }

        val unique = actions("fixed")
        assertEquals("""{"values":["fixed:tick"]}""", text.apply(checkNotNull(unique.single {
            it.id == "namespace"
        }.edit)))
        assertEquals(
            path("wrong/function/tick.mcfunction"),
            unique.single { it.id == "create" }.create
        )
        assertTrue(actions("a", "b").none { it.id == "namespace" })
    }

    @Test
    fun requiredArrayAndDestructiveRemovalKeepJsonValidAndRejectStaleDiagnostics() {
        val text = """{"unknown":true}"""
        val index = snapshot(tag to text)
        val issues = Inspections.inspect(index)
        val fixes = ResourceEditing.intentions(tag, text, 3, index, issues)
        assertEquals(listOf("required", "remove"), fixes.map { it.id })
        assertEquals(
            """{"unknown":true, "values": []}""",
            text.apply(checkNotNull(fixes.first().edit))
        )
        assertTrue(fixes.last().destructive)
        assertEquals("{}", text.apply(checkNotNull(fixes.last().edit)))
        val stale = issues.map { it.copy(stamp = it.stamp?.copy(documentVersion = 2)) }
        assertTrue(ResourceEditing.intentions(tag, text, 3, index, stale).isEmpty())
    }

    private fun snapshot(vararg files: Pair<WorkspacePath, String>): IndexSnapshot {
        val entries = files.associate { (path, text) ->
            val stamp =
                AnalysisStamp.of(text, path, null, 1, 1, null, MinecraftVersionProfile.current)
            val result = analyzer.analyze(ParseRequest(stamp, analyzer.classify(path), text))
            path to checkNotNull(result.fileEntry)
        }
        return IndexSnapshot.of(1, 1, entries)
    }

    private fun String.rangeOf(token: String) =
        TextRange(indexOf(token), indexOf(token) + token.length)

    private fun String.apply(edit: TextEdit) =
        replaceRange(edit.range.start, edit.range.end, edit.text)

    private fun path(relative: String) =
        checkNotNull(WorkspacePath.parseFull("pack/data/$relative"))

}
