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

// Purpose: Per-table health grid with per-node columns showing tombstones, read amp, SSTables, Bloom FPR, and compression.

private val AmberBackground = CasmonColors.light        // soft warm amber — matches light palette entry
private val RedBackground   = Color(0xFFFFE0E0)         // soft red (no red in CasmonColors palette)

@Composable
fun TableHealthView(state: CasmonState, config: AppConfig, modifier: Modifier = Modifier) {
    val visibleNodes = if (state.selectedNode != null)
        config.nodes.filter { it.id == state.selectedNode }
    else
        config.nodes

    val snaps = state.snapshots.filterKeys { id ->
        state.selectedNode == null || id == state.selectedNode
    }

    val tables = uniqueTablesFor(snaps).sorted()

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionTitle("Table Health", modifier = Modifier.weight(1f))
            }
        }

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
                TableRow(tableName, visibleNodes, snaps, config)
            }
        }
    }
}

// ── Private composables ────────────────────────────────────────────────────────

@Composable
private fun TableRow(
    tableName: String,
    visibleNodes: List<NodeConfig>,
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    config: AppConfig,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SectionTitle(tableName)

        if (visibleNodes.isEmpty()) {
            Text("No nodes configured", style = MaterialTheme.typography.bodyMedium,
                color = CasmonColors.muted)
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                visibleNodes.forEach { node ->
                    val data      = snaps[node.id]?.lastOrNull { it.source == MetricSource.Jmx }?.data
                    val lastJmxMs = snaps[node.id]?.lastOrNull { it.source == MetricSource.Jmx }?.timestamp ?: 0L
                    val history   = sstableCountHistory(snaps, node.id, tableName)

                    NodeColumn(
                        tableName    = tableName,
                        nodeId       = node.id,
                        lastJmxMs    = lastJmxMs,
                        data         = data,
                        sstableHistory = history,
                        config       = config,
                        modifier     = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun NodeColumn(
    tableName: String,
    nodeId: String,
    lastJmxMs: Long,
    data: NodeMetrics?,
    sstableHistory: List<Float>,
    config: AppConfig,
    modifier: Modifier = Modifier,
) {
    val tombP99      = data?.tableTombstones?.get(tableName)?.p99 ?: 0L
    val readAmp      = data?.readAmplification?.get(tableName) ?: 0.0
    val sstableCount = data?.tableSSTableCount?.get(tableName) ?: 0
    val bloomFpr     = data?.bloomFilterFpr?.get(tableName) ?: 0.0
    val compression  = data?.compressionRatio?.get(tableName) ?: 0.0

    Column(
        modifier = modifier
            .background(CasmonColors.panel, RoundedCornerShape(8.dp))
            .border(1.dp, CasmonColors.border, RoundedCornerShape(8.dp)),
    ) {
        // Column header: node ID + JMX source badge
        Column(
            modifier = Modifier.fillMaxWidth().padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = nodeId,
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.text,
            )
            SourceBadge(
                source        = MetricSource.Jmx,
                lastUpdatedMs = lastJmxMs,
                intervalSecs  = config.polling.jmxInterval,
            )
        }
        HorizontalDivider(color = CasmonColors.border)

        // 1. Tombstones p99 — amber if >1000, red if >5000
        MetricCell("Tombstones p99", "$tombP99", tombstoneBackground(tombP99))
        HorizontalDivider(color = CasmonColors.border)

        // 2. Read amplification p99 — amber if >10, red if >20
        MetricCell("Read amp p99", "%.1f".format(readAmp), readAmpBackground(readAmp))
        HorizontalDivider(color = CasmonColors.border)

        // 3. SSTable count + sparkline
        Column(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text  = "SSTables: $sstableCount",
                style = MaterialTheme.typography.bodySmall,
                color = CasmonColors.text,
            )
            if (sstableHistory.size >= 2) {
                Sparkline(
                    data     = sstableHistory,
                    color    = CasmonColors.accent,
                    modifier = Modifier.fillMaxWidth().height(32.dp),
                )
            }
        }
        HorizontalDivider(color = CasmonColors.border)

        // 4. Bloom filter false-positive rate (4 decimal places)
        MetricCell("Bloom FPR", "%.4f".format(bloomFpr), Color.Transparent)
        HorizontalDivider(color = CasmonColors.border)

        // 5. Compression ratio
        MetricCell("Compression", "%.2f".format(compression), Color.Transparent)
    }
}

@Composable
private fun MetricCell(label: String, value: String, bg: Color) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted)
        Text(value, style = MaterialTheme.typography.bodySmall,  color = CasmonColors.text)
    }
}

// ── Internal helpers (tested in TableHealthViewTest) ──────────────────────────

internal fun uniqueTablesFor(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Set<String> =
    snaps.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Jmx }?.data }
        .flatMap { m ->
            m.tableSSTableCount.keys + m.tableTombstones.keys +
            m.bloomFilterFpr.keys + m.compressionRatio.keys + m.readAmplification.keys
        }
        .toSet()

internal fun sstableCountHistory(
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    nodeId: String,
    tableName: String,
): List<Float> =
    snaps[nodeId].orEmpty()
        .filter { it.source == MetricSource.Jmx }
        .mapNotNull { it.data.tableSSTableCount[tableName]?.toFloat() }

internal fun tombstoneBackground(p99: Long): Color = when {
    p99 > 5_000L -> RedBackground
    p99 > 1_000L -> AmberBackground
    else         -> Color.Transparent
}

internal fun readAmpBackground(amp: Double): Color = when {
    amp > 20.0 -> RedBackground
    amp > 10.0 -> AmberBackground
    else       -> Color.Transparent
}
