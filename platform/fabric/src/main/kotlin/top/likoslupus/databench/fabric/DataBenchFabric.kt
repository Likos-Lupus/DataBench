package top.likoslupus.databench.fabric

import com.mojang.blaze3d.platform.InputConstants
import net.fabricmc.api.ClientModInitializer
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper
import net.minecraft.client.KeyMapping
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.bootstrap.DataBenchBootstrap

class DataBenchFabric : ClientModInitializer {

    override fun onInitializeClient() {
        DataBenchBootstrap.initialize()

        val openEditor = KeyMappingHelper.registerKeyMapping(
            KeyMapping(
                "key.databench.open_editor",
                InputConstants.Type.KEYSYM,
                GLFW.GLFW_KEY_F8,
                KeyMapping.Category.MISC,
            )
        )

        ClientTickEvents.END_CLIENT_TICK.register { client ->
            while (openEditor.consumeClick()) {
                DataBenchBootstrap.openEditor(client)
            }
        }
    }

}
