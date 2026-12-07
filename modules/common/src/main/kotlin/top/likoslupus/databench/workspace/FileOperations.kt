package top.likoslupus.databench.workspace

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.*
import java.nio.file.attribute.BasicFileAttributes

internal interface FileOperations {

    fun exists(path: Path): Boolean

    fun attributes(path: Path): BasicFileAttributes

    fun readAll(path: Path, limit: Long): ByteArray

    fun writeAndForce(path: Path, bytes: ByteArray)

    fun createTempFile(parent: Path, prefix: String, suffix: String): Path

    fun move(source: Path, target: Path, atomic: Boolean, replace: Boolean)

    fun deleteIfExists(path: Path): Boolean

    fun createDirectories(path: Path)

    fun list(path: Path): List<Path>

    fun copy(source: Path, target: Path)

    fun size(path: Path): Long

    fun usableSpace(path: Path): Long

}

internal class NioFileOperations : FileOperations {

    override fun exists(path: Path): Boolean =
        Files.exists(path, LinkOption.NOFOLLOW_LINKS)

    override fun attributes(path: Path): BasicFileAttributes =
        Files.readAttributes(
            path,
            BasicFileAttributes::class.java,
            LinkOption.NOFOLLOW_LINKS,
        )

    override fun readAll(path: Path, limit: Long): ByteArray {
        val output = ByteArrayOutputStream()
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(8192)
            var total = 0L
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                total += read
                if (total > limit) {
                    throw SizeLimitExceeded(limit)
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    override fun writeAndForce(path: Path, bytes: ByteArray) {
        FileChannel.open(
            path,
            StandardOpenOption.WRITE,
            StandardOpenOption.TRUNCATE_EXISTING,
        ).use { channel ->
            val buffer = ByteBuffer.wrap(bytes)
            while (buffer.hasRemaining()) {
                channel.write(buffer)
            }
            channel.force(true)
        }
    }

    override fun createTempFile(
        parent: Path,
        prefix: String,
        suffix: String
    ): Path =
        Files.createTempFile(parent, prefix, suffix)

    override fun move(
        source: Path,
        target: Path,
        atomic: Boolean,
        replace: Boolean
    ) {
        val options = buildList {
            if (atomic) add(StandardCopyOption.ATOMIC_MOVE)
            if (replace) add(StandardCopyOption.REPLACE_EXISTING)
        }.toTypedArray()
        if (options.isEmpty()) {
            Files.move(source, target)
        } else {
            Files.move(source, target, *options)
        }
    }

    override fun deleteIfExists(path: Path): Boolean =
        Files.deleteIfExists(path)

    override fun createDirectories(path: Path) {
        Files.createDirectories(path)
    }

    override fun list(path: Path): List<Path> =
        Files.newDirectoryStream(path).use { stream -> stream.toList() }

    override fun copy(source: Path, target: Path) {
        Files.copy(
            source,
            target,
            StandardCopyOption.REPLACE_EXISTING,
            StandardCopyOption.COPY_ATTRIBUTES,
        )
    }

    override fun size(path: Path): Long =
        Files.size(path)

    override fun usableSpace(path: Path): Long =
        try {
            Files.getFileStore(path).usableSpace
        } catch (_: Exception) {
            0L
        }

}

internal class SizeLimitExceeded(
    val limit: Long,
) : IOException("file exceeds $limit bytes")
