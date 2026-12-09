package top.likoslupus.databench.workspace.minecraft

import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit

class AnalysisExecutorsTest {

    @Test
    fun queueIsBoundedAndShutdownStopsThreads() {
        val executor = AnalysisExecutors.create(
            threadPrefix = "DataBench-Test-Language-",
            queueCapacity = 1,
            maxThreads = 1,
        )
        val gate = CountDownLatch(1)
        executor.execute { gate.await(10, TimeUnit.SECONDS) }
        executor.execute { gate.await(10, TimeUnit.SECONDS) }

        assertThrows(RejectedExecutionException::class.java) {
            executor.execute { }
        }

        gate.countDown()
        executor.shutdownNow()
        assertTrue(executor.awaitTermination(10, TimeUnit.SECONDS))
    }

}
