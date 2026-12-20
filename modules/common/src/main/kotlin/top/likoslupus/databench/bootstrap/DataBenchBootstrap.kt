package top.likoslupus.databench.bootstrap

import net.minecraft.client.Minecraft
import net.minecraft.network.chat.Component
import top.likoslupus.databench.application.port.WorkspacePort
import top.likoslupus.databench.application.refactor.RefactoringService
import top.likoslupus.databench.application.remote.RemoteOutbox
import top.likoslupus.databench.application.remote.RemoteWorkspacePort
import top.likoslupus.databench.application.usecase.*
import top.likoslupus.databench.client.compat.currentScreen
import top.likoslupus.databench.client.compat.showScreen
import top.likoslupus.databench.client.input.MinecraftClipboard
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.screen.DataBenchScreen
import top.likoslupus.databench.client.screen.WorkspaceUnavailableScreen
import top.likoslupus.databench.minecraft.language.*
import top.likoslupus.databench.presentation.state.MessageSeverity
import top.likoslupus.databench.presentation.state.WorkspaceUiState
import top.likoslupus.databench.presentation.workbench.*
import top.likoslupus.databench.protocol.RemoteCapability
import top.likoslupus.databench.settings.JsonSnippetStore
import top.likoslupus.databench.settings.JsonWorkbenchSettingsStore
import top.likoslupus.databench.workspace.LocalDocumentRecovery
import top.likoslupus.databench.workspace.minecraft.AnalysisExecutors
import top.likoslupus.databench.workspace.minecraft.WorkspaceHandle
import top.likoslupus.databench.workspace.minecraft.WorkspaceManager
import top.likoslupus.databench.workspace.minecraft.WorkspaceOpenResult
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.ExecutorService
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.atomic.AtomicBoolean

object DataBenchBootstrap {

    private val initialized = AtomicBoolean(false)
    private var manager: WorkspaceManager? = null
    private var handle: WorkspaceHandle? = null
    private var viewModel: WorkbenchViewModel? = null
    private var languageSession: WorkspaceLanguageSession? = null
    private var transport: ((ByteArray) -> Unit)? = null
    private var remote: RemoteWorkspacePort? = null
    private var outgoing: RemoteOutbox? = null
    private var remoteExecutor: ExecutorService? = null
    private var generation: Long = 0L

    fun initialize() {
        if (initialized.compareAndSet(false, true)) {
            println("DATABENCH_BOOTSTRAP initialized=true")
        }
    }

    fun tick(minecraft: Minecraft) {
        val queue = outgoing
        val send = transport
        if (queue != null && send != null) {
            if (minecraft.connection == null) return onWorldLeft()
            try {
                queue.drain(System.nanoTime(), send)
            } catch (_: Exception) {
                val current = viewModel
                outgoing = null
                remote?.close()
                if (current != null) onWorldLeft()
                return
            }
        }
        val current = viewModel ?: return
        val workspace = current.state.workspace
        if (workspace is WorkspaceUiState.Invalidated) return
        val workspaceHandle = handle ?: return
        if (!workspaceHandle.isValid() || !workspaceHandle.server.isRunning) {
            languageSession?.close()
            languageSession = null
            current.invalidate()
            manager?.invalidate()
            handle = null
        }
    }

    fun receiveSystemMessage(message: Component) {
        val client = Minecraft.getInstance()
        val model = (client.currentScreen as? DataBenchScreen)?.viewModel ?: return
        if (model.state.workspace !is WorkspaceUiState.Ready) return
        if (!model.state.layout.isVisible(ToolWindowId.CONSOLE)) return
        var severity = MessageSeverity.INFO
        message.visualOrderText.accept { _, style, _ ->
            when (style.color?.value?.and(0xFFFFFF)) {
                0xFF5555, 0xAA0000 -> severity = MessageSeverity.ERROR
                0xFFFF55, 0xFFAA00 -> severity = MessageSeverity.WARNING
            }
            severity != MessageSeverity.ERROR
        }
        model.console.receive(message.string, severity)
    }

    private fun uiScale(client: Minecraft) =
        viewModel?.state?.uiScale ?: JsonWorkbenchSettingsStore(
            client.gameDirectory.toPath().resolve("databench/settings.json"),
            Executor { it.run() },
        ).load().uiScale

    fun openEditor(minecraft: Minecraft) {
        val workspaceManager = manager
            ?: WorkspaceManager(minecraft).also { manager = it }

        when (val result = workspaceManager.open()) {
            is WorkspaceOpenResult.Available -> {
                if (handle !== result.handle) {
                    languageSession?.close()
                    languageSession = null
                }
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
                minecraft.showScreen(DataBenchScreen(session))
            }

            WorkspaceOpenResult.NoWorld -> minecraft.showScreen(
                WorkspaceUnavailableScreen(
                    WorkspaceUnavailableScreen.Reason.NO_WORLD,
                    uiScale = uiScale(minecraft),
                )
            )

            WorkspaceOpenResult.RemoteServer -> openRemote(minecraft)

            is WorkspaceOpenResult.Unavailable -> minecraft.showScreen(
                WorkspaceUnavailableScreen(
                    WorkspaceUnavailableScreen.Reason.ERROR,
                    result.error.detail ?: result.error::class.java.simpleName,
                    uiScale(minecraft),
                )
            )
        }
    }

    fun registerTransport(send: (ByteArray) -> Unit) {
        transport = send
    }

