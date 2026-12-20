package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.document.DocumentId
import top.likoslupus.databench.core.document.TextRange
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.analysis.DocumentAnalyzer
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.api.ParseResult
import top.likoslupus.databench.language.api.ParsedDocument
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.mcfunction.*
import top.likoslupus.databench.language.semantic.McFunctionSemanticExtractor
import top.likoslupus.databench.language.semantic.SymbolKind

class McFunctionFileParserTest {

    @Test
    fun lineKindsCommentsCommandsAndMacrosArePreserved() {
        val text = "# comment\n\nsay \"hi\"\r\n\$give @s $(item) 1"
        val syntax = parse(text)

        assertEquals(4, syntax.lines.size)
        assertTrue(syntax.lines[0] is CommentLine)
        assertTrue(syntax.lines[1] is BlankLine)
        val say = syntax.lines[2] as CommandLine
        assertEquals("say \"hi\"", say.commandText)
        assertEquals(11, say.commandRange.start)
        val macro = syntax.lines[3] as CommandLine
        assertEquals("give @s $(item) 1", macro.commandText)
        assertEquals(1, macro.macro?.placeholders?.size)
        assertEquals("item", macro.macro?.placeholders?.single()?.name)
        assertEquals(
            "$(item)", text.substring(
                macro.macro!!.placeholders.single().range.start,
                macro.macro.placeholders.single().range.end,
            )
        )
        assertRangesWithin(syntax)
    }

    @Test
    fun leadingIndentationDoesNotShiftCommandText() {
        val syntax = parse("   say hi")
        val command = syntax.commandLines.single()
        assertEquals("say hi", command.commandText)
        assertEquals(3, command.commandRange.start)
        assertEquals(TextRange(0, 3), command.indentation)
    }

    @Test
    fun inlineHashIsNotAComment() {
        val syntax = parse("say hi # not a comment")
        assertEquals(1, syntax.commandLines.size)
        assertTrue(syntax.lines.none { it is CommentLine })
    }

    @Test
    fun unterminatedMacroPlaceholderIsRecoverable() {
        val syntax = parse("\$say $(name")
        val macro = syntax.commandLines.single().macro!!
        assertFalse(macro.placeholders.single().closed)
        assertTrue(syntax.issues.any { it.code == "mcfunction.macro.unterminated" })
        assertRangesWithin(syntax)
    }

    @Test
    fun macroWithoutPlaceholdersIsStatic() {
        val line = parse("\$say hello").commandLines.single()
        assertNotNull(line.macro)
        assertFalse(line.macro!!.dynamic)
        assertTrue(line.isStaticallyAnalyzable)
        assertEquals("say hello", line.commandText)
    }

    @Test
    fun crlfIndentationAndFullRangesAreExact() {
        val text = "say one\r\n  say two\r\n"
        val syntax = parse(text)
        assertEquals(3, syntax.lines.size)
        assertEquals(0, syntax.lines[0].fullRange.start)
        assertEquals(9, syntax.lines[0].fullRange.end)
        assertEquals(9, syntax.lines[1].fullRange.start)
        assertEquals(20, syntax.lines[1].fullRange.end)
        val second = syntax.commandLines[1]
        assertEquals(11, second.commandRange.start)
        assertEquals("say two", text.substring(second.commandRange.start, second.commandRange.end))
    }

    @Test
    fun emptyDocumentHasOneBlankLine() {
        val syntax = parse("")
        assertEquals(1, syntax.lines.size)
        assertTrue(syntax.lines.single() is BlankLine)
    }

    private fun parse(text: String): McFunctionFileSyntax {
        val path = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/function/main.mcfunction",
        )!!
        val stamp = AnalysisStamp.of(
            text,
            path,
            null,
            1,
            1,
            null,
            MinecraftVersionProfile.current,
        )
        val result = McFunctionFileParser().parse(
            ParseRequest(stamp, DataPackFileClassifier().classify(path), text)
        )
        assertTrue(result is ParseResult.Parsed, "parser failed: $result")
        return ((result as ParseResult.Parsed).document as ParsedDocument.McFunction).syntax
    }

    private fun assertRangesWithin(syntax: McFunctionFileSyntax) {
        syntax.lines.forEach { line ->
            assertTrue(line.range.start >= 0)
            assertTrue(line.range.end >= line.range.start)
            assertTrue(line.range.end <= syntax.sourceLength)
            assertTrue(line.fullRange.end <= syntax.sourceLength)
        }
    }

}

