package top.likoslupus.databench.fabric

import net.fabricmc.api.ModInitializer
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking
import top.likoslupus.databench.minecraft.network.DedicatedWorkspace
import top.likoslupus.databench.minecraft.network.WorkspacePayload

class DataBenchFabricServer : ModInitializer {

    override fun onInitialize() {
        PayloadTypeRegistry.serverboundPlay()
                .register(WorkspacePayload.TYPE, WorkspacePayload.CODEC)
        PayloadTypeRegistry.clientboundPlay()
                .register(WorkspacePayload.TYPE, WorkspacePayload.CODEC)
        ServerPlayNetworking.registerGlobalReceiver(WorkspacePayload.TYPE) { packet, context ->
            DedicatedWorkspace.receive(context.player(), packet) {
                ServerPlayNetworking.send(context.player(), it)
            }
        }
        ServerPlayConnectionEvents.DISCONNECT.register { listener, server ->
            DedicatedWorkspace.disconnect(server, listener.player)
        }
        ServerLifecycleEvents.SERVER_STOPPING.register(DedicatedWorkspace::stop)
    }

}
