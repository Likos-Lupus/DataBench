package top.likoslupus.databench.language.editing

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.CancellationSource
import top.likoslupus.databench.language.mcfunction.McFunctionLexer
import java.util.concurrent.CancellationException

class ResourceOutlineTest {

    private val function = WorkspacePath.parseFull("test/data/demo/function/main.mcfunction")!!
    private val json = WorkspacePath.parseFull("test/data/demo/tags/function/load.json")!!

    @Test
    fun breadcrumbsTrackDuplicateJsonKeysArrayIndicesAndIncrementalShifts() {
        val before = """{"outer":[{"same":"a"},{"same":2,"same":"b"}],"tail":[1,2]}"""
        val previous = ResourceOutline.build(json, before)
        val text = before.replace("\"a\"", "\"very long 🐈 text\"")
        val updated = ResourceOutline.build(json, text, previous)
        val chain = updated.breadcrumbs(text.indexOf("\"b\"") + 1)
        assertEquals(listOf("outer", "[1]", "same"), chain.map { it.label })
        assertEquals(text.lastIndexOf("\"same\""), chain.last().range.start)
        assertEquals("{", text.substring(chain[1].range.start, chain[1].range.end))
        assertEquals(listOf("tail", "[0]"), updated.breadcrumbs(text.lastIndexOf('1')).map {
            it.label
        })
        assertTrue(updated.breadcrumbs(0).isEmpty())
        val fresh = ResourceOutline.build(json, text)
        for (offset in 0..text.length) assertEquals(
            fresh.breadcrumbs(offset),
            updated.breadcrumbs(offset)
        )
    }

    @Test
    fun functionBreadcrumbsSelectTheNearestHeadingNestedCommandAndActiveMacro() {
        val prefix = "# old\r\nfunction demo:call\r\n  # 新章节 😀\r\n"
        val line = "\$execute as @a run return run say '$(name) $(other)'"
        val text = prefix + line
        val tokens = McFunctionLexer().tokenize(line, prefix.length)
        val outline = ResourceOutline.build(function, text)
        val chain = outline.breadcrumbs(text.indexOf("name"), tokens)
        assertEquals(listOf("# 新章节 😀", "execute", "return", "say", "$(name)"), chain.map {
            it.label
        })
        assertEquals(
            listOf("# 新章节 😀", "execute"),
            outline.breadcrumbs(text.indexOf("@a"), tokens).map { it.label })
        assertEquals("$(other)", outline.breadcrumbs(text.indexOf("other"), tokens).last().label)
        for (crumb in chain) assertEquals(
            crumb.label,
            text.substring(crumb.range.start, crumb.range.end)
        )
        assertEquals("say", outline.breadcrumbs(text.length, tokens).last().label)
    }

    @Test
    fun editsOnlyChangedFunctionLinesAndMovesFollowingRanges() {
        val before = "# 章节\r\nsay hi\r\n  function demo:run \rscoreboard objectives add 🐈 dummy"
        val previous = ResourceOutline.build(function, before)
        val equalWidth = ResourceOutline.build(function, before.replace("hi", "ok"), previous)
        previous.items.forEachIndexed { i, item -> assertSame(item, equalWidth.items[i]) }
        val text = before.replace("say hi", "# 🚀\nfunction demo:begin")
        val next = ResourceOutline.build(function, text, equalWidth)
        assertSame(previous.items[1], next.items[1])
        assertEquals(
            listOf(
                "demo:main",
                "# 章节",
                "# 🚀",
                "function demo:begin",
                "function demo:run",
                "scoreboard objectives add 🐈 dummy",
            ),
            next.items.map { it.name },
        )
        next.items.drop(1).forEach {
            assertEquals(it.name, text.substring(it.range.start, it.range.end))
        }
        assertSame(next, ResourceOutline.build(function, text, next))
    }

    @Test
    fun splittingJoiningAndReplacingMixedLineEndingsMatchesFreshRows() {
        val original = "# 🐈\r\nfunction demo:a\rsay b\n# tail"
        val previous = ResourceOutline.build(function, original)
        for (start in 0..original.length) {
            for (length in listOf(0, 1, 2, 7, original.length)) {
                val end = minOf(start + length, original.length)
                for (replacement in listOf(
                    "",
                    "\r",
                    "\n",
                    "\r\n",
                    "\n# extra\r\n",
                    "function test:x",
                    "# ",
                )) {
                    val text = original.replaceRange(start, end, replacement)
                    assertEquals(
                        ResourceEditing.outline(function, text),
                        ResourceOutline.build(function, text, previous).items,
                        "range $start..$end in $text",
                    )
                }
            }
        }
    }

    @Test
    fun removingAHeadingRevealsTheNextHiddenRowAndRenamingChangesTheHeader() {
        val all = (1..2005).joinToString("\n") { "# $it" }
        val previous = ResourceOutline.build(function, all)
        assertEquals(2000, previous.items.size)
        val text = all.substringAfter('\n')
        val next = ResourceOutline.build(function, text, previous)
        assertEquals("# 2000", next.items.last().name)
        assertEquals(2000, next.items.size)
        val renamed = WorkspacePath.parseFull("test/data/demo/function/moved.mcfunction")!!
        assertEquals("demo:moved", ResourceOutline.build(renamed, text, next).items.first().name)
    }

    @Test
    fun nestedJsonScalarEditsRetainOtherRowsAndAdjustParentAndSiblingRanges() {
        var text = """{"a":[{"name":"a","value":1},false],"tail":null}"""
        var outline = ResourceOutline.build(json, text)
        fun replace(from: String, to: String) {
            text = text.replaceFirst(from, to)
            val updated = ResourceOutline.build(json, text, outline)
            assertSame(outline.items[1], updated.items[1])
            assertEquals(ResourceEditing.outline(json, text), updated.items)
            outline = updated
        }
        replace("\"a\",\"value\"", "\"你好 🐈\",\"value\"")
        replace("\"name\"", "\"n\\u0061me\"")
        replace("1}", "-7.25e2}")
        replace("false", "true")
        replace("null", "\"test\"")
        val objectRow = outline.items.single { it.name == "[0]" }
        val start = text.indexOf("{", 1)
        assertEquals(TextRange(start, text.indexOf("}") + 1), objectRow.range)
        assertEquals("\"test\"", outline.items.last().detail)
    }

    @Test
    fun structuralOrBrokenJsonEditsKeepRecoveryAndRangesConsistent() {
        var outline = ResourceOutline.build(json, """{"key":1}""")
        for (text in listOf(
            """{"key":[1,2]}""",
            """{"key":["a","b"]}""",
            """{"key":["a",""".trimEnd(),
            """{"key":["a",{}]}""",
            """{"name":false,"n":0}""",
            "",
            "[]",
        )) {
            outline = ResourceOutline.build(json, text, outline)
            assertEquals(ResourceEditing.outline(json, text), outline.items, text)
        }
    }

    @Test
    fun cancellationCannotReplaceAnExistingSnapshot() {
        val previous = ResourceOutline.build(function, "# previous")
        val source = CancellationSource().apply { cancel() }
        assertThrows(CancellationException::class.java) {
            ResourceOutline.build(function, "# next", previous, source.token)
        }
        assertEquals("# previous", previous.items.last().name)
    }

}
