package poller

import config.NodeConfig
import config.PollingConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import model.NodeHealth
import model.NodeMetrics
import model.MetricSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NodePollerSetTest {
    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `markDegraded is set when query throws`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val state = CasmonState()
        val node = NodeConfig(id = "n1", host = "127.0.0.1")
        val polling = PollingConfig(cqlInterval = 1, jmxInterval = 1)

        val poller = NodePollerSet(
            scope = scope,
            state = state,
            cqlQuery = { throw RuntimeException("cql fail") },
            jmxQuery = { throw RuntimeException("jmx fail") }
        )
        poller.start(node, polling)

        advanceTimeBy(1_100)
        assertEquals(NodeHealth.DEGRADED, state.nodeHealth[node.id])
        poller.stop()
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `lastError is null on cold-start failure before any successful poll`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val state = CasmonState()
        val node = NodeConfig(id = "n1", host = "127.0.0.1")

        NodePollerSet(
            scope = scope, state = state,
            cqlQuery = { throw RuntimeException("no node") },
            jmxQuery = { throw RuntimeException("no node") },
        ).also { it.start(node, PollingConfig(1, 1)); advanceTimeBy(1_100); it.stop() }

        assertEquals(NodeHealth.DEGRADED, state.nodeHealth[node.id])
        assertNull(state.lastError, "no snackbar before first successful poll")
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `lastError is set when a previously-healthy node fails`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val state = CasmonState()
        val node = NodeConfig(id = "n1", host = "127.0.0.1")
        var shouldFail = false

        val poller = NodePollerSet(
            scope = scope, state = state,
            cqlQuery = { if (shouldFail) throw RuntimeException("gone") else NodeMetrics() },
            jmxQuery = { if (shouldFail) throw RuntimeException("gone") else NodeMetrics() },
        )
        poller.start(node, PollingConfig(1, 1))
        advanceTimeBy(1_500)                    // first successful polls → CONNECTED + snapshots populated
        shouldFail = true
        state.lastError = null                  // reset any stale value from startup
        advanceTimeBy(1_500)                    // both pollers fail → should fire lastError
        poller.stop()

        assertTrue(state.lastError?.contains("n1") == true, "snackbar fires after first-data failure")
    }

    @Test
    @OptIn(ExperimentalCoroutinesApi::class)
    fun `one node failure does not stop healthy node emissions`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val scope = CoroutineScope(SupervisorJob() + dispatcher)
        val state = CasmonState()
        val polling = PollingConfig(cqlInterval = 1, jmxInterval = 1)

        val badPoller = NodePollerSet(
            scope = scope,
            state = state,
            cqlQuery = { throw RuntimeException("boom") },
            jmxQuery = { throw RuntimeException("boom") }
        )
        badPoller.start(NodeConfig(id = "bad", host = "127.0.0.1"), polling)

        val goodPoller = NodePollerSet(
            scope = scope,
            state = state,
            cqlQuery = { NodeMetrics(heapUsedBytes = 1L) },
            jmxQuery = { NodeMetrics(heapMaxBytes = 2L) }
        )
        goodPoller.start(NodeConfig(id = "good", host = "127.0.0.1"), polling)

        advanceTimeBy(1_200)
        val goodSnapshotCount = state.snapshots["good"]?.size ?: 0

        assertEquals(NodeHealth.DEGRADED, state.nodeHealth["bad"])
        assertTrue(goodSnapshotCount > 0)

        badPoller.stop()
        goodPoller.stop()
    }
}
