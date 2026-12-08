package top.likoslupus.databench.presentation.settings

import top.likoslupus.databench.presentation.keymap.KeymapConfig
import top.likoslupus.databench.presentation.workbench.ToolWindowLayoutState

data class WorkbenchSettings(
    val layout: ToolWindowLayoutState = ToolWindowLayoutState(),
    val keymap: KeymapConfig = KeymapConfig.default(),
    val editor: EditorSettings = EditorSettings(),
    val editorSplitEnabled: Boolean = false,
    val editorSplitFraction: Double = 0.5,
    val recentFiles: List<String> = emptyList(),
    val uiScale: Float = 0.5f,
) {

    fun normalized(): WorkbenchSettings =
        copy(
            layout = layout.normalized(),
            editor = editor.normalized(),
            editorSplitFraction = editorSplitFraction.coerceIn(0.25, 0.75),
            uiScale = uiScale.coerceIn(MIN_UI_SCALE, MAX_UI_SCALE),
        )

    companion object {

        const val MIN_UI_SCALE = 0.5f
        const val MAX_UI_SCALE = 2f

    }

}

interface WorkbenchSettingsStore {

    fun load(): WorkbenchSettings

    fun save(settings: WorkbenchSettings)

}
