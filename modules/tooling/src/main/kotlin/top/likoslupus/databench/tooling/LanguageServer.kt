package top.likoslupus.databench.tooling

import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.runtime.RuntimeLanguageSnapshot
import java.io.InputStream
import java.io.OutputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal class LanguageServer(
    private val directory: Path? = null,
    private val runtime: RuntimeLanguageSnapshot? = null,
    private val profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
) {

    private lateinit var root: Path
    private lateinit var project: PackProject
    private lateinit var features: LanguageFeatures
    private lateinit var policy: PathPolicy
    private var shutdown = false
    private val open = linkedMapOf<WorkspacePath, String>()

    fun serve(input: InputStream, output: OutputStream): Int {
        val rpc = Framing(input.buffered(), output.buffered())
        while (true) {
            val body = rpc.next() ?: break
            val message = try {
                Json.parse(body)
            } catch (_: IllegalArgumentException) {
                rpc.error(null, -32700, "Invalid JSON")
                continue
            }
            val id = message["id"]
            val method = message["method"] as? String
            val validId = id == null || id is String || id is Long
            if (message["jsonrpc"] != "2.0" || method == null || !validId) {
                rpc.error(null, -32600, "Invalid JSON-RPC request")
                continue
            }
            if (method == "exit") break
            try {
                val params = message["params"]?.obj().orEmpty()
                when {
                    shutdown -> if (id != null) rpc.error(id, -32600, "Server is shutting down")
                    method == "initialize" && id != null -> rpc.result(id, initialize(params))
                    !::project.isInitialized -> {
                        if (id != null) rpc.error(id, -32002, "Server not initialized")
                    }

                    method == "shutdown" && id != null -> {
                        shutdown = true
                        rpc.result(id, null)
                    }

                    id == null -> notification(method, params, rpc)
                    method in LanguageFeatures.methods -> {
                        val path = path(params["textDocument"].obj().string("uri"))
                        rpc.result(id, features.request(method, path, params))
                    }

                    else -> rpc.error(id, -32601, "Unsupported method")
                }
            } catch (e: Exception) {
                if (id != null) {
                    rpc.error(id, -32602, e.message ?: "Invalid parameters")
                } else {
                    val detail = e.message ?: "Invalid notification"
                    rpc.notify("window/logMessage", mapOf("type" to 2, "message" to detail))
                }
            }
        }
        return if (shutdown) 0 else 1
    }

    private fun initialize(params: JsonObject): JsonObject {
        require(!::project.isInitialized) { "Already initialized" }
        root = (directory ?: Path.of(URI(params.string("rootUri")))).toAbsolutePath().normalize()
        val pack = ExternalPack.folder(root)
        policy = PathPolicy(root.parent)
        val workspace = params["capabilities"]?.obj()?.get("workspace")?.obj()
        val operations = workspace?.get("workspaceEdit")?.obj()
        val resources = if (operations?.get("documentChanges") == true) {
            (operations["resourceOperations"] as? List<*>).orEmpty()
        } else emptyList<Any>()
        project = PackProject(pack, runtime, profile)
        features = LanguageFeatures(
            project = project,
            uri = ::uri,
            canRename = "rename" in resources,
            canCreate = "create" in resources,
            canConfirm = operations?.get("changeAnnotationSupport") != null,
        )
        return mapOf(
            "serverInfo" to mapOf("name" to "DataBench"),
            "capabilities" to mapOf(
                "positionEncoding" to "utf-16",
                "textDocumentSync" to mapOf("openClose" to true, "change" to 2, "save" to true),
                "completionProvider" to mapOf("triggerCharacters" to listOf(":", "\"", "#", " ")),
                "hoverProvider" to true,
                "definitionProvider" to true,
                "referencesProvider" to true,
                "documentFormattingProvider" to true,
                "codeActionProvider" to true,
                "renameProvider" to ("rename" in resources),
            ),
        )
    }

    private fun path(uri: String): WorkspacePath {
        val absolute = Path.of(URI(uri)).normalize()
        require(absolute.startsWith(root)) { "Document is outside the pack" }
        val relative = root.relativize(absolute).joinToString("/")
        val path = requireNotNull(WorkspacePath.parse(project.root.packId, relative))
        require(path.relative.none { it.startsWith('.') } &&
                path.relative.size <= 32 &&
                relative.length <= 1024)
        require(WorkspacePathRules.isTextFile(path)) { "Unsupported document" }
        policy.resolveForCreate(path)
        return path
    }

    private fun uri(path: WorkspacePath): String {
        require(path.packId == project.root.packId && path.relative.none { it.startsWith('.') })
        policy.resolveForCreate(path)
        return open[path] ?: root.resolve(path.relativeString()).toUri().toASCIIString()
    }

    private fun notification(method: String, params: JsonObject, rpc: Framing) {
        if (method !in SYNC_METHODS) return
        val document = params["textDocument"].obj()
        val uri = document.string("uri")
        val path = path(uri)
        when (method) {
            "textDocument/didOpen" -> {
                require(path !in open) { "Document already open" }
                project.update(path, Source(document.string("text"), document.integer("version")))
                open[path] = uri
            }

            "textDocument/didChange" -> {
                require(path in open)
                var current = project.source(path)
                val version = document.integer("version")
                if (version <= requireNotNull(current.version)) return
                val changes = documentChanges(params)
                for (change in changes) current = current.replace(change.obj(), version)
                project.update(path, current)
            }

            "textDocument/didClose" -> {
                require(path in open)
                val file = policy.resolveForCreate(path)
                val saved = if (Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                    Source(file.readTextBounded(MAX_FILE))
                } else {
                    null
                }
                project.update(path, saved)
                open.remove(path)
                rpc.notify(
                    "textDocument/publishDiagnostics",
                    mapOf("uri" to uri, "diagnostics" to emptyList<Any>())
                )
            }

            "textDocument/didSave" -> require(path in open)
        }
        val diagnostics = project.diagnostics.groupBy { it.path }
        for ((opened, location) in open) {
            rpc.notify(
                "textDocument/publishDiagnostics",
                mapOf(
                    "uri" to location,
                    "version" to project.source(opened).version,
                    "diagnostics" to diagnostics[opened].orEmpty()
                            .take(1000)
                            .map(project::diagnostic),
                ),
            )
        }
    }

    private fun documentChanges(params: JsonObject): List<*> {
        val changes = requireNotNull(params["contentChanges"] as? List<*>)
        require(changes.size in 1..1024) { "Invalid document change count" }
        return changes
    }

    private companion object {

        val SYNC_METHODS = setOf(
            "textDocument/didOpen",
            "textDocument/didChange",
            "textDocument/didClose",
            "textDocument/didSave",
        )

    }

}

