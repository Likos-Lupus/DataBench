package top.likoslupus.databench.language.api

import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

fun interface CancellationToken {

    fun isCancellationRequested(): Boolean

    fun throwIfCancelled() {
        if (isCancellationRequested()) {
            throw CancellationException("language analysis was cancelled")
        }
    }

    companion object {

        val NONE: CancellationToken = CancellationToken { false }

    }

}

class CancellationSource {

    private val cancelled = AtomicBoolean(false)

    val token: CancellationToken = CancellationToken { cancelled.get() }

    val isCancelled: Boolean
        get() = cancelled.get()

    fun cancel() {
        cancelled.set(true)
    }

}
