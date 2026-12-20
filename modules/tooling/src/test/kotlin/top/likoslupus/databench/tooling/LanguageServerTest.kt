package top.likoslupus.databench.tooling

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path

class LanguageServerTest {

    @TempDir
    lateinit var temp: Path
    private val frames = ByteArrayOutputStream()

    private fun send(method: String, params: JsonObject = emptyMap(), id: String? = null) {
        val message =
            mutableMapOf<String, Any?>("jsonrpc" to "2.0", "method" to method, "params" to params)
        if (id != null) message["id"] = id
        raw(Json.encode(message))
    }

    private fun raw(message: String) {
        val bytes = message.encodeToByteArray()
        frames.write(("Content-Length: " + bytes.size + "\r\n\r\n").encodeToByteArray())
        frames.write(bytes)
    }

    private fun serve(): List<JsonObject> {
        send("shutdown", id = "shutdown")
        send("exit")
        val output = ByteArrayOutputStream()
        val result = LanguageServer().serve(frames.toByteArray().inputStream(), output)
        assertEquals(0, result)
        val input = output.toByteArray().inputStream()
        return buildList {
            while (input.available() > 0) {
                val header = StringBuilder()
                while (!header.endsWith("\r\n\r\n")) {
                    val byte = input.read()
                    require(byte >= 0)
                    header.append(byte.toChar())
                }
                val length = header.toString().substringAfter(":").trim().toInt()
                add(
                    Json.parse(
                        input.readNBytes(length)
                                .decodeToString(throwOnInvalidSequence = true)
                    )
                )
            }
        }
    }

    private fun initialize(operations: Boolean = false): Path {
        val project = temp.resolve("我的项目")
        ExternalPack.example("example").extract(project)
        val caps = if (!operations) emptyMap() else mapOf(
            "workspace" to mapOf(
                "workspaceEdit" to mapOf(
                    "documentChanges" to true,
                    "resourceOperations" to listOf("create", "rename"),
                    "changeAnnotationSupport" to emptyMap<String, Any>(),
                )
            ),
        )
        send(
            "initialize",
            mapOf("rootUri" to project.toUri().toString(), "capabilities" to caps),
            "init",
        )
        send("initialized")
        return project
    }

    private fun position(line: Int, character: Int) =
        mapOf("line" to line, "character" to character)

    @Test
    fun lifecycleHonoursUtf16IncrementalChangesAndIgnoresOlderVersions() {
        raw("{")
        send("textDocument/definition", id = "early")
        val root = initialize()
        val uri = root.resolve("data/minecraft/tags/function/load.json").toUri().toString()
        val doc = mapOf("uri" to uri)
        val text = "{\r\n\"values\":[\"😀\",\"example:load\"]\r\n}"
        send(
            "textDocument/didOpen",
            mapOf("textDocument" to doc + mapOf("text" to text, "version" to 1))
        )
        val range = mapOf("start" to position(1, 11), "end" to position(1, 13))
        send(
            "textDocument/didChange",
            mapOf(
                "textDocument" to doc + ("version" to 3),
                "contentChanges" to listOf(mapOf("text" to "example:load", "range" to range)),
            ),
        )
        send(
            "textDocument/didChange",
            mapOf(
                "textDocument" to doc + ("version" to 2),
                "contentChanges" to listOf(mapOf("text" to "{")),
            ),
        )
        send("textDocument/didClose", mapOf("textDocument" to doc))
        val messages = serve()
        assertEquals(-32700L, messages[0]["error"].obj()["code"])
        assertEquals(-32002L, messages.first { it["id"] == "early" }["error"].obj()["code"])
        val notifications =
            messages.filter { it["method"] == "textDocument/publishDiagnostics" }.map {
                it["params"].obj()
            }
        assertEquals(listOf(1L, 3L, null), notifications.map { it["version"] })
        val diagnostics = notifications.first()["diagnostics"] as List<*>
        assertTrue(diagnostics.any { it.obj()["code"] == "semantic.invalid-resource-id" })
        assertEquals(emptyList<Any>(), notifications[1]["diagnostics"])
        assertEquals(emptyList<Any>(), notifications.last()["diagnostics"])
        val result = messages.first { it["id"] == "init" }["result"].obj()
        assertEquals(false, result["capabilities"].obj()["renameProvider"])
    }

    @Test
    fun clientReceivesCrossFileLanguageFeaturesAndNoServerSideWrites() {
        val root = initialize(operations = true)
        val file = root.resolve("data/minecraft/tags/function/load.json")
        val original = Files.readString(file)
        val doc = mapOf("uri" to file.toUri().toString())
        val text = """{"values":["example:load","example:missing"]}"""
        val position = position(0, text.indexOf("load") + 2)
        val at = mapOf("textDocument" to doc, "position" to position)
        send(
            "textDocument/didOpen",
            mapOf("textDocument" to doc + mapOf("text" to text, "version" to 5))
        )
        send("textDocument/definition", at, "definition")
        send(
            "textDocument/references",
            at + ("context" to mapOf("includeDeclaration" to true)),
            "references",
        )
        send("textDocument/hover", at, "hover")
        send("textDocument/completion", at, "completion")
        send("textDocument/rename", at + ("newName" to "example:renamed"), "rename")
        send(
            "textDocument/formatting",
            mapOf(
                "textDocument" to doc,
                "options" to mapOf("tabSize" to 2, "insertSpaces" to true),
            ),
            "format",
        )
        val missing = position(0, text.indexOf("missing"))
        send(
            "textDocument/codeAction",
            mapOf(
                "textDocument" to doc,
                "range" to mapOf("start" to missing, "end" to missing),
                "context" to mapOf("diagnostics" to emptyList<Any>()),
            ),
            "actions",
        )
        val outside = mapOf("uri" to temp.resolve("other.json").toUri().toString())
        send("textDocument/hover", at + ("textDocument" to outside), "outside")
        val replies = serve().associateBy { it["id"] }
        fun result(id: String): Any =
            requireNotNull(replies[id]?.get("result")) { replies[id].toString() }
        assertTrue(result("definition").toString().contains("load.mcfunction"))
        assertEquals(2, (result("references") as List<*>).size)
        assertTrue(result("hover").obj().containsKey("contents"))
        assertTrue(result("completion").toString().contains("example:load"))
        assertTrue(result("rename").toString().contains("renamed.mcfunction"))
        assertTrue(result("rename").toString().contains("version=5"))
        assertTrue(result("format").toString().contains("\n  \"values\""))
        assertTrue(result("actions").toString().contains("missing.mcfunction"))
        assertEquals(-32602L, replies["outside"]?.get("error").obj()["code"])
        assertEquals(original, Files.readString(file))
        assertTrue(Files.exists(root.resolve("data/example/function/load.mcfunction")))
    }

}
