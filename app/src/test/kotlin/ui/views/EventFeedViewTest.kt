package ui.views

import model.LogEvent
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventFeedViewTest {

    private fun event(nodeId: String, level: String, msg: String, ts: Long = 0L) =
        LogEvent(level = level, nodeId = nodeId, message = msg, timestamp = ts)

    private fun lokiDeque(nodeId: String, ts: Long, vararg events: LogEvent): ArrayDeque<MetricsUpdate> =
        ArrayDeque<MetricsUpdate>().also {
            it.addLast(MetricsUpdate(nodeId, MetricSource.Loki, ts, NodeMetrics(logEvents = events.toList())))
        }

    @Test
    fun `filterLogEvents includes only matching events for each category`() {
        val events = listOf(
            event("n1", "ERROR", "connection refused", 1L),
            event("n2", "WARN",  "tombstone scanning ks.t exceeded threshold", 2L),
            event("n3", "INFO",  "Flushing memtable for system.local", 3L),
            event("n1", "INFO",  "MigrationManager schema agreement reached", 4L),
        )
        assertEquals(events,            filterLogEvents(events, EventFilter.All,       null))
        assertEquals(listOf(events[0]), filterLogEvents(events, EventFilter.Error,     null))
        assertEquals(listOf(events[1]), filterLogEvents(events, EventFilter.Warn,      null))
        assertEquals(listOf(events[1]), filterLogEvents(events, EventFilter.Tombstone, null))
        assertEquals(listOf(events[2]), filterLogEvents(events, EventFilter.Flush,     null))
        assertEquals(listOf(events[3]), filterLogEvents(events, EventFilter.Schema,    null))
    }

    @Test
    fun `filterLogEvents respects nodeId filter`() {
        val events = listOf(
            event("n1", "ERROR", "fail1", 1L),
            event("n2", "ERROR", "fail2", 2L),
            event("n3", "ERROR", "fail3", 3L),
        )
        assertEquals(listOf(events[1]), filterLogEvents(events, EventFilter.All, "n2"))
        assertEquals(emptyList(),       filterLogEvents(events, EventFilter.All, "nX"))
        assertEquals(events,            filterLogEvents(events, EventFilter.All, null))
    }

    @Test
    fun `aggregateLogEvents combines events across nodes sorted newest-first`() {
        val snaps = mapOf(
            "n1" to lokiDeque("n1", 100L, event("n1", "INFO", "a", 100L)),
            "n2" to lokiDeque("n2", 200L, event("n2", "INFO", "b", 200L)),
            "n3" to lokiDeque("n3",  50L, event("n3", "INFO", "c",  50L)),
        )
        val agg = aggregateLogEvents(snaps)
        assertEquals(listOf("b", "a", "c"), agg.map { it.message })
    }

    @Test
    fun `aggregateLogEvents dedupes events with identical (timestamp,nodeId,message)`() {
        val deque = ArrayDeque<MetricsUpdate>().also {
            val ev = event("n1", "INFO", "Flushing memtable", 100L)
            it.addLast(MetricsUpdate("n1", MetricSource.Loki, 100L, NodeMetrics(logEvents = listOf(ev))))
            it.addLast(MetricsUpdate("n1", MetricSource.Loki, 200L, NodeMetrics(logEvents = listOf(ev))))
        }
        assertEquals(1, aggregateLogEvents(mapOf("n1" to deque)).size)
    }

    @Test
    fun `shouldAutoScroll pauses when hovered and resumes when not`() {
        assertFalse(shouldAutoScroll(isHovered = true))
        assertTrue(shouldAutoScroll(isHovered = false))
    }

    @Test
    fun `levelCounts returns INFO WARN ERROR breakdown`() {
        val events = listOf(
            event("n1", "ERROR", "e1"),
            event("n1", "ERROR", "e2"),
            event("n1", "WARN",  "w1"),
            event("n1", "INFO",  "i1"),
            event("n1", "INFO",  "i2"),
            event("n1", "INFO",  "i3"),
        )
        val (info, warn, error) = levelCounts(events)
        assertEquals(3, info)
        assertEquals(1, warn)
        assertEquals(2, error)
    }
}
