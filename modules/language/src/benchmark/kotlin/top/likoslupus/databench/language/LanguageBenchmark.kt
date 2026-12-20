package top.likoslupus.databench.language

import com.sun.management.ThreadMXBean
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.api.ParseResult
import top.likoslupus.databench.language.diagnostics.Inspections
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexUpdateResult
import top.likoslupus.databench.language.index.ProjectIndex
import java.lang.management.ManagementFactory
import java.util.*

private val profile = MinecraftVersionProfile.current
private val analyzer = DocumentAnalyzer()
private val metrics = ManagementFactory.getPlatformMXBean(ThreadMXBean::class.java)
private const val WARMUPS = 2
private const val SAMPLES = 5

fun main() {
    val runtime = Runtime.getRuntime()
    println(
        "Minecraft=${profile.minecraftVersion} JVM=${Runtime.version()} " +
                "cores=${runtime.availableProcessors()} " +
                "heapMiB=${runtime.maxMemory() shr 20} warmups=$WARMUPS samples=$SAMPLES"
    )
    println("phase,median_ms,min_ms,max_ms,median_allocated_MiB,observed")
    for (size in listOf(1_000, 10_000, 50_000)) {
        val lines = (1..size).joinToString("\r\n") { "execute as @s run say 第 $it 行" }
        val function = request("function/main.mcfunction", lines)
        measure("parse-function-$size-lines") {
            val result = analyzer.parse(function) as ParseResult.Parsed
            check(result.issues.isEmpty())
            function.text.length
        }
    }

    val tag =
        request("tags/function/load.json", (1..10_000).joinToString(",", """{"values":[""", "]}") {
            "\"bench:f$it\""
        })
    measure("analyze-tag-10000-ids") {
        val analysis = analyzer.analyze(tag)
        check(analysis.issues.isEmpty() && analysis.schemaViolations.isEmpty())
        analysis.references.size.also { check(it == 10_000) }
    }
    for (pairs in listOf(500, 5_000, 10_000)) benchmarkProject(pairs)
}

private fun benchmarkProject(pairs: Int) {
    val count = pairs * 2
    val files = buildList {
        repeat(pairs) { i ->
            add(request("function/f$i.mcfunction", "say $i"))
            add(request("tags/function/t$i.json", """{"values":["bench:f$i"]}"""))
        }
    }
    var entries = emptyList<FileIndexEntry>()
    measure("analyze-$count-files") {
        entries = files.map { checkNotNull(analyzer.analyze(it).fileEntry) }
        entries.size
    }
    val index = ProjectIndex(initialWorkspaceGeneration = 1)
    measure("rebuild-$count-files") {
        index.rebuild(entries)
        index.snapshot().files.size.also { check(it == count) }
    }
    var version = 0L
    measure("update-one-of-$count-files") {
        val next = request("function/f0.mcfunction", "say ${++version}", version)
        val entry = checkNotNull(analyzer.analyze(next).fileEntry)
        val result = index.update(entry) as IndexUpdateResult.Applied
        result.snapshot.declarationsById.size
    }
    measure("inspect-$count-files") {
        Inspections.inspect(index.snapshot()).size.also { check(it == 0) }
    }
}

private fun request(relative: String, text: String, version: Long = 0): ParseRequest {
    val path = checkNotNull(WorkspacePath.parseFull("pack/data/bench/$relative"))
    val stamp = AnalysisStamp.of(text, path, null, version, 1, null, profile)
    return ParseRequest(stamp, analyzer.classify(path), text)
}

private inline fun measure(phase: String, evaluate: () -> Int) {
    repeat(WARMUPS) { evaluate() }
    val nanos = LongArray(SAMPLES)
    val allocated = LongArray(SAMPLES)
    var observed = 0
    repeat(SAMPLES) { i ->
        val bytes = metrics.currentThreadAllocatedBytes
        val start = System.nanoTime()
        observed = evaluate()
        nanos[i] = System.nanoTime() - start
        allocated[i] = metrics.currentThreadAllocatedBytes - bytes
    }
    nanos.sort()
    allocated.sort()
    System.out.printf(
        Locale.ROOT,
        "%s,%.3f,%.3f,%.3f,%.3f,%d%n",
        phase,
        nanos[SAMPLES / 2] / 1e6,
        nanos.first() / 1e6,
        nanos.last() / 1e6,
        allocated[SAMPLES / 2] / 1_048_576.0,
        observed,
    )
}
