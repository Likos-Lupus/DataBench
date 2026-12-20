package top.likoslupus.databench.application.remote

import top.likoslupus.databench.protocol.FrameCodec
import java.util.concurrent.ArrayBlockingQueue

class RemoteOutbox {

    private val frames = ArrayBlockingQueue<ByteArray>(768)
    private var lastDrain: Long? = null
    private var lastRequest: Long? = null

    fun enqueue(frame: ByteArray) {
        check(frames.offer(frame)) { "Workspace send queue full" }
    }

    fun drain(nowNanos: Long, send: (ByteArray) -> Unit) {
        val last = lastDrain
        if (last != null && nowNanos - last < 40_000_000L) return
        lastDrain = nowNanos
        var requests = 0
        repeat(24) {
            val frame = frames.peek() ?: return
            val id = requireNotNull(FrameCodec.requestId(frame))
            if (id != lastRequest && ++requests > 4) return
            lastRequest = id
            send(frames.remove())
        }
    }

}
