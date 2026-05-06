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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.foundation.Canvas
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import config.AppConfig
import model.CompactionTask
import model.HistoryEntry
import model.MetricSource
import model.MetricsUpdate
import model.NodeMetrics
import poller.CasmonState
import ui.components.CasmonProgressBar
import ui.components.SectionTitle
import ui.components.SourceBadge
import ui.components.StrategyBadge
import ui.theme.CasmonColors

// Purpose: Compaction task progress with SSTable visualization and history table.

@Composable
fun CompactionView(state: CasmonState, config: AppConfig, modifier: Modifier = Modifier) {
    val visibleNodes = if (state.selectedNode != null)
        config.nodes.filter { it.id == state.selectedNode }
    else
        config.nodes

    val snaps = state.snapshots.filterKeys { id ->
        state.selectedNode == null || id == state.selectedNode
    }

    val history = sortedHistory(snaps)

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // ── View header ────────────────────────────────────────────────────────
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                SectionTitle("Compactions", modifier = Modifier.weight(1f))
                Spacer(modifier = Modifier.width(8.dp))
                SourceBadge(
                    source = MetricSource.Cql,
                    lastUpdatedMs = lastCqlMs(snaps),
                    intervalSecs = config.polling.cqlInterval,
                )
            }
        }

        // ── Per-node active tasks ──────────────────────────────────────────────
        visibleNodes.forEach { node ->
            item { SectionTitle(node.id) }

            val tasks = activeTasks(snaps, node.id)
            if (tasks.isEmpty()) {
                item {
                    Text("No active compactions", color = CasmonColors.muted,
                        style = MaterialTheme.typography.bodyMedium)
                }
            } else {
                items(tasks) { task -> CompactionTaskCard(task) }
            }
        }

        // ── Compaction history ─────────────────────────────────────────────────
        item { SectionTitle("Compaction History") }
        if (history.isEmpty()) {
            item {
                Text("No history yet", color = CasmonColors.muted,
                    style = MaterialTheme.typography.bodyMedium)
            }
        } else {
            item { HistoryTable(history) }
        }
    }
}

// ── Private composables ────────────────────────────────────────────────────────

@Composable
private fun CompactionTaskCard(task: CompactionTask) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CasmonColors.panel, RoundedCornerShape(12.dp))
            .border(1.dp, CasmonColors.border, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Header: strategy badge + table name
        Row(
            verticalAlignment = Alignment.CenterVertically,
        ) {
            StrategyBadge(task.strategy)
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = task.table,
                style = MaterialTheme.typography.bodyMedium,
                color = CasmonColors.text,
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        // Progress bar + percent
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CasmonProgressBar(
                value = (task.progressPct / 100f).coerceIn(0f, 1f),
                color = CasmonColors.accent,
                thin = true,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "${task.progressPct}%",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.sub,
            )
        }

        // SSTable tile visualization
        SSTableViz(task)

        // Bytes done / total
        Text(
            text = "${task.bytesDone.toSizeStr()} / ${task.bytesTotal.toSizeStr()}",
            style = MaterialTheme.typography.labelSmall,
            color = CasmonColors.muted,
        )
    }
}

