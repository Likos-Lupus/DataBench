package top.likoslupus.databench.presentation

import com.sun.management.ThreadMXBean
import top.likoslupus.databench.core.document.EditorDocument
import top.likoslupus.databench.core.editor.EmptyClipboard
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.presentation.editor.EditorDocumentSession
import top.likoslupus.databench.presentation.editor.EditorGroupId
import top.likoslupus.databench.presentation.editor.EditorIntent
import top.likoslupus.databench.presentation.editor.EditorViewModel
import java.lang.management.ManagementFactory
import java.util.*

private val metrics = ManagementFactory.getPlatformMXBean(ThreadMXBean::class.java)
private val path =
    requireNotNull(WorkspacePath.parseFull("pack/data/bench/function/main.mcfunction"))
private const val SAMPLES = 40
private var observed: Any? = null

fun main() {
    println("phase,median_ms,p95_ms,median_allocated_MiB")
    val warm = editor("say 第 1 行")
    repeat(800) {
        warm.insertText("x")
        warm.state()
        warm.tokensForLine(0)
    }
    for (lines in listOf(1_000, 10_000, 20_000, 20_001, 50_000)) {
        val text = (1..lines).joinToString("\r\n") { "execute as @s run say 第 $it 行" }
        val view = editor(text)
        measure("typing-$lines") {
            view.insertText("x")
            view.state()
        }
        view.openFind(false)
        view.apply(EditorIntent.UpdateSearchQuery("say"))
        view.setCaret(0)
        measure("typing-find-$lines") {
            view.insertText("x")
            view.state()
        }
        check(view.state().search.matchCount == lines)
        measure("visible-find-$lines") {
            val state = view.state()
            val index = view.controller.lineIndex()
            var count = 0
            for (line in 0 until 40) {
                state.decorations.forRange(
                    index.lineStart(line),
                    index.lineContentEnd(line)
                ) { _, _ ->
                    count++
                }
            }
            check(count >= 40)
            count
        }
    }
    for (percent in listOf(0, 10, 100)) {
        val text = (1..10_000).joinToString("\r\n") {
            val selector = if (it % 100 < percent) "@e[type=minecraft:pig]" else "@s"
            "execute as $selector run say 第 1 行"
        }
        val view = editor(text)
        measure("typing-$percent-pct-brackets") {
            view.insertText("x")
            view.state()
        }
    }
}

private fun editor(text: String): EditorViewModel =
    EditorDocumentSession(EditorDocument(text)).view(EditorGroupId.PRIMARY, EmptyClipboard, path)
            .also { it.setCaret(text.indexOf("行", text.length / 2)) }

private fun measure(phase: String, operation: () -> Any) {
    repeat(12) { observed = operation() }
    val nanos = LongArray(SAMPLES)
    val bytes = LongArray(SAMPLES)
    repeat(SAMPLES) { i ->
        val allocated = metrics.currentThreadAllocatedBytes
        val start = System.nanoTime()
        observed = operation()
        nanos[i] = System.nanoTime() - start
        bytes[i] = metrics.currentThreadAllocatedBytes - allocated
    }
    nanos.sort()
    bytes.sort()
    System.out.printf(
        Locale.ROOT,
        "%s,%.5f,%.5f,%.6f%n",
        phase,
        nanos[SAMPLES / 2] / 1e6,
        nanos[SAMPLES * 95 / 100 - 1] / 1e6,
        bytes[SAMPLES / 2] / 1_048_576.0,
    )
}
