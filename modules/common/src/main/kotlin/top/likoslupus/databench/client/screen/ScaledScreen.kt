package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.MouseButtonEvent
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.compat.currentScreen
import top.likoslupus.databench.client.compat.showScreen
import top.likoslupus.databench.client.theme.ColorTokens
import top.likoslupus.databench.presentation.settings.WorkbenchSettings
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal data class PageViewport(
    val guiWidth: Int,
    val guiHeight: Int,
    val requestedScale: Float,
    val guiScale: Int = 1,
) {

    private val pixels = minOf(guiWidth / 800f, guiHeight / 480f) * guiScale
    private val base = pixels.roundToInt().coerceIn(1, guiScale) / guiScale.toFloat()
    private val limit = minOf(
        WorkbenchSettings.MAX_UI_SCALE * base,
        guiWidth.coerceAtLeast(1) / 520f,
        guiHeight.coerceAtLeast(1) / 320f,
    )
    val scale = ((requestedScale.takeIf(Float::isFinite)
        ?: 1f).coerceAtLeast(WorkbenchSettings.MIN_UI_SCALE) * base)
            .coerceIn(minOf(WorkbenchSettings.MIN_UI_SCALE, 1f / guiScale, limit), limit)
    val zoom = scale / base
    val width = ceil(guiWidth.coerceAtLeast(1) / scale).toInt()
    val height = ceil(guiHeight.coerceAtLeast(1) / scale).toInt()

    fun logical(value: Double): Double =
        value / scale

    fun pixel(value: Int): Int =
        floor(logical(value.toDouble())).toInt()

    fun gui(value: Int): Int =
        (value * scale).roundToInt()

}

abstract class ScaledScreen(
    title: Component,
    private val back: Screen? = null,
    private val zoom: () -> Float = { (back as? ScaledScreen)?.requestedUiScale() ?: 1f },
) : Screen(title) {

    private lateinit var viewport: PageViewport

    val appliedUiScale: Float get() = viewport.scale

    protected val appliedZoom: Float get() = viewport.zoom

    protected open fun requestedUiScale(): Float =
        zoom()

    protected open val overlay: Boolean get() = false

    final override fun init() {
        useViewport(
            PageViewport(
                width,
                height,
                requestedUiScale(),
                minecraft.window.guiScale.coerceAtLeast(1),
            )
        )
        layoutPage()
    }

    protected open fun layoutPage() {}

    final override fun setInitialFocus() {
        if (focused == null) super.setInitialFocus()
    }

    final override fun repositionElements() {
        useViewport(
            PageViewport(
                width,
                height,
                requestedUiScale(),
                minecraft.window.guiScale.coerceAtLeast(1),
            )
        )
        repositionPage()
        if (minecraft.currentScreen === this) focused?.takeIf { !it.isFocused }?.isFocused = true
    }

    private fun useViewport(next: PageViewport) {
        viewport = next
        width = next.width
        height = next.height
        if (overlay && back is ScaledScreen && back.viewport != next) {
            back.useViewport(next)
            back.repositionPage()
        }
    }

    protected open fun repositionPage() {
        val previous = focused
        val index = children().indexOf(previous)
        clearFocus()
        clearWidgets()
        isDragging = false
        layoutPage()
        val replacement = children().getOrNull(index)
        if (replacement != null && replacement.javaClass == previous?.javaClass)
            setInitialFocus(replacement)
    }

    override fun tick() {
        super.tick()
        val requested = requestedUiScale()
        if (requested != viewport.requestedScale) {
            val next = viewport.copy(requestedScale = requested)
            val changed = next.scale != viewport.scale
            useViewport(next)
            if (changed) repositionPage()
        }
    }

    final override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        if (overlay && back is ScaledScreen) {
            back.extractBackground(extractor, -1, -1, partialTick)
            extractor.nextStratum()
            back.extractRenderState(extractor, -1, -1, partialTick)
            extractor.nextStratum()
        }
        scaled(extractor) {
            extractPageBackground(
                extractor,
                viewport.pixel(mouseX),
                viewport.pixel(mouseY),
                partialTick,
            )
        }
    }

    protected open fun extractPageBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, ColorTokens.BACKGROUND)
    }

    final override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        scaled(extractor) {
            extractPage(extractor, viewport.pixel(mouseX), viewport.pixel(mouseY), partialTick)
        }
    }

    protected open fun extractPage(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)
    }

    private inline fun scaled(extractor: GuiGraphicsExtractor, render: () -> Unit) {
        val pose = extractor.pose()
        pose.pushMatrix()
        try {
            pose.scale(appliedUiScale, appliedUiScale)
            render()
        } finally {
            pose.popMatrix()
        }
    }

    protected fun tooltip(extractor: GuiGraphicsExtractor, text: Component, x: Int, y: Int) {
        val available = (viewport.guiWidth - 28).coerceIn(1, 360)
        val lines = font.split(text, available)
        extractor.setTooltipForNextFrame(font, lines, viewport.gui(x), viewport.gui(y))
    }

    private fun logical(event: MouseButtonEvent) =
        MouseButtonEvent(
            viewport.logical(event.x()),
            viewport.logical(event.y()),
            event.buttonInfo(),
        )

    final override fun mouseClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean =
        pageClicked(logical(event), doubleClick)

    protected open fun pageClicked(event: MouseButtonEvent, doubleClick: Boolean): Boolean =
        super.mouseClicked(event, doubleClick)

    final override fun mouseMoved(mouseX: Double, mouseY: Double) =
        pageMoved(viewport.logical(mouseX), viewport.logical(mouseY))

    protected open fun pageMoved(mouseX: Double, mouseY: Double) =
        super.mouseMoved(mouseX, mouseY)

    final override fun mouseDragged(
        event: MouseButtonEvent,
        dragX: Double,
        dragY: Double,
    ): Boolean =
        pageDragged(logical(event), viewport.logical(dragX), viewport.logical(dragY))

    protected open fun pageDragged(event: MouseButtonEvent, dragX: Double, dragY: Double): Boolean =
        super.mouseDragged(event, dragX, dragY)

    final override fun mouseScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean =
        pageScrolled(viewport.logical(mouseX), viewport.logical(mouseY), scrollX, scrollY)

    protected open fun pageScrolled(
        mouseX: Double,
        mouseY: Double,
        scrollX: Double,
        scrollY: Double,
    ): Boolean =
        super.mouseScrolled(mouseX, mouseY, scrollX, scrollY)

    final override fun mouseReleased(event: MouseButtonEvent): Boolean =
        pageReleased(logical(event))

    protected open fun pageReleased(event: MouseButtonEvent): Boolean =
        super.mouseReleased(event)

    override fun removed() {
        focused?.isFocused = false
        isDragging = false
        super.removed()
    }

    override fun onClose() {
        minecraft.execute {
            if (minecraft.currentScreen === this) minecraft.showScreen(back)
        }
    }

    override fun isPauseScreen() = false

}
