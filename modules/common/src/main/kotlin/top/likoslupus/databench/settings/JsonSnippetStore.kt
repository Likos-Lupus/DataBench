package top.likoslupus.databench.settings

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import top.likoslupus.databench.language.api.LanguageId
import top.likoslupus.databench.presentation.workbench.LiveSnippet
import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.FileTime

class JsonSnippetStore(
    private val file: Path,
) {

    private data class Stamp(val modified: FileTime, val length: Long, val key: Any?)

    private var stamp: Stamp? = null
    private var cached = emptyList<LiveSnippet>()

    @Synchronized
    fun load(): List<LiveSnippet> {
        return try {
            val attributes =
                Files.readAttributes(file, BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            if (!attributes.isRegularFile || attributes.size() !in 1L..MAX_BYTES.toLong() ||
                file.parent?.let(Files::isSymbolicLink) == true
            ) return clear()
            val current =
                Stamp(attributes.lastModifiedTime(), attributes.size(), attributes.fileKey())
            if (current == stamp) return cached
            val bytes = Files.newInputStream(file, NOFOLLOW_LINKS).use {
                it.readNBytes(MAX_BYTES + 1)
            }
            if (bytes.size.toLong() != current.length) return clear()
            val input = InputStreamReader(ByteArrayInputStream(bytes), Charsets.UTF_8.newDecoder())
            cached = JsonReader(input).use { reader ->
                reader.strictness = Strictness.STRICT
                decode(reader)
            }
            stamp = current
            cached
        } catch (_: Exception) {
            clear()
        }
    }

    private fun clear(): List<LiveSnippet> {
        stamp = null
        cached = emptyList()
        return cached
    }

    private fun decode(reader: JsonReader): List<LiveSnippet> =
        buildList {
            reader.beginArray()
            var count = 0
            val seen = hashSetOf<Pair<LanguageId, String>>()
            while (reader.hasNext()) {
                require(++count <= 128)
                if (reader.peek() != JsonToken.BEGIN_OBJECT) {
                    reader.skipValue()
                    continue
                }
                reader.beginObject()
                val values = mutableMapOf<String, String>()
                var valid = true
                while (reader.hasNext()) {
                    val name = reader.nextName()
                    if (name in values || name !in KEYS || reader.peek() != JsonToken.STRING) {
                        valid = false
                        reader.skipValue()
                    } else values[name] = reader.nextString()
                }
                reader.endObject()
                if (!valid) continue
                val language = when (values["language"]) {
                    null, "mcfunction" -> LanguageId.MCFUNCTION
                    "json" -> LanguageId.JSON
                    else -> continue
                }
                val prefix = values["prefix"] ?: continue
                val snippet = LiveSnippet.parse(
                    prefix,
                    values["body"] ?: continue,
                    language,
                    values["description"].orEmpty(),
                ) ?: continue
                if (seen.add(language to prefix)) add(snippet)
            }
            reader.endArray()
            require(reader.peek() == JsonToken.END_DOCUMENT)
        }

    private companion object {

        const val MAX_BYTES = 256 * 1024
        val KEYS = setOf("language", "prefix", "body", "description")

    }

}
