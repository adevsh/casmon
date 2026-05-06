package poller

import model.MetricSource
import model.NodeHealth
import model.NodeMetrics
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CasmonStateTest {
    @Test
    fun `ring buffer trims to 60 and removes oldest first`() {
        val state = CasmonState()
        val nodeId = "n1"

        repeat(65) { i ->
            state.emit(nodeId, MetricSource.Cql, NodeMetrics(heapUsedBytes = i.toLong()))
        }

        val deque = state.snapshots[nodeId]!!
        assertEquals(60, deque.size)
        // Oldest 5 were evicted; first remaining has heapUsedBytes = 5
        assertEquals(5L, deque.first().data.heapUsedBytes)
        // Newest has heapUsedBytes = 64
        assertEquals(64L, deque.last().data.heapUsedBytes)
    }

    @Test
    fun `emit stores correct nodeId and source in MetricsUpdate`() {
        val state = CasmonState()
        state.emit("cassandra-1", MetricSource.Jmx, NodeMetrics(heapMaxBytes = 1024L))

        val update = state.snapshots["cassandra-1"]!!.last()
        assertEquals("cassandra-1", update.nodeId)
        assertEquals(MetricSource.Jmx, update.source)
        assertEquals(1024L, update.data.heapMaxBytes)
        assertTrue(update.timestamp > 0L)
    }

    @Test
    fun `emit marks node CONNECTED`() {
        val state = CasmonState()
        state.markDegraded("n1")
        assertEquals(NodeHealth.DEGRADED, state.nodeHealth["n1"])

        state.emit("n1", MetricSource.Cql, NodeMetrics())
        assertEquals(NodeHealth.CONNECTED, state.nodeHealth["n1"])
    }

    @Test
    fun `markDegraded and markOffline set correct health`() {
        val state = CasmonState()
        assertNull(state.nodeHealth["n2"])

        state.markDegraded("n2")
        assertEquals(NodeHealth.DEGRADED, state.nodeHealth["n2"])

        state.markOffline("n2")
        assertEquals(NodeHealth.OFFLINE, state.nodeHealth["n2"])
    }

    @Test
    fun `markDegraded does not overwrite OFFLINE`() {
        val state = CasmonState()
        state.markOffline("n1")
        state.markDegraded("n1")
        assertEquals(NodeHealth.OFFLINE, state.nodeHealth["n1"])
    }

    @Test
    fun `selectedNode defaults to null and is mutable`() {
        val state = CasmonState()
        assertNull(state.selectedNode)

        state.selectedNode = "cassandra-2"
        assertEquals("cassandra-2", state.selectedNode)

        state.selectedNode = null
        assertNull(state.selectedNode)
    }
}
