package ui.views

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import config.AppConfig
import model.LogEvent
import model.MetricSource
import model.MetricsUpdate
import poller.CasmonState
import ui.components.SectionTitle
import ui.components.SourceBadge
import ui.theme.CasmonColors

// Purpose: Loki log event feed with level/category filters, node attribution, and hover-pause auto-scroll.

internal enum class EventFilter { All, Error, Warn, Tombstone, Flush, Schema }

@Composable
fun EventFeedView(state: CasmonState, config: AppConfig, modifier: Modifier = Modifier) {
    var filter by remember { mutableStateOf(EventFilter.All) }
    var nodeFilter by remember { mutableStateOf<String?>(state.selectedNode) }
    val listState = rememberLazyListState()
    val hoverInteraction = remember { MutableInteractionSource() }
    val isHovered by hoverInteraction.collectIsHoveredAsState()

    val allEvents = aggregateLogEvents(state.snapshots)
    val filtered  = filterLogEvents(allEvents, filter, nodeFilter)
    val (info, warn, error) = levelCounts(allEvents)
    val lastLokiMs = state.snapshots.values
        .mapNotNull { it.lastOrNull { u -> u.source == MetricSource.Loki }?.timestamp }
        .maxOrNull() ?: 0L

    LaunchedEffect(filtered.size, isHovered) {
        if (shouldAutoScroll(isHovered) && filtered.isNotEmpty()) {
            listState.animateScrollToItem(0)
        }
    }

    Column(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Header: title + Loki badge
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SectionTitle("Event Feed", modifier = Modifier.weight(1f))
            SourceBadge(MetricSource.Loki, lastLokiMs, intervalSecs = 5)
        }

        // Counts row + node dropdown
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text  = "${allEvents.size} events",
                style = MaterialTheme.typography.bodySmall,
                color = CasmonColors.text,
            )
            CountChip("INFO",  info,  CasmonColors.muted)
            CountChip("WARN",  warn,  CasmonColors.accent)
            CountChip("ERROR", error, Color(0xFFD94040))
            Spacer(modifier = Modifier.weight(1f))
            NodeFilterDropdown(config.nodes.map { it.id }, nodeFilter) { nodeFilter = it }
        }

        // Filter chips
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            EventFilter.entries.forEach { f ->
                FilterChip(label = labelFor(f), selected = filter == f) { filter = f }
            }
        }

        // Event list — hover pauses auto-scroll
        Box(
            modifier = Modifier.fillMaxSize().hoverable(hoverInteraction),
        ) {
            if (filtered.isEmpty()) {
                Text(
                    text  = "No events to show",
                    style = MaterialTheme.typography.bodyMedium,
                    color = CasmonColors.muted,
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    items(filtered) { event -> EventRow(event) }
                }
            }
        }
    }
}

// ── Private composables ───────────────────────────────────────────────────────

@Composable
private fun EventRow(event: LogEvent) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(levelColor(event.level)))
        Text(
            text     = event.nodeId,
            style    = MaterialTheme.typography.labelSmall,
            color    = CasmonColors.sub,
            modifier = Modifier
                .background(CasmonColors.panel, RoundedCornerShape(4.dp))
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Text(
            text     = event.timestamp.toRelativeStr(),
            style    = MaterialTheme.typography.labelSmall,
            color    = CasmonColors.muted,
            modifier = Modifier.width(60.dp),
        )
        Text(
            text     = event.message,
            style    = MaterialTheme.typography.bodySmall,
            color    = CasmonColors.text,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun CountChip(label: String, count: Int, color: Color) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(modifier = Modifier.size(6.dp).clip(CircleShape).background(color))
        Text("$label $count", style = MaterialTheme.typography.labelSmall, color = CasmonColors.sub)
    }
}

@Composable
private fun FilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) CasmonColors.light else CasmonColors.panel
    val fg = if (selected) CasmonColors.text  else CasmonColors.sub
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(4.dp))
            .background(bg)
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = fg)
    }
}

@Composable
private fun NodeFilterDropdown(nodeIds: List<String>, selected: String?, onSelect: (String?) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(4.dp))
                .background(CasmonColors.panel)
                .clickable { expanded = true }
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text  = selected ?: "All Nodes",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.text,
            )
            Text("▼", style = MaterialTheme.typography.labelSmall, color = CasmonColors.muted)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("All Nodes") },
                onClick = { onSelect(null); expanded = false },
            )
            nodeIds.forEach { id ->
                DropdownMenuItem(
                    text = { Text(id) },
                    onClick = { onSelect(id); expanded = false },
                )
            }
        }
    }
}

// ── Internal helpers (tested in EventFeedViewTest) ────────────────────────────

internal fun aggregateLogEvents(snaps: Map<String, ArrayDeque<MetricsUpdate>>): List<LogEvent> =
    snaps.values
        .flatMap { deque -> deque.filter { it.source == MetricSource.Loki }.flatMap { it.data.logEvents } }
        .distinctBy { Triple(it.timestamp, it.nodeId, it.message) }
        .sortedByDescending { it.timestamp }

internal fun filterLogEvents(
    events: List<LogEvent>,
    filter: EventFilter,
    nodeId: String?,
): List<LogEvent> =
    events.filter { ev ->
        (nodeId == null || ev.nodeId == nodeId) && when (filter) {
            EventFilter.All       -> true
            EventFilter.Error     -> ev.level == "ERROR"
            EventFilter.Warn      -> ev.level == "WARN"
            EventFilter.Tombstone -> "tombstone" in ev.message.lowercase()
            EventFilter.Flush     -> "Flushing memtable" in ev.message
            EventFilter.Schema    -> "MigrationManager" in ev.message
        }
    }

internal fun levelCounts(events: List<LogEvent>): Triple<Int, Int, Int> {
    var info = 0; var warn = 0; var error = 0
    events.forEach { ev ->
        when (ev.level) {
            "INFO"  -> info++
            "WARN"  -> warn++
            "ERROR" -> error++
        }
    }
    return Triple(info, warn, error)
}

internal fun levelColor(level: String): Color = when (level) {
    "ERROR" -> Color(0xFFD94040)
    "WARN"  -> CasmonColors.accent
    else    -> CasmonColors.muted
}

internal fun shouldAutoScroll(isHovered: Boolean): Boolean = !isHovered

internal fun labelFor(filter: EventFilter): String = when (filter) {
    EventFilter.All       -> "All"
    EventFilter.Error     -> "ERROR"
    EventFilter.Warn      -> "WARN"
    EventFilter.Tombstone -> "Tombstone"
    EventFilter.Flush     -> "Flush"
    EventFilter.Schema    -> "Schema"
}

// ── Private helpers ───────────────────────────────────────────────────────────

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
