package sources

import com.datastax.oss.driver.api.core.AllNodesFailedException
import com.datastax.oss.driver.api.core.CqlSession
import com.datastax.oss.driver.api.core.DriverTimeoutException
import com.datastax.oss.driver.api.core.NoNodeAvailableException
import com.datastax.oss.driver.api.core.cql.AsyncResultSet
import com.datastax.oss.driver.api.core.cql.Row
import com.datastax.oss.driver.api.core.cql.SimpleStatement
import com.datastax.oss.driver.api.core.uuid.Uuids
import config.NodeConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.future.asDeferred
import kotlinx.coroutines.withContext
import model.CacheHitRate
import model.CompactionTask
import model.HistoryEntry
import model.NodeMetrics
import model.TableActivity
import model.ThreadPool
import java.net.InetSocketAddress
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

// Purpose: Provides DataStax-backed CQL queries, session caching, and node metric derivation.

object CqlSource {
    private val sessions = ConcurrentHashMap<String, CqlSession>()
    private val metricsCache = ConcurrentHashMap<String, NodeMetrics>()

    suspend fun queryNodeMetrics(node: NodeConfig): NodeMetrics {
        val previous = metricsCache[node.id]
        return try {
            val metrics = NodeMetrics(
                activeCompactions = querySSTableTasks(node),
                threadPools = queryThreadPools(node),
                compactionHistory = queryCompactionHistory(node),
            )
            metricsCache[node.id] = metrics
            metrics
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            when {
                t is DriverTimeoutException && previous != null -> {
                    System.err.println("CQL timeout on node ${node.id}; returning cached metrics")
                    previous
                }
                t is NoNodeAvailableException || t is AllNodesFailedException -> throw t
                else -> throw t
            }
        }
    }

    suspend fun querySSTableTasks(node: NodeConfig): List<CompactionTask> {
        val rows = executeQuery(node, "SELECT * FROM system_views.sstable_tasks")
        return rows.map { row ->
            val ks = row.str("keyspace_name", "unknown")
            val tbl = row.str("table_name", "unknown")
            val progress = row.dbl("progress", 0.0)
            CompactionTask(
                table = "$ks.$tbl",
                strategy = row.str("task_type", row.str("kind", "COMPACTION")),
                progressPct = (progress * 100).toInt().coerceIn(0, 100),
                bytesTotal = row.long("total", 0L),
                bytesDone = row.long("completed", 0L),
                sstablesIn = 0,
                sstablesOut = 0,
            )
        }
    }

    suspend fun queryThreadPools(node: NodeConfig): List<ThreadPool> {
        val rows = executeQuery(node, "SELECT * FROM system_views.thread_pools")
        return rows.map { row ->
            ThreadPool(
                name = row.str("name", "unknown"),
                active = row.int("active_tasks", 0),
                pending = row.int("pending_tasks", 0),
                completed = row.long("completed_tasks", 0L),
            )
        }
    }

    suspend fun queryCompactionHistory(node: NodeConfig): List<HistoryEntry> {
        val rows = executeQuery(node, "SELECT * FROM system.compaction_history")
        return rows.map { row ->
            val ks = row.str("keyspace_name", "unknown")
            val tbl = row.str("columnfamily_name", row.str("table_name", "unknown"))
            HistoryEntry(
                table = "$ks.$tbl",
                type = "COMPACTION",
                filesIn = 0,
                filesOut = 0,
                sizeBytes = row.long("bytes_out", 0L),
                compactedAtEpochMs = row.uuid("compacted_at")?.let { Uuids.unixTimestamp(it) } ?: 0L,
            )
        }
    }

    internal suspend fun querySSTableActivity(node: NodeConfig): Map<String, TableActivity> {
        val rows = executeQuery(node, "SELECT * FROM system.sstable_activity")
        return rows.associate { row ->
            val ks = row.str("keyspace_name", "unknown")
            val tbl = row.str("table_name", row.str("columnfamily_name", "unknown"))
            val key = "$ks.$tbl"
            key to TableActivity(
                keyspace = ks,
                table = tbl,
                readRate15m = row.dbl("rate_15m", 0.0),
                writeRate15m = row.dbl("write_rate_15m", 0.0),
            )
        }
    }

    internal suspend fun queryCaches(node: NodeConfig): List<CacheHitRate> {
        val rows = executeQuery(node, "SELECT * FROM system_views.caches")
        return rows.map { row ->
            CacheHitRate(
                name = row.str("name", "unknown"),
                hitRate = row.dbl("hit_rate", row.dbl("hitratio", 0.0)),
            )
        }
    }

    fun closeAllSessions() {
        sessions.values.forEach { runCatching { it.close() } }
        sessions.clear()
    }

    private suspend fun sessionFor(node: NodeConfig): CqlSession = withContext(Dispatchers.IO) {
        sessions.computeIfAbsent(node.id) { createSessionWithDatacenterFallback(node) }
    }

    private fun createSessionWithDatacenterFallback(node: NodeConfig): CqlSession {
        val datacenters = listOf("datacenter1", "dc1")
        val username = System.getProperty("casmon.cql.username")?.takeIf { it.isNotBlank() }
        val password = System.getProperty("casmon.cql.password")?.takeIf { it.isNotBlank() }
        var lastError: Throwable? = null
        for (dc in datacenters) {
            try {
                val builder = CqlSession.builder()
                    .addContactPoint(InetSocketAddress(node.host, node.cqlPort))
                    .withLocalDatacenter(dc)
                if (username != null && password != null) {
                    builder.withAuthCredentials(username, password)
                }
                return builder.build()
            } catch (err: Throwable) {
                lastError = err
            }
        }
        throw lastError ?: IllegalStateException("Unable to build CqlSession for node ${node.id}")
    }

    private suspend fun executeQuery(node: NodeConfig, cql: String): List<Row> {
        val session = sessionFor(node)
        val statement = SimpleStatement.newInstance(cql)
        val rows = mutableListOf<Row>()

        var page: AsyncResultSet = session.executeAsync(statement)
            .toCompletableFuture()
            .asDeferred()
            .await()
        rows += page.currentPage()
        while (page.hasMorePages()) {
            page = page.fetchNextPage().toCompletableFuture().asDeferred().await()
            rows += page.currentPage()
        }
        return rows
    }
}

suspend fun queryCqlMetrics(node: NodeConfig): NodeMetrics = CqlSource.queryNodeMetrics(node)

private fun Row.has(name: String): Boolean =
    columnDefinitions.any { it.name.asInternal() == name }

private fun Row.str(name: String, default: String): String =
    if (has(name)) runCatching { getString(name) ?: default }.getOrDefault(default) else default

private fun Row.int(name: String, default: Int): Int =
    if (has(name)) runCatching { getInt(name) }.getOrDefault(default) else default

private fun Row.long(name: String, default: Long): Long =
    if (has(name)) runCatching { getLong(name) }.getOrDefault(default) else default

private fun Row.dbl(name: String, default: Double): Double =
    if (has(name)) runCatching { getDouble(name) }.getOrDefault(default) else default

private fun Row.uuid(name: String): UUID? =
    if (has(name)) runCatching { getUuid(name) }.getOrNull() else null
