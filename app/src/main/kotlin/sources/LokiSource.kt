package sources

import config.LokiConfig
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.request.get
import io.ktor.client.request.parameter
import io.ktor.serialization.kotlinx.json.json
import kotlinx.coroutines.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import model.LogEvent

// Purpose: Provides Loki HTTP query source with sliding-window dedup and per-node log attribution.

object LokiSource {
    private val client = HttpClient(CIO) {
        install(ContentNegotiation) { json(Json { ignoreUnknownKeys = true }) }
        expectSuccess = false
    }

    // Signature → event epochMs. Bounded by pruneSeen() which drops entries older than 120s.
    // Single-threaded access guaranteed — only one LokiPoller coroutine calls this object.
    private val seen = HashMap<String, Long>()

    suspend fun queryLogEvents(config: LokiConfig): Map<String, List<LogEvent>> {
        val nowMs = System.currentTimeMillis()
        val endNs = nowMs * 1_000_000L
        val startNs = (nowMs - QUERY_WINDOW_MS) * 1_000_000L

        pruneSeen(nowMs)

        val result = mutableMapOf<String, MutableList<LogEvent>>()
        for ((logql, level) in buildQueries(config.nodeLabel)) {
            // Per-query failures (HTTP 4xx) return empty; connection-level failures propagate up.
            val events = queryRange(config, logql, level, startNs, endNs)
            events.forEach { ev -> result.getOrPut(ev.nodeId) { mutableListOf() }.add(ev) }
        }
        return result
    }

    private suspend fun queryRange(
        config: LokiConfig,
        logql: String,
        level: String,
        startNs: Long,
        endNs: Long,
    ): List<LogEvent> {
        val response = client.get("${config.url}/loki/api/v1/query_range") {
            parameter("query", logql)
            parameter("start", startNs.toString())
            parameter("end", endNs.toString())
            parameter("limit", "5000")
        }
        if (response.status.value !in 200..299) {
            System.err.println("casmon: Loki query returned ${response.status} for $logql")
            return emptyList()
        }
        val body = response.body<LokiQueryResponse>()
        return body.data.result.flatMap { stream ->
            val nodeId = stream.stream[config.nodeLabel] ?: return@flatMap emptyList()
            parseValues(nodeId, stream.values, level, seen)
        }
    }

    // Extracted for unit testing: parses raw [nsString, logLine] pairs into LogEvents,
    // skipping entries already in seenSet (dedup) and adding new ones.
    internal fun parseValues(
        nodeId: String,
        values: List<List<String>>,
        level: String,
        seenSet: MutableMap<String, Long>,
    ): List<LogEvent> {
        val result = mutableListOf<LogEvent>()
        for (pair in values) {
            if (pair.size < 2) continue
            val tsMs = pair[0].toLongOrNull()?.div(1_000_000L) ?: continue
            val message = pair[1]
            val sig = "${nodeId}_${tsMs}_${message.hashCode()}"
            if (seenSet.containsKey(sig)) continue
            seenSet[sig] = tsMs
            result += LogEvent(level = level, nodeId = nodeId, message = message, timestamp = tsMs)
        }
        return result
    }

    private fun pruneSeen(nowMs: Long) {
        val threshold = nowMs - (QUERY_WINDOW_MS * 2)
        seen.entries.removeIf { (_, ts) -> ts < threshold }
    }

    // Cassandra 5.0 log phrases (changed from 4.x):
    //   "Flushing memtable"  → "Enqueuing flush"   (ColumnFamilyStore)
    //   "MigrationManager"   → "MigrationCoordinator"
    //   level="ERROR"        → ^ERROR line filter   (level label is stream-level, not per-line)
    private const val QUERY_WINDOW_MS = 45 * 60 * 1_000L  // 45-minute rolling window

    private fun buildQueries(nodeLabel: String): List<Pair<String, String>> = listOf(
        """{$nodeLabel=~".+"} |= "tombstone scanning"""" to "WARN",
        """{$nodeLabel=~".+"} |= "Enqueuing flush"""" to "INFO",
        """{$nodeLabel=~".+"} |= "MigrationCoordinator"""" to "INFO",
        """{$nodeLabel=~".+"} |~ "^WARN  """" to "WARN",
        """{$nodeLabel=~".+"} |~ "^ERROR  """" to "ERROR",
    )


    fun close() {
        client.close()
    }
}

@Serializable private data class LokiQueryResponse(val status: String, val data: LokiQueryData)
@Serializable private data class LokiQueryData(val resultType: String, val result: List<LokiStreamResult>)
@Serializable private data class LokiStreamResult(
    val stream: Map<String, String>,
    val values: List<List<String>>,
)
