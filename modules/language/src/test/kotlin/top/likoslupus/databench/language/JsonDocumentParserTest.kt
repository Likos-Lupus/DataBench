package top.likoslupus.databench.language

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.core.workspace.MinecraftVersionProfile
import top.likoslupus.databench.core.workspace.model.PackId
import top.likoslupus.databench.core.workspace.model.WorkspacePath
import top.likoslupus.databench.language.api.AnalysisStamp
import top.likoslupus.databench.language.api.ParseRequest
import top.likoslupus.databench.language.api.ParseResult
import top.likoslupus.databench.language.api.ParsedDocument
import top.likoslupus.databench.language.document.DataPackFileClassifier
import top.likoslupus.databench.language.json.*

class JsonDocumentParserTest {

    @Test
    fun validNestedDocumentPreservesRangesAndOrder() {
        val text = """{"a":[1,{"b":true}],"c":null}"""
        val tree = parse(text)

        val root = tree.root as JsonObjectNode
        assertEquals(2, root.properties.size)
        assertEquals(listOf("a", "c"), root.properties.map { it.key.value })

        val array = root.properties[0].value as JsonArrayNode
        assertEquals(2, array.elements.size)
        assertEquals("1", (array.elements[0] as JsonNumberNode).raw)
        assertEquals("b", ((array.elements[1] as JsonObjectNode).properties.single().key.value))

        assertRangesWithin(tree)
    }

    @Test
    fun keyAndValueRangesAreSeparate() {
        val text = """{"key": "value"}"""
        val tree = parse(text)
        val mapping = tree.rangeOf(JsonPath.ROOT.property("key"))
        assertEquals("\"key\"", text.substring(mapping.keyRange!!.start, mapping.keyRange.end))
        assertEquals(
            "\"value\"",
            text.substring(mapping.valueRange!!.start, mapping.valueRange.end)
        )
        assertEquals(
            """ "key": "value" """.trim(),
            text.substring(mapping.propertyRange!!.start, mapping.propertyRange.end)
        )
    }

    @Test
    fun invalidPointerEscapesAreRejected() {
        assertNull(JsonPath.parse("not-a-pointer"))
        assertNull(JsonPath.parse("/bad~2escape"))
        assertNull(JsonPath.parse("/trailing~"))
    }

    @Test
    fun duplicateKeysAreDistinctPropertiesAndLookupIsAmbiguous() {
        val tree = parse("""{"a":1,"a":2}""")
        val root = tree.root as JsonObjectNode
        assertEquals(2, root.propertiesNamed("a").size)

        val result = tree.lookup(JsonPath.ROOT.property("a"))
        assertTrue(result is JsonPathLookup.Ambiguous)
        assertEquals(2, (result as JsonPathLookup.Ambiguous).candidates.size)
    }

    @Test
    fun jsonPointerEscapingRoundTrips() {
        val path = JsonPath.parse("/a~1b/~0x")!!
        assertEquals(
            listOf("a/b", "~x"),
            path.segments.map { (it as JsonPathSegment.Property).name })
        assertEquals("/a~1b/~0x", path.pointer())

        val tree = parse("""{"a/b":{"~x":1}}""")
        val found = tree.lookup(path)
        assertTrue(found is JsonPathLookup.Found)
        assertEquals("1", ((found as JsonPathLookup.Found).node as JsonNumberNode).raw)
    }

    @Test
    fun incompleteDocumentRecoversWithPartialTree() {
        val tree = parse("""{"a":[1,2""")
        assertNotNull(tree.root)
        assertTrue(tree.issues.any { it.code == "json.missing-closing-bracket" })
        assertTrue(tree.issues.any { it.code == "json.missing-closing-brace" })
        assertRangesWithin(tree)
    }

    @Test
    fun missingColonCommaAndValueProduceRecoverableIssues() {
        val tree = parse("""{"a" 1 "b": , "c": 2}""")
        assertTrue(tree.issues.any { it.code == "json.missing-colon" })
        assertTrue(tree.issues.any { it.code == "json.missing-value" })
        assertTrue(tree.issues.any { it.code == "json.missing-comma" })
        assertRangesWithin(tree)
    }

