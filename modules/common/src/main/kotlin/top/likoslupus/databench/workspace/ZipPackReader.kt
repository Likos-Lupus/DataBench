package top.likoslupus.databench.workspace

import top.likoslupus.databench.core.workspace.model.*
import top.likoslupus.databench.workspace.LocalWorkspaceBackend.Companion.MAX_FILE_SIZE
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.Path
import java.util.*
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal class ZipPackReader(
    archive: Path,
    private val packId: PackId,
) : AutoCloseable {

    private val zip = ZipFile(archive.toFile())
    private var directory: TreeMap<String, ZipEntry>? = null
    private val buffer = ByteArray(8192)

    private fun directory(): TreeMap<String, ZipEntry> {
        directory?.let { return it }
        val files = TreeMap<String, ZipEntry>()
        var count = 0
        for (entry in zip.entries()) {
            if (entry.isDirectory) continue
            if (++count > MAX_ZIP_ENTRIES) {
                throw WorkspaceException(
                    WorkspaceError.TooLarge(MAX_ZIP_ENTRIES.toLong(), "ZIP has too many entries")
                )
            }
            files[entry.name] = entry
        }
        directory = files
        return files
    }

    override fun close() = zip.close()

    fun list(path: WorkspacePath): List<FileEntry> {
        val prefix = if (path.relative.isEmpty()) "" else path.relativeString() + "/"
        val children = LinkedHashMap<String, FileEntry>()
        for (entry in directory().tailMap(prefix).values) {
            val name = entry.name
            if (!name.startsWith(prefix)) break
            val remainder = name.substring(prefix.length)
            if (remainder.isEmpty()) continue

            val separator = remainder.indexOf('/')
            val childName = if (separator >= 0) remainder.substring(
                0,
                separator
            ) else remainder
            if (separator >= 0 && childName in children) continue
            val childRelative = path.relative + childName
            if (!isValidRelative(childRelative)) continue

            if (separator >= 0) {
                val childPath = WorkspacePath(packId, childRelative)
                children.putIfAbsent(
                    childName,
                    FileEntry(
                        path = childPath,
                        name = childName,
                        kind = EntryKind.DIRECTORY,
                        packKind = null,
                        readOnly = true,
                        lastModifiedMillis = entry.time,
                    )
                )
            } else {
                val childPath = WorkspacePath(packId, childRelative)
                children[childName] = FileEntry(
                    path = childPath,
                    name = childName,
                    kind = EntryKind.FILE,
                    readOnly = true,
                    size = entry.size.coerceAtLeast(0),
                    lastModifiedMillis = entry.time,
                )
            }
        }
        return children.values.toList()
    }

    fun read(path: WorkspacePath): FileContent {
        if (path.isPackRoot) {
            throw WorkspaceException(WorkspaceError.NotAFile("pack root is not a file"))
        }
        val name = path.relative.joinToString("/")
        val entry = zip.getEntry(name)
            ?: throw WorkspaceException(WorkspaceError.NotFound("ZIP entry not found: $name"))
        if (entry.isDirectory) {
            throw WorkspaceException(WorkspaceError.NotAFile("ZIP entry is a directory: $name"))
        }
        if (entry.size > MAX_FILE_SIZE) {
            throw WorkspaceException(
                WorkspaceError.TooLarge(MAX_FILE_SIZE, "file is too large")
            )
        }

        val bytes = zip.getInputStream(entry).use { input ->
            val output = ByteArrayOutputStream()
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > MAX_FILE_SIZE) {
                    throw WorkspaceException(
                        WorkspaceError.TooLarge(MAX_FILE_SIZE, "file is too large")
                    )
                }
                output.write(buffer, 0, read)
            }
            output.toByteArray()
        }

        return FileContent(
            path = path,
            text = decodeUtf8(bytes),
            stamp = FileStamp.Present(
                size = bytes.size.toLong(),
                modifiedAtMillis = entry.time,
                sha256 = sha256(bytes),
            ),
            readOnly = true,
        )
    }

    private fun isValidRelative(segments: List<String>): Boolean =
        segments.isNotEmpty() && WorkspacePath.parse(packId, segments.joinToString("/")) != null

    private fun decodeUtf8(bytes: ByteArray): String {
        val decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
        return try {
            decoder.decode(ByteBuffer.wrap(bytes)).toString()
        } catch (exception: CharacterCodingException) {
            throw WorkspaceException(WorkspaceError.InvalidUtf8(exception.message))
        }
    }

    companion object {

        private const val MAX_ZIP_ENTRIES = 20_000

        fun sha256(bytes: ByteArray): String {
            val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes)
            return HexFormat.of().formatHex(digest)
        }

        fun modifiedAt(entry: ZipEntry): Long =
            entry.time

    }

}
