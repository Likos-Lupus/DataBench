package top.likoslupus.databench.neoforge

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.client.event.ClientChatReceivedEvent
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.client.event.lifecycle.ClientStoppingEvent
import net.neoforged.neoforge.client.network.ClientPacketDistributor
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent
import net.neoforged.neoforge.common.NeoForge
import org.lwjgl.glfw.GLFW
import thedarkcolour.kotlinforforge.neoforge.forge.MOD_BUS
import top.likoslupus.databench.bootstrap.DataBenchBootstrap
import top.likoslupus.databench.minecraft.network.WorkspacePayload

@Mod(value = "databench", dist = [Dist.CLIENT])
object DataBenchNeoForge {

    private val openEditor = KeyMapping(
        "key.databench.open_editor",
        InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_F8,
        KeyMapping.Category.MISC,
    )

    init {
        DataBenchBootstrap.initialize()
        NeoForge.EVENT_BUS.addListener(ClientChatReceivedEvent.System::class.java) { event ->
            if (!event.isOverlay && !event.isCanceled)
                DataBenchBootstrap.receiveSystemMessage(event.message)
        }
        MOD_BUS.addListener(RegisterClientPayloadHandlersEvent::class.java) { event ->
            event.register(WorkspacePayload.TYPE) { packet, _ ->
                DataBenchBootstrap.receive(packet.bytes)
            }
        }
        DataBenchBootstrap.registerTransport { bytes ->
            check(Minecraft.getInstance().connection?.hasChannel(WorkspacePayload.TYPE) == true)
            ClientPacketDistributor.sendToServer(WorkspacePayload(bytes))
        }

        MOD_BUS.addListener(RegisterKeyMappingsEvent::class.java) { event ->
            event.register(openEditor)
        }

        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post::class.java) {
            val client = Minecraft.getInstance()
            DataBenchBootstrap.tick(client)
            while (openEditor.consumeClick()) {
                DataBenchBootstrap.openEditor(client)
            }
        }

        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingIn::class.java) {
            DataBenchBootstrap.onWorldJoined()
        }

        NeoForge.EVENT_BUS.addListener(ClientPlayerNetworkEvent.LoggingOut::class.java) {
            DataBenchBootstrap.onWorldLeft()
        }

        NeoForge.EVENT_BUS.addListener(ClientStoppingEvent::class.java) {
            DataBenchBootstrap.shutdown()
        }
    }

}
