package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.screens.Screen
import net.minecraft.network.chat.Component
import top.likoslupus.databench.client.session.EditorSession
import top.likoslupus.databench.client.widget.CodeEditorWidget

class DataBenchScreen(
    private val session: EditorSession,
) : Screen(Component.translatable("screen.databench.editor")) {

    private lateinit var editor: CodeEditorWidget

    override fun init() {
        editor = CodeEditorWidget(
            x = 8,
            y = 26,
            width = width - 16,
            height = height - 52,
            session = session,
            font = font,
        )
        addRenderableWidget(editor)
        setInitialFocus(editor)
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)

        extractor.fill(0, 0, width, 24, TOP_BAR)
        extractor.text(font, title, 8, 8, 0xFFFFFF)

        val index = session.controller.lineIndex()
        val line = index.lineOf(session.controller.selection.caret) + 1
        val column = index.columnOf(session.controller.selection.caret) + 1
        val status = Component.translatable("screen.databench.editor.status", line, column)
        extractor.fill(0, height - 20, width, height, STATUS_BAR)
        extractor.text(font, status, 8, height - 16, STATUS_TEXT)

        if (session.isDirty) {
            extractor.text(font, Component.literal("*"), width - 12, 8, DIRTY)
        }
    }

    override fun onClose() {
        if (session.isDirty) {
            minecraft.setScreen(UnsavedChangesScreen(session))
        } else {
            super.onClose()
        }
    }

    override fun isPauseScreen(): Boolean =
        false

    companion object {

        private const val TOP_BAR = 0xFF202020.toInt()
        private const val STATUS_BAR = 0xFF202020.toInt()
        private const val STATUS_TEXT = 0xFFA0A0A0.toInt()
        private const val DIRTY = 0xFFFFC857.toInt()

    }

}
