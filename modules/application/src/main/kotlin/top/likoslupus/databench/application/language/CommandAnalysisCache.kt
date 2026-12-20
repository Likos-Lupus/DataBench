package top.likoslupus.databench.application.language

import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.mcfunction.CommandLineAnalysis
import top.likoslupus.databench.language.mcfunction.CommandSourceLine

internal class CommandAnalysisCache {

    private val entries = LinkedHashMap<String, CommandLineAnalysis.Parsed>(256, 0.75f, true)
    private var characters = 0
    private var scope: AnalysisStamp? = null

    @Synchronized
    fun missing(
        stamp: AnalysisStamp,
        lines: List<CommandSourceLine>,
        results: MutableMap<Int, CommandLineAnalysis>,
    ): List<CommandSourceLine> {
        val previous = scope
        if (previous == null || stamp.workspaceGeneration != previous.workspaceGeneration ||
            stamp.runtimeGeneration != previous.runtimeGeneration || stamp.profile != previous.profile
        ) {
            clear()
            scope = stamp
        }
        val missing = LinkedHashMap<String, CommandSourceLine>()
        for (line in lines) {
            val parsed = entries[line.text]
            if (parsed == null) missing.putIfAbsent(line.text, line)
            else results[line.lineNumber] = parsed
        }
        return missing.values.toList()
    }

    @Synchronized
    fun store(stamp: AnalysisStamp, results: Map<String, CommandLineAnalysis?>) {
        val current = scope ?: return
        if (stamp.workspaceGeneration != current.workspaceGeneration ||
            stamp.runtimeGeneration != current.runtimeGeneration || stamp.profile != current.profile
        ) return
        for ((text, result) in results) {
            if (result !is CommandLineAnalysis.Parsed || text.length > MAX_CHARACTERS) continue
            if (entries.put(text, result) == null) characters += text.length
            while (characters > MAX_CHARACTERS || entries.size > MAX_ENTRIES) {
                characters -= entries.pollFirstEntry().key.length
            }
        }
    }

    @Synchronized
    fun clear() {
        entries.clear()
        scope = null
        characters = 0
    }

    private companion object {

        const val MAX_CHARACTERS = 512 * 1024
        const val MAX_ENTRIES = 8192
    }

}
