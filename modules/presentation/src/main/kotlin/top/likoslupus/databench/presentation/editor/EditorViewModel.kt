package top.likoslupus.databench.presentation.editor

import top.likoslupus.databench.core.document.*
import top.likoslupus.databench.core.editor.*
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.*
import top.likoslupus.databench.language.diagnostics.Diagnostic
import top.likoslupus.databench.language.index.FileIndexEntry
import top.likoslupus.databench.language.index.IndexSnapshot
import top.likoslupus.databench.language.structure.DocumentStructure
import top.likoslupus.databench.presentation.settings.EditorSettings

class EditorViewModel(
    val documentSession: EditorDocumentSession,
    val group: EditorGroupId,
    clipboard: Clipboard,
    path: WorkspacePath,
) {

    val controller: EditorController = EditorController(
        document = documentSession.document,
        clipboard = clipboard,
        undoManager = documentSession.undoManager,
        viewKey = group.name,
    )

    var scrollSegment: Int = 0

    var scrollLine: Int = 0
        set(value) {
            field = value
            scrollSegment = 0
        }

    var scrollX: Int = 0

    var settings: EditorSettings = EditorSettings().normalized()
        private set

    var layoutPort: EditorLayoutPort? = null

    val key: String get() = group.name

    var path: WorkspacePath = path
        private set

    var language: LanguageId =
        DefaultLexicalHighlighter.languageFor(path.fileName ?: "")
        private set

    val documentId: DocumentId get() = documentSession.documentId
    val documentVersion: Long get() = documentSession.documentVersion
    val text: String get() = documentSession.text
    val baselineText: String get() = documentSession.baselineText
    val isDirty: Boolean get() = documentSession.isDirty

    var search: EditorSearchState = EditorSearchState()
        private set

    private var folding: EditorFoldingState = EditorFoldingState()
    private var foldingVersion: Long = -1L
    private var structure: DocumentStructure? = null
    private var structureVersion: Long = -1L
    private var structureSuppressed: Boolean = false
    private val tokens = BoundedTokenCache()
    private val goalVisualX = HashMap<CaretId, Int>()

    private data class SearchKey(val version: Long, val query: String, val options: SearchOptions)

    private var lastSearch: SearchKey? = null
    private var analysis = EditorAnalysis.EMPTY
    private var analysisRevision = -1L
    private var analysisGeneration = -1L

    fun setAnalysis(
        entry: FileIndexEntry?,
        index: IndexSnapshot,
        diagnostics: List<Diagnostic>,
        enabledPackOrder: List<PackId>? = null,
    ) {
        if (entry != null) {
            if (entry.path != path ||
                entry.stamp.workspaceGeneration != index.workspaceGeneration ||
                entry.stamp != index.files[path]?.stamp
            ) return
            if (entry.isEditorBacked &&
                (entry.stamp.documentId != documentId || entry.documentVersion != documentVersion)
            )
                return
            if (entry.contentHash != AnalysisStamp.contentHash(text)) return
        } else if (index.files.containsKey(path)) return
        val prepared = if (entry == null) EditorAnalysis.EMPTY
        else EditorAnalysis.of(
            documentVersion,
            controller.lineIndex(),
            entry,
            index,
            diagnostics,
            enabledPackOrder,
        )
        installAnalysis(index, prepared)
    }

    internal fun installAnalysis(index: IndexSnapshot, prepared: EditorAnalysis) {
        if (prepared !== EditorAnalysis.EMPTY && prepared.version != documentVersion) return
        if (index.workspaceGeneration < analysisGeneration ||
            index.workspaceGeneration == analysisGeneration && index.revision < analysisRevision
        ) return
        analysisGeneration = index.workspaceGeneration
        analysisRevision = index.revision
        analysis = prepared
    }

    init {
        controller.readOnly = documentSession.readOnly
        controller.options = settings.toEditorOptions()
        controller.typingGuard = ::isProtectedOffset
    }

    fun apply(intent: EditorIntent): Boolean {
        return when (intent) {
            is EditorIntent.Command -> execute(intent.command)
            is EditorIntent.InsertText -> {
                controller.insertText(intent.text, intent.kind)
                afterMutation()
                true
            }

            is EditorIntent.SetCaret -> {
                goalVisualX.clear()
                controller.setCaret(intent.offset)
                true
            }

            is EditorIntent.SetSelection -> {
                goalVisualX.clear()
                controller.setSelection(intent.anchor, intent.caret)
                true
            }

            is EditorIntent.SelectWordAt -> {
                controller.selectWordAt(intent.offset)
                true
            }

            is EditorIntent.SelectLineAt -> {
                controller.selectLineAt(intent.offset)
                true
            }

            is EditorIntent.SetScroll -> {
                scrollLine = intent.line.coerceAtLeast(0)
                scrollX = intent.x.coerceAtLeast(0)
                true
            }

            EditorIntent.OpenFind -> openFind(replace = false)
            EditorIntent.OpenReplace -> openFind(replace = true)
            EditorIntent.CloseFind -> closeFind()

            is EditorIntent.UpdateSearchQuery -> {
                search = search.copy(query = intent.query)
                refreshSearch()
                revealActiveMatch()
                true
            }

            is EditorIntent.UpdateReplacement -> {
                search = search.copy(replacement = intent.replacement)
                true
            }

            EditorIntent.ToggleCaseSensitive -> {
                search = search.copy(caseSensitive = !search.caseSensitive)
                refreshSearch()
                revealActiveMatch()
                true
            }

            EditorIntent.ToggleWholeWord -> {
                search = search.copy(wholeWord = !search.wholeWord)
                refreshSearch()
                revealActiveMatch()
                true
            }

            EditorIntent.FindNext -> navigateMatch(forward = true)
            EditorIntent.FindPrevious -> navigateMatch(forward = false)
            EditorIntent.ReplaceCurrent -> replaceCurrent()
            EditorIntent.ReplaceAll -> replaceAll()
            is EditorIntent.ToggleFold -> toggleFold(intent.regionId)
            EditorIntent.CollapseAll -> {
                folding = folding.copy(collapsed = folding.regions.map { it.id }.toSet())
                removeHiddenSelections(
                    folding.regions.filter { it.id in folding.collapsed }
                )
                true
            }

            EditorIntent.ExpandAll -> {
                folding = folding.copy(collapsed = emptySet())
                true
            }

            is EditorIntent.SetSettings -> {
                settings = intent.settings.normalized()
                controller.options = settings.toEditorOptions()
                true
            }
        }
    }

    fun execute(command: EditorCommand): Boolean {
        if (command is EditorCommand.MoveCaret) {
            if (isVertical(command.motion) && layoutPort != null) {
                if (moveVisual(command)) return true
            }
            goalVisualX.clear()
        }
        if (layoutPort != null) {
            when (command) {
                EditorCommand.AddCaretAbove -> return addCaretVisual(-1)
                EditorCommand.AddCaretBelow -> return addCaretVisual(1)
                else -> Unit
            }
        }
        val handled = controller.dispatch(command)
        if (handled && command.mutatesDocument) {
            afterMutation()
        }
        return handled
    }

    private fun moveVisual(command: EditorCommand.MoveCaret): Boolean {
        val port = layoutPort ?: return false
        val index = controller.lineIndex()
        val delta = when (command.motion) {
            CaretMotion.UP -> -1
            CaretMotion.DOWN -> 1
            CaretMotion.PAGE_UP -> -controller.pageSize.coerceAtLeast(1)
            CaretMotion.PAGE_DOWN -> controller.pageSize.coerceAtLeast(1)
            else -> return false
        }
        val updated = controller.selections.selections.map { selection ->
            val line = index.lineOf(selection.caret)
            val targetLine = (line + delta).coerceIn(0, index.lineCount - 1)
            val visualX = goalVisualX.getOrPut(selection.id) {
                port.visualX(selection.caret)
            }
            val target = port.moveVertically(selection.caret, delta, visualX, true)
                ?: port.offsetAtVisualX(targetLine, visualX)
            if (command.extend) {
                selection.copy(caret = target)
            } else {
                CaretSelection(selection.id, target, target)
            }
        }
        controller.setSelections(
            EditorSelectionSet(updated, controller.selections.primaryCaretId)
        )
        return true
    }

    private fun isVertical(motion: CaretMotion): Boolean =
        motion == CaretMotion.UP || motion == CaretMotion.DOWN ||
                motion == CaretMotion.PAGE_UP || motion == CaretMotion.PAGE_DOWN

    private fun addCaretVisual(delta: Int): Boolean {
        val port = layoutPort ?: return false
        val index = controller.lineIndex()
        val primary = controller.selection
        val line = index.lineOf(primary.caret)
        val targetLine = line + delta
        val x = port.visualX(primary.caret)
        val visual = port.moveVertically(primary.caret, delta, x, false)
        if (visual != null) return controller.addCaretAt(visual)
        if (targetLine !in 0 until index.lineCount) return false
        return controller.addCaretAt(port.offsetAtVisualX(targetLine, x))
    }

    fun insertText(text: String, kind: InsertKind = InsertKind.TYPING) {
        controller.insertText(text, kind)
        afterMutation()
    }

    fun setCaret(offset: Int) {
        reveal(offset)
        goalVisualX.clear()
        controller.setCaret(offset)
    }

    fun reveal(offset: Int) {
        expandFoldFor(TextRange.caret(offset.coerceIn(0, text.length)))
    }

    fun selectRectangle(rows: List<Selection>, reversed: Boolean) {
        if (rows.isEmpty()) return
        val carets = rows.mapIndexed { index, selection ->
            CaretSelection(CaretId(index + 1L), selection.anchor, selection.caret)
        }
        val primary = if (reversed) carets.first() else carets.last()
        goalVisualX.clear()
        controller.setSelections(EditorSelectionSet(carets, primary.id))
    }

    fun setSelection(anchor: Int, caret: Int) {
        controller.setSelection(anchor, caret)
    }

    fun setSettings(settings: EditorSettings) {
        this.settings = settings.normalized()
        controller.options = this.settings.toEditorOptions()
    }

    fun updatePath(path: WorkspacePath) {
        if (this.path == path) return
        this.path = path
        analysis = EditorAnalysis.EMPTY
        language = DefaultLexicalHighlighter.languageFor(path.fileName ?: "")
        tokens.clear()
        structure = null
        structureVersion = -1L
        structureSuppressed = false
        foldingVersion = -1L
        ensureDerived()
    }

    fun state(): EditorViewState {
        controller.readOnly = documentSession.readOnly
        val snapshot = controller.snapshot()
        val index = controller.lineIndex()
        val primary = controller.selection
        ensureDerived(snapshot.version)
        if (search.visible && lastSearch?.version != snapshot.version) refreshSearch()
        val brackets = bracketDecorations(primary.caret)
        val overlays = buildList {
            search.activeRange?.let {
                add(EditorDecoration(EditorDecorationKind.ACTIVE_SEARCH_MATCH, it, "find"))
            }
            brackets.forEach {
                add(EditorDecoration(EditorDecorationKind.BRACKET_MATCH, it, "bracket"))
            }
        }
        return EditorViewState(
            documentId = documentId,
            documentVersion = snapshot.version,
            snapshot = snapshot,
            selections = controller.selections,
            scrollLine = scrollLine,
            scrollX = if (settings.softWrap) 0 else scrollX,
            scrollSegment = if (settings.softWrap) scrollSegment else 0,
            readOnly = documentSession.readOnly,
            language = language,
            settings = settings,
            folding = folding,
            search = search,
            decorations = EditorDecorations(search.matches, overlays),
            canUndo = controller.canUndo,
            canRedo = controller.canRedo,
            primaryLine = index.lineOf(primary.caret),
            primaryColumn = snapshot.text.codePointCount(
                index.lineStart(index.lineOf(primary.caret)),
                primary.caret,
            ),
            selectionCount = controller.selections.selections.size,
            selectionLength = controller.selections.totalSelectionLength,
            analysis = if (analysis.version == snapshot.version) analysis else EditorAnalysis.EMPTY,
        )
    }

    fun commandLinks(line: Int): List<CommandWikiLink> {
        if (language != LanguageId.MCFUNCTION) return emptyList()
        val index = controller.lineIndex()
        if (line !in 0 until index.lineCount) return emptyList()
        val source = text
        CommandWikiLink.continuedLine(source, index, line)?.let { return it }
        return tokensForLine(line).mapNotNull { CommandWikiLink.from(source, it) }
    }

    fun commandAt(offset: Int): CommandWikiLink? {
        if (offset !in 0..text.length) return null
        return commandLinks(controller.lineIndex().lineOf(offset)).firstOrNull {
            offset in it.range.start..it.range.end
        }
    }

    fun tokensForLine(line: Int): List<TokenSpan> {
        val snapshot = documentSession.document.snapshot()
        val lexer = DefaultLexicalHighlighter.lexerFor(language) ?: return emptyList()
        val index = controller.lineIndex()
        if (line !in 0 until index.lineCount) return emptyList()
        return tokens.get(line, index, snapshot, lexer)
    }

    fun ensureDerived() {
        ensureDerived(documentSession.documentVersion)
        if (search.visible) refreshSearch()
    }

    fun afterMutation() {
        documentSession.normalizeOtherViews(group)
        goalVisualX.clear()
        foldingVersion = -1L
        structureVersion = -1L
        ensureDerived(documentVersion)
        if (search.visible) refreshSearch()
    }

    fun forceStructure(): Boolean {
        structureSuppressed = false
        structureVersion = -1L
        ensureDerived()
        return structure?.foldRegions?.isNotEmpty() == true
    }

    fun resetAfterReload() {
        controller.resetSelections()
        goalVisualX.clear()
        scrollLine = 0
        scrollX = 0
        search = EditorSearchState()
        lastSearch = null
        folding = EditorFoldingState()
        foldingVersion = -1L
        structure = null
        structureVersion = -1L
        tokens.clear()
    }

    fun findNext(): Boolean = navigateMatch(forward = true)

    fun findPrevious(): Boolean = navigateMatch(forward = false)

    fun toggleFoldAtCaret(): Boolean {
        ensureDerived()
        if (structureSuppressed) forceStructure()
        val index = controller.lineIndex()
        val caret = controller.selection.caret
        val line = index.lineOf(caret)
        val region = folding.regions.firstOrNull { it.startLine == line }
            ?: folding.regions.firstOrNull { caret in it.range.start..it.range.end }
            ?: return false
        return toggleFold(region.id)
    }

    fun foldAtCaret(): Boolean {
        ensureDerived()
        if (structureSuppressed) forceStructure()
        val index = controller.lineIndex()
        val line = index.lineOf(controller.selection.caret)
        val region = folding.regions.firstOrNull { it.startLine == line }
            ?: return false
        if (region.id in folding.collapsed) return false
        folding = folding.copy(collapsed = folding.collapsed + region.id)
        removeHiddenSelections(listOf(region))
        return true
    }

    fun unfoldAtCaret(): Boolean {
        ensureDerived()
        if (structureSuppressed) forceStructure()
        val index = controller.lineIndex()
        val line = index.lineOf(controller.selection.caret)
        val region = folding.regions.firstOrNull { it.startLine == line }
            ?: folding.regions.firstOrNull { line in it.startLine..it.endLine }
            ?: return false
        if (region.id !in folding.collapsed) return false
        folding = folding.copy(collapsed = folding.collapsed - region.id)
        return true
    }

    fun collapseAll(): Boolean {
        ensureDerived()
        if (structureSuppressed) forceStructure()
        if (folding.regions.isEmpty()) return false
        folding = folding.copy(collapsed = folding.regions.map { it.id }.toSet())
        removeHiddenSelections(
            folding.regions.filter { it.id in folding.collapsed }
        )
        return true
    }

    fun expandAll(): Boolean {
        ensureDerived()
        if (structureSuppressed) forceStructure()
        if (folding.collapsed.isEmpty()) return false
        folding = folding.copy(collapsed = emptySet())
        return true
    }

    fun openFind(replace: Boolean): Boolean {
        ensureDerived()
        search = search.copy(
            visible = true,
            replaceVisible = replace,
        )
        refreshSearch()
        revealActiveMatch()
        return true
    }

    fun closeFind(): Boolean {
        search = search.copy(
            visible = false,
            replaceVisible = false,
            matches = emptyList(),
            activeIndex = -1,
        )
        lastSearch = null
        return true
    }

    fun refreshSearch() {
        val key = SearchKey(
            documentVersion,
            search.query,
            SearchOptions(search.caseSensitive, search.wholeWord),
        )
        if (key == lastSearch) return
        val old = lastSearch
        val change = documentSession.document.lastChange
        val matches = if (old != null && change != null && old.version + 1 == key.version &&
            old.query == key.query && old.options == key.options
        ) {
            TextSearch.update(
                text,
                key.query,
                key.options,
                search.matches,
                change,
                controller.lineIndex()
            )
        } else {
            TextSearch.findAll(text, key.query, key.options)
        }
        lastSearch = key
        val active = when {
            matches.isEmpty() -> -1
            search.activeIndex in matches.indices -> search.activeIndex
            else -> TextSearch.nextIndex(matches, controller.selection.caret, true) ?: 0
        }
        search = search.copy(matches = matches, activeIndex = active)
    }

    private fun navigateMatch(forward: Boolean): Boolean {
        if (search.query.isEmpty()) {
            if (search.visible) refreshSearch()
            return false
        }
        refreshSearch()
        if (search.matches.isEmpty()) return false
        val matches = search.matches
        val next = if (forward) {
            (search.activeIndex + 1).mod(matches.size)
        } else {
            (if (search.activeIndex < 0) 0 else search.activeIndex - 1).mod(matches.size)
        }
        search = search.copy(activeIndex = next)
        revealActiveMatch()
        return true
    }

    private fun revealActiveMatch() {
        val range = search.activeRange ?: return
        expandFoldFor(range)
        controller.setSelection(range.start, range.end)
        ensureOffsetRevealed(range.start)
    }

    private fun replaceCurrent(): Boolean {
        if (documentSession.readOnly) return false
        refreshSearch()
        val range = search.activeRange ?: return false
        if (!controller.applyBulkEdits(listOf(TextEdit(range, search.replacement)))) {
            return false
        }
        afterMutation()
        if (search.visible) revealActiveMatch()
        return true
    }

    private fun replaceAll(): Boolean {
        if (documentSession.readOnly) return false
        refreshSearch()
        if (search.matches.isEmpty()) return false
        val edits = search.matches.map { TextEdit(it, search.replacement) }
        if (!controller.applyBulkEdits(edits)) return false
        search = search.copy(activeIndex = -1)
        afterMutation()
        return true
    }

    private fun toggleFold(regionId: String): Boolean {
        val region = folding.regions.firstOrNull { it.id == regionId } ?: return false
        val collapsed = if (regionId in folding.collapsed) {
            folding.collapsed - regionId
        } else {
            folding.collapsed + regionId
        }
        folding = folding.copy(collapsed = collapsed)
        if (regionId in collapsed) {
            removeHiddenSelections(listOf(region))
        }
        return true
    }

    private fun removeHiddenSelections(regions: List<FoldRegion>) {
        if (regions.isEmpty()) return
        val index = controller.lineIndex()
        val primaryId = controller.selections.primaryCaretId
        var primaryReplacement: CaretSelection? = null
        val kept = ArrayList<CaretSelection>()
        controller.selections.selections.forEach { selection ->
            val line = index.lineOf(selection.caret)
            val region = regions.firstOrNull { line > it.startLine && line <= it.endLine }
            if (region == null) {
                kept += selection
            } else if (selection.id == primaryId) {
                primaryReplacement = CaretSelection(
                    primaryId,
                    region.range.start,
                    region.range.start
                )
            }
        }
        primaryReplacement?.let { kept += it }
        if (kept.isEmpty()) {
            kept += CaretSelection(primaryId, 0, 0)
        }
        controller.setSelections(EditorSelectionSet(kept, primaryId))
    }

    private fun expandFoldFor(range: TextRange) {
        val affected = folding.regions.filter { region ->
            region.id in folding.collapsed &&
                    range.start >= region.range.start &&
                    range.end <= region.range.end
        }
        if (affected.isEmpty()) return
        folding = folding.copy(
            collapsed = folding.collapsed - affected.map { it.id }.toSet()
        )
    }

    private fun ensureOffsetRevealed(offset: Int) {
        val line = controller.lineIndex().lineOf(offset)
        scrollLine = (line - 3).coerceAtLeast(0)
    }

    private fun ensureDerived(version: Long) {
        if (version == structureVersion) return
        val lineCount = controller.lineIndex().lineCount
        if (lineCount > MAX_STRUCTURE_LINES) {
            structure = DocumentStructure()
            structureVersion = version
            structureSuppressed = true
            folding = EditorFoldingState()
            foldingVersion = version
            return
        }
        structureSuppressed = false
        structure = documentSession.structure.analyze(language)
        structureVersion = version
        rebuildFolds(version)
    }

    private fun rebuildFolds(version: Long) {
        if (version == foldingVersion) return
        val candidates = structure?.foldRegions.orEmpty()
        val regions = candidates.map { candidate ->
            FoldRegion(
                id = "${candidate.startLine}:${candidate.range.start}:${candidate.range.end}",
                range = candidate.range,
                startLine = candidate.startLine,
                endLine = candidate.endLine,
            )
        }
        folding = EditorFoldingState(
            regions = regions,
            collapsed = folding.collapsed,
        ).pruned()
        foldingVersion = version
    }

    private fun bracketDecorations(caret: Int): List<TextRange> {
        val structure = structure ?: return emptyList()
        val text = documentSession.text
        val candidates = buildList {
            if (caret in 0 until text.length && isBracket(text[caret])) {
                add(caret)
            }
            if (caret > 0 && caret - 1 in text.indices && isBracket(text[caret - 1])) {
                add(caret - 1)
            }
        }
        candidates.forEach { offset ->
            val pair = structure.pairAt(offset) ?: return@forEach
            return listOf(pair.open, pair.close)
        }
        return emptyList()
    }

    private fun isProtectedOffset(offset: Int): Boolean {
        val index = controller.lineIndex()
        val line = index.lineOf(offset)
        val lineStart = index.lineStart(line)
        return tokensForLine(line).any {
            if (
                it.kind != TokenKind.STRING
                && it.kind != TokenKind.COMMENT
                && it.kind != TokenKind.ESCAPE_SEQUENCE
            ) {
                return@any false
            }

            when {
                offset >= it.range.start && offset < it.range.end -> true

                offset == it.range.end && it.kind != TokenKind.COMMENT -> {
                    val last = it.range.end - 1
                    if (it.kind == TokenKind.ESCAPE_SEQUENCE) return@any true
                    if (last < lineStart) return@any false
                    val quote = documentSession.text[last]
                    quote != '"' && (language != LanguageId.MCFUNCTION || quote != '\'')
                }

                offset == it.range.end && it.kind == TokenKind.COMMENT -> true

                else -> false
            }
        }
    }

    private fun isBracket(character: Char): Boolean =
        character in "{}[]()"

    private class BoundedTokenCache {

        private class Entry(
            var version: Long,
            val text: String,
            val start: Int,
            val spans: List<TokenSpan>,
        ) {

            val weight get() = 128L + 2L * text.length + 56L * spans.size
        }

        private val entries = LinkedHashMap<Int, Entry>(64, 0.75f, true)
        private var weight = 0L

        fun get(
            line: Int,
            index: LineIndex,
            snapshot: DocumentSnapshot,
            lexer: LineLexer
        ): List<TokenSpan> {
            val old = entries[line]
            if (old?.version == snapshot.version) return old.spans
            val start = index.lineStart(line)
            val length = index.lineContentLength(line)
            val next = if (old != null && length == old.text.length &&
                snapshot.text.regionMatches(start, old.text, 0, length)
            ) {
                val shift = start - old.start
                if (shift == 0) {
                    old.version = snapshot.version
                    return old.spans
                }
                Entry(snapshot.version, old.text, start, old.spans.map {
                    TokenSpan(TextRange(it.range.start + shift, it.range.end + shift), it.kind)
                })
            } else {
                val text = index.lineText(snapshot.text, line)
                Entry(snapshot.version, text, start, lexer.tokenize(text, start))
            }
            entries[line] = next
            weight += next.weight - (old?.weight ?: 0)
            while (entries.size > 1 && (entries.size > MAX_ENTRIES || weight > MAX_BYTES)) {
                weight -= entries.pollFirstEntry().value.weight
            }
            return next.spans
        }

        fun clear() {
            entries.clear()
            weight = 0
        }

        private companion object {

            const val MAX_ENTRIES = 512
            const val MAX_BYTES = 4L * 1024 * 1024
        }

    }

    private companion object {

        const val MAX_STRUCTURE_LINES = 50_000

    }

}
