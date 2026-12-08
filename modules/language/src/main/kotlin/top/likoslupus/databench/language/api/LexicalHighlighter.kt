package top.likoslupus.databench.language.api

import top.likoslupus.databench.language.json.JsonLexer
import top.likoslupus.databench.language.mcfunction.McFunctionLexer

interface LexicalHighlighter {

    fun languageFor(fileName: String): LanguageId

    fun lexerFor(languageId: LanguageId): LineLexer?

}

object DefaultLexicalHighlighter : LexicalHighlighter {

    private val lexers: Map<LanguageId, LineLexer> = mapOf(
        LanguageId.MCFUNCTION to McFunctionLexer(),
        LanguageId.JSON to JsonLexer(),
    )

    override fun languageFor(fileName: String): LanguageId =
        when (fileName.substringAfterLast('.', "").lowercase()) {
            "mcfunction" -> LanguageId.MCFUNCTION
            "json", "mcmeta" -> LanguageId.JSON
            else -> LanguageId.PLAIN_TEXT
        }

    override fun lexerFor(languageId: LanguageId): LineLexer? =
        lexers[languageId]

}
