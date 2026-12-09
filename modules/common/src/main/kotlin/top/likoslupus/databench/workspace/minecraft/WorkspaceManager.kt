package top.likoslupus.databench.workspace.minecraft

import net.minecraft.client.Minecraft
import net.minecraft.client.server.IntegratedServer
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.workspace.LocalWorkspaceBackend
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.*
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.ThreadFactory
import java.util.concurrent.atomic.AtomicInteger

class WorkspaceHandle internal constructor(
    val id: String,
    val server: IntegratedServer,
    val root: Path,
    val backend: WorkspacePort,
    val executor: ExecutorService,
    val analysisExecutor: ExecutorService,
) : AutoCloseable {

    @Volatile
    var closed: Boolean = false
        private set

    fun isValid(): Boolean =
        !closed && server.isRunning && !server.isStopped

    override fun close() {
        if (closed) return
        closed = true
        backend.close()
        executor.shutdownNow()
        analysisExecutor.shutdownNow()
    }

}

sealed interface WorkspaceOpenResult {

    data class Available(val handle: WorkspaceHandle) : WorkspaceOpenResult

    data object NoWorld : WorkspaceOpenResult

    data object RemoteServer : WorkspaceOpenResult

    data class Unavailable(val error: WorkspaceError) : WorkspaceOpenResult

}

class WorkspaceManager(
    private val minecraft: Minecraft,
) {

    @Volatile
    private var active: WorkspaceHandle? = null

    fun current(): WorkspaceHandle? =
        active?.takeIf { it.isValid() }

    fun open(): WorkspaceOpenResult {
        val available = when (val resolution = WorldWorkspaceResolver.resolve(minecraft)) {
            is WorkspaceResolution.Available -> resolution
            WorkspaceResolution.NoWorld -> return WorkspaceOpenResult.NoWorld
            WorkspaceResolution.RemoteServer -> return WorkspaceOpenResult.RemoteServer
            is WorkspaceResolution.Unavailable -> return WorkspaceOpenResult.Unavailable(resolution.error)
        }

        val existing = active
        if (
            existing != null &&
            existing.server === available.server &&
            existing.root == available.root &&
            existing.isValid()
        ) {
            return WorkspaceOpenResult.Available(existing)
        }

        invalidate()

        return try {
            Files.createDirectories(available.root)
            val policy = PathPolicy(available.root)
            val executor = Executors.newSingleThreadExecutor(WorkerThreadFactory("DataBench-Workspace-"))
            val analysisExecutor = try {
                AnalysisExecutors.create("DataBench-Language-")
            } catch (exception: Exception) {
                executor.shutdownNow()
                throw exception
            }
            val key = workspaceKey(available.root)
            val catalog = PackScanner(available.root, available.validator)
            val backend = try {
                LocalWorkspaceBackend(
                    policy = policy,
                    catalog = catalog,
                    backupRoot = minecraft.gameDirectory.toPath()
                            .resolve("databench")
                            .resolve("backups"),
                    workspaceKey = key,
                    executor = executor,
                )
            } catch (exception: Exception) {
                executor.shutdownNow()
                analysisExecutor.shutdownNow()
                throw exception
            }
            val handle = WorkspaceHandle(
                id = UUID.randomUUID().toString(),
                server = available.server,
                root = available.root,
                backend = backend,
                executor = executor,
                analysisExecutor = analysisExecutor,
            )
            active = handle
            WorkspaceOpenResult.Available(handle)
        } catch (exception: Exception) {
            WorkspaceOpenResult.Unavailable(
                WorkspaceError.Io(exception.message)
            )
        }
    }

    fun invalidate() {
        active?.close()
        active = null
    }

    fun shutdown() {
        invalidate()
    }

    private fun workspaceKey(root: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
                .digest(root.toAbsolutePath().normalize().toString().toByteArray())
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private class WorkerThreadFactory(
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
