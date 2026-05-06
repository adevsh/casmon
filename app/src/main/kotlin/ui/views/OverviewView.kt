package ui.views

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import config.AppConfig
import config.NodeConfig
import model.CompactionTask
import model.LatencyHistogram
import model.MetricSource
import model.MetricsUpdate
import model.NodeHealth
import poller.CasmonState
import ui.components.CasmonProgressBar
import ui.components.EmptyState
import ui.components.MetricCard
import ui.components.SectionTitle
import ui.components.SourceBadge
import ui.components.StrategyBadge
import ui.theme.CasmonColors

// Purpose: Overview dashboard with node health grid, cluster summary tiles, and active compactions list.

@Composable
fun OverviewView(state: CasmonState, config: AppConfig, modifier: Modifier = Modifier) {
    val visibleNodes = if (state.selectedNode != null)
        config.nodes.filter { it.id == state.selectedNode }
    else
        config.nodes

    val snaps = state.snapshots

    // Aggregated metrics
    val readP99    = worstReadP99(snaps)
    val writeP99   = worstWriteP99(snaps)
    val pending    = totalPendingCompactions(snaps)
    val sstables   = totalSSTables(snaps)
    val active     = activeCompactionCount(snaps)
    val tombNodes  = tombstoneWarningCount(snaps)
    val topTasks   = topActiveCompactions(snaps)

    val lastCqlMs  = lastSourceMs(snaps, MetricSource.Cql)
    val lastJmxMs  = lastSourceMs(snaps, MetricSource.Jmx)

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ── Node Health Grid ──────────────────────────────────────────────────
        item { SectionTitle("Node Health") }
        item {
            if (visibleNodes.isEmpty()) {
                Text("No nodes configured", color = CasmonColors.muted)
            } else {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(visibleNodes) { node -> NodeHealthCard(state, node) }
                }
            }
        }

        // ── Cluster Summary Tiles ─────────────────────────────────────────────
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionTitle("Cluster Summary", modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                SourceBadge(
                    source = MetricSource.Jmx,
                    lastUpdatedMs = lastJmxMs,
                    intervalSecs = config.polling.jmxInterval,
                )
            }
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricCard(
                        label = "Pending compactions",
                        value = "$pending",
                        warn = pending > 0,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        label = "Worst read p99",
                        value = readP99.toMsStr(),
                        warn = readP99 > 20.0,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricCard(
                        label = "Worst write p99",
                        value = writeP99.toMsStr(),
                        warn = writeP99 > 20.0,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        label = "Total SSTables",
                        value = "$sstables",
                        warn = false,
                        modifier = Modifier.weight(1f),
                    )
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    MetricCard(
                        label = "Active compactions",
                        value = "$active",
                        warn = active > 0,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCard(
                        label = "Tombstone warnings",
                        value = "$tombNodes nodes",
                        warn = tombNodes > 0,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }

        // ── Token Ring ────────────────────────────────────────────────────────
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionTitle("Token Ring", modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                SourceBadge(
                    source = MetricSource.Jmx,
                    lastUpdatedMs = lastJmxMs,
                    intervalSecs = config.polling.jmxInterval,
                )
            }
        }
        item { TokenRingSection(clusterTokenOwnership(snaps)) }

        // ── Active Compactions ────────────────────────────────────────────────
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionTitle("Active Compactions", modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                SourceBadge(
                    source = MetricSource.Cql,
                    lastUpdatedMs = lastCqlMs,
                    intervalSecs = config.polling.cqlInterval,
                )
            }
        }
        if (topTasks.isEmpty()) {
            item { Text("No active compactions", color = CasmonColors.muted) }
        } else {
            items(topTasks) { task -> CompactionRow(task) }
        }
    }
}

// ── Private composables ───────────────────────────────────────────────────────

