package ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

// Purpose: Renders compaction-strategy pill badges with distinct strategy colors.

@Composable
fun StrategyBadge(strategy: String, modifier: Modifier = Modifier) {
    val normalized = strategy.uppercase()
    val bg = when (normalized) {
        "STCS" -> Color(0xFFE7F4EA)
        "LCS" -> Color(0xFFE8EEF9)
        "TWCS" -> Color(0xFFFBECD9)
        else -> Color(0xFFECECEC)
    }
    val text = when (normalized) {
        "STCS" -> Color(0xFF2E7D32)
        "LCS" -> Color(0xFF1E4E96)
        "TWCS" -> Color(0xFF8A4B08)
        else -> Color(0xFF555555)
    }

    Text(
        text = normalized,
        color = text,
        modifier = modifier
            .background(bg, RoundedCornerShape(999.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}
