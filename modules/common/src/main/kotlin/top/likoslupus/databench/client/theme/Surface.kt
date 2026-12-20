package top.likoslupus.databench.client.theme

import net.minecraft.client.gui.GuiGraphicsExtractor

object Surface {

    fun fill(extractor: GuiGraphicsExtractor, x: Int, y: Int, width: Int, height: Int, color: Int) {
        if (width > 0 && height > 0) extractor.fill(x, y, x + width, y + height, color)
    }

    fun outline(
        extractor: GuiGraphicsExtractor,
        x: Int,
        y: Int,
        width: Int,
        height: Int,
        color: Int,
    ) {
        if (width > 0 && height > 0) extractor.outline(x, y, width, height, color)
    }

}
