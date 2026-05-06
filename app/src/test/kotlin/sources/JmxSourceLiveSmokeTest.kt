package sources

import config.NodeConfig
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import javax.management.remote.JMXConnectorFactory
import javax.management.remote.JMXServiceURL
import kotlin.test.assertTrue

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class JmxSourceLiveSmokeTest {

    @AfterAll
    fun cleanup() = runBlocking { JmxSource.closeAllConnectors() }

    @Test
    fun `table enumeration finds keyspace-table pairs`() = runBlocking {
        val node = reachableNodeOrSkip()
        val metrics = JmxSource.queryNodeMetrics(node)

        // System tables are always present on a running Cassandra node
        assertTrue(
            metrics.tableMemtableBytes.isNotEmpty(),
            "Expected at least one table in tableMemtableBytes but got none. " +
                "Discovered tables: ${metrics.tableMemtableBytes.keys}"
        )
        // Verify key format: "keyspace.table"
        metrics.tableMemtableBytes.keys.forEach { key ->
            assertTrue(key.contains('.'), "Table key '$key' must contain a '.'")
        }
    }

    @Test
    fun `per-table reads populate all metric maps for at least one table`() = runBlocking {
        val node = reachableNodeOrSkip()
        val metrics = JmxSource.queryNodeMetrics(node)

        assertTrue(metrics.tableLatencyRead.isNotEmpty(), "tableLatencyRead should be populated")
        assertTrue(metrics.tableLatencyWrite.isNotEmpty(), "tableLatencyWrite should be populated")
        assertTrue(metrics.tableTombstones.isNotEmpty(), "tableTombstones should be populated")
        assertTrue(metrics.readAmplification.isNotEmpty(), "readAmplification should be populated")
        assertTrue(metrics.tableMemtableBytes.isNotEmpty(), "tableMemtableBytes should be populated")
        assertTrue(metrics.tableSSTableCount.isNotEmpty(), "tableSSTableCount should be populated")
        assertTrue(metrics.bloomFilterFpr.isNotEmpty(), "bloomFilterFpr should be populated")
        assertTrue(metrics.tableDiskBytes.isNotEmpty(), "tableDiskBytes should be populated")
        assertTrue(metrics.compressionRatio.isNotEmpty(), "compressionRatio should be populated")
        assertTrue(metrics.avgPartitionBytes.isNotEmpty(), "avgPartitionBytes should be populated")
    }

    @Test
    fun `gossip state parsed into NodeGossip list`() = runBlocking {
        val node = reachableNodeOrSkip()
        val metrics = JmxSource.queryNodeMetrics(node)

        assertTrue(
            metrics.gossipState.isNotEmpty(),
            "gossipState should have at least one entry"
        )
        metrics.gossipState.forEach { gossip ->
            assertTrue(gossip.address.isNotBlank(), "NodeGossip address must not be blank")
            assertTrue(gossip.status.isNotBlank(), "NodeGossip status must not be blank")
        }
    }

    @Test
    fun `token ownership sums to approximately 100 percent`() = runBlocking {
        val node = reachableNodeOrSkip()
        val metrics = JmxSource.queryNodeMetrics(node)

        if (metrics.tokenOwnership.isEmpty()) {
            // Single-node or vnodes setup — ownership may not be returned for all configurations
            println("tokenOwnership is empty — skipping sum assertion for this cluster configuration")
            return@runBlocking
        }

        val sum = metrics.tokenOwnership.values.sum()
        // Cassandra returns ownership as 0.0–1.0 fraction; JmxSource multiplies by 100
        // Accept range [98.0, 102.0] to account for rounding across vnodes
        assertTrue(
            sum in 98.0..102.0,
            "Token ownership should sum to ~100% but was $sum (entries: ${metrics.tokenOwnership})"
        )
    }

    @Test
    fun `reconnection succeeds after connector drop`() = runBlocking {
        val node = reachableNodeOrSkip()

        val first = JmxSource.queryNodeMetrics(node)
        assertTrue(first.tableMemtableBytes.isNotEmpty(), "first poll should return data")

        JmxSource.closeAllConnectors()

        val second = JmxSource.queryNodeMetrics(node)
        assertTrue(second.tableMemtableBytes.isNotEmpty(), "reconnection poll should return data")
    }

    // --- helpers ---

    private suspend fun reachableNodeOrSkip(): NodeConfig {
        assumeTrue(
            System.getProperty("casmon.liveJmx", "false").toBoolean(),
            "Enable with -PcasmonLiveJmx=true to run live JMX smoke test"
        )

        val hosts = parseCsv("casmon.liveJmxHosts").ifEmpty { listOf("127.0.0.1") }
        val ports = parseCsv("casmon.liveJmxPorts").mapNotNull { it.toIntOrNull() }.ifEmpty { listOf(7199) }
        val strict = System.getProperty("casmon.liveJmxStrict", "false").toBoolean()
        val attempted = mutableListOf<String>()

        for (host in hosts) {
            for (port in ports) {
                val node = NodeConfig(id = "live-$host-$port", host = host, cqlPort = 9042, jmxPort = port)
                attempted += "$host:$port"
                val reachable = runCatching {
                    val url = JMXServiceURL("service:jmx:rmi:///jndi/rmi://$host:$port/jmxrmi")
                    JMXConnectorFactory.connect(url, jmxEnv()).close()
                    true
                }.getOrDefault(false)
                if (reachable) return node
            }
        }

        assumeTrue(
            !strict,
            "No reachable JMX endpoint for live smoke test. Tried: ${attempted.joinToString()}"
        )
        error("Unreachable — assumeTrue should have skipped")
    }

    private fun jmxEnv(): Map<String, Any> = buildMap {
        val u = System.getProperty("casmon.jmx.username")?.takeIf { it.isNotBlank() }
        val p = System.getProperty("casmon.jmx.password")?.takeIf { it.isNotBlank() }
        if (u != null && p != null) put("jmx.remote.credentials", arrayOf(u, p))
    }

    private fun parseCsv(prop: String): List<String> =
        System.getProperty(prop, "").split(",").map { it.trim() }.filter { it.isNotEmpty() }
}
