package top.likoslupus.databench.core.document

import java.util.*

@JvmInline
value class DocumentId(val value: String) {

    init {
        require(value.isNotBlank()) { "DocumentId must not be blank" }
    }

    companion object {

        fun random(): DocumentId =
            DocumentId(UUID.randomUUID().toString())

    }

}
