package top.likoslupus.databench.client.widget

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.client.theme.IconRenderer
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens
import top.likoslupus.databench.presentation.action.ActionIcon
import top.likoslupus.databench.presentation.state.WorkbenchUiState
import top.likoslupus.databench.presentation.workbench.*

internal fun WorkbenchChrome.drawStripes(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    drawStripe(
        extractor,
        current,
        rects.leftStripe,
        ToolWindowZone.LEFT_TOP,
        ToolWindowZone.LEFT_BOTTOM,
        left = true,
        mouseX,
        mouseY,
    )
    drawStripe(
        extractor,
        current,
        rects.rightStripe,
        ToolWindowZone.RIGHT_TOP,
        ToolWindowZone.RIGHT_BOTTOM,
        left = false,
        mouseX,
        mouseY,
    )
}

internal fun WorkbenchChrome.drawStripe(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    stripe: WorkbenchRect,
    topZone: ToolWindowZone,
    bottomZone: ToolWindowZone,
    left: Boolean,
    mouseX: Int,
    mouseY: Int,
) {
    extractor.fill(
        stripe.x, stripe.y,
        stripe.right, stripe.bottom,
        ColorTokens.PANEL_SECONDARY
    )
    extractor.fill(
        if (left) stripe.right - 1 else stripe.x, stripe.y,
        if (left) stripe.right else stripe.x + 1, stripe.bottom,
        ColorTokens.BORDER,
    )

    val labels = WorkbenchLayout.showLabels(current.layout, width)
    val itemHeight = WorkbenchLayout.itemHeight(current.layout, metrics(), width)

    var top = stripe.y + SpacingTokens.XS
    stripeWindows(current, left, bottom = false).forEach { id ->
        top = drawStripeItem(
            extractor,
            current,
            stripe,
            id,
            top,
            itemHeight,
            labels,
            mouseX,
            mouseY
        )
    }

    val bottomWindows = stripeWindows(current, left, bottom = true)
    val bottomY = stripe.bottom - SpacingTokens.XS - bottomWindows.size * itemHeight
    if (bottomY > top + SpacingTokens.S) {
        extractor.fill(
            stripe.x + SpacingTokens.S,
            bottomY - SpacingTokens.S,
            stripe.right - SpacingTokens.S,
            bottomY - SpacingTokens.S + 1,
            ColorTokens.BORDER,
        )
    }
    var bottomTop = bottomY.coerceAtLeast(top)
    bottomWindows.forEach { id ->
        bottomTop = drawStripeItem(
            extractor,
            current,
            stripe,
            id,
            bottomTop,
            itemHeight,
            labels,
            mouseX,
            mouseY,
        )
    }
}

internal fun stripeWindows(
    current: WorkbenchUiState,
    left: Boolean,
    bottom: Boolean,
): List<ToolWindowId> {
    val layout = current.layout
    val zones = when {
        left && !bottom -> listOf(ToolWindowZone.LEFT_TOP, ToolWindowZone.LEFT_BOTTOM)
        left -> listOf(ToolWindowZone.BOTTOM_LEFT)
        !bottom -> listOf(ToolWindowZone.RIGHT_TOP, ToolWindowZone.RIGHT_BOTTOM)
        else -> listOf(ToolWindowZone.BOTTOM_RIGHT)
    }
    return zones
            .flatMap(layout::windowsFor)
            .filter { layout.zoneOf(it) in zones }
            .distinct()
}

internal fun WorkbenchChrome.drawStripeItem(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    stripe: WorkbenchRect,
    id: ToolWindowId,
    top: Int,
    itemHeight: Int,
    labels: Boolean,
    mouseX: Int,
    mouseY: Int,
): Int {
    val window = current.toolWindows.firstOrNull { it.id == id }
        ?: return top + itemHeight

    val hit = WorkbenchChrome.Hit(
        stripe.x, top,
        stripe.width, itemHeight,
        null,
        toolWindow = id
    )
    when {
        window.active -> extractor.fill(
            hit.x + 1,
            hit.y + 1,
            hit.x + hit.w - 1,
            hit.y + hit.h - 1,
            ColorTokens.SELECTION,
        )

        hit.contains(mouseX, mouseY) -> extractor.fill(
            hit.x + 1,
            hit.y + 1,
            hit.x + hit.w - 1,
            hit.y + hit.h - 1,
            ColorTokens.ACCENT_HOVER,
        )
    }

    if (labels) {
        IconRenderer.draw(
            extractor,
            id.icon,
            stripe.x + (stripe.width - SizeTokens.ICON_NORMAL) / 2,
            top + 4,
        )
        val text = Component.translatable(id.labelKey).string
        val maxWidth = stripe.width - 4
        splitLabel(text, maxWidth).forEachIndexed { index, line ->
            extractor.text(
                font,
                font.plainSubstrByWidth(line, maxWidth),
                stripe.x + (stripe.width - font.width(line).coerceAtMost(maxWidth)) / 2,
                top + 5 + SizeTokens.ICON_NORMAL + 3 + index * font.lineHeight,
                if (window.active) ColorTokens.TEXT_PRIMARY else ColorTokens.TEXT_SECONDARY,
            )
        }
    } else {
        IconRenderer.draw(
            extractor,
            id.icon,
            stripe.x + (stripe.width - SizeTokens.ICON_NORMAL) / 2,
            top + (itemHeight - SizeTokens.ICON_NORMAL) / 2,
        )
    }

    window.badge?.takeIf { it > 0 }?.let { badge ->
        val text = badge.toString()
        val badgeX = stripe.x + stripe.width - font.width(text) - 2
        extractor.fill(
            badgeX - 2,
            top + 2,
            badgeX + font.width(text) + 1,
            top + 4 + font.lineHeight,
            ColorTokens.ERROR,
        )
        extractor.text(font, text, badgeX, top + 3, ColorTokens.TEXT_PRIMARY)
    }

    if (hit.contains(mouseX, mouseY)) {
        val label = Component.translatable(id.labelKey).string
        val shortcut = current.actionStates[id.actionId]?.shortcut
        extractor.setTooltipForNextFrame(
            font,
            Component.literal(if (shortcut != null) "$label  $shortcut" else label),
            (mouseX * uiScale()).toInt(),
            (mouseY * uiScale()).toInt(),
        )
    }
    stripeHits += hit
    return top + itemHeight
}