class McFunctionSemanticExtractorTest {

    @Test
    fun offlineReferencesRespectCommandBoundariesAndNeverMarkCommandsFullyAnalyzed() {
        val text = listOf(
            "  function demo:direct {message:'function demo:fake'}",
            "schedule function #demo:later 1t",
            "execute as @e[name=\"run function demo:fake\"] if function demo:test run return run function demo:ok",
            "scoreboard objectives add score dummy",
            "scoreboard players set @s score 1",
            "say function demo:fake",
            "execute run say run function demo:fake",
            "# function demo:fake",
            "\$function demo:dynamic_$(name)",
            "say continued \\",
            "function demo:fake",
        ).joinToString("\r\n")
        val request =
            ParseRequest(stamp(text, path()), DataPackFileClassifier().classify(path()), text)
        val offline = DocumentAnalyzer(inferCommandReferences = true).analyze(request)
        val targets = listOf("demo:direct", "#demo:later", "demo:test", "demo:ok", "score")
        assertEquals(targets, offline.references.map {
            text.substring(it.range.start, it.range.end)
        })
        assertTrue(offline.references[1].isTag)
        assertEquals(SymbolKind.SCOREBOARD_OBJECTIVE, offline.declarations.last().kind)
        assertFalse(offline.fileEntry!!.referencesComplete)
        assertTrue(DocumentAnalyzer().analyze(request).references.isEmpty())
    }

    @Test
    fun inferredCallsStayPartialAndDoNotOverrideDispatcherResults() {
        val text = "function demo:foo"
        val request =
            ParseRequest(stamp(text, path()), DataPackFileClassifier().classify(path()), text)
        val analyzer = DocumentAnalyzer(inferCommandReferences = true)
        val inferred = analyzer.analyze(request)
        assertEquals("demo:foo", inferred.references.single().targetText)
        assertFalse(inferred.fileEntry!!.referencesComplete)
        val dispatched = analyzer.analyze(request, mapOf(0 to parsed()))
        assertTrue(dispatched.references.isEmpty())
        assertTrue(dispatched.fileEntry!!.referencesComplete)
    }

    @Test
    fun functionCallsAndTagsMapBackToAbsoluteRanges() {
        val text = "function demo:foo\nfunction #demo:bar"
        val path = path()
        val stamp = stamp(text, path)
        val syntax = parse(text, stamp)
        val analyses = mapOf(
            0 to parsed(
                CommandArgumentAnalysis(
                    name = "name",
                    kind = CommandArgumentKind.FUNCTION_OR_TAG,
                    role = CommandArgumentRole.REFERENCE,
                    relativeRange = TextRange(9, 17),
                    text = "demo:foo",
                    acceptsTag = true,
                )
            ),
            1 to parsed(
                CommandArgumentAnalysis(
                    name = "name",
                    kind = CommandArgumentKind.FUNCTION_OR_TAG,
                    role = CommandArgumentRole.REFERENCE,
                    relativeRange = TextRange(9, 18),
                    text = "#demo:bar",
                    acceptsTag = true,
                )
            ),
        )

        val result = McFunctionSemanticExtractor.extract(
            stamp, DataPackFileClassifier().classify(path), syntax, analyses,
        )

        assertEquals(1, result.declarations.size)
        assertEquals(SymbolKind.FUNCTION, result.declarations.single().kind)
        assertEquals(2, result.references.size)

        val first = result.references[0]
        assertEquals(SymbolKind.FUNCTION, first.expectedKinds.single())
        assertEquals(TextRange(9, 17), first.range)
        assertEquals("demo:foo", text.substring(first.range.start, first.range.end))

        val second = result.references[1]
        assertEquals(SymbolKind.FUNCTION_TAG, second.expectedKinds.single())
        assertTrue(second.isTag)
        assertEquals(TextRange(27, 36), second.range)
    }

