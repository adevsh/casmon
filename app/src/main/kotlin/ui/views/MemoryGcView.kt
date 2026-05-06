package ui.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import config.AppConfig
import config.NodeConfig
import model.LogEvent
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import poller.CasmonState
import ui.components.CasmonProgressBar
import ui.components.SectionTitle
import ui.components.SourceBadge
import ui.theme.CasmonColors

// Purpose: Per-node memory & GC dashboard — heap utilization, CommitLog stats,
// memtable bar chart with Loki flush markers, and GC pause timeline.

@Composable
fun MemoryGcView(state: CasmonState, config: AppConfig, modifier: Modifier = Modifier) {
    val visibleNodes = if (state.selectedNode != null)
        config.nodes.filter { it.id == state.selectedNode }
    else
        config.nodes

    val snaps = state.snapshots.filterKeys { id ->
        state.selectedNode == null || id == state.selectedNode
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item { SectionTitle("Memory & GC") }
        items(visibleNodes) { node ->
            NodeMemoryGcSection(node, snaps, config)
        }
    }
}

// ── Private composables ───────────────────────────────────────────────────────

@Composable
private fun NodeMemoryGcSection(
    node: NodeConfig,
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    config: AppConfig,
) {
    val jmx        = snaps[node.id]?.lastOrNull { it.source == MetricSource.Jmx }?.data
    val loki       = snaps[node.id]?.lastOrNull { it.source == MetricSource.Loki }?.data
    val lastJmxMs  = snaps[node.id]?.lastOrNull { it.source == MetricSource.Jmx }?.timestamp ?: 0L
    val lastLokiMs = snaps[node.id]?.lastOrNull { it.source == MetricSource.Loki }?.timestamp ?: 0L
    val gcDeltas   = gcDeltaHistory(snaps, node.id)
    val flushEvts  = loki?.logEvents?.filter { "Flushing memtable" in it.message }.orEmpty()

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle(node.id, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(8.dp))
            SourceBadge(MetricSource.Jmx, lastJmxMs, config.polling.jmxInterval)
        }

        HeapSection(jmx)
        CommitLogSection(jmx)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Memtable",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.muted,
                modifier = Modifier.weight(1f),
            )
            SourceBadge(MetricSource.Loki, lastLokiMs, intervalSecs = 5)
        }
        MemtableChart(jmx?.tableMemtableBytes.orEmpty(), flushEvts)

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "GC Pauses",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.muted,
                modifier = Modifier.weight(1f),
            )
            SourceBadge(MetricSource.Jmx, lastJmxMs, config.polling.jmxInterval)
        }
        GcTimeline(gcDeltas)
    }
}

@Composable
private fun HeapSection(jmx: NodeMetrics?) {
    val usedBytes = jmx?.heapUsedBytes ?: 0L
    val maxBytes  = jmx?.heapMaxBytes  ?: 0L
    val fraction  = heapFraction(usedBytes, maxBytes)
    val heapColor = if (fraction > 0.75f) Color(0xFFD94040) else CasmonColors.accent

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            Text(
                "Heap",
                style = MaterialTheme.typography.bodyMedium,
                color = CasmonColors.text,
                modifier = Modifier.weight(1f),
            )
            Text(
                "${usedBytes.toSizeStr()} / ${maxBytes.toSizeStr()}",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.sub,
            )
        }
        CasmonProgressBar(fraction, heapColor)
    }
}

@Composable
private fun CommitLogSection(jmx: NodeMetrics?) {
    val pending = jmx?.commitLogPendingTasks ?: 0
    val bytes   = jmx?.commitLogBytes ?: 0L

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column {
            Text("$pending", style = MaterialTheme.typography.titleLarge, color = CasmonColors.text)
            Text("pending tasks", style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted)
        }
        Spacer(modifier = Modifier.weight(1f))
        Column(horizontalAlignment = Alignment.End) {
            Text(bytes.toSizeStr(), style = MaterialTheme.typography.bodyMedium, color = CasmonColors.text)
            Text("commit log", style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted)
        }
    }
}

