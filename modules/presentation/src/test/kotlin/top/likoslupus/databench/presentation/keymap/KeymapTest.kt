package top.likoslupus.databench.presentation.keymap

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.presentation.action.ActionIds

class KeymapTest {

    @Test
    fun parsesAndFormatsChords() {
        val gesture = KeymapParser.parse("Ctrl+Shift+A")

        assertEquals(
            KeyGesture.Chord(KeyStroke(KeyToken.A, ctrl = true, shift = true)),
            gesture,
        )
        assertEquals("Ctrl+Shift+A", KeymapParser.format(gesture!!))
    }

    @Test
    fun parsesDoubleShift() {
        assertEquals(
            KeyGesture.DoubleTap(KeyToken.SHIFT),
            KeymapParser.parse("Shift Shift"),
        )
    }

    @Test
    fun defaultShortcutsMatchDesign() {
        val config = KeymapConfig.default()

        assertEquals(
            KeyGesture.DoubleTap(KeyToken.SHIFT),
            config.bindingFor(ActionIds.NAVIGATION_SEARCH_EVERYWHERE),
        )
        assertEquals(
            KeyGesture.Chord(KeyStroke(KeyToken.A, ctrl = true, shift = true)),
            config.bindingFor(ActionIds.NAVIGATION_FIND_ACTION),
        )
        assertEquals(
            KeyGesture.Chord(KeyStroke(KeyToken.F6, shift = true)),
            config.bindingFor(ActionIds.FILE_RENAME),
        )
    }

    @Test
    fun defaultKeymapHasNoConflicts() {
        assertTrue(KeymapConfig.default().conflicts().isEmpty())
    }

    @Test
    fun overridesAndResetWork() {
        val config = KeymapConfig.default()
                .withBinding(
                    ActionIds.FILE_SAVE_ALL,
                    KeyGesture.Chord(KeyStroke(KeyToken.F9)),
                )

        assertEquals("F9", config.bindingFor(ActionIds.FILE_SAVE_ALL)?.displayName)
        assertEquals(
            "Ctrl+S",
            config.reset(ActionIds.FILE_SAVE_ALL)
                    .bindingFor(ActionIds.FILE_SAVE_ALL)?.displayName,
        )
    }

    @Test
    fun unboundActionHasNoShortcut() {
        val config = KeymapConfig.default().withoutBinding(ActionIds.FILE_SAVE_ALL)

        assertNull(config.bindingFor(ActionIds.FILE_SAVE_ALL))
    }

    @Test
    fun conflictsAreDetected() {
        val config = KeymapConfig.default().withBinding(
            ActionIds.FILE_SAVE_ALL,
            KeymapParser.parse("Shift+F6")!!,
        )

        val conflict = config.conflicts().firstOrNull()
        assertNotNull(conflict)
        assertTrue(conflict!!.actions.contains(ActionIds.FILE_SAVE_ALL))
        assertTrue(conflict.actions.contains(ActionIds.FILE_RENAME))
    }

    @Test
    fun resetAllRemovesOverrides() {
        val config = KeymapConfig.default()
                .withBinding(ActionIds.FILE_SAVE_ALL, KeymapParser.parse("F9")!!)
                .resetAll()

        assertTrue(config.overrides.isEmpty())
    }

}
