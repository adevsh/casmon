package ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import ui.theme.CasmonColors

// Purpose: Renders compact metric tiles with value styling and optional sparkline.

@Composable
fun MetricCard(
    label: String,
    value: String,
    warn: Boolean,
    sparklineData: List<Float>? = null,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(CasmonColors.panel, RoundedCornerShape(12.dp))
            .border(1.dp, CasmonColors.border, RoundedCornerShape(12.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(text = label, color = CasmonColors.sub)
        Text(text = value, color = if (warn) CasmonColors.hover else CasmonColors.text)
        if (!sparklineData.isNullOrEmpty()) {
            Sparkline(
                data = sparklineData,
                color = if (warn) CasmonColors.hover else CasmonColors.accent,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(42.dp)
            )
        }
    }
}
