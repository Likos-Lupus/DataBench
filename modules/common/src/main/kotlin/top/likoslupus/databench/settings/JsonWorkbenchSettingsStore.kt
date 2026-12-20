package top.likoslupus.databench.settings

import com.google.gson.*
import top.likoslupus.databench.core.editor.IndentationMode
import top.likoslupus.databench.presentation.action.ActionId
import top.likoslupus.databench.presentation.action.ActionRegistry
import top.likoslupus.databench.presentation.keymap.KeyGesture
import top.likoslupus.databench.presentation.keymap.KeymapConfig
import top.likoslupus.databench.presentation.keymap.KeymapParser
import top.likoslupus.databench.presentation.settings.EditorSettings
import top.likoslupus.databench.presentation.settings.WhitespaceDisplay
import top.likoslupus.databench.presentation.settings.WorkbenchSettings
import top.likoslupus.databench.presentation.settings.WorkbenchSettingsStore
import top.likoslupus.databench.presentation.workbench.*
import top.likoslupus.databench.workspace.AtomicFileWriter
import top.likoslupus.databench.workspace.NioFileOperations
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executor

class JsonWorkbenchSettingsStore(
    private val file: Path,
    private val executor: Executor,
) : WorkbenchSettingsStore {

    private val writer = AtomicFileWriter(NioFileOperations())

    override fun load(): WorkbenchSettings {
        if (!Files.isRegularFile(file)) return WorkbenchSettings()
        return try {
            decode(JsonParser.parseString(Files.readString(file)).asJsonObject)
        } catch (_: Exception) {
            WorkbenchSettings()
        }
    }

    override fun save(settings: WorkbenchSettings) {
        val copy = settings.normalized()
        executor.execute {
            try {
                val parent = file.parent
                if (parent != null) Files.createDirectories(parent)
                val json = encode(copy).toString().toByteArray(StandardCharsets.UTF_8)
                writer.write(file, json, replace = true)
            } catch (_: Exception) {
            }
        }
    }

    private fun encode(settings: WorkbenchSettings): JsonObject {
        val root = JsonObject()
        root.addProperty("version", 5)
        root.addProperty("showNotifications", settings.showNotifications)
        root.add("disabledPlugins", JsonArray().apply {
            settings.disabledPlugins.sorted().forEach(::add)
        })
        root.add("layout", encodeLayout(settings.layout))
        root.add("keymap", encodeKeymap(settings.keymap))
        root.add("editor", encodeEditor(settings.editor))
        root.addProperty("editorSplitEnabled", settings.editorSplitEnabled)
        root.addProperty("editorSplitFraction", settings.editorSplitFraction)
        root.addProperty("uiScale", settings.uiScale.toDouble())
        val recent = JsonArray()
        settings.recentFiles.forEach(recent::add)
        root.add("recentFiles", recent)
        return root
    }

    private fun encodeLayout(layout: ToolWindowLayoutState): JsonObject =
        JsonObject().apply {
            val zones = JsonObject()
            layout.zones.forEach { (zone, zoneLayout) ->
                zones.add(zone.name, encodeZone(zoneLayout))
            }
            add("zones", zones)
            addProperty("showStripeLabels", layout.showStripeLabels)
            addProperty("navigationBar", layout.navigationBar.name)
            addProperty("hiddenAll", layout.hiddenAll)
            addProperty("sideSplitFraction", layout.sideSplitFraction)
            val widths = JsonObject()
            layout.stripeWidths.forEach { (anchor, width) ->
                widths.addProperty(anchor.name, width)
            }
            add("stripeWidths", widths)
        }

    private fun encodeZone(layout: ZoneLayout): JsonObject =
        JsonObject().apply {
            val windows = JsonArray()
            layout.windows.forEach { windows.add(it.key) }
            add("windows", windows)
            if (layout.open == null) {
                add("open", JsonNull.INSTANCE)
            } else {
                addProperty("open", layout.open!!.key)
            }
            addProperty("pinned", layout.pinned)
            addProperty("maximized", layout.maximized)
            addProperty("fraction", layout.fraction)
            addProperty("splitFraction", layout.splitFraction)
        }

    private fun encodeEditor(editor: EditorSettings): JsonObject =
        JsonObject().apply {
            addProperty("tabWidth", editor.tabWidth)
            addProperty("indentationMode", editor.indentationMode.name)
            addProperty("showLineNumbers", editor.showLineNumbers)
            addProperty("highlightCurrentLine", editor.highlightCurrentLine)
            addProperty("whitespace", editor.whitespace.name)
            addProperty("autoPair", editor.autoPair)
            addProperty("softWrap", editor.softWrap)
            addProperty("fontSize", editor.fontSize)
            addProperty("showInlayHints", editor.showInlayHints)
            addProperty("showMacroHints", editor.showMacroHints)
            addProperty("showCodeVision", editor.showCodeVision)
            addProperty("completionDelay", editor.completionDelay)
        }

    private fun encodeKeymap(keymap: KeymapConfig): JsonObject {
        val bindings = JsonObject()
        keymap.overrides.forEach { (action, gesture) ->
            if (gesture == null) {
                bindings.add(action.value, JsonNull.INSTANCE)
            } else {
                bindings.addProperty(action.value, KeymapParser.format(gesture))
            }
        }
        return JsonObject().apply { add("bindings", bindings) }
    }

    private fun decode(root: JsonObject): WorkbenchSettings {
        val defaults = WorkbenchSettings()
        val layout = root.getAsJsonObject("layout")?.let { raw ->
            val zones = raw.getAsJsonObject("zones")?.let { encoded ->
                ToolWindowZone.entries.associateWith { zone ->
                    decodeZone(
                        encoded.getAsJsonObject(zone.name),
                        defaults.layout.zone(zone)
                    )
                }
            } ?: defaults.layout.zones
            ToolWindowLayoutState(
                zones = zones,
                stripeWidths = raw.getAsJsonObject("stripeWidths")
                        ?.entrySet()
                        ?.mapNotNull { (key, value) ->
                            val anchor = ToolWindowAnchor.entries.firstOrNull { it.name == key }
                                ?: return@mapNotNull null
                            val width = runCatching { value.asInt }.getOrNull()
                                ?: return@mapNotNull null
                            anchor to width
                        }
                        ?.toMap()
                    ?: defaults.layout.stripeWidths,
                sideSplitFraction = runCatching {
                    raw.get("sideSplitFraction")?.asDouble
                }.getOrNull() ?: defaults.layout.sideSplitFraction,
                showStripeLabels = raw.get("showStripeLabels")
                        ?.takeIf { it.isJsonPrimitive }
                        ?.asBoolean
                    ?: defaults.layout.showStripeLabels,
                navigationBar = raw.get("navigationBar")
                        ?.takeIf { it.isJsonPrimitive }
                        ?.asString
                        ?.let { name -> NavigationBarPosition.entries.firstOrNull { it.name == name } }
                    ?: defaults.layout.navigationBar,
                hiddenAll = raw.get("hiddenAll")
                        ?.takeIf { it.isJsonPrimitive }
                        ?.asBoolean
                    ?: defaults.layout.hiddenAll,
            )
        } ?: defaults.layout

        val keymap = root.getAsJsonObject("keymap")
                ?.getAsJsonObject("bindings")
                ?.let(::decodeKeymap)
            ?: defaults.keymap

        val editor = root.getAsJsonObject("editor")
                ?.let { decodeEditor(it, defaults.editor) }
            ?: defaults.editor

        val recent = root.getAsJsonArray("recentFiles")
                ?.mapNotNull { element -> runCatching { element.asString }.getOrNull() }
            ?: emptyList()

        return WorkbenchSettings(
            layout = layout,
            keymap = keymap,
            editor = editor,
            editorSplitEnabled = root.get("editorSplitEnabled")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asBoolean
                ?: defaults.editorSplitEnabled,
            editorSplitFraction = root.get("editorSplitFraction")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asDouble
                ?: defaults.editorSplitFraction,
            recentFiles = recent,
            disabledPlugins = (root.get("disabledPlugins") as? JsonArray)
                    ?.mapNotNull { element ->
                        if (element is JsonPrimitive && element.isString) element.asString else null
                    }
                    ?.toSet()
                    .orEmpty(),
            showNotifications = root.get("showNotifications")?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
            }
                    ?.asBoolean ?: defaults.showNotifications,
            uiScale = root.get("uiScale")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isNumber }
                    ?.asFloat
                ?: defaults.uiScale,
        ).normalized()
    }

    private fun decodeEditor(raw: JsonObject, fallback: EditorSettings): EditorSettings =
        EditorSettings(
            tabWidth = raw.get("tabWidth")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.let { runCatching { it.asInt }.getOrNull() }
                ?: fallback.tabWidth,
            indentationMode = raw.get("indentationMode")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.let { runCatching { it.asString }.getOrNull() }
                    ?.let { name -> IndentationMode.entries.firstOrNull { it.name == name } }
                ?: fallback.indentationMode,
            showLineNumbers = raw.get("showLineNumbers")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                    ?.asBoolean
                ?: fallback.showLineNumbers,
            highlightCurrentLine = raw.get("highlightCurrentLine")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                    ?.asBoolean
                ?: fallback.highlightCurrentLine,
            whitespace = raw.get("whitespace")
                    ?.takeIf { it.isJsonPrimitive }
                    ?.let { runCatching { it.asString }.getOrNull() }
                    ?.let { name -> WhitespaceDisplay.entries.firstOrNull { it.name == name } }
                ?: fallback.whitespace,
            autoPair = raw.get("autoPair")
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                    ?.asBoolean
                ?: fallback.autoPair,
            softWrap = raw.get("softWrap")?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
            }
                    ?.asBoolean ?: fallback.softWrap,
            fontSize = runCatching { raw.get("fontSize")?.asInt }.getOrNull() ?: fallback.fontSize,
            showInlayHints = raw.get("showInlayHints")?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
            }
                    ?.asBoolean ?: fallback.showInlayHints,
            showMacroHints = raw.get("showMacroHints")?.takeIf {
                it.isJsonPrimitive && it.asJsonPrimitive.isBoolean
            }
                    ?.asBoolean ?: fallback.showMacroHints,
            showCodeVision = (raw.get("showCodeVision") ?: raw.get("showGutterNavigation"))
                    ?.takeIf { it.isJsonPrimitive && it.asJsonPrimitive.isBoolean }
                    ?.asBoolean ?: fallback.showCodeVision,
            completionDelay = runCatching { raw.get("completionDelay")?.asInt }.getOrNull()
                ?: fallback.completionDelay,
        ).normalized()

    private fun decodeZone(raw: JsonObject?, fallback: ZoneLayout): ZoneLayout {
        if (raw == null) return fallback
        val windows = raw.getAsJsonArray("windows")
                ?.mapNotNull { element ->
                    runCatching { element.asString }.getOrNull()
                            ?.let { key -> ToolWindowId.entries.firstOrNull { it.key == key } }
                }
                ?.distinct()
            ?: fallback.windows
        val open = when {
            !raw.has("open") -> fallback.open
            raw.get("open").isJsonNull -> null
            else -> raw.get("open")
                    .takeIf { it.isJsonPrimitive }
                    ?.asString
                    ?.let { key -> ToolWindowId.entries.firstOrNull { it.key == key } }
        }?.takeIf { it in windows }
        return ZoneLayout(
            windows = windows,
            open = open,
            pinned = raw.get("pinned")?.takeIf { it.isJsonPrimitive }?.asBoolean
                ?: fallback.pinned,
            maximized = raw.get("maximized")?.takeIf { it.isJsonPrimitive }?.asBoolean
                ?: fallback.maximized,
            fraction = raw.get("fraction")?.takeIf { it.isJsonPrimitive }?.asDouble
                ?: fallback.fraction,
            splitFraction = raw.get("splitFraction")?.takeIf { it.isJsonPrimitive }?.asDouble
                ?: fallback.splitFraction,
        ).normalized()
    }

    private fun decodeKeymap(raw: JsonObject): KeymapConfig {
        val overrides = LinkedHashMap<ActionId, KeyGesture?>()
        raw.entrySet().forEach { (key, value) ->
            val action = ActionId(key)
            if (ActionRegistry.get(action) == null && !key.startsWith("plugin.")) return@forEach
            if (value.isJsonNull) {
                overrides[action] = null
            } else {
                runCatching { value.asString }.getOrNull()
                        ?.let(KeymapParser::parse)
                        ?.let { overrides[action] = it }
            }
        }
        return KeymapConfig(overrides)
    }

}
