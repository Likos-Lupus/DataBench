package top.likoslupus.databench.minecraft.network

import com.mojang.logging.LogUtils
import net.minecraft.commands.Commands
import net.minecraft.server.MinecraftServer
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.level.storage.LevelResource
import net.minecraft.world.level.validation.DirectoryValidator
import top.likoslupus.databench.application.remote.RemoteWorkspaceServer
import top.likoslupus.databench.core.workspace.PathPolicy
import top.likoslupus.databench.protocol.RemoteCapability
import top.likoslupus.databench.workspace.LocalWorkspaceBackend
import top.likoslupus.databench.workspace.minecraft.AnalysisExecutors
import top.likoslupus.databench.workspace.minecraft.PackScanner
import java.nio.file.Files
import java.util.*

object DedicatedWorkspace {

    private val logger = LogUtils.getLogger()
    private val workspaces = mutableMapOf<MinecraftServer, Sessions>()

    fun receive(player: ServerPlayer, packet: WorkspacePayload, reply: (WorkspacePayload) -> Unit) {
        val server = player.level().server
        if (!server.isDedicatedServer || !server.isRunning) return
        val sessions = try {
            workspaces.getOrPut(server) { Sessions(server) }
        } catch (error: Exception) {
            logger.warn("Unable to open DataBench workspace", error)
            return
        }
        sessions.receive(player, packet, reply)
    }

    fun disconnect(server: MinecraftServer, player: ServerPlayer) {
        workspaces[server]?.clients?.remove(player.uuid)?.close()
    }

    fun stop(server: MinecraftServer) {
        workspaces.remove(server)?.close()
    }

    private class Sessions(
        private val server: MinecraftServer,
    ) : AutoCloseable {

        val clients = mutableMapOf<UUID, RemoteWorkspaceServer>()
        private val root =
            server.getWorldPath(LevelResource.DATAPACK_DIR).toAbsolutePath().normalize()
        private val policy = PathPolicy(root).also {
            require(!Files.isSymbolicLink(root) && it.realRoot.parent == root.parent.toRealPath())
        }
        private val worker = AnalysisExecutors.create("DataBench-Server-", maxThreads = 1)
        private val backend = LocalWorkspaceBackend(
            policy,
            PackScanner(root, DirectoryValidator { false }),
            server.serverDirectory.resolve("databench/backups"),
            UUID.nameUUIDFromBytes(policy.realRoot.toString().toByteArray()).toString(),
            worker,
        )
        private var reloading = false

        fun receive(
            player: ServerPlayer,
            packet: WorkspacePayload,
            reply: (WorkspacePayload) -> Unit,
        ) {
            val uuid = player.uuid
            if (server.playerList.getPlayer(uuid) !== player) return
            val session = clients.getOrPut(uuid) {
                RemoteWorkspaceServer(
                    backend,
                    uuid,
                    capabilities = { id ->
                        val current = server.playerList.getPlayer(id)
                        if (current != null && Commands.LEVEL_OWNERS.check(current.permissions())) {
                            RemoteCapability.entries.toSet()
                        } else emptySet()
                    },
                    audit = { logger.info("DataBench {}", it) },
                    reload = {
                        check(!reloading) { "Reload in progress" }
                        val packs = server.packRepository
                        val selected = packs.selectedIds.toMutableSet()
                        val disabled = server.worldData.dataConfiguration.dataPacks().disabled
                        packs.reload()
                        selected += packs.availableIds.filterNot { it in disabled }
                        val result = server.reloadResources(selected)
                        reloading = true
                        result.whenComplete { _, _ -> server.execute { reloading = false } }
                                .thenApply { true }
                    },
                )
            }
            val authorized = Commands.LEVEL_OWNERS.check(player.permissions())
            session.receive(uuid, packet.bytes) { bytes ->
                server.execute {
                    if (session === clients[uuid] &&
                        server.playerList.getPlayer(uuid) === player &&
                        (!authorized || Commands.LEVEL_OWNERS.check(player.permissions()))
                    ) {
                        reply(WorkspacePayload(bytes))
                    }
                }
            }
        }

        override fun close() {
            clients.values.forEach { it.close() }
            clients.clear()
            backend.close()
            worker.shutdown()
        }

    }

}
