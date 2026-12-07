package top.likoslupus.databench.bootstrap

import net.minecraft.client.Minecraft
import top.likoslupus.databench.client.screen.DataBenchScreen
import top.likoslupus.databench.client.session.EditorSession
import java.util.concurrent.atomic.AtomicBoolean

object DataBenchBootstrap {

    private val initialized = AtomicBoolean(false)
    private var editorSession: EditorSession? = null

    fun initialize() {
        if (initialized.compareAndSet(false, true)) {
            println("DATABENCH_BOOTSTRAP initialized=true")
        }
    }

    fun openEditor(minecraft: Minecraft) {
        val session = editorSession ?: EditorSession().also { editorSession = it }
        minecraft.setScreen(DataBenchScreen(session))
    }

}
