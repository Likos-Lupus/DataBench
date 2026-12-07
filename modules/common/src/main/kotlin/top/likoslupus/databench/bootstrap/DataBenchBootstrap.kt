package top.likoslupus.databench.bootstrap

import net.minecraft.client.Minecraft
import top.likoslupus.databench.client.screen.DataBenchScreen
import top.likoslupus.databench.client.screen.WorkspaceUnavailableScreen
import top.likoslupus.databench.client.session.WorkspaceSession
import top.likoslupus.databench.workspace.minecraft.WorkspaceManager
import top.likoslupus.databench.workspace.minecraft.WorkspaceOpenResult
import java.util.concurrent.atomic.AtomicBoolean

object DataBenchBootstrap {

    private val initialized = AtomicBoolean(false)
    private var manager: WorkspaceManager? = null
    private var workspaceSession: WorkspaceSession? = null

    fun initialize() {
        if (initialized.compareAndSet(false, true)) {
            println("DATABENCH_BOOTSTRAP initialized=true")
        }
    }

    fun tick(minecraft: Minecraft) {
        val session = workspaceSession ?: return
        if (session.valid && !session.handle.isValid()) {
            session.invalidate()
            manager?.invalidate()
        }
    }

    fun openEditor(minecraft: Minecraft) {
        val workspaceManager = manager
            ?: WorkspaceManager(minecraft).also { manager = it }

        when (val result = workspaceManager.open()) {
            is WorkspaceOpenResult.Available -> {
                val session = workspaceSession
                        ?.takeIf { it.handle === result.handle && it.valid }
                    ?: WorkspaceSession(
                        handle = result.handle,
                        clientExecutor = java.util.concurrent.Executor { runnable ->
                            minecraft.execute(runnable)
                        },
                    ).also {
                        workspaceSession = it
                        it.loadRoot()
                    }
                minecraft.setScreen(DataBenchScreen(session))
            }

            WorkspaceOpenResult.NoWorld -> minecraft.setScreen(
                WorkspaceUnavailableScreen(WorkspaceUnavailableScreen.Reason.NO_WORLD)
            )

            WorkspaceOpenResult.RemoteServer -> minecraft.setScreen(
                WorkspaceUnavailableScreen(WorkspaceUnavailableScreen.Reason.REMOTE_SERVER)
            )

            is WorkspaceOpenResult.Unavailable -> minecraft.setScreen(
                WorkspaceUnavailableScreen(
                    WorkspaceUnavailableScreen.Reason.ERROR,
                    result.error.detail ?: result.error::class.java.simpleName,
                )
            )
        }
    }

    fun onWorldJoined() {
        workspaceSession?.invalidate()
        workspaceSession = null
        manager?.invalidate()
    }

    fun onWorldLeft() {
        workspaceSession?.invalidate()
        workspaceSession = null
        manager?.invalidate()
    }

    fun shutdown() {
        workspaceSession?.invalidate()
        workspaceSession = null
        manager?.shutdown()
        manager = null
    }

}
