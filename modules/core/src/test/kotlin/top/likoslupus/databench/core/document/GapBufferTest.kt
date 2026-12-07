package top.likoslupus.databench.core.document

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.util.*

class GapBufferTest {

    @Test
    fun insertDeleteReplaceAndSnapshot() {
        val buffer = GapBuffer(1)
        buffer.insert(0, "hello")
        assertEquals("hello", buffer.snapshot())

        buffer.insert(5, " world")
        assertEquals("hello world", buffer.snapshot())

        buffer.delete(5, 6)
        assertEquals("helloworld", buffer.snapshot())

        buffer.replace(0, 5, "goodbye")
        assertEquals("goodbyeworld", buffer.snapshot())
        assertEquals(12, buffer.length)
        assertEquals('d', buffer.charAt(3))

        buffer.clear()
        assertEquals("", buffer.snapshot())
        assertEquals(0, buffer.length)
    }

    @Test
    fun randomEditsMatchStringBuilder() {
        val random = Random(0x5EED)
        val buffer = GapBuffer(4)
        val reference = StringBuilder()
        val fragments = listOf("a", "bc", "𠮷", "😀", "x\ny", "_", " ")

        repeat(100_000) { step ->
            when (random.nextInt(3)) {
                0 -> {
                    val offset = random.nextInt(reference.length + 1)
                    val text = fragments[random.nextInt(fragments.size)]
                    buffer.insert(offset, text)
                    reference.insert(offset, text)
                }

                1 -> {
                    val start = random.nextInt(reference.length + 1)
                    val end = random.nextInt(reference.length + 1).coerceAtLeast(start)
                    buffer.delete(start, end)
                    reference.delete(start, end)
                }

                else -> {
                    val start = random.nextInt(reference.length + 1)
                    val end = random.nextInt(reference.length + 1).coerceAtLeast(start)
                    val text = fragments[random.nextInt(fragments.size)]
                    buffer.replace(start, end, text)
                    reference.replace(start, end, text)
                }
            }

            if (step % 1_000 == 0) {
                assertEquals(
                    reference.toString(),
                    buffer.snapshot(),
                    "mismatch at step $step"
                )
            }
        }

        assertEquals(reference.toString(), buffer.snapshot())
        assertEquals(reference.length, buffer.length)
    }

}
