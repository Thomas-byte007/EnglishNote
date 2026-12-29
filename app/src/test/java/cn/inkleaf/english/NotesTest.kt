package cn.inkleaf.english

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class NotesTest {
    private val sample = """{"version":1,"items":[{"type":"搭配","title":"look into","meaning":"调查"}]}"""
    private val today = LocalDate.of(2026, 1, 2)
    private val n = Exchange.parse(sample, today = today).single()

    @Test fun fencedInputAndFallbackDate() {
        val incoming = Exchange.parse("当日积累\n```json\n$sample\n```", today = today).single()
        assertEquals(n.fields, incoming.fields)
        assertEquals("2026-01-02", incoming.source)
    }

    @Test fun invalidPackagesAndWrongRouteAreRejected() {
        for (bad in listOf("{}", sample + "x", sample.replace("1,", "2,"), sample.replace("调查", ""),
            sample.replace("搭配", "成语"), sample.replace("1,", "1,\"date\":\"2026-02-30\","),
            sample.replace("1,", "1,\"day\":1.5,"), sample.replace("1,", "1,\"version\":1,"),
            Exchange.backup(listOf(n)))) {
            assertTrue(bad, runCatching { Exchange.parse(bad) }.isFailure)
        }
        assertTrue(runCatching { Exchange.parse(sample, true) }.isFailure)
        val error = runCatching { Exchange.parse(sample.replace("}]", "},{}]")) }.exceptionOrNull()!!
        assertTrue(error.message!!.contains("第 2 条"))
        assertTrue(error.message!!.contains("meaning"))
    }

    @Test fun duplicatesConsiderEarlierChoices() {
        val incoming = listOf(n, Exchange.parse(sample).first())
        assertEquals(1, plan(emptyList(), incoming).added)
        assertEquals(2, plan(listOf(n), incoming).skipped)
        val checked = plan(emptyList(), incoming, mapOf(0 to Choice(Action.SKIP)))
        assertEquals(incoming.last(), checked.changes.single())
    }

    @Test fun conflictsAndHistory() {
        val local = n.copy(note = "用法", favorite = true, day = 4)
        val other = Exchange.parse(sample).first().copy(meaning = "向里看", note = "新内容")
        assertEquals(1, plan(listOf(local), listOf(other)).skipped)
        assertEquals(1, plan(listOf(local), listOf(other), mapOf(0 to Choice(Action.ADD))).added)
        val merged = plan(listOf(local), listOf(other), mapOf(0 to Choice(Action.MERGE, local.id))).changes.single()
        assertEquals(local.source, merged.source)
        assertEquals("用法\n新内容", merged.note)
        val handwritten = local.copy(note = "提醒\n\n提醒")
        assertEquals("提醒\n\n提醒\n新内容", handwritten.merge(other).note)
        assertTrue(merged.favorite)
        assertEquals(1, plan(listOf(merged), listOf(other)).skipped)
        assertEquals(merged, Exchange.parse(Exchange.backup(listOf(merged)), true).single())
    }

    @Test fun backupRoundTripAndDamage() {
        val notes = listOf(n.copy(favorite = true, example = "A", original = "B", day = 7))
        val raw = Exchange.backup(notes)
        assertEquals(notes, Exchange.parse(raw, true))
        for (bad in listOf(raw.dropLast(1), raw.replace("true", "1"), raw.replace("favorite", "x"))) {
            assertTrue(runCatching { Exchange.parse(bad, true) }.isFailure)
        }
    }

    @Test fun intersectionAndInclusiveDates() {
        val (from, to) = recent(7, today)
        assertEquals("2025-12-27", from)
        val notes = (0..8).map { Note("搭配", "x", "中文", date = today.minusDays(it.toLong()).toString(), favorite = it % 2 == 0) }
        val filter = Filter(true, null, setOf("搭配"), from, to)
        assertEquals(4, filter.apply(notes).size)
        assertEquals(3, filter.copy(ids = notes.take(6).map { it.id }.toSet()).apply(notes).size)
        assertTrue(filter.copy(categories = emptySet()).apply(notes).isEmpty())
    }
}
