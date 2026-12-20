package top.likoslupus.databench.tooling

import top.likoslupus.databench.application.workspace.NewFileTemplates
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE_NEW
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

internal const val MAX_ENTRIES = 10_000
internal const val MAX_FILE = 4 * 1024 * 1024
internal const val MAX_TOTAL = 64 * 1024 * 1024

internal fun InputStream.bounded(limit: Int): ByteArray =
    readNBytes(limit + 1).also {
        require(it.size <= limit) { "File or project exceeds its size limit" }
    }

internal fun Path.readTextBounded(limit: Int): String =
    Files.newInputStream(this, NOFOLLOW_LINKS).use {
        it.bounded(limit).decodeToString(throwOnInvalidSequence = true)
    }

internal class ExternalPack private constructor(
    val id: PackId,
    private val files: Map<WorkspacePath, ByteArray>,
) {

    init {
        require(files.keys.any { it.relativeString() == "pack.mcmeta" }) {
            "Missing pack.mcmeta at pack root"
        }
    }

    fun documents(): Map<WorkspacePath, String> =
        files.filterKeys(WorkspacePathRules::isTextFile)
                .mapValues { (_, bytes) -> bytes.decodeToString(throwOnInvalidSequence = true) }

    fun extract(destination: Path) =
        publish(destination, directory = true) { staging ->
            for ((path, bytes) in files) {
                val target = staging.resolve(path.relativeString())
                Files.createDirectories(target.parent)
                Files.write(target, bytes, CREATE_NEW, NOFOLLOW_LINKS)
            }
        }

    fun export(destination: Path) =
        publish(destination, directory = false) { staging ->
            ZipOutputStream(Files.newOutputStream(staging, NOFOLLOW_LINKS)).use { zip ->
                for ((path, bytes) in files.entries.sortedBy { it.key.relativeString() }) {
                    zip.putNextEntry(ZipEntry(path.relativeString()).apply { time = 0L })
                    zip.write(bytes)
                    zip.closeEntry()
                }
            }
        }

    private fun publish(destination: Path, directory: Boolean, write: (Path) -> Unit) {
        val target = destination.toAbsolutePath().normalize()
        require(Files.notExists(target, NOFOLLOW_LINKS)) { "Destination already exists: $target" }
        val parent = target.parent.toRealPath()
        val temp = if (directory) Files.createTempDirectory(parent, ".databench-")
        else Files.createTempFile(parent, ".databench-", ".tmp")
        try {
            write(temp)
            Files.move(temp, parent.resolve(target.fileName))
        } catch (failure: Exception) {
            runCatching {
                Files.walk(temp).use { stream ->
                    stream.sorted(Comparator.reverseOrder()).forEach(Files::delete)
                }
            }.onFailure(failure::addSuppressed)
            throw failure
        }
    }

    companion object {

        fun example(
            namespace: String,
            profile: MinecraftVersionProfile = MinecraftVersionProfile.current,
        ): ExternalPack {
            val id = requireNotNull(PackId.parse(namespace))
            val function =
                WorkspacePath(id, listOf("data", namespace, "function", "load.mcfunction"))
            require(WorkspacePathRules.validateNewFile(function) == null) { "Invalid namespace" }
            val tag =
                WorkspacePath(id, listOf("data", "minecraft", "tags", "function", "load.json"))
            val metadata = WorkspacePath(id, listOf("pack.mcmeta"))
            val tagContent = Json.encode(mapOf("values" to listOf("$namespace:load")))
            return ExternalPack(
                id,
                mapOf(
                    metadata to NewFileTemplates.packMcmeta(profile, description = namespace)
                            .encodeToByteArray(),
                    function to "say Loaded $namespace\n".encodeToByteArray(),
                    tag to "$tagContent\n".encodeToByteArray(),
                ),
            )
        }

        fun open(path: Path): ExternalPack =
            if (Files.isDirectory(path, NOFOLLOW_LINKS)) folder(path) else zip(path)

        fun folder(path: Path): ExternalPack {
            val root = path.toAbsolutePath().normalize()
            require(Files.isDirectory(root, NOFOLLOW_LINKS)) { "Expected pack folder" }
            val policy = PathPolicy(requireNotNull(root.parent))
            val id = requireNotNull(PackId.parse(root.fileName.toString()))
            val pack = Collector(id)
            fun visit(parent: WorkspacePath) {
                Files.newDirectoryStream(policy.resolve(parent)).use { entries ->
                    for (entry in entries) {
                        val name = entry.fileName.toString()
                        if (name.startsWith('.')) continue
                        val child = parent.child(name)
                        val actual = policy.resolve(child)
                        val dir = Files.isDirectory(actual, NOFOLLOW_LINKS)
                        pack.register(child, dir)
                        if (dir) visit(child) else {
                            require(Files.isRegularFile(actual, NOFOLLOW_LINKS)) {
                                "Invalid pack entry: $child"
                            }
                            Files.newInputStream(actual, NOFOLLOW_LINKS).use {
                                pack.read(child, it)
                            }
                        }
                    }
                }
            }
            visit(WorkspacePath.packRoot(id))
            return ExternalPack(id, pack.files)
        }

        fun zip(path: Path): ExternalPack {
            require(Files.isRegularFile(path, NOFOLLOW_LINKS)) { "Expected ZIP file" }
            require(Files.size(path) <= MAX_TOTAL * 2L) { "ZIP file exceeds size limit" }
            val id = requireNotNull(PackId.parse(path.fileName.toString()))
            val pack = Collector(id)
            ZipInputStream(Files.newInputStream(path, NOFOLLOW_LINKS).buffered()).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    val child =
                        requireNotNull(WorkspacePath.parse(id, entry.name.removeSuffix("/"))) {
                            "Unsafe ZIP path"
                        }
                    pack.register(child, entry.isDirectory)
                    if (entry.isDirectory)
                        require(input.read() == -1) { "Unexpected ZIP directory content" }
                    else pack.read(child, input)
                    input.closeEntry()
                }
            }
            return ExternalPack(id, pack.files)
        }

    }

    private class Collector(val id: PackId) {

        val files = linkedMapOf<WorkspacePath, ByteArray>()
        private val entries = mutableSetOf<WorkspacePath>()
        private val prefixes = mutableMapOf<String, Pair<String, Boolean>>()
        private var remaining = MAX_TOTAL

        fun register(path: WorkspacePath, directory: Boolean) {
            require(
                entries.size < MAX_ENTRIES &&
                        path.relative.size in 1..32 &&
                        path.relativeString().length <= 1024
            ) {
                "Too many entries or excessive path length"
            }
            require(entries.add(path)) { "Duplicate pack entry: $path" }
            var prefix = ""
            for ((index, segment) in path.relative.withIndex()) {
                require(!segment.startsWith('.') && segment.none { it in "<>\"|?*" }) {
                    "Unsafe pack path: $path"
                }
                require(!WINDOWS_DEVICE.matches(segment.substringBefore('.'))) {
                    "Reserved filename: $path"
                }
                prefix += "/$segment"
                val value = prefix to (index < path.relative.lastIndex || directory)
                val previous = prefixes.putIfAbsent(prefix.lowercase(), value)
                require(previous == null || previous == value) { "Conflicting pack entry: $path" }
            }
        }

        fun read(path: WorkspacePath, source: InputStream) {
            val bytes = source.bounded(minOf(remaining, MAX_FILE))
            files[path] = bytes
            remaining -= bytes.size
        }

        companion object {

            private val WINDOWS_DEVICE = Regex("(?i)con|prn|aux|nul|com[1-9]|lpt[1-9]")

        }

    }

}
