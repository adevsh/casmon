package sources

import config.NodeConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import model.GcStats
import model.LatencyHistogram
import model.NodeGossip
import model.NodeMetrics
import model.TombstoneStats
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import javax.management.MBeanServerConnection
import javax.management.ObjectName
import javax.management.openmbean.CompositeData
import javax.management.remote.JMXConnector
import javax.management.remote.JMXConnectorFactory
import javax.management.remote.JMXServiceURL

// Purpose: Provides JMX-backed per-node metric queries with connector lifecycle and reconnection.

object JmxSource {
    // ConcurrentHashMap does not allow null values; absent key is treated as "disconnected"
    private val connectors = ConcurrentHashMap<String, JMXConnector>()
    private val mutexes = ConcurrentHashMap<String, Mutex>()
    private val metricsCache = ConcurrentHashMap<String, NodeMetrics>()

    // Optional JMX credentials. Set via -Dcasmon.jmx.username / -Dcasmon.jmx.password
    // (or their Gradle -P equivalents when running tests).
    // Leave blank for clusters running without JMX authentication.
    private val jmxCredentials: Array<String>?
        get() {
            val u = System.getProperty("casmon.jmx.username")?.takeIf { it.isNotBlank() }
            val p = System.getProperty("casmon.jmx.password")?.takeIf { it.isNotBlank() }
            return if (u != null && p != null) arrayOf(u, p) else null
        }

    suspend fun queryNodeMetrics(node: NodeConfig): NodeMetrics = withContext(Dispatchers.IO) {
        val previous = metricsCache[node.id]
        try {
            val mbc = connectionFor(node)
            val tbl = queryPerTable(mbc)
            val cluster = queryClusterState(mbc)
            val jvm = queryJvm(mbc)

            val metrics = NodeMetrics(
                tableLatencyRead = tbl.readLat.mapValues { microsToMs(it.value) },
                tableLatencyWrite = tbl.writeLat.mapValues { microsToMs(it.value) },
                tableTombstones = tbl.tombstones,
                readAmplification = tbl.readAmp,
                tableMemtableBytes = tbl.memtable,
                tableSSTableCount = tbl.sstable,
                bloomFilterFpr = tbl.bloomFpr,
                tableDiskBytes = tbl.disk,
                compressionRatio = tbl.compression,
                avgPartitionBytes = tbl.partSize,
                tokenOwnership = cluster.ownership,
                gossipState = cluster.gossip,
                gcStats = jvm.gc,
                commitLogBytes = jvm.commitBytes,
                commitLogPendingTasks = jvm.commitPending,
                heapUsedBytes = jvm.heapUsed,
                heapMaxBytes = jvm.heapMax,
            )
            metricsCache[node.id] = metrics
            metrics
        } catch (ce: CancellationException) {
            throw ce
        } catch (io: IOException) {
            dropConnection(node.id)
            if (previous != null) {
                System.err.println("JMX I/O failure on ${node.id}; returning cached metrics")
                previous
            } else throw io
        }
    }

    suspend fun closeAllConnectors() = withContext(Dispatchers.IO) {
        connectors.keys.toList().forEach { dropConnection(it) }
        connectors.clear()
        mutexes.clear()
        metricsCache.clear()
    }

    private suspend fun connectionFor(node: NodeConfig): MBeanServerConnection {
        val mutex = mutexes.getOrPut(node.id) { Mutex() }
        return mutex.withLock {
            val existing = connectors[node.id]   // absent = null = disconnected
            if (existing != null) return@withLock existing.mBeanServerConnection
            val url = JMXServiceURL(
                "service:jmx:rmi:///jndi/rmi://${node.host}:${node.jmxPort}/jmxrmi"
            )
            val env = buildMap<String, Any> {
                jmxCredentials?.let { put("jmx.remote.credentials", it) }
            }
            val fresh = JMXConnectorFactory.connect(url, env)
            connectors[node.id] = fresh
            fresh.mBeanServerConnection
        }
    }

    private suspend fun dropConnection(nodeId: String) {
        val mutex = mutexes.getOrPut(nodeId) { Mutex() }
        mutex.withLock {
            runCatching { connectors[nodeId]?.close() }
            connectors.remove(nodeId)
        }
    }

    // null-safe getAttribute wrapper
    private fun readAttr(mbc: MBeanServerConnection, name: ObjectName, attr: String): Any? =
        runCatching { mbc.getAttribute(name, attr) }.getOrNull()

    // null-safe invoke wrapper
    private fun invoke(
        mbc: MBeanServerConnection,
        name: ObjectName,
        op: String,
        params: Array<Any?> = emptyArray(),
        sig: Array<String> = emptyArray(),
    ): Any? = runCatching { mbc.invoke(name, op, params, sig) }.getOrNull()

