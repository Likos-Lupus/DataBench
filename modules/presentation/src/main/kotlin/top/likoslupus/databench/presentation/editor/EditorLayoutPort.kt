package top.likoslupus.databench.presentation.editor

/**
 * Font-dependent visual mapping supplied by the Minecraft adapter. Presentation uses it only for
 * operations that must consider variable-width glyphs or soft wrapping; the document model never
 * depends on it.
 */
interface EditorLayoutPort {

    /** Visual x offset of a document offset within its logical line. */
    fun visualX(offset: Int): Int

    /** Document offset for a visual x position on a logical line. */
    fun offsetAtVisualX(line: Int, x: Int): Int

    fun moveVertically(offset: Int, rows: Int, x: Int, clamp: Boolean): Int? = null

}
