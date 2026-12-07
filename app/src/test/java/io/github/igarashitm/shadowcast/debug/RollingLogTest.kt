package io.github.igarashitm.shadowcast.debug

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class RollingLogTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val dir: File get() = File(folder.root, RollingLog.FOLDER)

    @Test
    fun entriesReadBackInOrder() {
        val log = RollingLog(dir)
        for (i in 1..5) log.append("line $i")
        assertEquals(listOf("line 4", "line 5"), log.tail(2))
        assertEquals((1..5).map { "line $it" }, RollingLog(dir).tail(100))
    }

    @Test
    fun aFullFileRollsOverAndTheOldestGoes() {
        val log = RollingLog(dir, maxBytes = 30)
        for (i in 1..10) log.append("entry $i")
        val files = dir.listFiles().orEmpty()
        assertEquals("never more than two files", 2, files.size)
        assertTrue("each within the limit", files.all { it.length() <= 30 })
        val kept = log.tail(100)
        assertEquals("the newest entries, in order", (11 - kept.size..10).map { "entry $it" }, kept)
        assertTrue("both files are read", kept.size > 3)
    }

    @Test
    fun anEntryWithAStackTraceStaysOneEntry() {
        val log = RollingLog(dir)
        log.append("12:00:00.000 E/Sync: Sync failed\n    java.io.IOException: gone\n    at Sync.read")
        log.append("12:00:01.000 I/App: next")
        assertEquals(
            listOf(
                "12:00:00.000 E/Sync: Sync failed\n    java.io.IOException: gone\n    at Sync.read",
                "12:00:01.000 I/App: next",
            ),
            log.tail(10),
        )
    }

    @Test
    fun deleteRemovesBothFiles() {
        val log = RollingLog(dir, maxBytes = 20)
        for (i in 1..5) log.append("entry $i")
        log.delete()
        assertEquals(emptyList<String>(), log.tail(10))
        assertEquals(0, dir.listFiles().orEmpty().size)
    }

    @Test
    fun theSavedLogComesBackUnderAMarker() {
        assertEquals(
            listOf(DebugLog.PREVIOUS_MARKER, "old 1", "old 2", DebugLog.CURRENT_MARKER, "new"),
            DebugLog.withPrevious(listOf("old 1", "old 2"), listOf("new")),
        )
        assertEquals("nothing saved, no markers", listOf("new"), DebugLog.withPrevious(emptyList(), listOf("new")))
    }
}
