package top.likoslupus.databench.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.language.api.LanguageId
import java.nio.file.Files
import java.nio.file.Path

class JsonSnippetStoreTest {

    @TempDir
    lateinit var directory: Path

    @Test
    fun reloadsAfterEditsAndSkipsInvalidOrDuplicateDefinitions() {
        val file = directory.resolve("snippets.json")
        val store = JsonSnippetStore(file)
        assertTrue(store.load().isEmpty())
        Files.writeString(
            file,
            """
            [
              {"prefix":"run", "body":"execute as $1 run $0", "description":"运行"},
              {"prefix":"run", "body":"say duplicate"},
              {"prefix":"run", "body":"{\"values\":[$0]}", "language":"json"},
              {"prefix":"bad", "body":"$1 $1"},
              {"prefix":"bad", "body":"$33"},
              {"prefix":"missing"},
              {"prefix":"bad", "body":"ok", "exec":"unsupported"},
              {"prefix":"a", "prefix":"b", "body":"ok"},
              {"prefix":"unsupported", "language":"script", "body":"text"},
              {"prefix":"wrong", "body":false},
              ["ignored"]
            ]
        """.trimIndent(),
        )
        val values = store.load()
        assertEquals(listOf(LanguageId.MCFUNCTION, LanguageId.JSON), values.map { it.language })
        assertEquals("运行", values.first().description)
        Files.writeString(file, """[{"prefix":"changed","body":"say hi"}]""")
        assertEquals("changed", store.load().single().prefix)
        Files.writeString(file, """[{"prefix":"changed","body":"say hi"}""")
        assertTrue(store.load().isEmpty())
        Files.delete(file)
        assertTrue(store.load().isEmpty())
    }

    @Test
    fun rejectsOversizedFilesLinksInvalidUtf8AndNonStrictSyntax() {
        val file = directory.resolve("snippets.json")
        val store = JsonSnippetStore(file)
        val item = """{"prefix":"example","body":"say hi"}"""
        Files.writeString(file, "[$item]" + " ".repeat(256 * 1024))
        assertTrue(store.load().isEmpty())
        Files.writeString(file, List(129) { item }.joinToString(",", "[", "]"))
        assertTrue(store.load().isEmpty())
        Files.write(file, "[$item]".toByteArray() + byteArrayOf(0xc0.toByte()))
        assertTrue(store.load().isEmpty())
        Files.writeString(file, "[$item,]")
        assertTrue(store.load().isEmpty())
        Files.writeString(file, "[$item]")
        val link = Files.createSymbolicLink(directory.resolve("link.json"), file)
        assertTrue(JsonSnippetStore(link).load().isEmpty())
    }

}
