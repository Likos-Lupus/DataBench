package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.*
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.state.ProblemsCommand
import top.likoslupus.databench.presentation.state.ProblemsTab
import top.likoslupus.databench.presentation.state.ProblemsUiState
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.*

private const val BUTTON = 24

internal fun WorkbenchChrome.drawStripes(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    drawStripe(extractor, current, rects, true, mouseX, mouseY)
    drawStripe(extractor, current, rects, false, mouseX, mouseY)
}

private fun WorkbenchChrome.drawStripe(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    left: Boolean,
    mouseX: Int,
    mouseY: Int,
) {
    val stripe = if (left) rects.leftStripe else rects.rightStripe
    if (stripe.isEmpty) return
    extractor.fill(stripe.x, stripe.y, stripe.right, stripe.bottom, ColorTokens.PANEL)
    val edge = if (left) stripe.right - 1 else stripe.x
    extractor.fill(edge, stripe.y, edge + 1, stripe.bottom, ColorTokens.BORDER)
    val upper = stripeWindows(current, left, bottom = false)
    val lower = stripeWindows(current, left, bottom = true)
    val count = (upper.size + lower.size).coerceAtLeast(1)
    val available = (stripe.height - SpacingTokens.S).coerceAtLeast(1)
    val labels = WorkbenchLayout.showLabels(current.layout, width) &&
            available >= count * metrics().labelsItemHeight
    val preferred = if (labels) metrics().labelsItemHeight else metrics().iconItemHeight
    val itemHeight = minOf(preferred, available / count)
    if (itemHeight < 1) return
    val lowerY = stripe.bottom - SpacingTokens.XS - lower.size * itemHeight
    val upperY = stripe.y + SpacingTokens.XS
    extractor.enableScissor(stripe.x, stripe.y, stripe.right, stripe.bottom)
    fun group(ids: List<ToolWindowId>, start: Int) {
        ids.forEachIndexed { index, id ->
            val visible = current.layout.zoneOf(id) in rects.zones && current.layout.isVisible(id)
            drawStripeItem(
                extractor,
                current,
                stripe,
                id,
                start + index * itemHeight,
                itemHeight,
                labels,
                visible,
                mouseX,
                mouseY,
            )
        }
    }
    group(upper, upperY)
    if (lower.isNotEmpty() && lowerY > upperY + upper.size * itemHeight + SpacingTokens.L) {
        extractor.fill(
            stripe.x + SpacingTokens.L,
            lowerY - SpacingTokens.S,
            stripe.right - SpacingTokens.L,
            lowerY - SpacingTokens.S + 1,
            ColorTokens.INACTIVE_SELECTION,
        )
    }
    group(lower, lowerY)
    extractor.disableScissor()
}

internal fun stripeWindows(
    current: WorkbenchUiState,
    left: Boolean,
    bottom: Boolean,
): List<ToolWindowId> {
    val zones = when {
        left && !bottom -> listOf(ToolWindowZone.LEFT_TOP, ToolWindowZone.LEFT_BOTTOM)
        left -> listOf(ToolWindowZone.BOTTOM_LEFT)
        !bottom -> listOf(ToolWindowZone.RIGHT_TOP, ToolWindowZone.RIGHT_BOTTOM)
        else -> listOf(ToolWindowZone.BOTTOM_RIGHT)
    }
    return zones.flatMap(current.layout::windowsFor).distinct()
}