    // Extracts p50/p99/p999 percentiles from a Cassandra Timer or Histogram MBean.
    // Cassandra 5 exposes direct Double attributes (e.g. "50thPercentile") on the MBean itself.
    // Values are in microseconds for latency MBeans; caller converts to ms.
    private fun readPercentiles(mbc: MBeanServerConnection, name: ObjectName): LatencyHistogram {
        val p50 = (readAttr(mbc, name, "50thPercentile") as? Double) ?: 0.0
        val p99 = (readAttr(mbc, name, "99thPercentile") as? Double) ?: 0.0
        val p999 = (readAttr(mbc, name, "999thPercentile") as? Double) ?: 0.0
        return LatencyHistogram(p50, p99, p999)
    }

    private fun queryPerTable(mbc: MBeanServerConnection): TableJmx {
        val tableObjects = mbc.queryNames(
            ObjectName("org.apache.cassandra.metrics:type=Table,*"), null
        )

        val tables = tableObjects.mapNotNull { on ->
            val ks = on.getKeyProperty("keyspace") ?: return@mapNotNull null
            val scope = on.getKeyProperty("scope") ?: return@mapNotNull null
            "$ks.$scope"
        }.toSet()

        val readLat = mutableMapOf<String, LatencyHistogram>()
        val writeLat = mutableMapOf<String, LatencyHistogram>()
        val tombstones = mutableMapOf<String, TombstoneStats>()
        val readAmp = mutableMapOf<String, Double>()
        val memtable = mutableMapOf<String, Long>()
        val sstable = mutableMapOf<String, Int>()
        val bloomFpr = mutableMapOf<String, Double>()
        val disk = mutableMapOf<String, Long>()
        val compression = mutableMapOf<String, Double>()
        val partSize = mutableMapOf<String, Long>()

        for (full in tables) {
            val (ks, t) = full.split(".", limit = 2)
            fun on(metricName: String) = ObjectName(
                "org.apache.cassandra.metrics:type=Table,keyspace=$ks,scope=$t,name=$metricName"
            )

            readLat[full] = readPercentiles(mbc, on("ReadLatency"))
            writeLat[full] = readPercentiles(mbc, on("WriteLatency"))
            readAmp[full] = (readAttr(mbc, on("SSTablesPerReadHistogram"), "99thPercentile") as? Double) ?: 0.0
            tombstones[full] = TombstoneStats(
                p99 = ((readAttr(mbc, on("TombstoneScannedHistogram"), "99thPercentile") as? Double) ?: 0.0).toLong(),
                max = ((readAttr(mbc, on("TombstoneScannedHistogram"), "Max") as? Double) ?: 0.0).toLong(),
            )
            memtable[full] = (readAttr(mbc, on("MemtableLiveDataSize"), "Value") as? Long) ?: 0L
            sstable[full] = ((readAttr(mbc, on("LiveSSTableCount"), "Value") as? Number)?.toInt()) ?: 0
            bloomFpr[full] = (readAttr(mbc, on("BloomFilterFalseRatio"), "Value") as? Double) ?: 0.0
            // LiveDiskSpaceUsed is a Counter MBean — attribute is "Count"
            disk[full] = (readAttr(mbc, on("LiveDiskSpaceUsed"), "Count") as? Long)
                ?: (readAttr(mbc, on("LiveDiskSpaceUsed"), "Value") as? Long) ?: 0L
            compression[full] = (readAttr(mbc, on("CompressionRatio"), "Value") as? Double) ?: 0.0
            partSize[full] = ((readAttr(mbc, on("MeanPartitionSize"), "Value") as? Number)?.toLong()) ?: 0L
        }

        return TableJmx(readLat, writeLat, tombstones, readAmp, memtable, sstable, bloomFpr, disk, compression, partSize)
    }

    private fun queryClusterState(mbc: MBeanServerConnection): ClusterJmx {
        val ss = ObjectName("org.apache.cassandra.db:type=StorageService")

        // Cassandra 5: ownership is an attribute (Map), not an invoke-able operation.
        // Keys look like "/192.168.107.2:7000"; values are fractions (0.0–1.0).
        @Suppress("UNCHECKED_CAST")
        val rawOwnership = (readAttr(mbc, ss, "OwnershipWithPort") as? Map<*, *>) ?: emptyMap<Any, Any>()
        val ownership: Map<String, Double> = rawOwnership.entries
            .mapNotNull { (k, v) ->
                val addr = k?.toString()?.removePrefix("/")?.substringBefore(":") ?: return@mapNotNull null
                val fraction = (v as? Number)?.toDouble() ?: return@mapNotNull null
                addr to fraction * 100.0
            }
            .toMap()

        // Gossip state: in Cassandra 5, getAllEndpointStates() was removed.
        // Reconstruct per-node status from the categorized node lists.
        fun nodeList(attr: String): List<String> {
            @Suppress("UNCHECKED_CAST")
            return (readAttr(mbc, ss, attr) as? List<*>)
                ?.mapNotNull { it?.toString()?.substringBefore(":") } ?: emptyList()
        }

        val gossip: List<NodeGossip> =
            nodeList("LiveNodesWithPort").map { NodeGossip(it, "NORMAL", "") } +
            nodeList("UnreachableNodesWithPort").map { NodeGossip(it, "UNREACHABLE", "") } +
            nodeList("LeavingNodesWithPort").map { NodeGossip(it, "LEAVING", "") } +
            nodeList("JoiningNodesWithPort").map { NodeGossip(it, "JOINING", "") }

        return ClusterJmx(ownership, gossip)
    }