@Composable
private fun MemtableChart(tableBytes: Map<String, Long>, flushEvents: List<LogEvent>) {
    val topTables = tableBytes.entries.sortedByDescending { it.value }.take(10)
    val maxBytes  = topTables.maxOfOrNull { it.value }?.coerceAtLeast(1L) ?: 1L
    val nowMs     = System.currentTimeMillis()

    if (topTables.isEmpty()) {
        Text("No memtable data", style = MaterialTheme.typography.bodySmall, color = CasmonColors.muted)
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        topTables.forEach { (table, bytes) ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    table.substringAfterLast('.'),
                    style = MaterialTheme.typography.bodySmall,
                    color = CasmonColors.sub,
                    modifier = Modifier.width(80.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Canvas(modifier = Modifier.weight(1f).height(14.dp)) {
                    val w = (bytes.toFloat() / maxBytes * size.width).coerceAtLeast(2f)
                    drawRect(CasmonColors.accent, size = Size(w, size.height))
                    flushEvents.forEach { ev ->
                        val xFrac = flushMarkerXFraction(ev.timestamp, nowMs)
                        if (xFrac in 0f..1f) {
                            val x = xFrac * size.width
                            drawLine(
                                color = CasmonColors.hover,
                                start = Offset(x, 0f),
                                end = Offset(x, size.height),
                                strokeWidth = 2.dp.toPx(),
                            )
                        }
                    }
                }
                Text(
                    bytes.toSizeStr(),
                    style = MaterialTheme.typography.labelSmall,
                    color = CasmonColors.muted,
                    modifier = Modifier.width(48.dp),
                )
            }
        }
    }
}

@Composable
private fun GcTimeline(gcDeltas: List<Long>) {
    if (gcDeltas.isEmpty()) {
        Text("No GC data yet", style = MaterialTheme.typography.bodySmall, color = CasmonColors.muted)
        return
    }

    val maxMs = gcDeltas.maxOrNull()?.coerceAtLeast(1L) ?: 1L

    Canvas(modifier = Modifier.fillMaxWidth().height(64.dp)) {
        val barW = (size.width / gcDeltas.size).coerceAtLeast(2f)
        gcDeltas.forEachIndexed { i, deltaMs ->
            val barH = gcBarHeightFraction(deltaMs, maxMs) * size.height
            if (barH > 0f) {
                val x = i * barW
                val color = if (deltaMs > 200L) CasmonColors.accent else CasmonColors.muted
                drawRect(
                    color = color,
                    topLeft = Offset(x, size.height - barH),
                    size = Size((barW - 1f).coerceAtLeast(1f), barH),
                )
            }
        }
    }
    Text(
        "max ${maxMs}ms  ·  bars >200ms in amber",
        style = MaterialTheme.typography.labelSmall,
        color = CasmonColors.muted,
    )
}

// ── Internal helpers (tested in MemoryGcViewTest) ─────────────────────────────

internal fun gcDeltaHistory(
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    nodeId: String,
): List<Long> {
    val pauses = snaps[nodeId].orEmpty()
        .filter { it.source == MetricSource.Jmx }
        .map { it.data.gcStats.pauseMs }
    return pauses.zipWithNext { a, b -> maxOf(0L, b - a) }
}

internal fun flushMarkerXFraction(
    eventTimestampMs: Long,
    nowMs: Long,
    windowMs: Long = 60_000L,
): Float {
    val age = nowMs - eventTimestampMs
    return if (age < 0L || age > windowMs) -1f
    else 1f - (age.toFloat() / windowMs)
}

internal fun gcBarHeightFraction(deltaMs: Long, maxDeltaMs: Long): Float {
    if (maxDeltaMs <= 0L) return 0f
    return (deltaMs.toFloat() / maxDeltaMs).coerceIn(0f, 1f)
}

internal fun heapFraction(usedBytes: Long, maxBytes: Long): Float =
    if (maxBytes > 0L) (usedBytes.toFloat() / maxBytes).coerceIn(0f, 1f) else 0f

// ── Private helpers ───────────────────────────────────────────────────────────

private fun Long.toSizeStr(): String = when {
    this <= 0        -> "0B"
    this < 1_024     -> "${this}B"
    this < 1 shl 20  -> "${"%.1f".format(this / 1_024.0)}KB"
    this < 1 shl 30  -> "${"%.1f".format(this / 1_048_576.0)}MB"
    else             -> "${"%.1f".format(this / 1_073_741_824.0)}GB"
}