@Composable
private fun SSTableViz(task: CompactionTask) {
    val inCount = task.sstablesIn.coerceIn(0, 8)
    val outCount = task.sstablesOut.coerceIn(0, 8)
    val progress = (task.progressPct / 100f).coerceIn(0f, 1f)

    Row(
        modifier = Modifier.fillMaxWidth().height(24.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (inCount > 0) {
            // Input squares: fading border from neutral → accent as progress advances
            Canvas(modifier = Modifier.width((inCount * 17).dp).height(24.dp)) {
                val sz = 14.dp.toPx()
                val gap = 3.dp.toPx()
                val borderColor = lerp(CasmonColors.border, CasmonColors.accent, progress)
                repeat(inCount) { i ->
                    val x = i * (sz + gap)
                    val y = (size.height - sz) / 2f
                    drawRect(CasmonColors.canvas, topLeft = Offset(x, y), size = Size(sz, sz))
                    drawRect(borderColor, topLeft = Offset(x, y), size = Size(sz, sz),
                        style = Stroke(width = 1.5f))
                }
            }
        }

        Text(
            text = " → ",
            style = MaterialTheme.typography.labelSmall,
            color = CasmonColors.sub,
        )

        if (outCount > 0) {
            // Output squares: solid accent fill
            Canvas(modifier = Modifier.width((outCount * 17).dp).height(24.dp)) {
                val sz = 14.dp.toPx()
                val gap = 3.dp.toPx()
                repeat(outCount) { i ->
                    val x = i * (sz + gap)
                    val y = (size.height - sz) / 2f
                    drawRect(CasmonColors.accent, topLeft = Offset(x, y), size = Size(sz, sz))
                }
            }
        }
    }
}

@Composable
private fun HistoryTable(entries: List<HistoryEntry>) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CasmonColors.panel, RoundedCornerShape(8.dp))
            .border(1.dp, CasmonColors.border, RoundedCornerShape(8.dp)),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Table",  style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted, modifier = Modifier.weight(1f))
            Text("Type",   style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted, modifier = Modifier.width(72.dp))
            Text("Files",  style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted, modifier = Modifier.width(64.dp))
            Text("Size",   style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted, modifier = Modifier.width(56.dp))
            Text("When",   style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted, modifier = Modifier.width(60.dp))
        }

        entries.forEach { entry ->
            HorizontalDivider(color = CasmonColors.border)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = entry.table,
                    style = MaterialTheme.typography.bodySmall,
                    color = CasmonColors.text,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                StrategyBadge(entry.type, modifier = Modifier.width(72.dp))
                Text(
                    text = "${entry.filesIn}→${entry.filesOut}",
                    style = MaterialTheme.typography.labelSmall,
                    color = CasmonColors.sub,
                    modifier = Modifier.width(64.dp),
                )
                Text(
                    text = entry.sizeBytes.toSizeStr(),
                    style = MaterialTheme.typography.labelSmall,
                    color = CasmonColors.sub,
                    modifier = Modifier.width(56.dp),
                )
                Text(
                    text = entry.compactedAtEpochMs.toRelativeStr(),
                    style = MaterialTheme.typography.labelSmall,
                    color = CasmonColors.muted,
                    modifier = Modifier.width(60.dp),
                )
            }
        }
    }
}

// ── Internal aggregation helpers (tested in CompactionViewTest) ────────────────

internal fun activeTasks(
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    nodeId: String,
): List<CompactionTask> =
    snaps[nodeId]?.lastOrNull { it.source == MetricSource.Cql }?.data?.activeCompactions
        .orEmpty()

internal fun sortedHistory(
    snaps: Map<String, ArrayDeque<MetricsUpdate>>,
    limit: Int = 20,
): List<HistoryEntry> =
    snaps.values
        .flatMap { it.lastOrNull { u -> u.source == MetricSource.Cql }?.data?.compactionHistory.orEmpty() }
        .distinctBy { "${it.table}_${it.compactedAtEpochMs}" }
        .sortedByDescending { it.compactedAtEpochMs }
        .take(limit)

internal fun lastCqlMs(snaps: Map<String, ArrayDeque<MetricsUpdate>>): Long =
    snaps.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Cql }?.timestamp }
        .maxOrNull() ?: 0L

// ── Private format helpers ─────────────────────────────────────────────────────

private fun Long.toSizeStr(): String = when {
    this <= 0        -> "0B"
    this < 1_024     -> "${this}B"
    this < 1 shl 20  -> "${"%.1f".format(this / 1_024.0)}KB"
    this < 1 shl 30  -> "${"%.1f".format(this / 1_048_576.0)}MB"
    else             -> "${"%.1f".format(this / 1_073_741_824.0)}GB"
}

private fun Long.toRelativeStr(): String {
    if (this <= 0L) return "—"
    val secs = (System.currentTimeMillis() - this) / 1_000L
    return when {
        secs < 60     -> "${secs}s ago"
        secs < 3_600  -> "${secs / 60}m ago"
        secs < 86_400 -> "${secs / 3_600}h ago"
        else          -> "${secs / 86_400}d ago"
    }
}
