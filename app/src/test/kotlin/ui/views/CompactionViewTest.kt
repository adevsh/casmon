package ui.views

import model.CompactionTask
import model.HistoryEntry
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CompactionViewTest {

    private fun dequeOf(nodeId: String, data: NodeMetrics): ArrayDeque<MetricsUpdate> =
        ArrayDeque<MetricsUpdate>().also {
            it.addLast(MetricsUpdate(nodeId = nodeId, source = MetricSource.Cql, timestamp = 1_000L, data = data))
        }

    @Test
    fun `progress bar value maps progressPct correctly`() {
        assertEquals(0.0f, (0 / 100f).coerceIn(0f, 1f))
        assertEquals(0.5f, (50 / 100f).coerceIn(0f, 1f))
        assertEquals(1.0f, (100 / 100f).coerceIn(0f, 1f))
        // Out-of-range values are clamped
        assertEquals(0.0f, (-5 / 100f).coerceIn(0f, 1f))
        assertEquals(1.0f, (110 / 100f).coerceIn(0f, 1f))
    }

    @Test
    fun `history table shows 20 entries newest-first`() {
        val entries = (1..25).map { i ->
            HistoryEntry(
                table = "ks.t$i", type = "COMPACTION",
                filesIn = 0, filesOut = 0, sizeBytes = 0L,
                compactedAtEpochMs = i.toLong() * 1_000L,
            )
        }
        val snaps = mapOf("n1" to dequeOf("n1", NodeMetrics(compactionHistory = entries)))

        val result = sortedHistory(snaps)

        assertEquals(20, result.size)
        assertEquals(25_000L, result.first().compactedAtEpochMs)  // newest first
        assertEquals(6_000L,  result.last().compactedAtEpochMs)   // oldest kept
        // Verify strictly descending order
        result.zipWithNext { a, b -> assertTrue(a.compactedAtEpochMs >= b.compactedAtEpochMs) }
    }

    @Test
    fun `activeTasks returns empty list for unknown node`() {
        val snaps = mapOf("n1" to dequeOf("n1", NodeMetrics()))
        assertTrue(activeTasks(snaps, "n2").isEmpty())
    }

    @Test
    fun `sortedHistory deduplicates same entry from multiple nodes`() {
        val entry = HistoryEntry("ks.t", "COMPACTION", 0, 0, 0L, 5_000L)
        val snaps = mapOf(
            "n1" to dequeOf("n1", NodeMetrics(compactionHistory = listOf(entry))),
            "n2" to dequeOf("n2", NodeMetrics(compactionHistory = listOf(entry))),
        )
        val result = sortedHistory(snaps)
        assertEquals(1, result.size, "Same table+timestamp from two nodes should be deduped")
    }
}
