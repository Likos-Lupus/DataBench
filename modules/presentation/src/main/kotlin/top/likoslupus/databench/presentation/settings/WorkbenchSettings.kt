package top.likoslupus.databench.presentation.settings

import top.likoslupus.databench.presentation.keymap.KeymapConfig
import top.likoslupus.databench.presentation.workbench.ToolWindowLayoutState

data class WorkbenchSettings(
    val layout: ToolWindowLayoutState = ToolWindowLayoutState(),
    val keymap: KeymapConfig = KeymapConfig.default(),
    val editorSplitEnabled: Boolean = false,
    val editorSplitFraction: Double = 0.5,
    val recentFiles: List<String> = emptyList(),
) {

    fun normalized(): WorkbenchSettings =
        copy(
            layout = layout.normalized(),
            editorSplitFraction = editorSplitFraction.coerceIn(0.25, 0.75),
        )

}

interface WorkbenchSettingsStore {

    fun load(): WorkbenchSettings

    fun save(settings: WorkbenchSettings)

}