    private fun queryJvm(mbc: MBeanServerConnection): JvmJmx {
        val mem = ObjectName("java.lang:type=Memory")
        val heapUsage = readAttr(mbc, mem, "HeapMemoryUsage") as? CompositeData
        val heapUsed = (heapUsage?.get("used") as? Long) ?: 0L
        val heapMax = (heapUsage?.get("max") as? Long) ?: 0L

        val gcCollectors = mbc.queryNames(ObjectName("java.lang:type=GarbageCollector,*"), null)
        var gcTime = 0L
        var gcCount = 0L
        gcCollectors.forEach { gc ->
            gcTime += (readAttr(mbc, gc, "CollectionTime") as? Long) ?: 0L
            gcCount += (readAttr(mbc, gc, "CollectionCount") as? Long) ?: 0L
        }

        val commitLogSize = ObjectName("org.apache.cassandra.metrics:type=CommitLog,name=TotalCommitLogSize")
        val commitLogPending = ObjectName("org.apache.cassandra.metrics:type=CommitLog,name=PendingTasks")
        val commitBytes = (readAttr(mbc, commitLogSize, "Value") as? Long) ?: 0L
        val commitPending = ((readAttr(mbc, commitLogPending, "Value") as? Number)?.toInt()) ?: 0

        return JvmJmx(GcStats(gcTime, gcCount), commitBytes, commitPending, heapUsed, heapMax)
    }

    // Parses the multi-line string returned by Gossiper.getAllEndpointStates().
    // Format: blocks starting with "/<ip>" or "/<ip>:<port>", followed by indented key:version:value lines.
    internal fun parseEndpointStates(raw: String): List<NodeGossip> {
        if (raw.isBlank()) return emptyList()

        val blocks = mutableListOf<List<String>>()
        var current = mutableListOf<String>()
        raw.lineSequence().forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("/")) {
                if (current.isNotEmpty()) blocks += current
                current = mutableListOf(trimmed)
            } else if (current.isNotEmpty()) {
                current += trimmed
            }
        }
        if (current.isNotEmpty()) blocks += current

        return blocks.mapNotNull { block ->
            val header = block.firstOrNull() ?: return@mapNotNull null
            // Address: strip leading "/" and drop port if present (e.g. "/172.18.0.2:7000")
            val address = header.removePrefix("/").substringBefore(":").trim()
            if (address.isBlank()) return@mapNotNull null

            fun fieldValue(key: String): String =
                block.firstOrNull { it.uppercase().contains("$key:") }
                    ?.let { line ->
                        // Lines vary: "STATUS:4:NORMAL,..." or "ApplicationState 0: 4:NORMAL,..."
                        val afterKey = line.substringAfter(":", "")
                        // Skip version segment (numeric before next colon)
                        val afterVersion = if (afterKey.substringBefore(":").trim().all { c -> c.isDigit() })
                            afterKey.substringAfter(":", afterKey)
                        else afterKey
                        afterVersion.substringBefore(",").trim()
                    }.orEmpty()

            NodeGossip(
                address = address,
                status = fieldValue("STATUS").ifBlank { fieldValue("STATUS_WITH_PORT") }.ifBlank { "UNKNOWN" },
                schemaVersion = fieldValue("SCHEMA"),
            )
        }
    }

    private fun microsToMs(h: LatencyHistogram) = LatencyHistogram(
        p50 = h.p50 / 1000.0,
        p99 = h.p99 / 1000.0,
        p999 = h.p999 / 1000.0,
    )
}

suspend fun queryJmxMetrics(node: NodeConfig): NodeMetrics = JmxSource.queryNodeMetrics(node)

// Private intermediate data classes used only within JmxSource
private data class TableJmx(
    val readLat: Map<String, LatencyHistogram>,
    val writeLat: Map<String, LatencyHistogram>,
    val tombstones: Map<String, TombstoneStats>,
    val readAmp: Map<String, Double>,
    val memtable: Map<String, Long>,
    val sstable: Map<String, Int>,
    val bloomFpr: Map<String, Double>,
    val disk: Map<String, Long>,
    val compression: Map<String, Double>,
    val partSize: Map<String, Long>,
)

private data class ClusterJmx(
    val ownership: Map<String, Double>,
    val gossip: List<NodeGossip>,
)

private data class JvmJmx(
    val gc: GcStats,
    val commitBytes: Long,
    val commitPending: Int,
    val heapUsed: Long,
    val heapMax: Long,
)