internal fun WorkbenchChrome.splitLabel(text: String, maxWidth: Int): List<String> {
    val words = text.split(' ')
    if (words.size <= 1)
        return listOf(text)

    var best = listOf(text)
    var bestBalance = Int.MAX_VALUE
    for (index in 1 until words.size) {
        val left = words.subList(0, index).joinToString(" ")
        val right = words.subList(index, words.size).joinToString(" ")
        val balance = kotlin.math.abs(font.width(left) - font.width(right))
        if (balance < bestBalance) {
            bestBalance = balance
            best = listOf(left, right)
        }
    }
    return best
}

internal fun WorkbenchChrome.drawZones(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    rects: WorkbenchRects,
    mouseX: Int,
    mouseY: Int,
) {
    extractor.fill(
        rects.editor.x,
        rects.editor.y,
        rects.editor.right,
        rects.editor.bottom,
        ColorTokens.EDITOR,
    )
    rects.zones.forEach { (zone, zoneRects) ->
        drawZone(extractor, current, zone, zoneRects, mouseX, mouseY)
    }
}

internal fun WorkbenchChrome.drawZone(
    extractor: GuiGraphicsExtractor,
    current: WorkbenchUiState,
    zone: ToolWindowZone,
    zoneRects: ZoneRects,
    mouseX: Int,
    mouseY: Int,
) {
    val rect = zoneRects.rect
    extractor.fill(
        rect.x, rect.y,
        rect.right, rect.bottom,
        ColorTokens.PANEL
    )
    val layout = current.layout.zone(zone)
    val activeId = layout.open ?: return
    val header = zoneRects.header
    extractor.fill(
        header.x, header.y,
        header.right, header.bottom,
        ColorTokens.PANEL_HEADER
    )
    extractor.fill(
        header.x, header.bottom - 1,
        header.right, header.bottom,
        ColorTokens.BORDER
    )

    IconRenderer.draw(
        extractor,
        activeId.icon,
        header.x + SpacingTokens.S, header.y + 7
    )
    extractor.text(
        font,
        Component.translatable(activeId.labelKey),
        header.x + SpacingTokens.S + 20,
        header.y + (header.height - font.lineHeight) / 2,
        ColorTokens.TEXT_PRIMARY,
    )
    headerHits += WorkbenchChrome.Hit(
        header.x,
        header.y,
        (header.width - 56).coerceAtLeast(1),
        header.height,
        null,
        toolWindow = activeId,
    )

    val headerHovered = mouseX in header.x..<header.right && mouseY in header.y..<header.bottom
    if (headerHovered) {
        val closeX = header.right - 16
        val pinX = header.right - 34
        drawHeaderIcon(
            extractor,
            ActionIcon.PIN,
            pinX,
            header.y + 5,
            WorkbenchChrome.Hit(pinX, header.y, 16, header.height, null, pinZone = zone),
            mouseX,
            mouseY,
            layout.pinned,
        )
        drawHeaderIcon(
            extractor,
            ActionIcon.CLOSE,
            closeX,
            header.y + 5,
            WorkbenchChrome.Hit(closeX, header.y, 16, header.height, null, hideZone = zone),
            mouseX,
            mouseY,
            false,
        )
    }

    if (zone.isSide) {
        extractor.fill(
            if (zone == ToolWindowZone.LEFT_TOP || zone == ToolWindowZone.LEFT_BOTTOM) {
                rect.right - 1
            } else {
                rect.x
            },
            rect.y,
            if (zone == ToolWindowZone.LEFT_TOP || zone == ToolWindowZone.LEFT_BOTTOM) {
                rect.right
            } else {
                rect.x + 1
            },
            rect.bottom,
            ColorTokens.BORDER,
        )
    }
}

internal fun WorkbenchChrome.drawHeaderIcon(
    extractor: GuiGraphicsExtractor,
    icon: ActionIcon,
    iconX: Int,
    iconY: Int,
    hit: WorkbenchChrome.Hit,
    mouseX: Int,
    mouseY: Int,
    active: Boolean,
) {
    if (hit.contains(mouseX, mouseY)) {
        extractor.fill(
            hit.x, hit.y,
            hit.x + hit.w, hit.y + hit.h,
            ColorTokens.HOVER
        )
    }
    IconRenderer.draw(extractor, icon, iconX, iconY, SizeTokens.ICON_SMALL)
    if (active) {
        extractor.fill(
            hit.x + 4,
            hit.y + hit.h - 3,
            hit.x + hit.w - 4,
            hit.y + hit.h - 2,
            ColorTokens.ACCENT
        )
    }
    headerHits += hit
}
