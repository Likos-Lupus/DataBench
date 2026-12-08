package top.likoslupus.databench.core.editor

/**
 * Language-neutral smart-indentation extension point. Implementations decide only whether an
 * opening character increases indentation; the editor owns transaction and selection behaviour.
 */
interface IndentationStrategy {

    fun increasesIndentAfter(character: Char): Boolean

}

object BracketIndentationStrategy : IndentationStrategy {

    override fun increasesIndentAfter(character: Char): Boolean =
        character == '{' || character == '['

}
