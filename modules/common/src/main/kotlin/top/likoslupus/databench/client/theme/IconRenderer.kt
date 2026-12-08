package top.likoslupus.databench.client.theme

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.renderer.RenderPipelines
import net.minecraft.resources.Identifier
import top.likoslupus.databench.presentation.action.ActionIcon

object IconRenderer {

    private val cache = HashMap<ActionIcon, Identifier>()

    fun draw(
        extractor: GuiGraphicsExtractor,
        icon: ActionIcon,
        x: Int,
        y: Int,
        size: Int = SizeTokens.ICON_NORMAL,
    ) {
        val texture = cache.getOrPut(icon) {
            Identifier.fromNamespaceAndPath(
                "databench",
                "textures/gui/icons/${textureName(icon)}.png",
            )
        }
        extractor.blit(
            RenderPipelines.GUI_TEXTURED,
            texture,
            x,
            y,
            0f,
            0f,
            size,
            size,
            16,
            16,
        )
    }

    private fun textureName(icon: ActionIcon): String =
        when (icon) {
            ActionIcon.PROJECT -> "project"
            ActionIcon.STRUCTURE -> "structure"
            ActionIcon.SEARCH -> "search"
            ActionIcon.SETTINGS -> "settings"
            ActionIcon.PROBLEM -> "problem"
            ActionIcon.WORKSPACE -> "workspace"
            ActionIcon.PACK -> "pack"
            ActionIcon.FOLDER -> "folder"
            ActionIcon.FILE -> "file"
            ActionIcon.ZIP -> "zip"
            ActionIcon.NEW -> "new"
            ActionIcon.SAVE -> "save"
            ActionIcon.REVERT -> "revert"
            ActionIcon.DELETE -> "delete"
            ActionIcon.RENAME -> "rename"
            ActionIcon.REFRESH -> "refresh"
            ActionIcon.RUN -> "run"
            ActionIcon.OUTPUT -> "output"
            ActionIcon.SPLIT -> "split"
            ActionIcon.CLOSE -> "close"
            ActionIcon.PIN -> "pin"
            ActionIcon.CHEVRON_DOWN -> "chevron_down"
            ActionIcon.CHEVRON_RIGHT -> "chevron_right"
            ActionIcon.MORE -> "more"
            ActionIcon.MENU -> "menu"
        }

    fun drawTreeIcon(
        extractor: GuiGraphicsExtractor,
        isDirectory: Boolean,
        isZip: Boolean,
        expanded: Boolean,
        x: Int,
        y: Int,
    ) {
        val icon = when {
            isZip -> ActionIcon.ZIP
            isDirectory -> ActionIcon.FOLDER
            else -> ActionIcon.FILE
        }
        if (isDirectory && !isZip) {
            val chevron = if (expanded) ActionIcon.CHEVRON_DOWN else ActionIcon.CHEVRON_RIGHT
            draw(extractor, chevron, x, y)
        }
        draw(extractor, icon, x + 16, y)
    }

}
