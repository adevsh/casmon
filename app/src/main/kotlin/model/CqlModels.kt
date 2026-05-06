package model

// Purpose: Defines typed CQL result models mapped from Cassandra system tables.

data class CompactionTask(
    val table: String,       // "keyspace.table"
    val strategy: String,    // task kind: COMPACTION, FLUSH, etc.
    val progressPct: Int,
    val bytesTotal: Long,
    val bytesDone: Long,
    val sstablesIn: Int,
    val sstablesOut: Int,
)

data class ThreadPool(
    val name: String,
    val active: Int,
    val pending: Int,
    val completed: Long,
)

data class HistoryEntry(
    val table: String,              // "keyspace.table"
    val type: String,
    val filesIn: Int,
    val filesOut: Int,
    val sizeBytes: Long,
    val compactedAtEpochMs: Long = 0L,
)

// Intermediates used only inside CqlSource — not exposed in NodeMetrics
internal data class CacheHitRate(
    val name: String,
    val hitRate: Double,
)

internal data class TableActivity(
    val keyspace: String,
    val table: String,
    val readRate15m: Double,
    val writeRate15m: Double,
)
