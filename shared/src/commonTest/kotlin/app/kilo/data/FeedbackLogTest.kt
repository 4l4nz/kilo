package app.kilo.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.Instant
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FeedbackLogTest {
    private class MemoryFiles : FeedbackFiles {
        val map = mutableMapOf<String, ByteArray>()
        override suspend fun read(name: String) = map[name]
        override suspend fun write(name: String, bytes: ByteArray) { map[name] = bytes }
        override suspend fun delete(name: String) { map.remove(name) }
    }

    private class FixedClock(var ms: Long) : AppClock {
        override fun now() = Instant.fromEpochMilliseconds(ms)
        override val zone = TimeZone.UTC
    }

    @Test
    fun keepsNotesNewestFirstAcrossRestarts() = runTest {
        val files = MemoryFiles()
        val clock = FixedClock(1_000)
        val log = FeedbackLog(files, clock, "0.2.0-beta.1")
        log.add("饮食", "热量没对齐", screenshot = byteArrayOf(1, 2, 3))
        clock.ms = 2_000
        log.add("训练", "  按钮太小  ", screenshot = null)

        val reopened = FeedbackLog(files, clock, "0.2.0-beta.1").entries.first()
        assertEquals(listOf("按钮太小", "热量没对齐"), reopened.map { it.text })
        assertEquals(listOf(false, true), reopened.map { it.shot })
        assertEquals("0.2.0-beta.1", reopened.first().version)
    }

    @Test
    fun deletingANoteRemovesItsScreenshot() = runTest {
        val files = MemoryFiles()
        val log = FeedbackLog(files, FixedClock(5_000), "")
        val e = log.add("身体", "", screenshot = byteArrayOf(9))
        log.delete(e.id)
        assertNull(log.screenshot(e.id))
        assertTrue(log.entries.first().isEmpty())
    }

    @Test
    fun notesInTheSameMillisecondGetTheirOwnIds() = runTest {
        val log = FeedbackLog(MemoryFiles(), FixedClock(7_000), "")
        val a = log.add("今日", "a", null)
        val b = log.add("今日", "b", null)
        assertTrue(b.id > a.id)
    }

    @Test
    fun markdownReadsOldestFirstWithScreenshotLinks() {
        val entries = listOf(
            FeedbackEntry(id = 200, at = 3_600_000, screen = "训练", text = "第二条", version = "0.2.0-beta.1"),
            FeedbackEntry(id = 100, at = 0, screen = "饮食", text = "第一条", shot = true, version = "0.2.0-beta.1"),
        )
        val md = FeedbackLog.markdown(entries, Instant.fromEpochMilliseconds(7_200_000), TimeZone.UTC)
        assertTrue(md.startsWith("# Kilo 问题反馈"))
        assertTrue("导出于 1月1日 02:00 · 共 2 条 · 版本 0.2.0-beta.1" in md)
        assertTrue(md.indexOf("## 1. 1月1日 00:00 · 饮食") < md.indexOf("## 2. 1月1日 01:00 · 训练"))
        assertTrue("![截图](shots/100.jpg)" in md)
    }
}
