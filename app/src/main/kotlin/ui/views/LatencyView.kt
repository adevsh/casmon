package ui.views

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import config.AppConfig
import config.NodeConfig
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import poller.CasmonState
import ui.components.SectionTitle
import ui.components.SourceBadge
import ui.components.Sparkline
import ui.theme.CasmonColors

// Purpose: Per-table read/write latency sparklines with p50/p99/p999 and amber border on p99 > 20ms.

@Composable
fun LatencyView(state: CasmonState, config: AppConfig, modifier: Modifier = Modifier) {
    val visibleNodes = if (state.selectedNode != null)
        config.nodes.filter { it.id == state.selectedNode }
    else
        config.nodes

    val snaps = state.snapshots.filterKeys { id ->
        state.selectedNode == null || id == state.selectedNode
    }

    val tables = uniqueLatencyTablesFor(snaps).sorted()

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item { SectionTitle("Latency") }

        if (tables.isEmpty()) {
            item {
                Text(
                    text = "Waiting for JMX data…",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CasmonColors.muted,
                )
            }
        } else {
            items(tables) { tableName ->
                LatencyTableSection(tableName, visibleNodes, snaps, config)
            }
        }
    }
}

// ── Private composables ───────────────────────────────────────────────────────

@Composable
private fun LatencyTableSection(
    tableName: String,
    visibleNodes: List<NodeConfig>,
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    config: AppConfig,
) {
    val lastJmxMs = snaps.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Jmx }?.timestamp }
        .maxOrNull() ?: 0L

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle(tableName, modifier = Modifier.weight(1f))
            Spacer(modifier = Modifier.width(8.dp))
            SourceBadge(
                source        = MetricSource.Jmx,
                lastUpdatedMs = lastJmxMs,
                intervalSecs  = config.polling.jmxInterval,
            )
        }

        // Read latency
        Text("READ", style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visibleNodes.forEach { node ->
                val lat = latestJmx(snaps, node.id)?.tableLatencyRead?.get(tableName)
                NodeLatencyColumn(
                    nodeId      = node.id,
                    p50         = lat?.p50 ?: 0.0,
                    p99         = lat?.p99 ?: 0.0,
                    p999        = lat?.p999 ?: 0.0,
                    p50History  = latencyHistory(snaps, node.id, tableName) { m, t -> m.tableLatencyRead[t]?.p50 },
                    p99History  = latencyHistory(snaps, node.id, tableName) { m, t -> m.tableLatencyRead[t]?.p99 },
                    p999History = latencyHistory(snaps, node.id, tableName) { m, t -> m.tableLatencyRead[t]?.p999 },
                    modifier    = Modifier.weight(1f),
                )
            }
        }

        // Write latency
        Text("WRITE", style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            visibleNodes.forEach { node ->
                val lat = latestJmx(snaps, node.id)?.tableLatencyWrite?.get(tableName)
                NodeLatencyColumn(
                    nodeId      = node.id,
                    p50         = lat?.p50 ?: 0.0,
                    p99         = lat?.p99 ?: 0.0,
                    p999        = lat?.p999 ?: 0.0,
                    p50History  = latencyHistory(snaps, node.id, tableName) { m, t -> m.tableLatencyWrite[t]?.p50 },
                    p99History  = latencyHistory(snaps, node.id, tableName) { m, t -> m.tableLatencyWrite[t]?.p99 },
                    p999History = latencyHistory(snaps, node.id, tableName) { m, t -> m.tableLatencyWrite[t]?.p999 },
                    modifier    = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun NodeLatencyColumn(
    nodeId: String,
    p50: Double, p50History: List<Float>,
    p99: Double, p99History: List<Float>,
    p999: Double, p999History: List<Float>,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .background(CasmonColors.panel, RoundedCornerShape(8.dp))
            .border(1.dp, p99BorderColor(p99), RoundedCornerShape(8.dp))
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(nodeId, style = MaterialTheme.typography.labelSmall, color = CasmonColors.text)
        HorizontalDivider(color = CasmonColors.border)
        SparklineSection("p50",  p50History,  p50,  CasmonColors.muted)
        SparklineSection("p99",  p99History,  p99,  CasmonColors.sub)
        SparklineSection("p999", p999History, p999, CasmonColors.accent)
    }
}

@Composable
private fun SparklineSection(label: String, history: List<Float>, currentMs: Double, color: Color) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted)
        if (history.size >= 2) {
            Sparkline(history, color, Modifier.fillMaxWidth().height(36.dp))
        } else {
            Spacer(Modifier.height(36.dp))
        }
        Text(
            text  = currentMs.toLatencyStr(),
            style = MaterialTheme.typography.bodySmall,
            color = color,
        )
    }
}

// ── Internal helpers (tested in LatencyViewTest) ──────────────────────────────

internal fun latencyHistory(
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    nodeId: String,
    tableName: String,
    extract: (NodeMetrics, String) -> Double?,
): List<Float> =
    snaps[nodeId].orEmpty()
        .filter { it.source == MetricSource.Jmx }
        .mapNotNull { extract(it.data, tableName)?.toFloat() }

internal fun uniqueLatencyTablesFor(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Set<String> =
    snaps.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Jmx }?.data }
        .flatMap { m -> m.tableLatencyRead.keys + m.tableLatencyWrite.keys }
        .toSet()

internal fun p99BorderColor(p99: Double): Color =
    if (p99 > 20.0) CasmonColors.accent else CasmonColors.border

// ── Private helpers ───────────────────────────────────────────────────────────

private fun latestJmx(
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    nodeId: String,
): NodeMetrics? =
    snaps[nodeId]?.lastOrNull { it.source == MetricSource.Jmx }?.data

private fun Double.toLatencyStr(): String =
    if (this < 1.0) "<1ms" else "${"%.1f".format(this)}ms"
