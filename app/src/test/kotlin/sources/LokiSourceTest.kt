package sources

import config.LokiConfig
import config.NodeConfig
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import poller.CasmonState
import poller.LokiPoller
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LokiSourceTest {

    @Test
    fun `tombstone warning parsed with correct node attribution from stream label`() {
        val values = listOf(listOf("1700000000000000000", "WARN  tombstone scanning on system.local"))
        val seenSet = mutableMapOf<String, Long>()

        val events = LokiSource.parseValues(
            nodeId = "cassandra-1",
            values = values,
            level = "WARN",
            seenSet = seenSet,
        )

        assertEquals(1, events.size)
        val ev = events.first()
        assertEquals("cassandra-1", ev.nodeId)
        assertEquals("WARN", ev.level)
        // 1_700_000_000_000_000_000 ns / 1_000_000 = 1_700_000_000_000 ms
        assertEquals(1_700_000_000_000L, ev.timestamp)
        assertEquals("WARN  tombstone scanning on system.local", ev.message)
    }

    @Test
    fun `deduplication prevents duplicate events on overlapping 60s windows`() {
        val values = listOf(listOf("1700000001000000000", "INFO  Flushing memtable from table foo"))
        val seenSet = mutableMapOf<String, Long>()

        val first = LokiSource.parseValues("cassandra-2", values, "INFO", seenSet)
        val second = LokiSource.parseValues("cassandra-2", values, "INFO", seenSet)

        assertEquals(1, first.size, "First parse should return the event")
        assertEquals(0, second.size, "Second parse with same values and seenSet should return nothing")
    }

    @Test
    fun `loki unavailable does not crash poller or mark nodes degraded`() = runBlocking {
        val state = CasmonState()
        val config = LokiConfig(url = "http://127.0.0.1:19999", nodeLabel = "nodeLabel")
        val nodes = listOf(NodeConfig(id = "n1", host = "127.0.0.1"))
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

        val job = LokiPoller(scope = scope, state = state, loki = config, nodes = nodes).start()

        // Connection refused to port 19999 returns in milliseconds; 500ms is ample for one iteration.
        delay(500)

        assertTrue(job.isActive, "LokiPoller Job must still be active after a connection failure")
        assertNull(
            state.nodeHealth["n1"],
            "Node health must not be set — Loki failure is not a Cassandra node problem"
        )

        job.cancel()
        scope.cancel()
    }
}
