package top.likoslupus.databench.core.editor

interface Clipboard {

    fun read(): String?

    fun write(text: String)

}

object EmptyClipboard : Clipboard {

    private var text: String = ""

    override fun read(): String =
        text

    override fun write(text: String) {
        this.text = text
    }

}
