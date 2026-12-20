package top.likoslupus.databench.client.screen

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SearchTabWindowTest {

    @Test
    fun allCategoriesAreReachableWithLongLocalizedNamesInNarrowDialogs() {
        val widths = listOf(34, 42, 68, 95, 78, 70, 46, 58)
        for (budget in listOf(24, 84, 170, 280, 480, 560)) {
            for (active in widths.indices) {
                val visible = SearchTabWindow.fit(widths, active, budget)
                assertTrue(active in visible)
                assertTrue(visible.sumOf { widths[it].coerceAtMost(budget) } <= budget)
                if (budget >= widths.sum()) assertEquals(widths.indices, visible)
            }
        }
    }

}
