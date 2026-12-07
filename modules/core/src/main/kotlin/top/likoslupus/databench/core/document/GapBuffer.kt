package top.likoslupus.databench.core.document

class GapBuffer(initialCapacity: Int = MIN_CAPACITY) {

    private var storage: CharArray
    private var gapStart = 0
    private var gapEnd: Int

    var length: Int = 0
        private set

    init {
        val capacity = maxOf(initialCapacity, MIN_CAPACITY)
        storage = CharArray(capacity)
        gapEnd = capacity
    }

    fun charAt(index: Int): Char {
        require(index in 0 until length) {
            "index $index outside 0..<$length"
        }
        return when {
            index < gapStart -> storage[index]
            else -> storage[gapEnd + (index - gapStart)]
        }
    }

    fun substring(start: Int, end: Int): String {
        require(start in 0..end && end <= length) {
            "invalid range [$start,$end) for length $length"
        }
        if (start == end)
            return ""

        val result = CharArray(end - start)
        (start until end).forEach { offset ->
            result[offset - start] = charAt(offset)
        }
        return String(result)
    }

    fun insert(offset: Int, text: String) {
        require(offset in 0..length) {
            "offset $offset outside 0..$length"
        }
        if (text.isEmpty())
            return

        ensureGap(text.length)
        moveGap(offset)
        text.toCharArray().copyInto(storage, gapStart)
        gapStart += text.length
        length += text.length
    }

    fun delete(start: Int, end: Int) {
        require(start in 0..end && end <= length) {
            "invalid range [$start,$end) for length $length"
        }
        if (start == end)
            return

        moveGap(start)
        val count = end - start
        gapEnd += count
        length -= count
    }

    fun replace(start: Int, end: Int, text: String) {
        delete(start, end)
        insert(start, text)
    }

    fun clear() {
        gapStart = 0
        gapEnd = storage.size
        length = 0
    }

    fun snapshot(): String {
        if (length == 0) return ""
        val result = CharArray(length)
        System.arraycopy(
            storage,
            0,
            result,
            0,
            gapStart
        )
        val suffixLength = length - gapStart
        System.arraycopy(
            storage,
            gapEnd,
            result,
            gapStart,
            suffixLength
        )
        return String(result)
    }

    private fun moveGap(offset: Int) {
        require(offset in 0..length)
        when {
            offset < gapStart -> {
                val count = gapStart - offset
                System.arraycopy(
                    storage,
                    offset,
                    storage,
                    gapEnd - count,
                    count
                )
                gapStart -= count
                gapEnd -= count
            }

            offset > gapStart -> {
                val count = offset - gapStart
                ensureGap(count)
                System.arraycopy(
                    storage,
                    gapEnd,
                    storage,
                    gapStart,
                    count
                )
                gapStart += count
                gapEnd += count
            }
        }
    }

    private fun ensureGap(required: Int) {
        if (gapEnd - gapStart >= required)
            return

        val suffixLength = length - gapStart
        val newCapacity = maxOf(
            storage.size * 2,
            length + required,
            MIN_CAPACITY,
        )
        val newStorage = CharArray(newCapacity)
        storage.copyInto(
            newStorage,
            destinationOffset = 0,
            startIndex = 0,
            endIndex = gapStart
        )
        if (suffixLength > 0) {
            storage.copyInto(
                newStorage,
                destinationOffset = newCapacity - suffixLength,
                startIndex = gapEnd,
                endIndex = gapEnd + suffixLength,
            )
        }
        storage = newStorage
        gapEnd = newCapacity - suffixLength
    }

    companion object {

        private const val MIN_CAPACITY = 16

    }

}