@Composable
private fun NodeHealthCard(state: CasmonState, node: NodeConfig) {
    val health = state.nodeHealth[node.id]
    val jmx = state.snapshots[node.id]?.lastOrNull { it.source == MetricSource.Jmx }?.data
    val cql = state.snapshots[node.id]?.lastOrNull { it.source == MetricSource.Cql }?.data

    val heapPct = jmx?.let {
        if (it.heapMaxBytes > 0) (it.heapUsedBytes * 100L / it.heapMaxBytes).toInt() else 0
    } ?: 0
    val compactionCount = cql?.activeCompactions?.size ?: 0
    val readP99 = jmx?.tableLatencyRead?.values?.maxOfOrNull { it.p99 } ?: 0.0
    val dotColor = health.toDotColor()

    Column(
        modifier = Modifier
            .width(160.dp)
            .background(CasmonColors.panel, RoundedCornerShape(12.dp))
            .border(1.dp, CasmonColors.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(dotColor, CircleShape)
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = node.id,
                style = MaterialTheme.typography.bodyMedium,
                color = CasmonColors.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (health == NodeHealth.OFFLINE) {
                Text(
                    text  = "OFFLINE",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFD94040),
                    modifier = Modifier
                        .background(Color(0xFFFFE0E0), RoundedCornerShape(4.dp))
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }
        CasmonProgressBar(
            value = heapPct / 100f,
            color = if (heapPct >= 75) Color(0xFFD94040) else CasmonColors.accent,
            thin = true,
        )
        Text(
            text = "heap ${heapPct}%",
            style = MaterialTheme.typography.labelSmall,
            color = if (heapPct >= 75) CasmonColors.hover else CasmonColors.sub,
        )
        Text(
            text = "compactions: $compactionCount",
            style = MaterialTheme.typography.labelSmall,
            color = if (compactionCount > 0) CasmonColors.accent else CasmonColors.muted,
        )
        Text(
            text = "read p99: ${readP99.toMsStr()}",
            style = MaterialTheme.typography.labelSmall,
            color = if (readP99 > 20.0) CasmonColors.hover else CasmonColors.muted,
        )
    }
}

@Composable
private fun CompactionRow(task: CompactionTask) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CasmonColors.panel, RoundedCornerShape(8.dp))
            .border(1.dp, CasmonColors.border, RoundedCornerShape(8.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = task.table,
                style = MaterialTheme.typography.bodyMedium,
                color = CasmonColors.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(modifier = Modifier.width(8.dp))
            StrategyBadge(task.strategy)
        }
        CasmonProgressBar(value = task.progressPct / 100f, color = CasmonColors.accent, thin = true)
        Text(
            text = "${task.bytesDone.toSizeStr()} / ${task.bytesTotal.toSizeStr()}",
            style = MaterialTheme.typography.labelSmall,
            color = CasmonColors.sub,
        )
    }
}

@Composable
private fun TokenRingSection(ownership: Map<String, Double>) {
    val arcs = computeTokenArcs(ownership)
    if (arcs.isEmpty()) {
        EmptyState("Waiting for JMX data…", modifier = Modifier.padding(vertical = 4.dp))
        return
    }

    // Arc colors cycle through a small palette derived from accent + sub
    val palette = listOf(
        CasmonColors.accent,
        CasmonColors.sub,
        CasmonColors.muted,
        CasmonColors.hover,
        Color(0xFF6B9E6F),
        Color(0xFF6B8CAE),
    )

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Canvas(modifier = Modifier.size(120.dp)) {
            val strokeW = 18.dp.toPx()
            val inset = strokeW / 2f
            val arcSize = Size(size.width - strokeW, size.height - strokeW)
            val arcOffset = Offset(inset, inset)
            arcs.forEachIndexed { idx, arc ->
                drawArc(
                    color = palette[idx % palette.size],
                    startAngle = arc.startAngle,
                    sweepAngle = arc.sweepAngle - 1f,  // 1° gap between segments
                    useCenter = false,
                    topLeft = arcOffset,
                    size = arcSize,
                    style = Stroke(width = strokeW),
                )
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            arcs.forEachIndexed { idx, arc ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(modifier = Modifier.size(8.dp).background(palette[idx % palette.size], CircleShape))
                    Text(
                        text  = "${arc.nodeId}  ${(arc.fraction * 100).toInt()}%",
                        style = MaterialTheme.typography.bodySmall,
                        color = CasmonColors.text,
                    )
                }
            }
        }
    }
}

