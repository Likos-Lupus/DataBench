package top.likoslupus.databench.bootstrap

import net.minecraft.client.Minecraft
import top.likoslupus.databench.application.usecase.*
import top.likoslupus.databench.client.input.MinecraftClipboard
import top.likoslupus.databench.client.screen.DataBenchScreen
import top.likoslupus.databench.client.screen.WorkspaceUnavailableScreen
import top.likoslupus.databench.presentation.state.WorkspaceUiState
import top.likoslupus.databench.presentation.workbench.WorkbenchIntent
import top.likoslupus.databench.presentation.workbench.WorkbenchUseCases
import top.likoslupus.databench.presentation.workbench.WorkbenchViewModel
import top.likoslupus.databench.settings.JsonWorkbenchSettingsStore
import top.likoslupus.databench.workspace.minecraft.WorkspaceHandle
import top.likoslupus.databench.workspace.minecraft.WorkspaceManager
import top.likoslupus.databench.workspace.minecraft.WorkspaceOpenResult
import java.util.concurrent.atomic.AtomicBoolean

object DataBenchBootstrap {

    private val initialized = AtomicBoolean(false)
    private var manager: WorkspaceManager? = null
    private var handle: WorkspaceHandle? = null
    private var viewModel: WorkbenchViewModel? = null
    private var generation: Long = 0L

    fun initialize() {
        if (initialized.compareAndSet(false, true)) {
            println("DATABENCH_BOOTSTRAP initialized=true")
        }
    }

    fun tick(minecraft: Minecraft) {
        val current = viewModel ?: return
        val workspace = current.state.workspace
        if (workspace is WorkspaceUiState.Invalidated) return
        val workspaceHandle = handle ?: return
        if (!workspaceHandle.isValid() || !workspaceHandle.server.isRunning) {
            current.invalidate()
            manager?.invalidate()
            handle = null
        }
    }

    fun openEditor(minecraft: Minecraft) {
        val workspaceManager = manager
            ?: WorkspaceManager(minecraft).also { manager = it }

        when (val result = workspaceManager.open()) {
            is WorkspaceOpenResult.Available -> {
                val current = viewModel
                val session = if (
                    current != null &&
                    handle === result.handle &&
                    current.state.workspace !is WorkspaceUiState.Invalidated
                ) {
                    current
                } else {
                    createViewModel(minecraft, result.handle).also {
                        viewModel = it
                        handle = result.handle
                        it.dispatch(WorkbenchIntent.RefreshWorkspace)
                    }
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
        viewModel?.invalidate()
        viewModel = null
        handle = null
        manager?.invalidate()
    }

    fun onWorldLeft() {
        viewModel?.invalidate()
        viewModel = null
        handle = null
        manager?.invalidate()
    }

    fun shutdown() {
        viewModel?.invalidate()
        viewModel = null
        handle = null
        manager?.shutdown()
        manager = null
    }

    private fun createViewModel(
        minecraft: Minecraft,
        workspaceHandle: WorkspaceHandle,
    ): WorkbenchViewModel {
        val port = workspaceHandle.backend
        val listDataPacks = ListDataPacks(port)
        val openDocument = OpenDocument(port)
        val saveDocument = SaveDocument(port)
        val useCases = WorkbenchUseCases(
            refreshWorkspace = RefreshWorkspace(listDataPacks, port),
            listDirectory = ListDirectory(port),
            openDocument = openDocument,
            revertDocument = RevertDocument(openDocument),
            saveAllDocuments = SaveAllDocuments(saveDocument),
            createFile = CreateFile(port),
            createDataPack = CreateDataPack(port),
            renameFile = RenameFile(port),
            deleteFile = DeleteFile(port),
        )
        val settingsStore = JsonWorkbenchSettingsStore(
            minecraft.gameDirectory.toPath()
                    .resolve("databench")
                    .resolve("settings.json"),
            workspaceHandle.executor,
        )
        return WorkbenchViewModel(
            generation = ++generation,
            clientExecutor = { runnable -> minecraft.execute(runnable) },
            clipboard = MinecraftClipboard(minecraft),
            useCases = useCases,
            initialSettings = settingsStore.load(),
            settingsStore = settingsStore,
        )
    }

}
