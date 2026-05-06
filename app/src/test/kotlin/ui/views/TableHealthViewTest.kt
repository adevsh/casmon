package ui.views

import androidx.compose.ui.graphics.Color
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import model.TombstoneStats
import ui.theme.CasmonColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TableHealthViewTest {

    private fun dequeOf(nodeId: String, data: NodeMetrics): ArrayDeque<MetricsUpdate> =
        ArrayDeque<MetricsUpdate>().also {
            it.addLast(MetricsUpdate(nodeId = nodeId, source = MetricSource.Jmx, timestamp = 1_000L, data = data))
        }

    @Test
    fun `uniqueTablesFor returns union of tables across all 3 nodes`() {
        val snaps = mapOf(
            "n1" to dequeOf("n1", NodeMetrics(tableSSTableCount = mapOf("ks.t1" to 5, "ks.t2" to 3))),
            "n2" to dequeOf("n2", NodeMetrics(tableSSTableCount = mapOf("ks.t1" to 4, "ks.t3" to 2))),
            "n3" to dequeOf("n3", NodeMetrics(tableSSTableCount = mapOf("ks.t1" to 6))),
        )
        val tables = uniqueTablesFor(snaps)
        assertEquals(setOf("ks.t1", "ks.t2", "ks.t3"), tables)
    }

    @Test
    fun `tombstone background triggers correct color at each threshold`() {
        assertEquals(Color.Transparent,  tombstoneBackground(0L))
        assertEquals(Color.Transparent,  tombstoneBackground(1_000L))   // boundary — not yet amber
        assertEquals(CasmonColors.light, tombstoneBackground(1_001L))   // amber
        assertEquals(CasmonColors.light, tombstoneBackground(5_000L))   // still amber
        assertEquals(Color(0xFFFFE0E0),  tombstoneBackground(5_001L))   // red
    }

    @Test
    fun `readAmp background triggers correct color at each threshold`() {
        assertEquals(Color.Transparent,  readAmpBackground(0.0))
        assertEquals(Color.Transparent,  readAmpBackground(10.0))       // boundary — not yet amber
        assertEquals(CasmonColors.light, readAmpBackground(10.001))     // amber
        assertEquals(CasmonColors.light, readAmpBackground(20.0))       // still amber
        assertEquals(Color(0xFFFFE0E0),  readAmpBackground(20.001))     // red
    }

    @Test
    fun `sstableCountHistory returns values from deque in chronological order`() {
        val deque = ArrayDeque<MetricsUpdate>().also { d ->
            listOf(3, 4, 5).forEachIndexed { i, count ->
                d.addLast(MetricsUpdate(
                    nodeId = "n1", source = MetricSource.Jmx, timestamp = i.toLong(),
                    data = NodeMetrics(tableSSTableCount = mapOf("ks.t" to count)),
                ))
            }
        }
        val result = sstableCountHistory(mapOf("n1" to deque), "n1", "ks.t")
        assertEquals(listOf(3f, 4f, 5f), result)
    }

    @Test
    fun `uniqueTablesFor is empty when snapshots have no JMX entries`() {
        val snaps = mapOf("n1" to ArrayDeque<MetricsUpdate>())
        assertTrue(uniqueTablesFor(snaps).isEmpty())
    }
}