// ── Internal aggregation helpers (tested in OverviewViewTest) ─────────────────

internal fun lastSourceMs(snaps: Map<String, ArrayDeque<MetricsUpdate>>, src: MetricSource): Long =
    snaps.values.mapNotNull { it.lastOrNull { u -> u.source == src }?.timestamp }.maxOrNull() ?: 0L

internal fun worstReadP99(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Double =
    snaps.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Jmx }?.data?.tableLatencyRead?.values?.maxOfOrNull { h -> h.p99 } }
        .maxOrNull() ?: 0.0

internal fun worstWriteP99(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Double =
    snaps.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Jmx }?.data?.tableLatencyWrite?.values?.maxOfOrNull { h -> h.p99 } }
        .maxOrNull() ?: 0.0

internal fun totalPendingCompactions(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Int =
    snaps.values.sumOf { deque ->
        deque.lastOrNull { u -> u.source == MetricSource.Cql }?.data
            ?.threadPools?.firstOrNull { p -> "Compaction" in p.name }?.pending ?: 0
    }

internal fun totalSSTables(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Int =
    snaps.values.sumOf { deque ->
        deque.lastOrNull { u -> u.source == MetricSource.Jmx }?.data
            ?.tableSSTableCount?.values?.sum() ?: 0
    }

internal fun activeCompactionCount(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Int =
    snaps.values.sumOf { deque ->
        deque.lastOrNull { u -> u.source == MetricSource.Cql }?.data?.activeCompactions?.size ?: 0
    }

internal fun tombstoneWarningCount(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Int =
    snaps.values.count { deque ->
        deque.lastOrNull { u -> u.source == MetricSource.Jmx }?.data
            ?.tableTombstones?.values?.any { ts -> ts.p99 >= 1_000L || ts.max >= 1_000L } == true
    }

internal fun topActiveCompactions(
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    limit: Int = 5,
): List<CompactionTask> =
    snaps.values
        .flatMap { deque ->
            deque.lastOrNull { u -> u.source == MetricSource.Cql }?.data?.activeCompactions.orEmpty()
        }
        .sortedBy { it.progressPct }
        .take(limit)

internal data class TokenArc(
    val nodeId: String,
    val fraction: Float,
    val startAngle: Float,
    val sweepAngle: Float,
)

internal fun clusterTokenOwnership(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Map<String, Double> =
    snaps.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Jmx }?.data?.tokenOwnership }
        .firstOrNull { it.isNotEmpty() }
        ?: emptyMap()

internal fun computeTokenArcs(ownership: Map<String, Double>): List<TokenArc> {
    val total = ownership.values.sum()
    if (total <= 0.0) return emptyList()
    var current = -90f  // start at 12 o'clock
    return ownership.entries.sortedBy { it.key }.map { (id, value) ->
        val frac = (value / total).toFloat().coerceIn(0f, 1f)
        val sweep = frac * 360f
        TokenArc(id, frac, current, sweep).also { current += sweep }
    }
}

// ── Private helpers ───────────────────────────────────────────────────────────

private fun NodeHealth?.toDotColor(): Color = when (this) {
    NodeHealth.CONNECTED -> Color(0xFF2E7D32)
    NodeHealth.DEGRADED  -> CasmonColors.accent
    NodeHealth.OFFLINE   -> Color(0xFFD94040)
    null                 -> CasmonColors.muted
}

private fun Double.toMsStr(): String =
    if (this < 1.0) "<1ms" else "${"%.1f".format(this)}ms"

private fun Long.toSizeStr(): String = when {
    this <= 0           -> "0B"
    this < 1_024        -> "${this}B"
    this < 1 shl 20     -> "${"%.1f".format(this / 1_024.0)}KB"
    this < 1 shl 30     -> "${"%.1f".format(this / 1_048_576.0)}MB"
    else                -> "${"%.1f".format(this / 1_073_741_824.0)}GB"
}
