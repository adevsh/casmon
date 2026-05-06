package ui.views

import model.GcStats
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import kotlin.test.Test
import kotlin.test.assertEquals

class MemoryGcViewTest {

    private fun dequeOfJmx(vararg pauseMs: Long): ArrayDeque<MetricsUpdate> =
        ArrayDeque<MetricsUpdate>().also { d ->
            pauseMs.forEachIndexed { i, ms ->
                d.addLast(MetricsUpdate(
                    nodeId    = "n1",
                    source    = MetricSource.Jmx,
                    timestamp = i.toLong(),
                    data      = NodeMetrics(gcStats = GcStats(pauseMs = ms, count = i.toLong())),
                ))
            }
        }

    @Test
    fun `flushMarkerXFraction positions events within a 60s window`() {
        val nowMs    = 60_000L
        val windowMs = 60_000L
        assertEquals(1.0f, flushMarkerXFraction(60_000L, nowMs, windowMs))  // just now = rightmost
        assertEquals(0.5f, flushMarkerXFraction(30_000L, nowMs, windowMs))  // 30s ago = midpoint
        assertEquals(0.0f, flushMarkerXFraction(0L,      nowMs, windowMs))  // 60s ago = leftmost
        assertEquals(-1f,  flushMarkerXFraction(60_001L, nowMs, windowMs))  // future = out of window
        assertEquals(-1f,  flushMarkerXFraction(-1_000L, nowMs, windowMs))  // too old = out of window
    }

    @Test
    fun `gcBarHeightFraction scales proportionally to pause ms`() {
        assertEquals(0.0f, gcBarHeightFraction(0L,   100L))
        assertEquals(0.5f, gcBarHeightFraction(50L,  100L))
        assertEquals(1.0f, gcBarHeightFraction(100L, 100L))
        assertEquals(1.0f, gcBarHeightFraction(200L, 100L))  // clamped
        assertEquals(0.0f, gcBarHeightFraction(50L,  0L))    // guard: zero max
    }

    @Test
    fun `gcDeltaHistory computes consecutive GC deltas correctly`() {
        val snaps = mapOf("n1" to dequeOfJmx(0L, 50L, 200L, 250L))
        assertEquals(listOf(50L, 150L, 50L), gcDeltaHistory(snaps, "n1"))
    }

    @Test
    fun `heapFraction handles zero maxBytes gracefully`() {
        assertEquals(0.0f, heapFraction(100L,         0L))
        assertEquals(0.5f, heapFraction(512_000_000L, 1_024_000_000L))
        assertEquals(1.0f, heapFraction(1_000L,       1_000L))
    }
}
