package top.likoslupus.databench.client.editor

import top.likoslupus.databench.presentation.editor.EditorLink
import top.likoslupus.databench.presentation.editor.EditorTarget

data class EditorNavigationMarker(
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int,
    val link: EditorTarget?,
    val macro: String? = null,
) {

    fun contains(x: Int, y: Int) =
        x in left..<right && y in top..<bottom

    fun destination(shift: Boolean): EditorTarget? =
        if (shift && link is EditorLink) link.usages() else link

}

internal fun EditorGeometry.textMarkerAt(mouseX: Int, mouseY: Int): EditorNavigationMarker? {
    if (mouseX !in textLeft..<textRight || mouseY !in contentTop..<contentBottom) return null
    val row = rowAtY(mouseY) ?: return null
    if (mouseY !in row.top until row.top + lineHeight) return null
    val start = index.lineStart(row.line)
    val base = textLeft - scrollX - row.shift
    for (link in analysis.links[row.line].orEmpty() + commandLinks(row.line)) {
        val from = maxOf(row.start, link.range.start - start)
        val to = minOf(row.end, link.range.end - start)
        if (from >= to) continue
        val left = maxOf(textLeft, base + row.layout.xOf(from))
        val right = minOf(textRight, base + row.layout.xOf(to))
        if (mouseX in left..<right)
            return EditorNavigationMarker(left, row.top, right, row.top + lineHeight, link)
    }
    return null
}

internal fun EditorGeometry.navigationAt(
    mouseX: Int,
    mouseY: Int,
    control: Boolean,
): EditorNavigationMarker? {
    if (mouseY !in contentTop..<contentBottom) return null
    return navigation.firstOrNull { it.contains(mouseX, mouseY) }
        ?: if (control) textMarkerAt(mouseX, mouseY) else null
}
