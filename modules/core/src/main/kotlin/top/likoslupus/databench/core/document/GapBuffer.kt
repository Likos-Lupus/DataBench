package top.likoslupus.databench.core.document

class GapBuffer(initialCapacity: Int = MIN_CAPACITY) {

    private var storage: CharArray
    private var scratch = CharArray(0)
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

        if (end <= gapStart) return String(storage, start, end - start)
        if (start >= gapStart) return String(storage, gapEnd + start - gapStart, end - start)
        val size = end - start
        if (scratch.size < size) scratch = CharArray(size + minOf(4096, size / 4))
        storage.copyInto(scratch, 0, start, gapStart)
        storage.copyInto(scratch, gapStart - start, gapEnd, gapEnd + end - gapStart)
        return String(scratch, 0, size)
    }

    fun insert(offset: Int, text: String) {
        require(offset in 0..length) {
            "offset $offset outside 0..$length"
        }
        if (text.isEmpty())
            return

        ensureGap(text.length)
        moveGap(offset)
        text.toCharArray(storage, gapStart, 0, text.length)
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

    fun snapshot(): String = substring(0, length)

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
