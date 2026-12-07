package top.likoslupus.databench.neoforge

import com.mojang.blaze3d.platform.InputConstants
import net.minecraft.client.KeyMapping
import net.minecraft.client.Minecraft
import net.neoforged.api.distmarker.Dist
import net.neoforged.fml.common.Mod
import net.neoforged.neoforge.client.event.ClientTickEvent
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent
import net.neoforged.neoforge.common.NeoForge
import org.lwjgl.glfw.GLFW
import thedarkcolour.kotlinforforge.neoforge.forge.MOD_BUS
import top.likoslupus.databench.bootstrap.DataBenchBootstrap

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

        MOD_BUS.addListener(RegisterKeyMappingsEvent::class.java) { event ->
            event.register(openEditor)
        }

        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post::class.java) {
            val client = Minecraft.getInstance()
            while (openEditor.consumeClick()) {
                DataBenchBootstrap.openEditor(client)
            }
        }
    }

}