private fun WorkbenchChrome.drawStripeItem(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    stripe: WorkbenchRect,
    id: ToolWindowId,
    top: Int,
    itemHeight: Int,
    labels: Boolean,
    active: Boolean,
    mouseX: Int,
    mouseY: Int,
) {
    val hit = WorkbenchChrome.Hit(stripe.x, top, stripe.width, itemHeight, null, toolWindow = id)
    stripeHits += hit
    val hovered = hit.contains(mouseX, mouseY)
    val label = Component.translatable(id.labelKey).string
    val size = minOf(SizeTokens.ICON_NORMAL, itemHeight)
    val inset = if (labels) SpacingTokens.XS else ((stripe.width - minOf(
        32,
        itemHeight - 2
    )) / 2).coerceAtLeast(2)
    if (active || hovered) {
        Surface.fill(
            extractor,
            stripe.x + inset,
            top + SpacingTokens.XS,
            stripe.width - inset * 2,
            itemHeight - SpacingTokens.S,
            if (active) ColorTokens.ACCENT else ColorTokens.HOVER,
        )
    }
    val center = stripe.x + stripe.width / 2
    val maxWidth = stripe.width - SpacingTokens.L
    val lines = when {
        !labels -> emptyList()
        font.width(label) <= maxWidth -> listOf(label)
        else -> label.split(' ', limit = 2)
    }
    val bodyHeight = size + if (labels) SpacingTokens.S + lines.size * font.lineHeight else 0
    val iconTop = top + (itemHeight - bodyHeight) / 2
    IconRenderer.drawToolWindow(extractor, id, center - size / 2, iconTop, size, active)
    lines.forEachIndexed { index, line ->
        val text = font.ellipsize(line, maxWidth)
        extractor.text(
            font,
            text,
            center - font.width(text) / 2,
            iconTop + size + SpacingTokens.S + index * font.lineHeight,
            if (active || hovered) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY,
            false,
        )
    }
    val count = current.toolWindows.firstOrNull { it.id == id }?.badge ?: 0
    if (count > 0) {
        val diameter = if (itemHeight >= 24) SpacingTokens.L else SpacingTokens.S
        val badgeX = center + size / 2 - diameter / 2
        Surface.fill(
            extractor,
            badgeX - 1,
            iconTop - 2,
            diameter + 2,
            diameter + 2,
            ColorTokens.PANEL,
        )
        Surface.fill(extractor, badgeX, iconTop - 1, diameter, diameter, ColorTokens.ERROR)
    }
    if (hovered) {
        val shortcut = current.actionStates[id.actionId]?.shortcut
        val tooltip =
            listOfNotNull(label, count.takeIf { it > 0 }?.toString(), shortcut).joinToString("  ")
        extractor.setTooltipForNextFrame(
            font,
            Component.literal(tooltip),
            (mouseX * uiScale()).toInt(),
            (mouseY * uiScale()).toInt(),
        )
    }
}

internal fun WorkbenchChrome.drawZones(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    val editor = rects.editor
    extractor.fill(editor.x, editor.y, editor.right, editor.bottom, ColorTokens.EDITOR)
    rects.zones.forEach { (zone, zoneRects) ->
        val rect = zoneRects.rect
        extractor.fill(rect.x, rect.y, rect.right, rect.bottom, ColorTokens.PANEL)
        val header = zoneRects.header
        if (!header.isEmpty) {
            extractor.enableScissor(header.x, header.y, header.right, header.bottom)
            drawHeader(extractor, current, zone, header, mouseX, mouseY)
            extractor.disableScissor()
        }
    }
}