    @Test
    fun objectiveDeclarationAndReferenceUseProvenCommandRoles() {
        val text = "scoreboard objectives add score dummy\nscoreboard players set @s score 1"
        val path = path()
        val stamp = stamp(text, path)
        val syntax = parse(text, stamp)
        val analyses = mapOf(
            0 to parsed(
                CommandArgumentAnalysis(
                    name = "objective",
                    kind = CommandArgumentKind.OBJECTIVE,
                    role = CommandArgumentRole.DECLARATION,
                    relativeRange = TextRange(25, 30),
                    text = "score",
                )
            ),
            1 to parsed(
                CommandArgumentAnalysis(
                    name = "objective",
                    kind = CommandArgumentKind.OBJECTIVE,
                    role = CommandArgumentRole.REFERENCE,
                    relativeRange = TextRange(23, 28),
                    text = "score",
                )
            ),
        )
        val result = McFunctionSemanticExtractor.extract(
            stamp, DataPackFileClassifier().classify(path), syntax, analyses,
        )

        assertEquals(1, result.declarations.count { it.kind == SymbolKind.SCOREBOARD_OBJECTIVE })
        assertEquals(
            1,
            result.references.count { it.expectedKinds.contains(SymbolKind.SCOREBOARD_OBJECTIVE) })
    }

    @Test
    fun invalidResourceIdBecomesSemanticIssueNotACrash() {
        val text = "function Bad Id"
        val path = path()
        val stamp = stamp(text, path)
        val syntax = parse(text, stamp)
        val analysis = parsed(
            CommandArgumentAnalysis(
                name = "name",
                kind = CommandArgumentKind.FUNCTION_OR_TAG,
                role = CommandArgumentRole.REFERENCE,
                relativeRange = TextRange(9, 15),
                text = "Bad Id",
                acceptsTag = true,
            )
        )
        val result = McFunctionSemanticExtractor.extract(
            stamp, DataPackFileClassifier().classify(path), syntax, mapOf(0 to analysis),
        )
        assertTrue(result.references.isEmpty())
        assertTrue(result.issues.any { it.code == "semantic.invalid-resource-id" })
    }

    @Test
    fun repeatedIdenticalArgumentsKeepDistinctRanges() {
        val text = "function demo:foo\nfunction demo:foo"
        val path = path()
        val stamp = stamp(text, path)
        val syntax = parse(text, stamp)
        val analyses = mapOf(
            0 to parsed(functionArg(TextRange(9, 17))),
            1 to parsed(functionArg(TextRange(9, 17))),
        )
        val result = McFunctionSemanticExtractor.extract(
            stamp, DataPackFileClassifier().classify(path), syntax, analyses,
        )
        assertEquals(2, result.references.size)
        assertEquals(setOf(9, 27), result.references.map { it.range.start }.toSet())
    }

    private fun functionArg(range: TextRange) =
        CommandArgumentAnalysis(
            name = "name",
            kind = CommandArgumentKind.FUNCTION_OR_TAG,
            role = CommandArgumentRole.REFERENCE,
            relativeRange = range,
            text = "demo:foo",
            acceptsTag = true,
        )

    private fun parsed(vararg arguments: CommandArgumentAnalysis) =
        CommandLineAnalysis.Parsed(arguments.toList(), cursor = 0)

    private fun path(): WorkspacePath =
        WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/function/main.mcfunction",
        )!!

    private fun stamp(text: String, path: WorkspacePath): AnalysisStamp =
        AnalysisStamp.of(
            text = text,
            path = path,
            documentId = DocumentId("doc"),
            documentVersion = 3,
            workspaceGeneration = 4,
            runtimeGeneration = 5,
            profile = MinecraftVersionProfile.current,
        )

    private fun parse(text: String, stamp: AnalysisStamp): McFunctionFileSyntax {
        val result = McFunctionFileParser().parse(
            ParseRequest(stamp, DataPackFileClassifier().classify(stamp.path), text)
        )
        assertTrue(result is ParseResult.Parsed)
        return ((result as ParseResult.Parsed).document as ParsedDocument.McFunction).syntax
    }

}
