package top.likoslupus.databench.presentation.workbench

import org.junit.jupiter.api.Assertions.*
import org.junit.jupiter.api.Test
import top.likoslupus.databench.presentation.state.MessageSeverity

class ConsoleSessionTest {

    @Test
    fun requiresExplicitSubmissionAndRetainsDraftAcrossHistory() {
        val session = ConsoleSession()
        val sent = mutableListOf<String>()
        for (command in listOf(" /time query daytime", "time query daytime", "/help")) {
            session.input = command
            assertTrue(session.submit { sent += it })
        }
        session.input = "unfinished"
        session.clearOutput()
        assertTrue(session.entries.isEmpty())
        assertEquals("unfinished", session.input)
        assertEquals(listOf("help", "time query daytime"), session.history)
        assertEquals("time query daytime", session.recall(1))
        assertEquals("unfinished", session.history(2))
        assertEquals(3, sent.size)
        assertEquals("help", session.history(-1))
        assertEquals("time query daytime", session.history(-1))
        assertEquals("time query daytime", session.history(-1))
        assertEquals("help", session.history(1))
        assertEquals("unfinished", session.history(1))
        assertEquals(listOf("time query daytime", "time query daytime", "help"), sent)
        session.clear()
        assertTrue(session.entries.isEmpty())
        assertEquals("", session.history(-1))
    }

    @Test
    fun invalidCommandsAndFailedSendsNeverEnterHistory() {
        val session = ConsoleSession()
        for (invalid in listOf("", " / ", "a".repeat(256), "say one\nsay two", "say \u0000")) {
            session.input = invalid
            assertFalse(session.submit { fail<Unit>("Unexpected send") })
        }
        session.input = "help"
        assertFalse(session.submit { error("offline") })
        assertEquals("help", session.input)
        assertEquals(MessageSeverity.ERROR, session.entries.last().severity)
        session.input = ""
        assertEquals("", session.history(-1))
        repeat(350) { session.receive("reply $it") }
        assertEquals("reply 50", session.entries.first().text.key)
        assertEquals("reply 349", session.entries.last().text.key)
    }

}