private fun WorkbenchChrome.drawHeader(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    zone: ToolWindowZone,
    header: WorkbenchRect,
    mouseX: Int,
    mouseY: Int,
) {
    val layout = current.layout.zone(zone)
    val id = layout.open ?: return
    val caption = Component.translatable(id.labelKey).string
    val left = header.x + SpacingTokens.XL
    val center = header.y + header.height / 2
    extractor.fill(header.x, header.y, header.right, header.bottom, ColorTokens.PANEL_HEADER)
    extractor.fill(header.x, header.bottom - 1, header.right, header.bottom, ColorTokens.BORDER)
    var right = header.right - SpacingTokens.S
    val problems = id == ToolWindowId.PROBLEMS
    val minimum =
        if (problems) header.x + 78 else left + minOf(48, font.width(caption)) + SpacingTokens.S

    fun button(
        icon: ActionIcon,
        key: String,
        action: ActionId? = null,
        active: Boolean = false,
        problem: ProblemsCommand? = null,
        console: ConsoleControl? = null,
    ) {
        if (right - BUTTON < minimum) return
        right -= BUTTON
        val hit = WorkbenchChrome.Hit(
            right,
            center - BUTTON / 2,
            BUTTON,
            BUTTON,
            action,
            pinZone = zone.takeIf { icon == ActionIcon.PIN },
            hideZone = zone.takeIf { icon == ActionIcon.MINIMIZE },
            problem = problem,
            console = console,
        )
        val enabled = action == null || current.actionStates[action]?.enabled == true
        if (enabled) headerHits += hit
        val hovered = hit.contains(mouseX, mouseY)
        if (hovered || active) {
            Surface.fill(
                extractor,
                right + 1,
                hit.y + 1,
                BUTTON - 2,
                BUTTON - 2,
                if (hovered) ColorTokens.HOVER_STRONG else ColorTokens.HOVER,
            )
        }
        IconRenderer.draw(
            extractor,
            icon,
            right + (BUTTON - SizeTokens.ICON_NORMAL) / 2,
            center - SizeTokens.ICON_NORMAL / 2,
            tint = if (enabled) -1 else ColorTokens.DISABLED_ICON,
        )
        if (hovered) {
            extractor.setTooltipForNextFrame(
                font,
                Component.translatable(key),
                (mouseX * uiScale()).toInt(),
                (mouseY * uiScale()).toInt(),
            )
        }
    }

    if (!problems || header.width >= 134)
        button(ActionIcon.MINIMIZE, "screen.databench.toolwindow.hide")
    val pinKey = if (layout.pinned) {
        "screen.databench.toolwindow.unpin"
    } else {
        "screen.databench.toolwindow.pin"
    }
    val roomForPin = id != ToolWindowId.CONSOLE || right - 2 * BUTTON >= minimum
    if (roomForPin && (!problems || header.width >= 230))
        button(ActionIcon.PIN, pinKey, active = layout.pinned)
    if (problems) {
        if (current.problems.tab == ProblemsTab.PROJECT_ERRORS &&
            current.problems.inspection.running
        ) {
            button(
                ActionIcon.CLOSE,
                "screen.databench.problems.cancel",
                problem = ProblemsCommand.CANCEL,
            )
        } else {
            val key =
                if (current.problems.tab == ProblemsTab.FILE) "refreshFile" else "refreshProject"
            button(
                ActionIcon.REFRESH,
                "screen.databench.problems.${key}",
                problem = ProblemsCommand.REFRESH,
            )
        }
        drawProblemTabs(extractor, header, caption, current.problems, right, mouseX, mouseY)
        headerHits += WorkbenchChrome.Hit(
            header.x,
            header.y,
            right - header.x,
            header.height,
            null,
            toolWindow = id,
        )
        return
    }
    if (id == ToolWindowId.CONSOLE) {
        val buttons = if (right - ConsoleControl.toolbar.size * BUTTON >= minimum)
            ConsoleControl.toolbar
        else listOf(ConsoleControl.MORE)
        for (control in buttons) {
            button(control.icon, control.key, active = consoleActive(control), console = control)
        }
    }
    if (id == ToolWindowId.PROJECT) {
        button(
            ActionIcon.COLLAPSE,
            "action.databench.project.collapseAll",
            ActionIds.PROJECT_COLLAPSE_ALL,
        )
        button(
            ActionIcon.EXPAND,
            "action.databench.project.expandAll",
            ActionIds.PROJECT_EXPAND_ALL,
        )
        button(
            ActionIcon.REFRESH,
            "action.databench.workspace.refresh",
            ActionIds.WORKSPACE_REFRESH,
        )
    }
    val title = font.ellipsize(caption, right - left - SpacingTokens.S)
    extractor.text(font, title, left, center - font.lineHeight / 2, ColorTokens.TEXT_PRIMARY, false)
    val badge = current.toolWindows.firstOrNull { it.id == id }?.badge
    if (badge != null && badge > 0) {
        val badgeX = left + font.width(title) + SpacingTokens.M
        val badgeWidth = font.width(badge.toString()) + SpacingTokens.L
        if (badgeX + badgeWidth < right) {
            Surface.fill(
                extractor,
                badgeX,
                center - 7,
                badgeWidth,
                14,
                ColorTokens.INACTIVE_SELECTION,
            )
            extractor.text(
                font,
                badge.toString(),
                badgeX + SpacingTokens.S,
                center - font.lineHeight / 2,
                ColorTokens.TEXT_PRIMARY,
                false,
            )
        }
    }
    headerHits += WorkbenchChrome.Hit(
        header.x,
        header.y,
        right - header.x,
        header.height,
        null,
        toolWindow = id,
    )
}

