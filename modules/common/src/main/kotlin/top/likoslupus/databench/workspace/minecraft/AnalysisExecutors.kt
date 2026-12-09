package top.likoslupus.databench.workspace.minecraft

import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadFactory
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

internal object AnalysisExecutors {

    fun create(
        threadPrefix: String,
        queueCapacity: Int = DEFAULT_QUEUE_CAPACITY,
        maxThreads: Int = defaultThreads(),
    ): ThreadPoolExecutor {
        require(queueCapacity > 0) { "queueCapacity must be positive" }
        require(maxThreads > 0) { "maxThreads must be positive" }
        return ThreadPoolExecutor(
            maxThreads,
            maxThreads,
            0L,
            TimeUnit.MILLISECONDS,
            ArrayBlockingQueue(queueCapacity),
            NamedThreadFactory(threadPrefix),
            ThreadPoolExecutor.AbortPolicy(),
        )
    }

    fun defaultThreads(): Int =
        (Runtime.getRuntime().availableProcessors() / 2).coerceIn(1, 2)

    private const val DEFAULT_QUEUE_CAPACITY = 64

    private class NamedThreadFactory(
        private val prefix: String,
    ) : ThreadFactory {

        private val counter = AtomicInteger(1)

        override fun newThread(runnable: Runnable): Thread =
            Thread(runnable, "$prefix${counter.getAndIncrement()}").apply {
                isDaemon = true
                priority = Thread.NORM_PRIORITY - 1
            }

    }

}
