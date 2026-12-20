package top.likoslupus.databench.neoforge

import net.minecraft.server.level.ServerPlayer
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.player.PlayerEvent
import net.neoforged.neoforge.event.server.ServerStoppingEvent
import net.neoforged.neoforge.network.PacketDistributor
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent
import thedarkcolour.kotlinforforge.neoforge.forge.MOD_BUS
import top.likoslupus.databench.minecraft.network.DedicatedWorkspace
import top.likoslupus.databench.minecraft.network.WorkspacePayload
import top.likoslupus.databench.protocol.WorkspaceProtocol

@Mod("databench")
object DataBenchNeoForgeServer {

    init {
        MOD_BUS.addListener(RegisterPayloadHandlersEvent::class.java) { event ->
            event.registrar(WorkspaceProtocol.VERSION.toString()).optional()
                    .playBidirectional(
                        WorkspacePayload.TYPE,
                        WorkspacePayload.CODEC
                    ) { payload, context ->
                        val player = context.player() as? ServerPlayer ?: return@playBidirectional
                        DedicatedWorkspace.receive(player, payload) {
                            PacketDistributor.sendToPlayer(player, it)
                        }
                    }
        }
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent::class.java) { event ->
            val player = event.entity as? ServerPlayer ?: return@addListener
            DedicatedWorkspace.disconnect(player.level().server, player)
        }
        NeoForge.EVENT_BUS.addListener(ServerStoppingEvent::class.java) {
            DedicatedWorkspace.stop(it.server)
        }
    }

}
