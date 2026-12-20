package top.likoslupus.databench.core.workspace

import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspaceException
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes

class PathPolicy(
    root: Path,
) {

    private val rootPath: Path = try {
        if (Files.isSymbolicLink(root)) throw rejected("symbolic workspace root: $root")
        root.toRealPath()
    } catch (exception: IOException) {
        throw WorkspaceException(
            WorkspaceError.NotFound("workspace root does not exist: $root")
        )
    }

    private val rootKey = inspectRoot().fileKey()

    val realRoot: Path
        get() {
            val current = inspectRoot()
            if (rootKey != null && current.fileKey() != rootKey)
                throw rejected("workspace root changed")
            return rootPath
        }

    private fun inspectRoot(): BasicFileAttributes =
        try {
            val attributes = Files.readAttributes(
                rootPath,
                BasicFileAttributes::class.java,
                LinkOption.NOFOLLOW_LINKS,
            )
            if (!attributes.isDirectory ||
                attributes.isSymbolicLink ||
                rootPath.toRealPath() != rootPath
            ) {
                throw rejected("workspace root must be a directory without symbolic links")
            }
            attributes
        } catch (_: IOException) {
            throw rejected("cannot inspect workspace root")
        }

    fun resolve(path: WorkspacePath): Path =
        resolve(path, requireExisting = true)

    fun resolveForCreate(path: WorkspacePath): Path =
        resolve(path, requireExisting = false)

    fun resolveParent(path: WorkspacePath): Path {
        val parent = path.parent() ?: return realRoot
        return resolve(parent, requireExisting = true)
    }

    fun isInsideRoot(path: Path): Boolean =
        path.normalize().startsWith(rootPath)

    private fun resolve(
        path: WorkspacePath,
        requireExisting: Boolean,
    ): Path {
        val segments = path.segments
        var current = realRoot

        for ((index, segment) in segments.withIndex()) {
            val next = current.resolve(segment)
            val isLast = index == segments.lastIndex
            val exists = Files.exists(next, LinkOption.NOFOLLOW_LINKS)

            if (exists) {
                val attributes = Files.readAttributes(
                    next,
                    BasicFileAttributes::class.java,
                    LinkOption.NOFOLLOW_LINKS,
                )
                if (attributes.isSymbolicLink) {
                    throw rejected("symbolic links are not allowed: $next")
                }
                requireExactCase(current, segment, next)
                current = next
            } else {
                if (requireExisting) {
                    throw WorkspaceException(
                        WorkspaceError.NotFound("path does not exist: ${path}")
                    )
                }
                current = next
            }
        }

        if (!isInsideRoot(current)) {
            throw rejected("path escapes the workspace root: $path")
        }
        return current
    }

    private fun requireExactCase(parent: Path, segment: String, resolved: Path) {
        val actualName = resolved.fileName?.toString() ?: return

        var found = false
        try {
            Files.newDirectoryStream(parent).use { stream ->
                stream.forEach { child ->
                    if (!found && child.fileName.toString() == segment) {
                        found = true
                    }
                }
            }
        } catch (_: IOException) {
            throw rejected("cannot inspect parent directory: $parent")
        }

        if (!found || actualName != segment) {
            throw rejected("path case does not match the filesystem entry: $segment")
        }
    }

    private fun rejected(detail: String): WorkspaceException =
        WorkspaceException(WorkspaceError.PathRejected(detail))

}
