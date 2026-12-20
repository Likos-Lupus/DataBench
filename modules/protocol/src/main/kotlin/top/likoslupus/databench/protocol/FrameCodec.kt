package top.likoslupus.databench.protocol

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.security.MessageDigest

data class Transfer(val id: Long, val session: Long, val payload: ByteArray)

object FrameCodec {

    private const val MAGIC = 0x44425753
    private const val HEADER = 64
    private const val CHUNK = WorkspaceProtocol.MAX_FRAME - HEADER

    fun frames(id: Long, session: Long, message: ByteArray): Sequence<ByteArray> {
        require(id > 0 && message.size in 1..WorkspaceProtocol.MAX_MESSAGE)
        val checksum = checksum(message)
        return (message.indices step CHUNK).asSequence().map { offset ->
            val size = minOf(CHUNK, message.size - offset)
            ByteBuffer.allocate(HEADER + size)
                    .putInt(MAGIC)
                    .putInt(WorkspaceProtocol.VERSION)
                    .putLong(id)
                    .putLong(session)
                    .putInt(offset)
                    .putInt(message.size)
                    .put(checksum)
                    .put(message, offset, size)
                    .array()
        }
    }

    fun requestId(frame: ByteArray): Long? =
        if (frame.size < HEADER) null else ByteBuffer.wrap(frame).getLong(8).takeIf { it > 0 }

    private fun checksum(bytes: ByteArray) =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    class Assembler(
        private val clock: () -> Long = System::nanoTime,
    ) {

        private var pending: Pending? = null

        private class Pending(
            val id: Long,
            val session: Long,
            val total: Int,
            val checksum: ByteArray,
            val began: Long,
            val data: ByteArrayOutputStream = ByteArrayOutputStream(),
        )

        fun clear() {
            pending = null
        }

        fun receive(frame: ByteArray): Transfer? {
            val prior = pending
            clear()
            require(frame.size in HEADER + 1..WorkspaceProtocol.MAX_FRAME)
            val input = ByteBuffer.wrap(frame)
            require(input.int == MAGIC)
            if (input.int != WorkspaceProtocol.VERSION) {
                throw ProtocolException(RemoteError.UNSUPPORTED)
            }
            val id = input.long
            val session = input.long
            val offset = input.int
            val total = input.int
            val digest = ByteArray(32).also { input.get(it) }
            require(id > 0 && total in 1..WorkspaceProtocol.MAX_MESSAGE && offset in 0..<total)
            require(input.remaining() == minOf(total - offset, CHUNK))
            val now = clock()
            val transfer = if (offset == 0) {
                Pending(id, session, total, digest, now)
            } else {
                requireNotNull(prior).also {
                    require(now - it.began < 15_000_000_000L)
                    require(it.id == id && it.session == session && it.total == total)
                    require(it.checksum.contentEquals(digest) && it.data.size() == offset)
                }
            }
            transfer.data.write(frame, HEADER, input.remaining())
            if (transfer.data.size() < total) {
                pending = transfer
                return null
            }
            val result = transfer.data.toByteArray()
            if (!checksum(result).contentEquals(digest)) {
                throw ProtocolException(RemoteError.CHECKSUM)
            }
            return Transfer(id, session, result)
        }

    }

}
