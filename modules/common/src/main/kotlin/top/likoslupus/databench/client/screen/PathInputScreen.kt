package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.render.toComponent
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.state.UiMessage
import top.likoslupus.databench.presentation.state.UiText

class PathInputScreen(
    private val mode: Mode,
    private val packId: PackId,
    private val initial: String,
    private val source: WorkspacePath? = null,
    private val back: Screen?,
    private val onSubmit: (String, (UiMessage?) -> Unit) -> Unit,
) : Screen(
    Component.translatable(
        when (mode) {
            Mode.NEW -> "screen.databench.new_file"
            Mode.RENAME -> "screen.databench.rename"
            Mode.MOVE -> "screen.databench.move"
        }
    )
) {

    enum class Mode {

        NEW,
        RENAME,
        MOVE,

    }

    private lateinit var editBox: EditBox
    private var pending = false
    private var errorMessage: UiMessage? = null
    private var value: String = initial

    override fun init() {
        val boxWidth = minOf(440, width - 48)
        val left = (width - boxWidth) / 2
        val boxY = height / 2 - 4
        editBox = EditBox(
            font,
            left,
            boxY,
            boxWidth,
            18,
            Component.empty()
        )
        editBox.setMaxLength(512)
        editBox.value = value
        editBox.isBordered = false
        editBox.setTextColor(DataBenchTheme.TEXT)
        editBox.setTextColorUneditable(DataBenchTheme.TEXT_DISABLED)
        editBox.setResponder {
            value = it
            errorMessage = null
        }
        addRenderableWidget(editBox)

        val buttonY = height / 2 + 36
        addRenderableWidget(
            FlatButton(
                x = width / 2 - 120,
                y = buttonY,
                width = 110,
                height = 20,
                label = Component.translatable("gui.cancel"),
                font = font,
                onPress = { minecraft.execute { minecraft.setScreen(back) } },
            )
        )
        addRenderableWidget(
            FlatButton(
                x = width / 2 + 10,
                y = buttonY,
                width = 110,
                height = 20,
                label = Component.translatable("screen.databench.apply"),
                font = font,
                onPress = ::submit,
            )
        )
        setInitialFocus(editBox)
        editBox.isFocused = true
    }

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(0, 0, width, height, DataBenchTheme.BACKGROUND)
        val boxWidth = minOf(440, width - 48)
        val left = (width - boxWidth) / 2
        val boxY = height / 2 - 4
        extractor.fill(left, boxY, left + boxWidth, boxY + 18, DataBenchTheme.PANEL)
        extractor.outline(left, boxY, boxWidth, 18, DataBenchTheme.BORDER)
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(extractor, mouseX, mouseY, partialTick)
        extractor.centeredText(
            font,
            title,
            width / 2,
            height / 2 - 48,
            DataBenchTheme.TEXT
        )
        extractor.text(
            font,
            Component.translatable("screen.databench.pack", packId.value),
            (width - minOf(440, width - 48)) / 2,
            height / 2 - 24,
            DataBenchTheme.TEXT_MUTED,
        )
        val hintY = height / 2 + 18
        val message = errorMessage
        if (message == null) {
            extractor.text(
                font,
                Component.translatable("screen.databench.path_hint"),
                (width - minOf(440, width - 48)) / 2,
                hintY,
                DataBenchTheme.TEXT_DISABLED,
            )
        } else {
            extractor.text(
                font,
                message.toComponent(),
                (width - minOf(440, width - 48)) / 2,
                hintY,
                DataBenchTheme.ERROR,
            )
        }
    }

    override fun keyPressed(event: KeyEvent): Boolean =
        if (event.key() == GLFW.GLFW_KEY_ENTER || event.key() == GLFW.GLFW_KEY_KP_ENTER) {
            submit()
            true
        } else {
            super.keyPressed(event)
        }

    private fun submit() {
        if (pending)
            return

        val raw = editBox.value.trim()
        if (raw.isEmpty()) {
            errorMessage = UiMessage(UiText("screen.databench.path_required"))
            return
        }

        if (mode != Mode.NEW && source == null) {
            return
        }

        pending = true
        editBox.active = false
        onSubmit(raw) { message ->
            pending = false
            editBox.active = true
            if (message == null) {
                minecraft.execute { minecraft.setScreen(back) }
            } else {
                errorMessage = message
            }
        }
    }

}
