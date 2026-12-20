package top.likoslupus.databench.settings

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import top.likoslupus.databench.core.editor.IndentationMode
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.keymap.KeyStroke
import top.likoslupus.databench.presentation.keymap.KeyToken
import top.likoslupus.databench.presentation.settings.EditorSettings
import top.likoslupus.databench.presentation.settings.WhitespaceDisplay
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
                sideSplitFraction = 0.68,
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
            disabledPlugins = setOf("databench.console", "example.tools"),
            showNotifications = false,
            editorSplitEnabled = true,
            editorSplitFraction = 0.62,
            uiScale = 0.75f,
            editor = EditorSettings(
                tabWidth = 2,
                indentationMode = IndentationMode.TABS,
                showLineNumbers = false,
                highlightCurrentLine = false,
                whitespace = WhitespaceDisplay.TRAILING,
                autoPair = false,
                softWrap = true,
                fontSize = 13,
                completionDelay = 0,
                showInlayHints = false,
                showMacroHints = false,
                showCodeVision = false,
            ),
        ).let {
            it.copy(
                keymap = it.keymap.withBinding(
                    ActionIds.FILE_SAVE_ALL,
                    KeyGesture.Chord(KeyStroke(KeyToken.F9)),
                )
                        .withBinding(
                            ActionId("plugin.example.tools.inspect"),
                            KeyGesture.Chord(KeyStroke(KeyToken.F8))
                        ),
            )
        }

        store.save(settings)
        val loaded = store.load()

        assertEquals(0.68, loaded.layout.sideSplitFraction, 0.001)
        assertEquals(settings.disabledPlugins, loaded.disabledPlugins)
        assertFalse(loaded.showNotifications)
        assertEquals(0.31, loaded.layout.zone(ToolWindowZone.LEFT_TOP).fraction, 0.001)
        assertEquals(null, loaded.layout.zone(ToolWindowZone.LEFT_TOP).open)
        assertEquals(true, loaded.editorSplitEnabled)
        assertEquals("F9", loaded.keymap.bindingFor(ActionIds.FILE_SAVE_ALL)?.displayName)
        assertEquals(
            "F8",
            loaded.keymap.bindingFor(ActionId("plugin.example.tools.inspect"))?.displayName
        )
        assertEquals(settings.editor, loaded.editor)
        assertEquals(0.75f, loaded.uiScale)
    }

    @Test
    fun corruptFileFallsBackToDefaults() {
        val store = store()
        Files.createDirectories(root)
        Files.writeString(root.resolve("settings.json"), "{ not valid json")

        assertEquals(WorkbenchSettings(), store.load())
    }

    @Test
    fun versionTwoSettingsLoadWithEditorDefaults() {
        val store = store()
        Files.createDirectories(root)
        Files.writeString(
            root.resolve("settings.json"),
            /* language=JSON */
            """
                {
                  "version": 2,
                  "editorSplitEnabled": true,
                  "editorSplitFraction": 0.7,
                  "recentFiles": ["a/b/c.mcfunction"]
                }
            """.trimIndent(),
        )

        val loaded = store.load()
        assertEquals(EditorSettings(), loaded.editor)
        assertTrue(loaded.editorSplitEnabled)
        assertEquals(listOf("a/b/c.mcfunction"), loaded.recentFiles)
        assertEquals(WorkbenchSettings().uiScale, loaded.uiScale)
        assertEquals(ToolWindowLayoutState().sideSplitFraction, loaded.layout.sideSplitFraction)
        assertTrue(loaded.showNotifications)
        assertTrue(loaded.disabledPlugins.isEmpty())
    }

    @Test
    fun invalidEditorValuesAreNormalized() {
        val store = store()
        Files.createDirectories(root)
        Files.writeString(
            root.resolve("settings.json"),
            /* language=JSON */
            """
                {
                  "version": 3,
                  "editor": {
                    "tabWidth": 99,
                    "indentationMode": "NOPE",
                    "showLineNumbers": "yes",
                    "highlightCurrentLine": 12,
                    "whitespace": "SOMETIMES",
                    "autoPair": null,
                    "unknown": 1
                  }
                }
            """.trimIndent(),
        )

        val editor = store.load().editor
        assertEquals(8, editor.tabWidth)
        assertEquals(IndentationMode.SPACES, editor.indentationMode)
        assertTrue(editor.showLineNumbers)
        assertTrue(editor.highlightCurrentLine)
        assertEquals(WhitespaceDisplay.NONE, editor.whitespace)
        assertTrue(editor.autoPair)
    }

    @Test
    fun missingIndividualEditorFieldsUseDefaults() {
        val store = store()
        Files.createDirectories(root)
        Files.writeString(
            root.resolve("settings.json"),
            /* language=JSON */
            """
                {
                  "version": 3,
                  "editor": {
                    "tabWidth": 3
                  }
                }
            """.trimIndent(),
        )

        val editor = store.load().editor
        assertEquals(3, editor.tabWidth)
        assertEquals(EditorSettings().indentationMode, editor.indentationMode)
        assertEquals(EditorSettings().whitespace, editor.whitespace)
    }

    @Test
    fun previousNavigationPreferenceMigratesOnceAndYieldsToExplicitCodeVisionSetting() {
        val store = store()
        Files.createDirectories(root)
        val file = root.resolve("settings.json")
        Files.writeString(file, """{"version":3,"editor":{"showGutterNavigation":false}}""")
        assertFalse(store.load().editor.showCodeVision)
        Files.writeString(
            file,
            """{"version":3,"editor":{"showGutterNavigation":false,"showCodeVision":true}}"""
        )
        assertTrue(store.load().editor.showCodeVision)
    }

    @Test
    fun invalidUiScaleIsClamped() {
        val store = store()
        Files.createDirectories(root)
        Files.writeString(
            root.resolve("settings.json"),
            /* language=JSON */
            """
                {
                  "version": 4,
                  "uiScale": 9.0
                }
            """.trimIndent(),
        )
        assertEquals(2f, store.load().uiScale)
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