    @Test
    fun unterminatedStringAndInvalidEscapeDoNotThrow() {
        val tree = parse("""{"a":"unterminated""")
        assertTrue(tree.issues.any { it.code == "json.unterminated-string" })
        val string = (tree.root as JsonObjectNode).properties.single().value as JsonStringNode
        assertFalse(string.terminated)

        val escaped = parse("""{"a":"bad\q"}""")
        assertTrue(escaped.issues.any { it.code == "json.invalid-escape" })
    }

    @Test
    fun unicodeSurrogateAndCjkRangesStayExact() {
        val text = """{"键":"值😀"}"""
        val tree = parse(text)
        val property = (tree.root as JsonObjectNode).properties.single()
        val string = property.value as JsonStringNode
        assertEquals("值😀", string.value)
        assertEquals(""""值😀"""", text.substring(string.range.start, string.range.end))
        assertRangesWithin(tree)
    }

    @Test
    fun nodeAtFindsSmallestNodeAndHandlesEofCaret() {
        val text = """{"a":1}"""
        val tree = parse(text)
        val keyOffset = text.indexOf('a')
        val key = tree.nodeAt(keyOffset)
        assertTrue(key is JsonKeyNode)
        assertEquals("a", (key as JsonKeyNode).value)

        val eof = tree.nodeAt(text.length)
        assertNotNull(eof)
    }

    @Test
    fun excessiveNestingIsBoundedByDepthLimit() {
        val text = "[".repeat(30) + "0" + "]".repeat(30)
        val parser = JsonDocumentParser(maxDepth = 8)
        val path = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/advancement/deep.json",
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
        val result = parser.parse(
            ParseRequest(stamp, DataPackFileClassifier().classify(path), text)
        )
        assertTrue(result is ParseResult.Parsed)
        assertTrue(result.issues.any { it.code == "json.max-depth" })
    }

    @Test
    fun malformedCorpusTerminatesWithoutInfiniteRecovery() {
        val alphabet = listOf(
            "{",
            "}",
            "[",
            "]",
            ":",
            ",",
            "\"",
            "\"abc",
            "1",
            "true",
            "null",
            "\\"
        )
        val corpus = buildList {
            repeat(40) { index ->
                val length = (index % 9) + 1
                add(
                    buildString {
                        repeat(length) {
                            append(alphabet[(index * 7 + it * 3) % alphabet.size])
                        }
                    }
                )
            }
        }
        org.junit.jupiter.api.Assertions.assertTimeoutPreemptively(
            java.time.Duration.ofSeconds(5),
        ) {
            corpus.forEach { input -> parse(input) }
        }
    }

    @Test
    fun emptyDocumentIsRecoverable() {
        val tree = parse("")
        assertNull(tree.root)
        assertTrue(tree.issues.any { it.code == "json.expected-value" })
    }

    @Test
    fun crlfAndNoFinalNewlineArePreserved() {
        val text = "{\r\n  \"a\": 1\r\n}"
        val tree = parse(text)
        val property = (tree.root as JsonObjectNode).properties.single()
        assertEquals("\"a\"", text.substring(property.key.range.start, property.key.range.end))
        assertRangesWithin(tree)
    }

    private fun parse(text: String): JsonSyntaxTree {
        val path = WorkspacePath.parse(
            requireNotNull(PackId.parse("pack")),
            "data/demo/advancement/test.json",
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
        val descriptor = DataPackFileClassifier().classify(path)
        val result = JsonDocumentParser().parse(ParseRequest(stamp, descriptor, text))
        assertTrue(result is ParseResult.Parsed, "parser failed: $result")
        return ((result as ParseResult.Parsed).document as ParsedDocument.Json).tree
    }

    private fun assertRangesWithin(tree: JsonSyntaxTree) {
        tree.allNodes().forEach { node ->
            assertTrue(node.range.start >= 0, "negative start: $node")
            assertTrue(node.range.end >= node.range.start, "inverted range: $node")
            assertTrue(node.range.end <= tree.sourceLength, "range past EOF: $node")
        }
    }

}
