package top.likoslupus.databench.client.screen

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import top.likoslupus.databench.client.theme.SizeTokens
import top.likoslupus.databench.client.theme.SpacingTokens

class SettingsDropdownTest {

    @Test
    fun dropdownInShortWindowsLeavesTheSettingAndTheFooterVisible() {
        val top = 46
        val footer = 272
        val row = SizeTokens.TREE_ROW
        val inset = 2 * SpacingTokens.S
        for (y in 72..footer - row step row) {
            for (choices in listOf(2, 5, 16)) {
                val menu = SettingsDropdown.fit(top, footer, y, y + row, choices)
                assertTrue(menu.top >= top)
                assertTrue(menu.top + menu.height <= footer)
                assertTrue(menu.top + menu.height <= y || menu.top >= y + row)
                assertEquals(0, (menu.height - inset) % row)
                assertTrue((menu.height - inset) / row in 1..choices)
            }
        }
    }

}
