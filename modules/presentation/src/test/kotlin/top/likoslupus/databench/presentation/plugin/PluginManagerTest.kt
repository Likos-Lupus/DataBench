package top.likoslupus.databench.presentation.plugin

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionIds
import top.likoslupus.databench.presentation.action.DataBenchAction
import top.likoslupus.databench.presentation.state.UiText
import top.likoslupus.databench.presentation.workbench.LiveSnippet
import java.util.concurrent.CancellationException

class PluginManagerTest {

    private val events = mutableListOf<String>()

    private fun provider(id: String, vararg needs: String, add: PluginExtensions.() -> Unit = {}) =
        object : DataBenchPlugin {
            override val info =
                PluginInfo(id, UiText.literal(id), UiText.literal("demo"), "1", needs.toSet())

            override fun register(extensions: PluginExtensions) =
                extensions.add()

            override fun activate(): AutoCloseable {
                events += "+$id"
                return AutoCloseable { events += "-$id" }
            }
        }

    private fun recordingProvider(id: String) =
        provider(id) {
            inspection { _, _, _ ->
                events += "checked"
                emptyList()
            }
        }

    @Test
    fun dependenciesControlRegistrationAndDisposalInBothDirections() {
        val id = ActionId("plugin.example.tools.make")
        val child = provider("example.tools", "example.lib") {
            action(DataBenchAction(id, UiText.literal("Make"))) {}
            snippet(requireNotNull(LiveSnippet.parse("make", "say hi")))
        }
        val manager = PluginManager(listOf(child, provider("example.lib")))
        assertEquals(listOf("+example.lib", "+example.tools"), events)
        assertTrue(manager.contains(id))
        assertTrue(manager.snippets.any { it.prefix == "make" })
        manager.configure(manager.toggle(manager.disabled, "example.lib"))
        assertFalse(manager.contains(id))
        assertTrue(manager.snippets.none { it.prefix == "make" })
        assertEquals(listOf("-example.tools", "-example.lib"), events.takeLast(2))
        manager.configure(manager.toggle(manager.disabled, "example.tools"))
        assertTrue(manager.contains(id))
        assertEquals(listOf("+example.lib", "+example.tools"), events.takeLast(2))
        manager.close()
        manager.close()
        assertEquals(8, events.size)
        assertFalse(manager.contains(id))
    }

    @Test
    fun badProvidersCannotReplaceBundledActionsOrPreventIndependentInspections() {
        val failures = mutableListOf<String>()
        val bad = provider("bad") {
            action(DataBenchAction(ActionIds.FILE_RENAME, UiText.literal("oops"))) {}
        }
        val broken = provider("broken") { inspection { _, _, _ -> error("oops") } }
        val good = recordingProvider("good")
        val plugins = listOf(
            bad,
            broken,
            good,
            provider("good"),
            provider("cycle", "cycle"),
            provider("missing", "other"),
        )
        PluginManager(plugins) { id, _ -> failures += id }.use { manager ->
            manager.inspect(IndexSnapshot.of(1, 1, emptyMap()), null)
            assertEquals(listOf("bad", "good", "broken"), failures)
            assertEquals(4, manager.entries.count { it.failure != null })
            assertTrue(manager.isEnabled("good"))
            assertTrue(manager.contains(ActionIds.FILE_RENAME))
            assertTrue("checked" in events)
            manager.configure(
                setOf("databench.hierarchy", "databench.templates", "databench.console")
            )
            assertFalse(manager.contains(ActionIds.CALLERS))
            assertFalse(manager.contains(ActionIds.CONSOLE))
            assertTrue(manager.snippets.isEmpty())
        }
    }

    @Test
    fun cancellationStopsSubsequentChecks() {
        val first = provider("first") { inspection { _, _, _ -> throw CancellationException() } }
        val last = recordingProvider("last")
        PluginManager(listOf(first, last)).use { manager ->
            assertThrows(CancellationException::class.java) {
                manager.inspect(IndexSnapshot.of(1, 1, emptyMap()), null)
            }
            assertFalse("checked" in events)
        }
    }

}
