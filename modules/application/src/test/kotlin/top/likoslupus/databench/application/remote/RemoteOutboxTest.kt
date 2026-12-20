package top.likoslupus.databench.application.remote

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import top.likoslupus.databench.protocol.FrameCodec

class RemoteOutboxTest {

    @Test
    fun preservesChunkOrderWithoutBurstingAboveServerLimitsAfterAStall() {
        val outbox = RemoteOutbox()
        val transfer = FrameCodec.Assembler()
        val delivered = mutableListOf<Long>()
        val receive: (ByteArray) -> Unit = { bytes ->
            transfer.receive(bytes)?.let { delivered.add(it.id) }
        }
        for (request in 1L..9L) {
            val content = ByteArray(if (request == 5L) 800_000 else 2)
            FrameCodec.frames(request, 0L, content).forEach(outbox::enqueue)
        }
        outbox.drain(0, receive)
        outbox.drain(1, receive)
        assertEquals((1L..4L).toList(), delivered)
        outbox.drain(2_000_000_000, receive)
        assertEquals(4, delivered.size)
        outbox.drain(2_050_000_000, receive)
        assertEquals((1L..9L).toList(), delivered)
    }

}