    fun receive(bytes: ByteArray) {
        val connection = remote ?: return
        val worker = remoteExecutor ?: return
        try {
            worker.execute { connection.receive(bytes) }
        } catch (_: RejectedExecutionException) {
            connection.close()
        }
    }

    private fun openRemote(minecraft: Minecraft) {
        if (transport == null || minecraft.connection == null) return
        viewModel?.takeIf { remote != null && it.state.workspace !is WorkspaceUiState.Invalidated }
                ?.let {
                    minecraft.showScreen(DataBenchScreen(it))
                    return
                }
        val worker = remoteExecutor ?: AnalysisExecutors.create("DataBench-Remote-", 512, 1)
                .also { remoteExecutor = it }
        val port = remote ?: RemoteOutbox().let { queue ->
            outgoing = queue
            RemoteWorkspacePort(queue::enqueue).also { remote = it }
        }
        val connecting = WorkspaceUnavailableScreen(
            WorkspaceUnavailableScreen.Reason.CONNECTING,
            uiScale = uiScale(minecraft),
        )
        minecraft.showScreen(connecting)
        port.connect().whenComplete { granted, error ->
            minecraft.execute {
                if (remote !== port) return@execute
                if (error != null || granted == null) {
                    remote = null
                    outgoing = null
                    port.close()
                    if (minecraft.currentScreen !== connecting) return@execute
                    minecraft.showScreen(
                        WorkspaceUnavailableScreen(
                            WorkspaceUnavailableScreen.Reason.REMOTE_SERVER,
                            uiScale = uiScale(minecraft),
                        )
                    )
                    return@execute
                }
                if (minecraft.currentScreen !== connecting) return@execute
                val name = Component.translatable("status.databench.server.remote").string
                val model = createBase(minecraft, port, worker, name, null)
                val session =
                    RemoteLanguageSession(port, model.generation, worker, model::documentVersion)
                languageSession = session
                model.languageEvents = MinecraftLanguageDocumentEvents(session)
                model.runtime.connect(session)
                model.intelligence.services = LanguageServices(
                    worker,
                    session.index::snapshot,
                    session::runtimeSnapshot,
                    { session.refreshNow() },
                    { CompletableFuture.completedFuture(emptyList()) },
                )
                viewModel = model
                model.dispatch(WorkbenchIntent.RefreshWorkspace)
                session.refreshNow()
                minecraft.showScreen(DataBenchScreen(model))
            }
        }
    }

    fun onWorldJoined() =
        onWorldLeft()

    fun onWorldLeft() {
        viewModel?.invalidate()
        viewModel = null
        languageSession?.close()
        languageSession = null
        val previous = remote
        outgoing = null
        remote = null
        previous?.close()
        remoteExecutor?.shutdownNow()
        remoteExecutor = null
        handle = null
        manager?.invalidate()
    }

    fun shutdown() {
        onWorldLeft()
        manager = null
    }

    private fun createBase(
        minecraft: Minecraft,
        port: WorkspacePort,
        worker: Executor,
        name: String,
        workspaceHandle: WorkspaceHandle?,
    ): WorkbenchViewModel {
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
            worker,
        )
        return WorkbenchViewModel(
            workspaceName = name,
            serverName = if (port is RemoteWorkspacePort) name else "Integrated",
            canWrite = port !is RemoteWorkspacePort || RemoteCapability.WRITE in port.capabilities,
            generation = ++generation,
            clientExecutor = { runnable -> minecraft.execute(runnable) },
            clipboard = MinecraftClipboard(minecraft),
            useCases = useCases,
            initialSettings = settingsStore.load(),
            installedPlugins = ClientPlugins.load(),
            settingsStore = settingsStore,
            recovery = workspaceHandle?.let {
                LocalDocumentRecovery(minecraft.gameDirectory.toPath(), it.root)
            },
        ).also { model ->
            model.intelligence.translate = { it.toComponent().string }
            val snippets = minecraft.gameDirectory.toPath().resolve("databench/snippets.json")
            model.intelligence.snippets = JsonSnippetStore(snippets)::load
        }
    }

    private fun createViewModel(
        minecraft: Minecraft,
        workspaceHandle: WorkspaceHandle,
    ): WorkbenchViewModel {
        val port = workspaceHandle.backend
        val model = createBase(
            minecraft,
            port,
            workspaceHandle.executor,
            workspaceHandle.root.parent?.fileName?.toString() ?: "DataBench",
            workspaceHandle,
        )
        languageSession?.close()
        languageSession = MinecraftLanguageSession.create(
            handle = workspaceHandle,
            workspaceGeneration = model.generation,
            documentVersionProvider = { documentId ->
                model.documentVersion(documentId)
            },
        ).also { session ->
            model.languageEvents = MinecraftLanguageDocumentEvents(session)
            model.refactoring.service = RefactoringService(port)
            model.runtime.connect(session.runtime)
            model.intelligence.services = LanguageServices(
                worker = workspaceHandle.analysisExecutor,
                index = session.index::snapshot,
                runtime = session::runtimeSnapshot,
                refresh = { session.refreshNow() },
                suggestions = MinecraftCompletionAdapter(workspaceHandle.server)::suggestions,
            )
            session.start().whenComplete { result, error ->
                println(
                    "DATABENCH_LANGUAGE_INDEX result=${result ?: "failed"} " +
                            "error=${error?.message ?: "none"}"
                )
            }
        }
        return model
    }

}
