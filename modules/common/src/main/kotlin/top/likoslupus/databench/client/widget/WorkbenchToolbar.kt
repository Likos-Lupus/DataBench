package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.WorkbenchRects

internal fun WorkbenchChrome.drawToolbar(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    val top = rects.toolbar
    extractor.fill(
        top.x, top.y,
        top.right, top.bottom,
        ColorTokens.PANEL
    )
    extractor.fill(
        top.x, top.bottom - 1,
        top.right, top.bottom,
        ColorTokens.BORDER
    )

    val menu = WorkbenchChrome.Hit(
        x + SpacingTokens.S, y + 3,
        22, 20,
        WorkbenchChrome.MENU_ACTION
    )
    drawHover(extractor, menu, mouseX, mouseY)
    extractor.text(
        font,
        "≡",
        menu.x + 6, menu.y + (menu.h - font.lineHeight) / 2,
        ColorTokens.TEXT_PRIMARY,
    )
    toolbarHits += menu

    val project = WorkbenchChrome.Hit(
        menu.x + menu.w + SpacingTokens.XS, y + 3,
        font.width(current.workspaceName) + 46, 20,
        ActionIds.WORKSPACE_OPEN,
    )
    drawHover(extractor, project, mouseX, mouseY)
    IconRenderer.draw(
        extractor,
        ActionIcon.WORKSPACE,
        project.x + 4,
        project.y + 3,
        SizeTokens.ICON_SMALL
    )
    extractor.text(
        font,
        current.workspaceName,
        project.x + 24, project.y + (project.h - font.lineHeight) / 2,
        ColorTokens.TEXT_PRIMARY,
    )
    IconRenderer.draw(
        extractor,
        ActionIcon.CHEVRON_DOWN,
        project.x + project.w - 13, project.y + 5,
        SizeTokens.ICON_SMALL,
    )
    toolbarHits += project

    val rightActions = listOf(
        ActionIds.FILE_SAVE_ALL to ActionIcon.SAVE,
        ActionIds.NAVIGATION_SEARCH_EVERYWHERE to ActionIcon.SEARCH,
        ActionIds.SETTINGS_OPEN to ActionIcon.SETTINGS,
    )
    var actionX = x + width - 28
    rightActions.asReversed().forEach { (id, icon) ->
        val action = current.actionStates[id]
        val hit = WorkbenchChrome.Hit(
            actionX, y + 3,
            22, 20,
            id
        )
        drawHover(extractor, hit, mouseX, mouseY)
        IconRenderer.draw(
            extractor,
            action?.action?.icon ?: icon,
            hit.x + 3,
            hit.y + 2,
            SizeTokens.ICON_SMALL,
        )
        if (hit.contains(mouseX, mouseY)) {
            val label = action?.action?.label?.toComponent()?.string ?: ""
            val shortcut = action?.shortcut
            extractor.setTooltipForNextFrame(
                font,
                Component.literal(if (shortcut != null) "$label  $shortcut" else label),
                (mouseX * uiScale()).toInt(),
                (mouseY * uiScale()).toInt(),
            )
        }
        toolbarHits += hit
        actionX -= 26
    }
}
