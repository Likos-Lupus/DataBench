package top.likoslupus.databench.application.refactor

import top.likoslupus.databench.core.document.LineIndex
import top.likoslupus.databench.core.document.TextEdit
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.WorkspacePathRules
import top.likoslupus.databench.core.workspace.model.FileContent
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.CancellationToken
import top.likoslupus.databench.language.api.IssueSeverity
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.document.ResourceKind
import top.likoslupus.databench.language.document.VersionedResourceLayout
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.mcfunction.isMacroParameterName
import top.likoslupus.databench.language.semantic.*

internal class RefactoringPlanner(
    private val index: IndexSnapshot,
    private val files: Map<WorkspacePath, FileContent>,
    private val directory: DirectoryMove?,
    private val cancellation: CancellationToken,
) {

    private val edits = linkedMapOf<WorkspacePath, MutableList<TextEdit>>()
    private val creations = linkedMapOf<WorkspacePath, String>()
    private val moves = linkedMapOf<WorkspacePath, WorkspacePath>()
    private val deleted = linkedSetOf<WorkspacePath>()
    private val warnings = linkedSetOf<String>()
    private val conflicts = linkedSetOf<String>()
    private val preview = mutableListOf<String>()
    private val targets = linkedMapOf<SymbolId, String?>()

    fun plan(request: RefactorRequest): WorkspaceEdit {
        when (request) {
            is RefactorRequest.Rename -> {
                val file = file(request.path)
                val id = parseId(file, request.newId)
                move(file, destination(file, id))
            }

            is RefactorRequest.Copy -> {
                val source = file(request.path)
                val target = destination(source, parseId(source, request.newId))
                validateDestination(source, target)
                creations[target] = files.getValue(request.path).text
                preview += "+ $target  ←  ${request.path}"
            }

            is RefactorRequest.Inline ->
                inlineFunction(request)

            is RefactorRequest.RenameMacro ->
                renameMacro(request)

            is RefactorRequest.Move ->
                move(file(request.path), request.target)

            is RefactorRequest.SafeDelete -> {
                val entry = file(request.path)
                val declaration = resource(entry)
                require(WorkspacePathRules.validateDelete(entry.path) == null) {
                    "Protected file: ${entry.path}"
                }
                targets[declaration.symbolId] = null
                deleted += entry.path
                preview += "− ${entry.path}"
            }

            is RefactorRequest.RenameNamespace ->
                moveNamespace(requireNotNull(directory))

            is RefactorRequest.RenameObjective ->
                objective(request)

            is RefactorRequest.Extract ->
                extract(request)
        }
        targets.keys.forEach { symbol ->
            if (index.declarations(symbol).size != 1)
                conflicts += "Ambiguous declaration: $symbol"
        }
        if (targets.isNotEmpty()) {
            val needle = when (request) {
                is RefactorRequest.RenameNamespace -> "${request.path.relative[1]}:"
                is RefactorRequest.RenameObjective -> request.oldName
                else -> file(request.path).descriptor.resourceId
            }
            for ((path, entry) in index.files) {
                cancellation.throwIfCancelled()
                if (path in deleted) continue
                references(entry)
                if (needle != null) potentialMatches(entry, needle)
            }
        }

        val changes = edits.mapValues { (path, replacements) ->
            val sorted = replacements.distinct().sortedByDescending { it.range.start }
            val text = files.getValue(path).text
            var prior = text.length

            sorted.forEach { (range, replacement) ->
                require(range.end <= prior && !range.isEmpty) {
                    "Overlapping or invalid ranges in $path"
                }
                prior = range.start
                val before = text.substring(range.start, range.end)
                preview += "$path [${range.start}, ${range.end})  ${sample(before)} → ${
                    sample(replacement)
                }"
            }
            sorted
        }
        val touched = moves.keys + deleted + edits.keys
        touched.forEach {
            if (files[it]?.readOnly == true)
                conflicts += "Read-only file: $it"
        }
        require(touched.isNotEmpty() || creations.isNotEmpty()) { "No changes to apply" }
        require(preview.size <= MAX_CHANGES) { "Refactoring exceeds $MAX_CHANGES changes" }
        return WorkspaceEdit(
            index,
            files,
            directory,
            changes,
            creations.toMap(),
            moves.toMap(),
            deleted.toSet(),
            preview.toList(),
            warnings.toList(),
            conflicts.toList(),
        )
    }

    private fun file(path: WorkspacePath) =
        requireNotNull(index.files[path]) { "File has no current index entry: $path" }

    private fun resource(file: FileIndexEntry) =
        requireNotNull(file.declarations.singleOrNull {
            it.kind !in setOf(
                SymbolKind.SCOREBOARD_OBJECTIVE,
                SymbolKind.NAMESPACE,
                SymbolKind.PACK,
            )
        }) { "No unique supported resource declaration: ${file.path}" }

    private fun parseId(file: FileIndexEntry, name: String): ResourceId {
        val namespace = requireNotNull(file.descriptor.namespace) { "Missing resource namespace" }
        val id = requireNotNull(ResourceId.parse(name, namespace)) { "Invalid resource ID: $name" }
        require(!id.path.endsWith(".mcfunction") && !id.path.endsWith(".json")) {
            "Use a resource ID without the file extension"
        }
        return id
    }

    private fun destination(file: FileIndexEntry, id: ResourceId): WorkspacePath {
        val prefix = file.path.relative.take(if (file.descriptor.isTag) 4 else 3).toMutableList()
        require(prefix.size >= 3 && prefix[0] == "data") {
            "Invalid resource location: ${file.path}"
        }
        prefix[1] = id.namespace
        val extension = WorkspacePathRules.extension(file.descriptor.fileName)
        return requireNotNull(
            WorkspacePath.parse(file.packId, "${prefix.joinToString("/")}/${id.path}.$extension")
        ) { "Invalid destination: $id" }
    }

    private fun validateDestination(file: FileIndexEntry, target: WorkspacePath): ResourceId {
        val source = file.path
        val declaration = resource(file)
        require(source != target && source.packId == target.packId) {
            "Choose another path in the same pack"
        }
        WorkspacePathRules.validateNewFile(target)?.let { error(it) }
        val layout = requireNotNull(VersionedResourceLayout.forProfile(file.stamp.profile)) {
            "Unsupported resource layout"
        }
        val dest = DataPackFileClassifier(layout).classify(target)
        val extension = if (dest.language == LanguageId.MCFUNCTION) ".mcfunction" else ".json"
        require(
            dest.kind == file.descriptor.kind &&
                    dest.isTag == file.descriptor.isTag &&
                    dest.language == file.descriptor.language &&
                    target.fileName?.endsWith(extension) == true
        ) { "The destination changes the resource type: $target" }
        val id = requireNotNull(dest.resourceId?.let { ResourceId.parse(it) }) {
            "Invalid resource path: $target"
        }
        require(destination(file, id) == target) { "Invalid resource path: $target" }
        val newId = if (dest.isTag) {
            SymbolId.tag(requireNotNull(dest.kind.toSymbolKind()), id)
        } else {
            SymbolId.resource(declaration.kind, id)
        }
        if (index.declarations(newId).isNotEmpty() || target in files) {
            conflicts += "Target already exists: $target"
        }
        return id
    }

    private fun move(file: FileIndexEntry, target: WorkspacePath) {
        val source = file.path
        require(WorkspacePathRules.validateRename(source) == null) { "Protected file: $source" }
        val id = validateDestination(file, target)
        targets[resource(file).symbolId] = id.canonical
        moves[source] = target
        preview += "$source → $target"
    }

    private fun moveNamespace(directory: DirectoryMove) {
        val source = directory.source
        val target = directory.target
        require(directory.stamps.isNotEmpty()) { "The namespace is empty: $source" }
        for (path in directory.stamps.keys) {
            val dest = WorkspacePath(source.packId, target.relative + path.relative.drop(2))
            val entry = index.files[path]
            if (entry != null && entry.descriptor.kind.toSymbolKind() != null) {
                move(entry, dest)
            } else {
                moves[path] = dest
                preview += "$path → $dest"
                warnings += "Moved without semantic analysis: $path"
            }
        }
    }

    private fun objective(request: RefactorRequest.RenameObjective) {
        val next = request.newName
        require(next != request.oldName && Regex("[a-zA-Z0-9_.+\\-]+").matches(next)) {
            "Invalid objective name: $next"
        }
        val old = SymbolId.objective(request.oldName)
        val declaration = requireNotNull(index.declarations(old).singleOrNull()) {
            "No unique objective: $old"
        }
        if (declaration.path != request.path) {
            val references = index.referencesByFile[request.path].orEmpty()
            val matches = references.any { reference ->
                if (reference.symbolId != old) return@any false
                val resolution = index.referenceResolution(reference)
                resolution is ReferenceResolution.Resolved && resolution.declaration == declaration
            }
            require(matches) {
                "Select the declaration or a resolved reference to ${request.oldName}"
            }
        }
        if (index.declarations(SymbolId.objective(next)).isNotEmpty())
            conflicts += "Objective already exists: $next"
        targets[old] = next
        replace(file(declaration.path), declaration.range, request.oldName, next)
    }

    private fun references(entry: FileIndexEntry) {
        for (reference in entry.references) {
            if (reference.symbolId !in targets) continue
            val resolution = index.referenceResolution(reference)
            val where = "${entry.path}:${reference.range.start}"
            if (resolution !is ReferenceResolution.Resolved) {
                warnings += "Unresolved or dynamic reference: $where  ${reference.targetText}"
                continue
            }
            if (resolution.declaration.path !in moves &&
                resolution.declaration.path !in deleted &&
                resolution.declaration.kind != SymbolKind.SCOREBOARD_OBJECTIVE
            ) continue
            val value = targets[reference.symbolId]
            if (value == null) {
                conflicts += "Still used at $where  ${reference.targetText}"
                continue
            }
            val newValue = if (reference.isTag) "#$value" else value
            replace(entry, reference.range, reference.targetText, newValue)
        }
    }

    private fun replace(entry: FileIndexEntry, range: TextRange, before: String, after: String) {
        val text = files.getValue(entry.path).text
        require(range.end <= text.length) { "Invalid range in ${entry.path}" }
        val original = text.substring(range.start, range.end)
        val json = entry.descriptor.language == LanguageId.JSON
        val matches = if (json) {
            original.length >= 2 && original.first() == '"' && original.last() == '"'
        } else {
            original == before
        }
        require(matches) { "Source no longer matches ${entry.path}:${range.start}" }
        val replacement = if (json) "\"$after\"" else after
        edits.getOrPut(entry.path) { mutableListOf() } += TextEdit(range, replacement)
    }

    private fun potentialMatches(entry: FileIndexEntry, needle: String) {
        val text = files.getValue(entry.path).text
        if (!entry.referencesComplete && entry.descriptor.language == LanguageId.MCFUNCTION) {
            warnings += "Incomplete command analysis: ${entry.path}"
        }
        if (warnings.size >= MAX_WARNINGS) return
        val ranges = edits[entry.path].orEmpty().map { it.range }.sorted()
        var next = 0
        var offset = 0
        while (offset < text.length) {
            val at = text.indexOf(needle, offset)
            if (at < 0) break
            while (next < ranges.size && ranges[next].end <= at) next++
            if (next == ranges.size || at !in ranges[next]) {
                warnings += "Possible match left unchanged: ${entry.path}:$at  $needle"
                if (warnings.size >= MAX_WARNINGS) {
                    warnings += "Additional possible matches omitted"
                    break
                }
            }
            offset = at + needle.length
        }
        if (entry.descriptor.language == LanguageId.MCFUNCTION && '$' in text) {
            text.lineSequence().forEachIndexed { index, line ->
                if (line.trimStart().startsWith('$') && warnings.size < MAX_WARNINGS) {
                    warnings += "Dynamic command: ${entry.path}:${index + 1}  ${sample(line)}"
                }
            }
        }
    }

    private fun renameMacro(request: RefactorRequest.RenameMacro) {
        val (path, oldName, newName) = request
        val entry = file(path)
        require(oldName in entry.macroParameterNames && isMacroParameterName(newName)) {
            "Invalid macro parameter"
        }
        require(newName !in entry.macroParameterNames) {
            "Macro parameter already exists: $newName"
        }
        val symbol = resource(entry).symbolId
        require(index.declarations(symbol).size == 1) { "Ambiguous macro function: $path" }
        for (parameter in entry.macroParameters.filter { it.valid && it.name == oldName }) {
            replace(
                entry,
                TextRange(parameter.range.start + 2, parameter.range.end - 1),
                oldName,
                newName,
            )
        }
        for (source in index.files.values) {
            cancellation.throwIfCancelled()
            val text = files.getValue(source.path).text
            val lines by lazy { LineIndex.of(text) }
            for (ref in source.references) {
                if (ref.symbolId != symbol) continue
                val where = "${source.path}:${lines.lineOf(ref.range.start) + 1}"
                val resolved = index.referenceResolution(ref) as? ReferenceResolution.Resolved
                val end = lines.lineContentEnd(lines.lineOf(ref.range.end))
                val keys = if (resolved?.declaration?.path == path &&
                    source.descriptor.language == LanguageId.MCFUNCTION
                ) {
                    macroArgumentKeys(text, ref.range.end, end)
                } else {
                    null
                }
                val key = keys?.get(oldName)
                when {
                    key == null ->
                        conflicts += "Cannot update dynamic or missing argument $oldName at $where"

                    newName in keys -> conflicts += "Argument $newName already exists at $where"
                    else -> {
                        val needsQuotes = text[key.start - 1] !in "\"'" &&
                                newName.any { it.code >= 128 }
                        replace(source, key, oldName, if (needsQuotes) "\"$newName\"" else newName)
                    }
                }
            }
            if (!source.referencesComplete &&
                source.descriptor.language == LanguageId.MCFUNCTION &&
                "function " in text &&
                warnings.size < MAX_WARNINGS
            ) {
                warnings += "Check dynamic calls in ${source.path}"
            }
        }
    }

    private fun inlineFunction(request: RefactorRequest.Inline) {
        val entry = file(request.path)
        require(entry.descriptor.language == LanguageId.MCFUNCTION) { "Select a function call" }
        val text = files.getValue(request.path).text
        require(request.offset in 0..text.length) { "Invalid caret position" }
        val lines = LineIndex.of(text)
        val line = lines.lineOf(request.offset)
        val start = lines.lineStart(line)
        val end = lines.lineContentEnd(line)
        val call = lines.lineText(text, line)
        val match = requireNotNull(DIRECT_CALL.matchEntire(call)) {
            "Select a standalone function call without arguments"
        }
        require(line == 0 || !lines.lineText(text, line - 1).trimEnd().endsWith('\\')) {
            "Continued command"
        }
        val range = requireNotNull(match.groups[1]).range
        val ref = entry.references.singleOrNull {
            it.range == TextRange(start + range.first, start + range.last + 1) && !it.isTag
        }
        val resolution = ref?.let { index.referenceResolution(it) }
        val declaration = (resolution as? ReferenceResolution.Resolved)?.declaration
        require(declaration != null && declaration.kind == SymbolKind.FUNCTION) {
            "No unique function definition"
        }
        val target = file(declaration.path)
        require(
            target.path != entry.path &&
                    target.references.none { it.symbolId == declaration.symbolId }) {
            "Cannot inline recursive functions"
        }
        require(target.issues.none { it.severity == IssueSeverity.ERROR } &&
                entry.issues.none {
                    it.severity == IssueSeverity.ERROR && lines.lineOf(it.range.start) == line
                }
        ) { "Fix syntax errors before inlining" }
        val source = files.getValue(target.path).text
        val body = source.lineSequence().toList().dropLastWhile { it.isBlank() }
        require(
            body.size <= MAX_CHANGES &&
                    body.any {
                        it.isNotBlank() && !it.trimStart().startsWith('#')
                    }) {
            "Empty or excessively large function"
        }
        require(body.none { lineText ->
            val command = lineText.trim()
            command.startsWith('$') || command.startsWith('/') || command.endsWith('\\') ||
                    (!command.startsWith('#') && RETURN.containsMatchIn(command))
        }) { "Cannot safely inline macros, return, slash-prefixed or continued commands" }
        val indent = call.takeWhile { it.isWhitespace() }
        require(source.length + indent.length.toLong() * body.size <= 4 * 1024 * 1024) {
            "Inline result too large"
        }
        val eol = when {
            end < text.length -> text.substring(end, lines.lineEndIncludingEol(line))
            "\r\n" in text -> "\r\n"
            else -> "\n"
        }
        val replacement = body.joinToString(eol) { if (it.isEmpty()) it else indent + it }
        replace(entry, TextRange(start, end), call, replacement)
        preview += "${target.path} → ${entry.path}:${line + 1}"
        body.forEach { preview += "  ${sample(it)}" }
    }

    private fun extract(request: RefactorRequest.Extract) {
        val entry = file(request.path)
        require(entry.descriptor.kind == ResourceKind.FUNCTION && !entry.descriptor.isTag) {
            "Select a function file"
        }
        val id = parseId(entry, request.newId)
        val target = destination(entry, id)
        WorkspacePathRules.validateNewFile(target)?.let { error(it) }
        require(index.declarations(SymbolId.function(id)).isEmpty() && target !in files) {
            "Function already exists: $id"
        }
        val text = files.getValue(request.path).text
        val range = request.selection
        require(!range.isEmpty && range.end <= text.length) {
            "Select one or more complete commands"
        }
        val lines = LineIndex.of(text)
        val first = lines.lineOf(range.start)
        val last = lines.lineOf(range.end - 1)
        require(
            lines.lineStart(first) == range.start &&
                    (lines.lineContentEnd(last) == range.end ||
                            lines.lineEndIncludingEol(last) == range.end)
        ) { "Select complete lines including indentation" }
        require(first == 0 || !lines.lineText(text, first - 1).trimEnd().endsWith('\\')) {
            "Selection begins inside a continued command"
        }
        val commands = (first..last).map { lines.lineText(text, it) }
                .filter { it.isNotBlank() && !it.trimStart().startsWith('#') }
        require(commands.isNotEmpty()) { "The selection has no commands" }
        require(commands.none { line ->
            val command = line.trim()
            command.startsWith('$') || command.startsWith('/') || command.endsWith('\\') ||
                    RETURN.containsMatchIn(command)
        }) { "Cannot safely extract macro, return, slash-prefixed or continued commands" }
        require(entry.issues.none {
            it.severity == IssueSeverity.ERROR && lines.lineOf(it.range.start) in first..last
        }) { "Fix syntax errors before extracting" }
        if (!entry.referencesComplete) warnings += "Command semantics could not be fully verified"
        val selected = text.substring(range.start, range.end)
        val indent = commands.first().takeWhile { it.isWhitespace() }
        val eol = text.substring(lines.lineContentEnd(last), range.end)
        val call = "${indent}function ${id.canonical}$eol"
        creations[target] = selected
        preview += "+ $target"
        commands.forEach { preview += "  ${sample(it)}" }
        edits[request.path] = mutableListOf(TextEdit(range, call))
    }

    private fun sample(text: String): String =
        text.take(160).replace("\r", "\\r").replace("\n", "\\n") +
                if (text.length > 160) "…" else ""

    private companion object {

        val DIRECT_CALL = Regex("""\s*function\s+([a-z0-9_./:-]+)\s*""")
        val RETURN = Regex("""(?:^|\brun\s+)return(?:\s|$)""")
        const val MAX_WARNINGS = 200
        const val MAX_CHANGES = 20_000

    }

}
