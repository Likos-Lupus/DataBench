package top.likoslupus.databench.paper

import io.papermc.paper.event.server.ServerResourcesReloadedEvent
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage

internal class PaperReload(
    private val reload: () -> Unit,
    private val clock: () -> Long = System::nanoTime,
) : AutoCloseable {

    private var pending: CompletableFuture<Boolean>? = null
    private var started: Long? = null

    fun request(): CompletionStage<Boolean> {
        val now = clock()
        if (pending != null || started?.let { now - it < 5_000_000_000L } == true) {
            return CompletableFuture.completedFuture(false)
        }
        val result = CompletableFuture<Boolean>()
        pending = result
        started = now
        try {
            reload()
        } catch (exception: Exception) {
            pending = null
            result.completeExceptionally(exception)
        }
        return result
    }

    fun reloaded(cause: ServerResourcesReloadedEvent.Cause) {
        if (cause == ServerResourcesReloadedEvent.Cause.PLUGIN) complete(true)
    }

    fun tick() {
        if (pending != null && clock() - requireNotNull(started) >= 20_000_000_000L) complete(false)
    }

    private fun complete(success: Boolean) {
        val result = pending
        pending = null
        result?.complete(success)
    }

    override fun close() =
        complete(false)

}
