package top.likoslupus.databench.client.theme

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.workbench.ToolWindowId

object IconRenderer {

    private const val ICON_COLOR = 0xFFCED0D6.toInt()
    private val icons = ActionIcon.entries.associateWith { icon ->
        texture(icon.name.lowercase())
    }
    private val stripes = ToolWindowId.entries.associateWith { id ->
        texture("stripe/${id.name.lowercase()}")
    }

    private fun texture(name: String) =
        Identifier.fromNamespaceAndPath("databench", "textures/gui/icons/$name.png")

    fun draw(
        extractor: GuiGraphicsExtractor,
        icon: ActionIcon,
        x: Int,
        y: Int,
        size: Int = SizeTokens.ICON_NORMAL,
        tint: Int = -1,
    ) {
        drawTexture(extractor, icons.getValue(icon), x, y, size, tint)
    }

    fun drawToolWindow(
        extractor: GuiGraphicsExtractor,
        id: ToolWindowId,
        x: Int,
        y: Int,
        size: Int,
        active: Boolean,
    ) {
        drawTexture(extractor, stripes.getValue(id), x, y, size, if (active) -1 else ICON_COLOR)
    }

    private fun drawTexture(
        extractor: GuiGraphicsExtractor,
        texture: Identifier,
        x: Int,
        y: Int,
        size: Int,
        tint: Int,
    ) {
        val pixels = SizeTokens.ICON_NORMAL
        val inset = (size - pixels) / 2
        extractor.blit(
            RenderPipelines.GUI_TEXTURED,
            texture,
            x + inset,
            y + inset,
            0f,
            0f,
            pixels,
            pixels,
            pixels,
            pixels,
            tint,
        )
    }

    fun fileIcon(name: String): ActionIcon =
        when (name.substringAfterLast('.', "").lowercase()) {
            "mcfunction" -> ActionIcon.FUNCTION
            "json", "mcmeta" -> ActionIcon.JSON
            "zip" -> ActionIcon.ZIP
            else -> ActionIcon.FILE
        }

    fun drawTreeIcon(
        extractor: GuiGraphicsExtractor,
        isDirectory: Boolean,
        isZip: Boolean,
        expanded: Boolean,
        x: Int,
        y: Int,
        name: String = "",
    ) {
        val icon = when {
            isZip -> ActionIcon.ZIP
            isDirectory -> ActionIcon.FOLDER
            else -> fileIcon(name)
        }
        if (isDirectory) {
            val chevron = if (expanded) ActionIcon.CHEVRON_DOWN else ActionIcon.CHEVRON_RIGHT
            draw(extractor, chevron, x, y)
        }
        draw(extractor, icon, x + SizeTokens.ICON_NORMAL, y)
    }

}
