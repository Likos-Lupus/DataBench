package top.likoslupus.databench.bootstrap

import org.slf4j.LoggerFactory
import top.likoslupus.databench.presentation.plugin.DataBenchPlugin
import java.util.*

internal object ClientPlugins {

    private val logger = LoggerFactory.getLogger(ClientPlugins::class.java)

    fun load(): List<DataBenchPlugin> =
        buildList {
            val providers = ServiceLoader.load(
                DataBenchPlugin::class.java,
                ClientPlugins::class.java.classLoader
            ).iterator()
            var failures = 0
            while (failures < 16) {
                try {
                    if (!providers.hasNext()) break
                    add(providers.next())
                } catch (error: ServiceConfigurationError) {
                    logger.warn("Could not load DataBench extension", error)
                    failures++
                }
            }
        }

}
