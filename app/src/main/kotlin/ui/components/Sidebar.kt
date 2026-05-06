package ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import config.AppConfig
import model.MetricSource
import model.NodeHealth
import poller.CasmonState
import ui.CasmonView
import ui.clusterDotColor
import ui.theme.CasmonColors

// Purpose: Navigation sidebar with wordmark, cluster health dot, node selector, nav items, and footer.

@Composable
fun Sidebar(
    state: CasmonState,
    config: AppConfig,
    currentView: CasmonView,
    onSelectView: (CasmonView) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .width(220.dp)
            .fillMaxHeight()
            .background(CasmonColors.panel),
    ) {
        // Header: wordmark + cluster health dot
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "casmon",
                style = MaterialTheme.typography.titleMedium,
                color = CasmonColors.text,
            )
            Spacer(modifier = Modifier.weight(1f))
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .background(clusterDotColor(state.nodeHealth), CircleShape)
            )
        }

        HorizontalDivider(color = CasmonColors.border)

        // Node selector
        Column(modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)) {
            Text(
                text = "NODE",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            NodeButton(label = "Cluster", selected = state.selectedNode == null, offline = false) {
                state.selectedNode = null
            }
            config.nodes.forEach { node ->
                val offline = state.nodeHealth[node.id] == NodeHealth.OFFLINE
                NodeButton(label = node.id, selected = state.selectedNode == node.id, offline = offline) {
                    state.selectedNode = node.id
                }
            }
        }

        HorizontalDivider(color = CasmonColors.border)

        // Nav items (weight fills space between node selector and footer)
        Column(modifier = Modifier.weight(1f).padding(top = 8.dp)) {
            Text(
                text = "VIEWS",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
            )
            NavItem("1  Overview",     CasmonView.Overview,    currentView, onSelectView)
            NavItem("2  Compaction",   CasmonView.Compaction,  currentView, onSelectView)
            NavItem("3  Table Health", CasmonView.TableHealth, currentView, onSelectView)
            NavItem("4  Latency",      CasmonView.Latency,     currentView, onSelectView)
            NavItem("5  Memory & GC",  CasmonView.MemoryGc,    currentView, onSelectView)
            NavItem("6  Event Feed",   CasmonView.EventFeed,   currentView, onSelectView)
        }

        // Footer
        HorizontalDivider(color = CasmonColors.border)
        NavItem("S  Settings", CasmonView.Settings, currentView, onSelectView)

        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            val heap = heapFraction(state)
            Text(
                text = "heap ${(heap * 100).toInt()}%",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.sub,
            )
            CasmonProgressBar(
                value = heap,
                color = CasmonColors.accent,
                thin = true,
                modifier = Modifier.padding(top = 4.dp, bottom = 6.dp),
            )
            Text(
                text = "CQL ${config.polling.cqlInterval}s  JMX ${config.polling.jmxInterval}s",
                style = MaterialTheme.typography.labelSmall,
                color = CasmonColors.muted,
            )
        }
    }
}

@Composable
private fun NavItem(
    label: String,
    view: CasmonView,
    currentView: CasmonView,
    onSelectView: (CasmonView) -> Unit,
) {
    val active = view == currentView
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (active) CasmonColors.light else Color.Transparent)
            .clickable { onSelectView(view) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(36.dp)
                .background(if (active) CasmonColors.accent else Color.Transparent)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (active) CasmonColors.text else CasmonColors.sub,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
        )
    }
}

@Composable
private fun NodeButton(label: String, selected: Boolean, offline: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (selected) CasmonColors.light else Color.Transparent)
            .clickable { onClick() },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(32.dp)
                .background(if (selected) CasmonColors.accent else Color.Transparent)
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = nodeButtonColor(selected, offline),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp).weight(1f),
        )
        if (offline) {
            Text(
                text = "OFFLINE",
                style = MaterialTheme.typography.labelSmall,
                color = Color(0xFFD94040),
                modifier = Modifier.padding(end = 12.dp),
            )
        }
    }
}

internal fun nodeButtonColor(selected: Boolean, offline: Boolean): Color = when {
    offline  -> CasmonColors.border
    selected -> CasmonColors.text
    else     -> CasmonColors.muted
}

private fun heapFraction(state: CasmonState): Float {
    val nodeIds = if (state.selectedNode != null) listOf(state.selectedNode!!)
                  else state.snapshots.keys.toList()
    return nodeIds.mapNotNull { id ->
        state.snapshots[id]
            ?.lastOrNull { it.source == MetricSource.Jmx }
            ?.data
            ?.let { m -> if (m.heapMaxBytes > 0) m.heapUsedBytes.toFloat() / m.heapMaxBytes else null }
    }.maxOrNull()?.coerceIn(0f, 1f) ?: 0f
}