private fun WorkbenchChrome.drawProblemTabs(
    extractor: GuiGraphicsExtractor,
    header: WorkbenchRect,
    caption: String,
    state: ProblemsUiState,
    right: Int,
    mouseX: Int,
    mouseY: Int,
) {
    val center = header.y + header.height / 2
    val textY = center - font.lineHeight / 2
    val file = Component.translatable("screen.databench.problems.file").string
    val project = Component.translatable("screen.databench.problems.project").string
    val fileCount = state.fileCount.takeIf { it > 0 }?.toString().orEmpty()
    val projectCount = state.projectCount.takeIf { it > 0 }?.toString().orEmpty()
    fun preferred(label: String, count: String): Int {
        val countWidth = if (count.isBlank()) 0 else SpacingTokens.M + font.width(count)
        return font.width(label) + SpacingTokens.XXL + countWidth
    }

    val preferredFile = preferred(file, fileCount)
    val preferredProject = preferred(project, projectCount)
    var x = header.x + SpacingTokens.S
    if (right - x >= font.width(caption) + 24 + preferredFile + preferredProject) {
        x += SpacingTokens.L
        extractor.text(font, caption, x, textY, ColorTokens.TEXT_PRIMARY, false)
        x += font.width(caption) + SpacingTokens.XL
    }
    val available = (right - x - SpacingTokens.S).coerceAtLeast(0)
    val first = minOf(preferredFile, available * 2 / 5)
    fun tab(label: String, count: String, width: Int, command: ProblemsCommand, selected: Boolean) {
        if (width <= 0) return
        val hit =
            WorkbenchChrome.Hit(x, center - BUTTON / 2, width, BUTTON, null, problem = command)
        headerHits += hit
        val hovered = hit.contains(mouseX, mouseY)
        if (selected || hovered) {
            Surface.fill(
                extractor,
                x,
                hit.y,
                width,
                hit.h,
                if (selected) ColorTokens.SELECTION else ColorTokens.HOVER,
            )
        }
        val padding = minOf(SpacingTokens.L, width / 8)
        val room = width - padding * 2
        val showCount = count.isNotEmpty() &&
                font.width(label) + SpacingTokens.M + font.width(count) <= room
        val title = font.ellipsize(label, room)
        val start = x + padding
        extractor.text(font, title, start, textY, ColorTokens.TEXT_PRIMARY, false)
        if (showCount) {
            extractor.text(
                font,
                count,
                start + font.width(title) + SpacingTokens.M,
                textY,
                ColorTokens.TEXT_SECONDARY,
                false,
            )
        }
        if (hovered && (title != label || !showCount && count.isNotEmpty())) {
            extractor.setTooltipForNextFrame(
                font,
                Component.literal((label + " " + count).trim()),
                (mouseX * uiScale()).toInt(),
                (mouseY * uiScale()).toInt(),
            )
        }
        x += width + SpacingTokens.S
    }
    tab(file, fileCount, first, ProblemsCommand.FILE, state.tab == ProblemsTab.FILE)
    tab(
        project,
        projectCount,
        minOf(available - first, preferredProject),
        ProblemsCommand.PROJECT_ERRORS,
        state.tab == ProblemsTab.PROJECT_ERRORS,
    )
}
