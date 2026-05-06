package ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import model.MetricSource
import ui.theme.CasmonColors

// Purpose: First-poll placeholder shown when no data has yet arrived for a panel.

@Composable
fun EmptyState(
    message: String = "Waiting for data…",
    source: MetricSource? = null,
    lastUpdatedMs: Long = 0L,
    intervalSecs: Int = 0,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.fillMaxWidth().padding(vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text  = message,
                style = MaterialTheme.typography.bodyMedium,
                color = CasmonColors.muted,
            )
        }
        if (source != null) {
            SourceBadge(source = source, lastUpdatedMs = lastUpdatedMs, intervalSecs = intervalSecs)
        }
    }
}
