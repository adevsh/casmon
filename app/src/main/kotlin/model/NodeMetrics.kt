package model

// Purpose: Defines the full node metric snapshot, update envelope, health states, and all supporting types.

data class NodeMetrics(
    // CQL
    val activeCompactions: List<CompactionTask>  = emptyList(),
    val threadPools:       List<ThreadPool>      = emptyList(),
    val compactionHistory: List<HistoryEntry>    = emptyList(),

    // JMX — per table (key = "keyspace.table")
    // Note: spec uses a single tableLatency map, but read and write latency are distinct MBeans,
    // so we keep them separate to avoid composite-key encoding.
    val tableLatencyRead:   Map<String, LatencyHistogram> = emptyMap(),
    val tableLatencyWrite:  Map<String, LatencyHistogram> = emptyMap(),
    val tableTombstones:    Map<String, TombstoneStats>   = emptyMap(),
    val tableMemtableBytes: Map<String, Long>             = emptyMap(),
    val tableSSTableCount:  Map<String, Int>              = emptyMap(),
    val tableDiskBytes:     Map<String, Long>             = emptyMap(),
    val bloomFilterFpr:     Map<String, Double>           = emptyMap(),
    val readAmplification:  Map<String, Double>           = emptyMap(),
    val compressionRatio:   Map<String, Double>           = emptyMap(),
    val avgPartitionBytes:  Map<String, Long>             = emptyMap(),

    // JMX — cluster/node state
    val tokenOwnership: Map<String, Double> = emptyMap(),
    val gossipState:    List<NodeGossip>    = emptyList(),

    // JMX — JVM
    val gcStats:               GcStats = GcStats(),
    val commitLogBytes:        Long    = 0L,
    val commitLogPendingTasks: Int     = 0,
    val heapUsedBytes:         Long    = 0L,
    val heapMaxBytes:          Long    = 0L,

    // Loki
    val logEvents: List<LogEvent> = emptyList(),
)

data class MetricsUpdate(
    val nodeId:    String,
    val source:    MetricSource,
    val timestamp: Long,
    val data:      NodeMetrics,
)

enum class NodeHealth { CONNECTED, DEGRADED, OFFLINE }

data class LatencyHistogram(val p50: Double = 0.0, val p99: Double = 0.0, val p999: Double = 0.0)
data class TombstoneStats(val p99: Long = 0L, val max: Long = 0L)
data class GcStats(val pauseMs: Long = 0L, val count: Long = 0L)
data class NodeGossip(val address: String, val status: String, val schemaVersion: String)
data class LogEvent(val level: String, val nodeId: String, val message: String, val timestamp: Long)
