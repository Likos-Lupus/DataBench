package top.likoslupus.databench.workspace

import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.refactor.NamespacePort
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.VersionGuard
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.*
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.charset.StandardCharsets
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes
import java.util.concurrent.*

internal class LocalWorkspaceBackend(
    private val policy: PathPolicy,
    private val catalog: PackCatalog,
    private val backupRoot: Path,
    private val workspaceKey: String,
    private val executor: Executor,
    private val operations: FileOperations = NioFileOperations(),
) : WorkspacePort, NamespacePort {

    private class OpenArchive(
        val path: Path,
        val attributes: BasicFileAttributes,
        val reader: ZipPackReader,
    ) {

        fun matches(target: Path, current: BasicFileAttributes): Boolean =
            path == target && attributes.size() == current.size() &&
                    attributes.lastModifiedTime() == current.lastModifiedTime() &&
                    attributes.fileKey() == current.fileKey()

    }

    private var archive: OpenArchive? = null

    @Synchronized
    private fun <T> withArchive(pack: FileEntry, action: (ZipPackReader) -> T): T {
        if (closed) throw WorkspaceException(WorkspaceError.WorkspaceClosed())
        try {
            val path = policy.resolve(pack.path)
            val attributes = operations.attributes(path)
            val current = archive
            if (current != null && current.matches(path, attributes)) return action(current.reader)
            closeArchive()
            val reader = ZipPackReader(path, pack.path.packId)
            archive = OpenArchive(path, attributes, reader)
            return action(reader)
        } catch (error: IOException) {
            closeArchive()
            throw WorkspaceException(WorkspaceError.Io(error.message))
        }
    }

    @Synchronized
    private fun closeArchive() {
        val current = archive
        archive = null
        current?.reader?.close()
    }

    private val atomicWriter = AtomicFileWriter(operations)
    private val backups = BackupManager(backupRoot, operations = operations)

    @Volatile
    private var closed = false

    @Volatile
    private var cachedPacks: List<FileEntry>? = null

    override fun listRoot(): CompletionStage<List<FileEntry>> =
        submit {
            closeArchive()
            val packs = catalog.listPacks()
            cachedPacks = packs
            packs
        }

    override fun list(path: WorkspacePath): CompletionStage<List<FileEntry>> =
        submit {
            val pack = pack(path)
            if (pack.isZip) {
                return@submit withArchive(pack) { it.list(path) }
            }
            listDirectory(path)
        }

    override fun read(path: WorkspacePath): CompletionStage<FileContent> =
        submit {
            val pack = pack(path)
            if (!WorkspacePathRules.isEditableTextFile(path)) {
                throw WorkspaceException(WorkspaceError.NotAFile("unsupported text file: $path"))
            }
            if (pack.isZip) {
                return@submit withArchive(pack) { it.read(path) }
            }
            readLocal(path)
        }

    override fun write(
        path: WorkspacePath,
        content: ByteArray,
        expected: FileStamp,
    ): CompletionStage<WriteResult> =
        submitResult {
            if (content.size > MAX_FILE_SIZE) {
                return@submitResult failure(WorkspaceError.TooLarge(MAX_FILE_SIZE))
            }
            val pack = pack(path)
            ensureWritable(pack)
            validateTextPath(path)

            val target = policy.resolveForCreate(path)
            val current = stampOf(target)
            if (!VersionGuard.matches(expected, current)) {
                return@submitResult WriteResult.Conflict(current)
            }

            if (!hasSpaceFor(target, content.size.toLong())) {
                return@submitResult failure(WorkspaceError.InsufficientSpace())
            }

            if (current is FileStamp.Present) {
                backups.backup(workspaceKey, path, target)?.let {
                    return@submitResult failure(it)
                }
            }

            when (
                val outcome = atomicWriter.write(
                    target = target,
                    content = content,
                    replace = true,
                    beforeReplace = {
                        if (closed) WorkspaceError.WorkspaceClosed()
                        else {
                            val now = stampOf(target)
                            if (!VersionGuard.matches(expected, now)) WorkspaceError.Conflict()
                            else null
                        }
                    },
                )
            ) {
                AtomicWriteOutcome.Success -> WriteResult.Success(stampOf(target))
                is AtomicWriteOutcome.Failure -> failure(outcome.error)
            }
        }

    override fun create(
        path: WorkspacePath,
        content: ByteArray,
    ): CompletionStage<WriteResult> =
        submitResult {
            if (content.size > MAX_FILE_SIZE) {
                return@submitResult failure(WorkspaceError.TooLarge(MAX_FILE_SIZE))
            }
            val pack = pack(path)
            ensureWritable(pack)
            WorkspacePathRules.validateNewFile(path)?.let {
                return@submitResult failure(WorkspaceError.PathRejected(it))
            }

            val target = policy.resolveForCreate(path)
            if (operations.exists(target)) {
                return@submitResult WriteResult.Conflict(stampOf(target))
            }

            val parent = target.parent
                ?: return@submitResult failure(WorkspaceError.PathRejected("target has no parent"))
            try {
                operations.createDirectories(parent)
            } catch (exception: AccessDeniedException) {
                return@submitResult failure(WorkspaceError.PermissionDenied(exception.message))
            } catch (exception: IOException) {
                return@submitResult failure(WorkspaceError.Io(exception.message))
            }

            if (!hasSpaceFor(target, content.size.toLong())) {
                return@submitResult failure(WorkspaceError.InsufficientSpace())
            }

            when (
                val outcome = atomicWriter.write(
                    target = target,
                    content = content,
                    replace = false,
                    beforeReplace = {
                        if (closed) WorkspaceError.WorkspaceClosed()
                        else if (operations.exists(target)) WorkspaceError.AlreadyExists()
                        else null
                    },
                )
            ) {
                AtomicWriteOutcome.Success -> WriteResult.Success(stampOf(target))
                is AtomicWriteOutcome.Failure -> failure(outcome.error)
            }
        }

    override fun createPack(
        packId: PackId,
        metadata: ByteArray,
    ): CompletionStage<WriteResult> =
        submitResult {
            if (metadata.size > MAX_FILE_SIZE) {
                return@submitResult failure(WorkspaceError.TooLarge(MAX_FILE_SIZE))
            }

            val root = WorkspacePath.packRoot(packId)
            val target = policy.resolveForCreate(root)
            if (operations.exists(target)) {
                return@submitResult WriteResult.Conflict(stampOf(target))
            }

            try {
                operations.createDirectories(target)
            } catch (exception: AccessDeniedException) {
                return@submitResult failure(WorkspaceError.PermissionDenied(exception.message))
            } catch (exception: IOException) {
                return@submitResult failure(WorkspaceError.Io(exception.message))
            }

            val mcmeta = target.resolve("pack.mcmeta")
            when (
                val outcome = atomicWriter.write(
                    target = mcmeta,
                    content = metadata,
                    replace = false,
                )
            ) {
                is AtomicWriteOutcome.Success -> {
                    cachedPacks = null
                    WriteResult.Success(stampOf(mcmeta))
                }

                is AtomicWriteOutcome.Failure -> failure(outcome.error)
            }
        }

    override fun delete(
        path: WorkspacePath,
        expected: FileStamp,
    ): CompletionStage<WriteResult> =
        submitResult {
            val pack = pack(path)
            ensureWritable(pack)
            WorkspacePathRules.validateDelete(path)?.let {
                return@submitResult failure(WorkspaceError.PathRejected(it))
            }

            val target = policy.resolve(path)
            val attributes = operations.attributes(target)
            if (attributes.isDirectory) {
                return@submitResult failure(WorkspaceError.NotAFile("directories are not deleted in P3"))
            }

            val current = stampOf(target)
            if (!VersionGuard.matches(expected, current)) {
                return@submitResult WriteResult.Conflict(current)
            }
            backups.backup(workspaceKey, path, target)?.let {
                return@submitResult failure(it)
            }
            try {
                if (closed) return@submitResult failure(WorkspaceError.WorkspaceClosed())
                val beforeDelete = stampOf(policy.resolve(path))
                if (!VersionGuard.matches(expected, beforeDelete))
                    return@submitResult WriteResult.Conflict(beforeDelete)
                if (!operations.deleteIfExists(target))
                    return@submitResult WriteResult.Conflict(FileStamp.Absent)
                WriteResult.Success(FileStamp.Absent)
            } catch (exception: AccessDeniedException) {
                failure(WorkspaceError.PermissionDenied(exception.message))
            } catch (exception: IOException) {
                failure(WorkspaceError.Io(exception.message))
            }
        }

    override fun rename(
        source: WorkspacePath,
        target: WorkspacePath,
        expected: FileStamp,
    ): CompletionStage<WriteResult> =
        submitResult {
            if (source.packId != target.packId) {
                return@submitResult failure(WorkspaceError.PathRejected("rename must stay in one pack"))
            }
            val pack = pack(source)
            ensureWritable(pack)
            WorkspacePathRules.validateRename(source)?.let {
                return@submitResult failure(WorkspaceError.PathRejected(it))
            }
            WorkspacePathRules.validateNewFile(target)?.let {
                return@submitResult failure(WorkspaceError.PathRejected(it))
            }

            val sourcePath = policy.resolve(source)
            val targetPath = policy.resolveForCreate(target)
            if (operations.exists(targetPath)) {
                return@submitResult WriteResult.Conflict(stampOf(targetPath))
            }
            val current = stampOf(sourcePath)
            if (!VersionGuard.matches(expected, current)) {
                return@submitResult WriteResult.Conflict(current)
            }
            backups.backup(workspaceKey, source, sourcePath)?.let {
                return@submitResult failure(it)
            }

            operations.createDirectories(targetPath.parent)
            if (closed) return@submitResult failure(WorkspaceError.WorkspaceClosed())
            val beforeMove = stampOf(policy.resolve(source))
            if (!VersionGuard.matches(expected, beforeMove))
                return@submitResult WriteResult.Conflict(beforeMove)
            try {
                operations.move(
                    sourcePath,
                    policy.resolveForCreate(target),
                    atomic = false,
                    replace = false,
                )
            } catch (_: FileAlreadyExistsException) {
                return@submitResult WriteResult.Conflict(stampOf(targetPath))
            }
            WriteResult.Success(beforeMove)
        }

    override fun inspectNamespace(
        source: WorkspacePath,
        target: WorkspacePath,
    ): CompletionStage<Map<WorkspacePath, FileStamp>> =
        submit { namespaceFiles(source, target) }

    override fun moveNamespace(
        source: WorkspacePath,
        target: WorkspacePath,
        expected: Map<WorkspacePath, FileStamp>,
    ): CompletionStage<WriteResult> =
        submitResult {
            if (namespaceFiles(source, target) != expected)
                return@submitResult failure(WorkspaceError.Conflict())
            for (path in expected.keys) {
                if (closed) return@submitResult failure(WorkspaceError.WorkspaceClosed())
                backups.backup(workspaceKey, path, policy.resolve(path))?.let {
                    return@submitResult failure(it)
                }
            }
            if (namespaceFiles(source, target) != expected)
                return@submitResult failure(WorkspaceError.Conflict())
            if (closed) return@submitResult failure(WorkspaceError.WorkspaceClosed())
            operations.move(
                policy.resolve(source),
                policy.resolveForCreate(target),
                atomic = false,
                replace = false,
            )
            WriteResult.Success(FileStamp.Absent)
        }

    private fun namespaceFiles(
        source: WorkspacePath,
        target: WorkspacePath,
    ): Map<WorkspacePath, FileStamp> {
        require(source.packId == target.packId && source != target)
        for (path in listOf(source, target)) {
            require(
                path.relative.size == 2 && path.relative.first() == "data" &&
                        path.relative.last().matches(Regex("[a-z0-9_.-]+"))
            ) { "Invalid namespace: $path" }
        }
        ensureWritable(pack(source))
        if (operations.exists(policy.resolveForCreate(target))) {
            throw WorkspaceException(
                WorkspaceError.AlreadyExists("Namespace already exists: $target")
            )
        }
        val files = linkedMapOf<WorkspacePath, FileStamp>()
        var count = 0
        fun walk(path: WorkspacePath) {
            require(path.relative.size <= 64) { "Namespace depth limit exceeded: $path" }
            val root = policy.resolve(path)
            for (child in operations.list(root).sorted()) {
                if (closed) throw WorkspaceException(WorkspaceError.WorkspaceClosed())
                require(++count <= 20_000) { "Namespace entry limit exceeded" }
                val attr = operations.attributes(child)
                val next = path.child(child.fileName.toString())
                if (attr.isSymbolicLink || (!attr.isDirectory && !attr.isRegularFile)) {
                    throw WorkspaceException(
                        WorkspaceError.PathRejected("Unsupported namespace entry: $next")
                    )
                }
                if (!Files.isWritable(child))
                    throw WorkspaceException(WorkspaceError.ReadOnly("Read-only: $next"))
                if (attr.isDirectory) walk(next) else files[next] = stampOf(policy.resolve(next))
            }
        }
        walk(source)
        return files
    }

    override fun close() {
        closed = true
        closeArchive()
    }

    private fun listDirectory(path: WorkspacePath): List<FileEntry> {
        val target = policy.resolve(path)
        val attributes = operations.attributes(target)
        if (!attributes.isDirectory) {
            throw WorkspaceException(WorkspaceError.NotADirectory("not a directory: $path"))
        }

        return operations.list(target)
                .asSequence()
                .mapNotNull { child ->
                    try {
                        val childAttributes = operations.attributes(child)
                        if (childAttributes.isSymbolicLink) return@mapNotNull null
                        val name = child.fileName.toString()
                        if (name.startsWith(".databench-") && name.endsWith(".tmp")) {
                            return@mapNotNull null
                        }
                        val childPath = WorkspacePath(path.packId, path.relative + name)
                        FileEntry(
                            path = childPath,
                            name = name,
                            kind = if (childAttributes.isDirectory) EntryKind.DIRECTORY else EntryKind.FILE,
                            readOnly = !Files.isWritable(child),
                            size = if (childAttributes.isDirectory) 0L else childAttributes.size(),
                            lastModifiedMillis = childAttributes.lastModifiedTime().toMillis(),
                        )
                    } catch (_: Exception) {
                        null
                    }
                }
                .sortedWith(
                    compareBy<FileEntry> { !it.isDirectory }
                            .thenBy { it.name.lowercase(java.util.Locale.ROOT) }
                            .thenBy { it.name }
                )
                .toList()
    }

    private fun readLocal(path: WorkspacePath): FileContent {
        val target = policy.resolve(path)
        val before = operations.attributes(target)
        if (before.isDirectory) {
            throw WorkspaceException(WorkspaceError.NotAFile("not a file: $path"))
        }
        if (before.size() > MAX_FILE_SIZE) {
            throw WorkspaceException(WorkspaceError.TooLarge(MAX_FILE_SIZE))
        }

        val bytes = try {
            operations.readAll(target, MAX_FILE_SIZE)
        } catch (exception: SizeLimitExceeded) {
            throw WorkspaceException(WorkspaceError.TooLarge(MAX_FILE_SIZE))
        }
        val after = operations.attributes(target)
        if (
            before.size() != after.size() ||
            before.lastModifiedTime() != after.lastModifiedTime()
        ) {
            throw WorkspaceException(WorkspaceError.Conflict("file changed while it was being read"))
        }

        return FileContent(
            path = path,
            text = decodeUtf8(bytes),
            stamp = FileStamp.Present(
                size = bytes.size.toLong(),
                modifiedAtMillis = after.lastModifiedTime().toMillis(),
                sha256 = sha256(bytes),
            ),
            readOnly = !Files.isWritable(target),
        )
    }

    private fun stampOf(target: Path): FileStamp {
        if (!operations.exists(target)) return FileStamp.Absent
        val attributes = operations.attributes(target)
        if (attributes.isDirectory) return FileStamp.Absent
        if (attributes.size() > MAX_FILE_SIZE) {
            throw WorkspaceException(WorkspaceError.TooLarge(MAX_FILE_SIZE))
        }
        val bytes = try {
            operations.readAll(target, MAX_FILE_SIZE)
        } catch (_: SizeLimitExceeded) {
            throw WorkspaceException(WorkspaceError.TooLarge(MAX_FILE_SIZE))
        }
        return FileStamp.Present(
            size = bytes.size.toLong(),
            modifiedAtMillis = attributes.lastModifiedTime().toMillis(),
            sha256 = sha256(bytes),
        )
    }

    private fun pack(path: WorkspacePath): FileEntry {
        val packs = cachedPacks ?: catalog.listPacks().also { cachedPacks = it }
        return packs.firstOrNull { it.path.packId == path.packId }
            ?: throw WorkspaceException(WorkspaceError.NotFound("pack not found: ${path.packId.value}"))
    }

    private fun ensureWritable(pack: FileEntry) {
        if (pack.isZip || pack.readOnly) {
            throw WorkspaceException(WorkspaceError.ReadOnly("pack is read-only: ${pack.name}"))
        }
    }

    private fun validateTextPath(path: WorkspacePath) {
        if (!WorkspacePathRules.isEditableTextFile(path)) {
            throw WorkspaceException(WorkspaceError.NotAFile("unsupported text file: $path"))
        }
    }

    private fun hasSpaceFor(target: Path, incomingBytes: Long): Boolean {
        val parent = target.parent ?: return false
        val available = operations.usableSpace(parent)
        if (available <= 0L) return true
        val existing = if (operations.exists(target)) operations.size(target) else 0L
        return available > incomingBytes + existing
    }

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

    private fun sha256(bytes: ByteArray): String = ZipPackReader.sha256(bytes)

    private fun failure(error: WorkspaceError): WriteResult =
        WriteResult.Failure(error)

    private fun Throwable.asWorkspaceFailure(): WorkspaceError =
        when (this) {
            is AccessDeniedException -> WorkspaceError.PermissionDenied(message)
            is NoSuchFileException -> WorkspaceError.NotFound(message)
            is FileAlreadyExistsException -> WorkspaceError.AlreadyExists(message)
            else -> WorkspaceError.Io(message)
        }

    private fun <T> submit(block: () -> T): CompletionStage<T> {
        return try {
            CompletableFuture.supplyAsync(
                {
                    if (closed) throw WorkspaceException(WorkspaceError.WorkspaceClosed())
                    block()
                },
                executor,
            )
        } catch (_: RejectedExecutionException) {
            val error = if (closed) {
                WorkspaceError.WorkspaceClosed()
            } else {
                WorkspaceError.Io("Workspace I/O queue is full")
            }
            CompletableFuture.failedFuture(WorkspaceException(error))
        }
    }

    private fun submitResult(block: () -> WriteResult): CompletionStage<WriteResult> =
        submit(block).exceptionally { exception ->
            val cause = (exception as? CompletionException)?.cause ?: exception
            failure((cause as? WorkspaceException)?.error ?: cause.asWorkspaceFailure())
        }

    companion object {

        const val MAX_FILE_SIZE: Long = 8L * 1024L * 1024L

    }

}
