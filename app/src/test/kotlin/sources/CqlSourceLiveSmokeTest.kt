package sources

import config.NodeConfig
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertTrue

class CqlSourceLiveSmokeTest {
    @Test
    fun `all cql source queries return non-empty against live node`() = runBlocking {
        assumeTrue(
            System.getProperty("casmon.liveCql", "false").toBoolean(),
            "Enable with -Dcasmon.liveCql=true to run live Cassandra smoke test"
        )
        val hostCandidates = parseCsvProperty("casmon.liveCqlHosts")
            .ifEmpty { listOf("127.0.0.1", "localhost", "host.docker.internal", "cassandra-1") }
        val portCandidates = parseCsvProperty("casmon.liveCqlPorts")
            .mapNotNull { it.toIntOrNull() }
            .ifEmpty { listOf(9042) }

        val attempted = mutableListOf<String>()
        val strict = System.getProperty("casmon.liveCqlStrict", "false").toBoolean()
        val node = findReachableNode(hostCandidates, portCandidates, attempted)
        if (node == null) {
            assumeTrue(
                !strict,
                "No reachable Cassandra endpoint for live CQL smoke test. Tried: ${attempted.joinToString()}"
            )
            return@runBlocking
        }

        // Active compactions are normally empty on an idle cluster — just verify the call succeeds.
        CqlSource.querySSTableTasks(node)

        assertTrue(CqlSource.queryThreadPools(node).isNotEmpty(), "thread_pools should always be non-empty on a running node")

        // Compaction history may be empty on a freshly bootstrapped cluster.
        CqlSource.queryCompactionHistory(node)

        // SSTable activity may be empty if no reads/writes have occurred since bootstrap.
        CqlSource.querySSTableActivity(node)

        assertTrue(CqlSource.queryCaches(node).isNotEmpty(), "caches should always be non-empty on a running node")

        CqlSource.closeAllSessions()
    }

    private suspend fun findReachableNode(
        hosts: List<String>,
        ports: List<Int>,
        attempted: MutableList<String>
    ): NodeConfig? {
        for (host in hosts) {
            for (port in ports) {
                val node = NodeConfig(
                    id = "live-$host-$port",
                    host = host,
                    cqlPort = port,
                    jmxPort = 7199
                )
                attempted += "$host:$port"
                val connected = runCatching {
                    CqlSource.queryThreadPools(node).isNotEmpty()
                }.getOrDefault(false)
                if (connected) return node
                CqlSource.closeAllSessions()
            }
        }
        return null
    }

    private fun parseCsvProperty(name: String): List<String> {
        return System.getProperty(name, "")
            .split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }
}
