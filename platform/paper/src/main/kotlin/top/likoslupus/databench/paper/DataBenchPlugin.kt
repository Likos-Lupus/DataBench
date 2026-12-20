package top.likoslupus.databench.paper

import io.papermc.paper.event.server.ServerResourcesReloadedEvent
import org.bukkit.entity.Player
import org.bukkit.event.EventHandler
import org.bukkit.event.Listener
import org.bukkit.event.player.PlayerQuitEvent
import org.bukkit.event.player.PlayerUnregisterChannelEvent
import org.bukkit.plugin.java.JavaPlugin
import org.bukkit.plugin.messaging.PluginMessageListener
import top.likoslupus.databench.application.remote.RemoteAudit
import top.likoslupus.databench.protocol.WorkspaceProtocol
import top.likoslupus.databench.workspace.LocalWorkspaceBackend
import java.util.IdentityHashMap
import java.util.UUID
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.logging.Level

class DataBenchPlugin : JavaPlugin(), PluginMessageListener, Listener {

    private val sessions = IdentityHashMap<Player, PaperSession>()
    private lateinit var catalog: PaperPackCatalog
    private lateinit var backend: LocalWorkspaceBackend
    private lateinit var reload: PaperReload
    private lateinit var worker: ThreadPoolExecutor

    override fun onEnable() {
        catalog = PaperPackCatalog(server.levelDirectory)
        catalog.capture(server.datapackManager)
        worker = ThreadPoolExecutor(
            1,
            1,
            0,
            TimeUnit.SECONDS,
            ArrayBlockingQueue(32),
            Thread.ofPlatform().name("DataBench-Paper-IO").daemon().factory(),
        )
        val key = UUID.nameUUIDFromBytes(catalog.policy.realRoot.toString().toByteArray())
        backend = LocalWorkspaceBackend(
            catalog.policy,
            catalog,
            dataFolder.toPath().resolve("backups"),
            key.toString(),
            worker,
        )
        reload = PaperReload(server::reloadData)
        server.pluginManager.registerEvents(this, this)
        server.messenger.registerOutgoingPluginChannel(this, WorkspaceProtocol.CHANNEL)
        server.messenger.registerIncomingPluginChannel(this, WorkspaceProtocol.CHANNEL, this)
        server.scheduler.runTaskTimer(this, Runnable(::tick), 1L, 1L)
    }

    override fun onPluginMessageReceived(channel: String, player: Player, message: ByteArray) {
        if (channel != WorkspaceProtocol.CHANNEL ||
            !server.isPrimaryThread ||
            !connected(player)
        ) {
            return
        }
        val session = sessions.getOrPut(player) {
            PaperSession(
                operator = player.uniqueId,
                port = backend,
                connected = { connected(player) },
                allowed = player::hasPermission,
                send = { player.sendPluginMessage(this, WorkspaceProtocol.CHANNEL, it) },
                audit = ::audit,
                reload = reload::request,
            )
        }
        session.receive(player.uniqueId, message)
    }

    private fun connected(player: Player): Boolean =
        player.isOnline && server.getPlayer(player.uniqueId) === player &&
                WorkspaceProtocol.CHANNEL in player.listeningPluginChannels

    private fun tick() {
        reload.tick()
        sessions.values.removeIf { session ->
            val active = try {
                session.flush()
            } catch (exception: Exception) {
                logger.log(Level.WARNING, "Failed to send a workspace response", exception)
                false
            }
            if (!active) session.close()
            !active
        }
    }

    private fun audit(event: RemoteAudit) {
        logger.info(
            "${event.time} player=${event.operator} request=${event.request} " +
                    "operation=${event.operation} " +
                    "path=${event.path} target=${event.target} result=${event.result}"
        )
    }

    @EventHandler
    fun onQuit(event: PlayerQuitEvent) {
        sessions.remove(event.player)?.close()
    }

    @EventHandler
    fun onUnregister(event: PlayerUnregisterChannelEvent) {
        if (event.channel == WorkspaceProtocol.CHANNEL) sessions.remove(event.player)?.close()
    }

    @EventHandler
    fun onReload(event: ServerResourcesReloadedEvent) {
        catalog.capture(server.datapackManager)
        reload.reloaded(event.cause)
    }

    override fun onDisable() {
        server.messenger.unregisterIncomingPluginChannel(this)
        server.messenger.unregisterOutgoingPluginChannel(this)
        sessions.values.forEach { it.close() }
        sessions.clear()
        if (::reload.isInitialized) reload.close()
        if (::backend.isInitialized) backend.close()
        if (::worker.isInitialized) worker.shutdown()
    }

}
