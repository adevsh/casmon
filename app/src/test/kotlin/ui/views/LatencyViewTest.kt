package ui.views

import model.LatencyHistogram
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import ui.theme.CasmonColors
import kotlin.test.Test
import kotlin.test.assertEquals

class LatencyViewTest {

    private fun dequeOf(vararg updates: Pair<MetricSource, NodeMetrics>): ArrayDeque<MetricsUpdate> =
        ArrayDeque<MetricsUpdate>().also { d ->
            updates.forEachIndexed { i, (src, data) ->
                d.addLast(MetricsUpdate(nodeId = "n1", source = src, timestamp = i.toLong(), data = data))
            }
        }

    @Test
    fun `latencyHistory returns values in chronological order`() {
        val deque = ArrayDeque<MetricsUpdate>().also { d ->
            (1..5).forEach { i ->
                d.addLast(MetricsUpdate(
                    nodeId = "n1", source = MetricSource.Jmx, timestamp = i.toLong(),
                    data = NodeMetrics(tableLatencyRead = mapOf("ks.t" to LatencyHistogram(p99 = i.toDouble()))),
                ))
            }
        }
        val result = latencyHistory(mapOf("n1" to deque), "n1", "ks.t") { m, t -> m.tableLatencyRead[t]?.p99 }
        assertEquals(listOf(1f, 2f, 3f, 4f, 5f), result)
    }

    @Test
    fun `p99BorderColor triggers accent at threshold`() {
        assertEquals(CasmonColors.border, p99BorderColor(0.0))
        assertEquals(CasmonColors.border, p99BorderColor(20.0))    // boundary — not triggered
        assertEquals(CasmonColors.accent, p99BorderColor(20.001))  // triggered
        assertEquals(CasmonColors.accent, p99BorderColor(100.0))
    }

    @Test
    fun `latencyHistory ignores non-Jmx snapshot entries`() {
        val deque = dequeOf(
            MetricSource.Cql  to NodeMetrics(),
            MetricSource.Jmx  to NodeMetrics(tableLatencyRead = mapOf("ks.t" to LatencyHistogram(p99 = 5.0))),
            MetricSource.Loki to NodeMetrics(),
        )
        val result = latencyHistory(mapOf("n1" to deque), "n1", "ks.t") { m, t -> m.tableLatencyRead[t]?.p99 }
        assertEquals(listOf(5f), result)
    }

    @Test
    fun `uniqueLatencyTablesFor unions read and write table keys`() {
        val snaps = mapOf(
            "n1" to ArrayDeque<MetricsUpdate>().also {
                it.addLast(MetricsUpdate(
                    nodeId = "n1", source = MetricSource.Jmx, timestamp = 0L,
                    data = NodeMetrics(
                        tableLatencyRead  = mapOf("ks.readOnly" to LatencyHistogram(), "ks.both" to LatencyHistogram()),
                        tableLatencyWrite = mapOf("ks.writeOnly" to LatencyHistogram(), "ks.both" to LatencyHistogram()),
                    ),
                ))
            }
        )
        val tables = uniqueLatencyTablesFor(snaps)
        assertEquals(setOf("ks.readOnly", "ks.writeOnly", "ks.both"), tables)
    }
}
