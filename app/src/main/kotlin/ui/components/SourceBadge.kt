package ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import model.MetricSource
import ui.theme.CasmonColors

// Purpose: Renders source label and freshness age with stale visual state handling.

@Composable
fun SourceBadge(source: MetricSource, lastUpdatedMs: Long, intervalSecs: Int, modifier: Modifier = Modifier) {
    val model = sourceBadgeModel(
        source = source,
        lastUpdatedMs = lastUpdatedMs,
        intervalSecs = intervalSecs
    )
    val stale = model.stale
    val bg = if (stale) CasmonColors.border else CasmonColors.light
    val textColor = if (stale) CasmonColors.muted else CasmonColors.sub

    Row(
        modifier = modifier
            .background(bg, RoundedCornerShape(999.dp))
            .border(1.dp, CasmonColors.border, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(text = model.label, color = textColor)
        Text(text = model.age, color = textColor)
    }
}

internal data class SourceBadgeModel(
    val label: String,
    val age: String,
    val stale: Boolean
)

internal fun sourceBadgeModel(
    source: MetricSource,
    lastUpdatedMs: Long,
    intervalSecs: Int,
    nowMs: Long = System.currentTimeMillis()
): SourceBadgeModel {
    val stale = nowMs - lastUpdatedMs > intervalSecs * 2_000L
    val label = when (source) {
        MetricSource.Cql -> "CQL"
        MetricSource.Jmx -> "JMX"
        MetricSource.Loki -> "LOG"
    }
    val age = relativeAge(nowMs - lastUpdatedMs)
    return SourceBadgeModel(label = label, age = age, stale = stale)
}

private fun relativeAge(deltaMs: Long): String {
    val safe = if (deltaMs < 0) 0 else deltaMs
    val secs = safe / 1_000
    return when {
        secs < 60 -> "${secs}s ago"
        secs < 3_600 -> "${secs / 60}m ago"
        else -> "${secs / 3_600}h ago"
    }
}
