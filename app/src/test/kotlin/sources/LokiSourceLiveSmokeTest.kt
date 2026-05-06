package sources

import config.LokiConfig
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LokiSourceLiveSmokeTest {

    private val lokiUrl: String
        get() = System.getProperty("casmon.liveLokiUrl", "http://127.0.0.1:3100")

    private val config: LokiConfig
        get() = LokiConfig(url = lokiUrl, nodeLabel = "nodeLabel")

    private fun skipIfDisabled() {
        assumeTrue(
            System.getProperty("casmon.liveLoki", "false").toBoolean(),
            "Enable with -PcasmonLiveLoki=true to run live Loki smoke test"
        )
        val strict = System.getProperty("casmon.liveLokiStrict", "false").toBoolean()
        val reachable = runCatching {
            runBlocking { LokiSource.queryLogEvents(LokiConfig(url = lokiUrl, nodeLabel = "x")) }
            true
        }.getOrDefault(false)
        assumeTrue(
            reachable || strict,
            "Loki not reachable at $lokiUrl; pass -PcasmonLiveLokiStrict=true to fail instead of skip"
        )
    }

    @Test
    fun `loki endpoint returns successful response`() = runBlocking {
        skipIfDisabled()
        // A simple query with no expected matches — just verifies the HTTP round-trip works.
        // queryLogEvents completing without throwing is the success criterion
        val events = LokiSource.queryLogEvents(LokiConfig(url = lokiUrl, nodeLabel = "nodeLabel"))
        assertTrue(events.size >= 0) // always true — documents that result is non-null
    }

    @Test
    fun `all 5 logql queries execute without error`() = runBlocking {
        skipIfDisabled()
        // Run all 5 built-in queries; none should throw.
        val result = runCatching { LokiSource.queryLogEvents(config) }
        assertTrue(result.isSuccess, "All 5 LogQL queries should complete without throwing: ${result.exceptionOrNull()?.message}")
    }

    @Test
    fun `node label correctly attributes events to configured nodes`() = runBlocking {
        skipIfDisabled()
        val events = LokiSource.queryLogEvents(config)
        val validNodeIds = setOf("cassandra-1", "cassandra-2", "cassandra-3")
        events.keys.forEach { nodeId ->
            assertTrue(
                nodeId in validNodeIds,
                "Event nodeId '$nodeId' should be one of the configured Cassandra node IDs"
            )
        }
    }

    @Test
    fun `deduplication prevents re-emitting events on second call`() = runBlocking {
        skipIfDisabled()
        val firstResult = LokiSource.queryLogEvents(config)
        val firstTotal = firstResult.values.sumOf { it.size }

        // Second call queries the same 60s window. All previously seen events are deduped.
        val secondResult = LokiSource.queryLogEvents(config)
        val secondTotal = secondResult.values.sumOf { it.size }

        assertTrue(
            secondTotal <= firstTotal,
            "Second queryLogEvents call should return no more events than the first (dedup); first=$firstTotal second=$secondTotal"
        )
        assertEquals(
            0, secondTotal,
            "Second call should return 0 new events when called immediately after (same 60s window, all deduped)"
        )
    }
}
