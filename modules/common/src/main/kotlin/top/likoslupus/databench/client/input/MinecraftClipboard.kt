package top.likoslupus.databench.client.input

import net.minecraft.client.Minecraft
import top.likoslupus.databench.core.editor.Clipboard

class MinecraftClipboard(
    private val minecraft: Minecraft = Minecraft.getInstance(),
) : Clipboard {

    override fun read(): String? =
        runCatching {
            minecraft.keyboardHandler.clipboard
        }.getOrNull()

    override fun write(text: String) {
        minecraft.keyboardHandler.clipboard = text
    }

}
