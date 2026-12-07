package top.likoslupus.databench.client.screen

import net.minecraft.client.gui.GuiGraphicsExtractor
import net.minecraft.client.gui.components.EditBox
import net.minecraft.client.gui.screens.Screen
import net.minecraft.client.input.KeyEvent
import net.minecraft.network.chat.Component
import org.lwjgl.glfw.GLFW
import top.likoslupus.databench.client.session.WorkspaceSession
import top.likoslupus.databench.client.theme.DataBenchTheme
import top.likoslupus.databench.client.widget.FlatButton
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspaceError
import top.likoslupus.databench.core.workspace.model.WorkspacePath

class PathInputScreen(
    private val session: WorkspaceSession,
    private val mode: Mode,
    private val packId: PackId,
    private val initial: String,
    private val source: WorkspacePath? = null,
    private val back: Screen?,
) : Screen(
    Component.translatable(
        if (mode == Mode.NEW) "screen.databench.new_file" else "screen.databench.rename"
    )
) {

    enum class Mode {

        NEW,
        RENAME,

    }

    private lateinit var editBox: EditBox
    private var pending = false
    private var errorText: String? = null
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
        editBox.value = value
        editBox.setMaxLength(512)
        editBox.isBordered = false
        editBox.setTextColor(DataBenchTheme.TEXT)
        editBox.setTextColorUneditable(DataBenchTheme.TEXT_DISABLED)
        editBox.setResponder {
            value = it
            errorText = null
        }
        addRenderableWidget(editBox)
        setInitialFocus(editBox)

        val buttonY = height / 2 + 36
        addRenderableWidget(
            FlatButton(
                x = width / 2 - 120,
                y = buttonY,
                width = 110,
                height = 20,
                label = Component.translatable("gui.cancel"),
                font = font,
                onPress = { minecraft.setScreen(back) },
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
    }

    override fun extractBackground(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        extractor.fill(
            0,
            0,
            width,
            height,
            DataBenchTheme.BACKGROUND
        )
        val boxWidth = minOf(440, width - 48)
        val left = (width - boxWidth) / 2
        val boxY = height / 2 - 4
        extractor.fill(
            left,
            boxY,
            left + boxWidth,
            boxY + 18,
            DataBenchTheme.PANEL
        )
        extractor.outline(
            left,
            boxY,
            boxWidth,
            18,
            DataBenchTheme.BORDER
        )
    }

    override fun extractRenderState(
        extractor: GuiGraphicsExtractor,
        mouseX: Int,
        mouseY: Int,
        partialTick: Float,
    ) {
        super.extractRenderState(
            extractor,
            mouseX,
            mouseY,
            partialTick
        )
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
        if (errorText == null) {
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
                Component.literal(errorText ?: ""),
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
        if (pending) return
        val raw = editBox.value.trim()
        if (raw.isEmpty()) {
            errorText = "Path is required."
            return
        }
        pending = true
        editBox.active = false
        val callback: (WorkspaceError?) -> Unit = { error ->
            pending = false
            editBox.active = true
            if (error == null) {
                minecraft.setScreen(back)
            } else {
                errorText = describe(error)
            }
        }

        when (mode) {
            Mode.NEW -> session.createFile(packId, raw, callback)
            Mode.RENAME -> {
                val from = source
                if (from == null) {
                    pending = false
                    editBox.active = true
                    errorText = "No source file selected."
                    return
                }
                session.rename(from, raw, callback)
            }
        }
    }

    private fun describe(error: WorkspaceError): String =
        error.detail ?: when (error) {
            is WorkspaceError.ReadOnly -> "This pack is read-only."
            is WorkspaceError.Conflict -> "The file changed on disk."
            is WorkspaceError.AlreadyExists -> "That path already exists."
            is WorkspaceError.PermissionDenied -> "Permission denied."
            is WorkspaceError.TooLarge -> "The file is too large."
            else -> "Could not complete the operation."
        }

}
