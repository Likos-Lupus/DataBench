package top.likoslupus.databench.core.document

object LineEndings {

    const val LF: String = "\n"
    const val CRLF: String = "\r\n"
    const val CR: String = "\r"

    fun detect(text: String): String {
        var index = 0
        while (index < text.length) {
            when (text[index]) {
                '\r' -> return if (index + 1 < text.length && text[index + 1] == '\n') CRLF else CR
                '\n' -> return LF
            }
            index++
        }
        return LF
    }

    fun normalize(text: String, eol: String): String {
        require(eol.isNotEmpty()) { "eol must not be empty" }
        val result = StringBuilder(text.length)
        var index = 0
        while (index < text.length) {
            when (text[index]) {
                '\r' -> {
                    if (index + 1 < text.length && text[index + 1] == '\n') {
                        index++
                    }
                    result.append(eol)
                }

                '\n' -> result.append(eol)
                else -> result.append(text[index])
            }
            index++
        }
        return result.toString()
    }

}
