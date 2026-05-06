package ui.views

import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import ui.clusterStatusText
import ui.components.nodeButtonColor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class Phase16ViewTest {

    private fun jmxDeque(nodeId: String, ownership: Map<String, Double>): ArrayDeque<MetricsUpdate> =
        ArrayDeque<MetricsUpdate>().also {
            it.addLast(MetricsUpdate(nodeId, MetricSource.Jmx, 0L, NodeMetrics(tokenOwnership = ownership)))
        }

    // ── computeTokenArcs ─────────────────────────────────────────────────────

    @Test
    fun `computeTokenArcs returns empty for empty ownership`() {
        assertTrue(computeTokenArcs(emptyMap()).isEmpty())
    }

    @Test
    fun `computeTokenArcs distributes 360 degrees proportionally`() {
        val arcs = computeTokenArcs(mapOf("a" to 50.0, "b" to 50.0))
        assertEquals(2, arcs.size)
        assertEquals(180f, arcs[0].sweepAngle, 0.01f)
        assertEquals(180f, arcs[1].sweepAngle, 0.01f)
        val totalSweep = arcs.sumOf { it.sweepAngle.toDouble() }
        assertEquals(360.0, totalSweep, 0.01)
    }

    @Test
    fun `computeTokenArcs starts at -90 degrees (12 o'clock) and accumulates correctly`() {
        val arcs = computeTokenArcs(mapOf("a" to 25.0, "b" to 75.0))
        assertEquals(-90f, arcs.first().startAngle, 0.01f)   // first starts at top
        assertEquals(-90f + 90f, arcs[1].startAngle, 0.01f)  // second starts after first 90° arc
    }

    @Test
    fun `computeTokenArcs sorts nodes by id for deterministic order`() {
        val arcs = computeTokenArcs(mapOf("z" to 30.0, "a" to 70.0))
        assertEquals("a", arcs[0].nodeId)
        assertEquals("z", arcs[1].nodeId)
    }

    @Test
    fun `clusterTokenOwnership returns first non-empty JMX tokenOwnership`() {
        val ownership = mapOf("cassandra-1" to 33.3, "cassandra-2" to 33.3, "cassandra-3" to 33.4)
        val snaps = mapOf(
            "n1" to jmxDeque("n1", ownership),
            "n2" to jmxDeque("n2", emptyMap()),
        )
        assertEquals(ownership, clusterTokenOwnership(snaps))
    }

    @Test
    fun `clusterTokenOwnership returns empty when no JMX snapshots`() {
        assertTrue(clusterTokenOwnership(emptyMap()).isEmpty())
    }

    // ── clusterStatusText ────────────────────────────────────────────────────

    @Test
    fun `clusterStatusText formats connected over total`() {
        assertEquals("casmon — 3/3 nodes", clusterStatusText(3, 3))
        assertEquals("casmon — 1/3 nodes", clusterStatusText(1, 3))
        assertEquals("casmon — 0/0 nodes", clusterStatusText(0, 0))
    }

    // ── nodeButtonColor ──────────────────────────────────────────────────────

    @Test
    fun `nodeButtonColor returns border when offline regardless of selection`() {
        val offlineSelected = nodeButtonColor(selected = true,  offline = true)
        val offlineUnsel    = nodeButtonColor(selected = false, offline = true)
        // Both should be the same grayed-out color for OFFLINE
        assertEquals(offlineSelected, offlineUnsel)
    }
}
