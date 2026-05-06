package ui.views

import model.LatencyHistogram
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import model.ThreadPool
import model.TombstoneStats
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class OverviewViewTest {

    private fun dequeOf(nodeId: String, src: MetricSource, data: NodeMetrics): ArrayDeque<MetricsUpdate> =
        ArrayDeque<MetricsUpdate>().also {
            it.addLast(MetricsUpdate(nodeId = nodeId, source = src, timestamp = 1_000L, data = data))
        }

    @Test
    fun `all summary tiles compute without throwing on empty state`() {
        val empty = emptyMap<String, ArrayDeque<MetricsUpdate>>()

        assertEquals(0.0, worstReadP99(empty))
        assertEquals(0.0, worstWriteP99(empty))
        assertEquals(0, totalPendingCompactions(empty))
        assertEquals(0, totalSSTables(empty))
        assertEquals(0, activeCompactionCount(empty))
        assertEquals(0, tombstoneWarningCount(empty))
        assertTrue(topActiveCompactions(empty).isEmpty())
        assertEquals(0L, lastSourceMs(empty, MetricSource.Cql))
    }

    @Test
    fun `worst-case max logic correct across 3 simulated nodes`() {
        val snaps = mapOf(
            "n1" to dequeOf("n1", MetricSource.Jmx, NodeMetrics(
                tableLatencyRead = mapOf("ks.t1" to LatencyHistogram(p99 = 5.0))
            )),
            "n2" to dequeOf("n2", MetricSource.Jmx, NodeMetrics(
                tableLatencyRead = mapOf("ks.t1" to LatencyHistogram(p99 = 15.0))
            )),
            "n3" to dequeOf("n3", MetricSource.Jmx, NodeMetrics(
                tableLatencyRead = mapOf("ks.t1" to LatencyHistogram(p99 = 8.0))
            )),
        )

        assertEquals(15.0, worstReadP99(snaps), "should pick the max p99 across nodes")

        // Verify all other helpers return sane defaults when JMX-only data has no CQL fields
        assertEquals(0, totalPendingCompactions(snaps))
        assertEquals(0, activeCompactionCount(snaps))
        assertTrue(topActiveCompactions(snaps).isEmpty())
    }

    @Test
    fun `tombstone warning count only flags nodes above threshold`() {
        val snaps = mapOf(
            "safe"  to dequeOf("safe",  MetricSource.Jmx, NodeMetrics(
                tableTombstones = mapOf("ks.t" to TombstoneStats(p99 = 500L, max = 800L))
            )),
            "warn"  to dequeOf("warn",  MetricSource.Jmx, NodeMetrics(
                tableTombstones = mapOf("ks.t" to TombstoneStats(p99 = 1_200L, max = 3_000L))
            )),
        )

        assertEquals(1, tombstoneWarningCount(snaps), "only 'warn' node crosses the 1000 threshold")
    }

    @Test
    fun `top active compactions sorted by progressPct ascending and capped at 5`() {
        val tasks = (1..8).map { i ->
            model.CompactionTask(
                table = "ks.t$i", strategy = "COMPACTION",
                progressPct = i * 10, bytesTotal = 100L, bytesDone = (i * 10).toLong(),
                sstablesIn = 0, sstablesOut = 0,
            )
        }
        val snaps = mapOf(
            "n1" to dequeOf("n1", MetricSource.Cql, NodeMetrics(activeCompactions = tasks))
        )

        val top = topActiveCompactions(snaps)
        assertEquals(5, top.size)
        assertEquals(10, top.first().progressPct)  // least-progressed first
        assertEquals(50, top.last().progressPct)
    }
}
