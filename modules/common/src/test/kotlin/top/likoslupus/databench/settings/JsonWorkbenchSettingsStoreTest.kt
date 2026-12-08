package top.likoslupus.databench.settings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.keymap.KeyStroke
import top.likoslupus.databench.presentation.keymap.KeyToken
import top.likoslupus.databench.presentation.settings.WorkbenchSettings
import top.likoslupus.databench.presentation.workbench.ToolWindowId
import top.likoslupus.databench.presentation.workbench.ToolWindowLayoutState
import top.likoslupus.databench.presentation.workbench.ToolWindowZone
import top.likoslupus.databench.presentation.workbench.ZoneLayout
import java.nio.file.Files
import java.nio.file.Path

class JsonWorkbenchSettingsStoreTest {

    @TempDir
    lateinit var root: Path

    @Test
    fun missingFileLoadsDefaults() {
        val store = store()

        assertEquals(WorkbenchSettings(), store.load())
    }

    @Test
    fun settingsRoundTrip() {
        val store = store()
        val settings = WorkbenchSettings(
            layout = ToolWindowLayoutState(
                zones = ToolWindowLayoutState.defaultZones() + (
                        ToolWindowZone.LEFT_TOP to ZoneLayout(
                            windows = listOf(ToolWindowId.PROJECT),
                            open = null,
                            pinned = false,
                            fraction = 0.31,
                        )
                        ),
            ),
            recentFiles = listOf("example/data/example/function/tick.mcfunction"),
            editorSplitEnabled = true,
            editorSplitFraction = 0.62,
        ).let {
            it.copy(
                keymap = it.keymap.withBinding(
                    ActionIds.FILE_SAVE_ALL,
                    KeyGesture.Chord(KeyStroke(KeyToken.F9)),
                ),
            )
        }

        store.save(settings)
        val loaded = store.load()

        assertEquals(0.31, loaded.layout.zone(ToolWindowZone.LEFT_TOP).fraction, 0.001)
        assertEquals(null, loaded.layout.zone(ToolWindowZone.LEFT_TOP).open)
        assertEquals(true, loaded.editorSplitEnabled)
        assertEquals("F9", loaded.keymap.bindingFor(ActionIds.FILE_SAVE_ALL)?.displayName)
    }

    @Test
    fun corruptFileFallsBackToDefaults() {
        val store = store()
        Files.createDirectories(root)
        Files.writeString(root.resolve("settings.json"), "{ not valid json")

        assertEquals(WorkbenchSettings(), store.load())
    }

    @Test
    fun unknownActionBindingsAreIgnored() {
        val store = store()
        Files.createDirectories(root)
        Files.writeString(
            root.resolve("settings.json"),
            /* language=JSON */
            """
                {
                  "version": 1,
                  "keymap": {
                    "bindings": {
                      "unknown.action": "Ctrl+Q"
                    }
                  }
                }
            """.trimIndent(),
        )

        assertTrue(store.load().keymap.overrides.isEmpty())
    }

    private fun store(): JsonWorkbenchSettingsStore =
        JsonWorkbenchSettingsStore(root.resolve("settings.json")) { it.run() }

}