private class Framing(
    private val input: InputStream,
    private val output: OutputStream,
) {

    fun next(): String? {
        var length: Int? = null
        var count = 0
        while (true) {
            val header = StringBuilder()
            while (true) {
                val byte = input.read()
                if (byte == -1 && count == 0) return null
                require(++count <= 8192 && byte >= 0) { "Incomplete or oversized LSP header" }
                if (byte == 13) {
                    require(input.read() == 10)
                    break
                }
                require(byte in 32..126)
                header.append(byte.toChar())
            }
            if (header.isEmpty()) break
            val line = header.toString()
            require(':' in line)
            if (line.substringBefore(':').equals("Content-Length", true)) {
                require(length == null)
                length = line.substringAfter(':').trim().toInt()
            }
        }
        val size = requireNotNull(length)
        require(size in 1..(8 * 1024 * 1024))
        val message = input.readNBytes(size)
        require(message.size == size) { "Incomplete LSP message" }
        return message.decodeToString(throwOnInvalidSequence = true)
    }

    fun result(id: Any, value: Any?) =
        send(mapOf("id" to id, "result" to value))

    fun error(id: Any?, code: Int, message: String) =
        send(mapOf("id" to id, "error" to mapOf("code" to code, "message" to message)))

    fun notify(method: String, params: JsonObject) =
        send(mapOf("method" to method, "params" to params))

    private fun send(message: JsonObject) {
        val body = Json.encode(message + ("jsonrpc" to "2.0")).encodeToByteArray()
        val size = body.size
        output.write("Content-Length: $size\r\n\r\n".encodeToByteArray())
        output.write(body)
        output.flush()
    }

}
