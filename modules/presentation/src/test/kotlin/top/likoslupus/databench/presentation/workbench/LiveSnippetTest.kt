package top.likoslupus.databench.presentation.workbench

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.editor.EmptyClipboard
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.completion.CompletionEngine
import top.likoslupus.databench.language.completion.CompletionRequest
import top.likoslupus.databench.language.index.ProjectIndex
import top.likoslupus.databench.presentation.editor.EditorDocumentSession
import top.likoslupus.databench.presentation.editor.EditorGroupId

class LiveSnippetTest {

    private val path = WorkspacePath.parseFull("example/data/demo/function/test.mcfunction")!!
    private val json = WorkspacePath.parseFull("example/data/demo/tags/function/load.json")!!
    private val index = ProjectIndex(1).snapshot()
    private val function =
        checkNotNull(LiveSnippet.parse("run", "say \${1:hello}\nfunction \${2:demo:tick}$0"))
    private val tag = checkNotNull(LiveSnippet.parse("run", """{"values":[$0]}""", LanguageId.JSON))

    @Test
    fun onlySuggestsMatchingScopeAtAnIndependentLine() {
        fun complete(
            text: String,
            offset: Int,
            file: WorkspacePath = path,
            smart: Boolean = false,
        ): SnippetLookup {
            val request = CompletionRequest(text, offset, file, index, null, smart)
            return SnippetLookup.complete(CompletionEngine(), request, emptyList(), "\r\n") {
                listOf(tag, function)
            }
        }

        val text = "# hello\r\n  run"
        val result = complete(text, text.length)
        val item = result.items.single { it.provider == "user-templates" }
        assertEquals(TextRange(text.length - 3, text.length), item.range)
        assertEquals("say hello\r\n  function demo:tick", item.insertText)
        val expansion = result.expansions.getValue(item)
        val second = expansion.fields.getValue(2)
        assertEquals("demo:tick", item.insertText.substring(second.start, second.end))
        assertEquals("""{"values":[]}""", complete("run", 3, json).items.single {
            it.provider == "user-templates"
        }.insertText)
        for (invalid in listOf("# run", "say run", "\$run", "execute \\\r\n  run", "\"run")) {
            assertTrue(complete(invalid, invalid.length).items.none {
                it.provider == "user-templates"
            }, invalid)
        }
        assertTrue(complete("run argument", 3).items.none { it.provider == "user-templates" })
        assertTrue(complete("run", 3, smart = true).items.none { it.provider == "user-templates" })
    }

    @Test
    fun builtInTemplatesRemainEditableIfThePersonalFileCannotBeRead() {
        val request = CompletionRequest("exe", 3, path, index, null)
        val completion = SnippetLookup.complete(CompletionEngine(), request, emptyList(), "\n") {
            error("unreadable")
        }
        val item = completion.items.single { it.provider == "templates" }
        val expansion = completion.expansions.getValue(item)
        assertEquals("execute as @a at @s run ", item.insertText)
        assertEquals(TextRange(11, 13), expansion.fields[1])
        assertEquals(TextRange(17, 19), expansion.fields[2])
        assertEquals(TextRange.caret(item.insertText.length), expansion.fields[0])
    }

    @Test
    fun numericOrderCanDifferFromTextOrderAndUpdatesOffsetsAfterUnicodeEdits() {
        val expansion =
            checkNotNull(LiveSnippet.parse("pair", "say \${2:two} $0 \${1:one}")).expansion
        val view = EditorDocumentSession(EditorDocument(expansion.text)).view(
            EditorGroupId.PRIMARY,
            EmptyClipboard,
            path,
        )
        val active = SnippetSession(view, 0, expansion)
        fun selected() =
            view.controller.selection.let { view.text.substring(it.start, it.end) }
        active.select()
        assertEquals("one", selected())
        view.insertText("一🐈")
        assertTrue(active.advance(false))
        assertEquals("two", selected())
        view.insertText("duplicate")
        assertTrue(active.advance(true))
        assertEquals("一🐈", selected())
        assertTrue(active.advance(false))
        assertEquals("duplicate", selected())
        assertTrue(active.advance(false))
        assertTrue(active.finished)
        assertEquals("say duplicate ".length, view.controller.selection.caret)
    }

    @Test
    fun editsOutsideFieldCancelAndMalformedPlaceholdersAreRejected() {
        val expansion = function.expansion
        val view = EditorDocumentSession(EditorDocument(expansion.text)).view(
            EditorGroupId.PRIMARY,
            EmptyClipboard,
            path,
        )
        val active = SnippetSession(view, 0, expansion)
        active.select()
        view.documentSession.document.replace(TextRange(0, 3), "run")
        assertFalse(active.advance(false))
        for (body in listOf(
            "say \${1:bad",
            "say \${broken}",
            "say $0 $0",
            "say \${0:bad}",
            "say \${1:\${2:bad}}",
            "say $01",
            "say $1 $1",
            "say $9999",
            "say \u0000",
            "x".repeat(8193),
        )) {
            assertNull(LiveSnippet.parse("broken", body))
        }
        assertEquals(
            "\$say \$(text) $1",
            LiveSnippet.parse("macro", "\$say \$(text) $$1")?.expansion?.text
        )
    }

}
