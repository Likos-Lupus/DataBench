package top.likoslupus.databench.client.screen

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.client.screen.PluginPreferences.Status
import top.likoslupus.databench.presentation.plugin.DataBenchPlugin
import top.likoslupus.databench.presentation.plugin.PluginExtensions
import top.likoslupus.databench.presentation.plugin.PluginInfo
import top.likoslupus.databench.presentation.plugin.PluginManager
import top.likoslupus.databench.presentation.state.UiText

class PluginPreferencesTest {

    private fun plugin(id: String, vararg dependencies: String) =
        object : DataBenchPlugin {
            override val info =
                PluginInfo(id, UiText.literal(id), UiText.literal(id), "1.0", dependencies.toSet())

            override fun register(extensions: PluginExtensions) = Unit
        }

    private val plugins = listOf(plugin("base"), plugin("middle", "base"), plugin("leaf", "middle"))

    @Test
    fun disablingAPrerequisitePreviewsTheFullCascadeWithoutDeactivatingPlugins() {
        PluginManager(plugins).use { manager ->
            val draft = PluginPreferences(manager)
            assertEquals(setOf("middle", "leaf"), draft.toggle("base").map { it.id }.toSet())
            for (plugin in plugins) {
                assertEquals(Status.WILL_DISABLE, draft.status(plugin.info.id))
                assertTrue(manager.isEnabled(plugin.info.id))
            }
            draft.sync()
            assertEquals(Status.ENABLED, draft.status("leaf"))
            assertEquals(manager.disabled, draft.disabled)
        }
    }

    @Test
    fun restoringALeafAlsoPreviewsEnablingItsDependenciesAndLeavesBrokenPluginsAlone() {
        PluginManager(plugins + plugin("broken", "missing"), setOf("base")).use { manager ->
            val draft = PluginPreferences(manager)
            assertEquals(Status.DISABLED, draft.status("leaf"))
            assertEquals(setOf("middle", "base"), draft.toggle("leaf").map { it.id }.toSet())
            for (plugin in plugins) {
                assertEquals(Status.WILL_ENABLE, draft.status(plugin.info.id))
                assertFalse(manager.isEnabled(plugin.info.id))
            }
            assertEquals(Status.FAILED, draft.status("broken"))
            assertTrue(draft.toggle("broken").isEmpty())
            assertEquals(Status.FAILED, draft.status("missing"))
        }
    }

}
