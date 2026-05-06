package ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import ui.theme.CasmonColors

// Purpose: Renders animated compact progress bars for metric utilization displays.

@Composable
fun CasmonProgressBar(value: Float, color: Color, thin: Boolean = false, modifier: Modifier = Modifier) {
    val clamped = value.coerceIn(0f, 1f)
    val animated by animateFloatAsState(
        targetValue = clamped,
        animationSpec = tween(durationMillis = 350),
        label = "casmon-progress"
    )

    Canvas(
        modifier = modifier
            .fillMaxWidth()
            .height(if (thin) 6.dp else 12.dp)
    ) {
        drawRoundRect(color = CasmonColors.border, cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f))
        drawRoundRect(
            color = color,
            size = size.copy(width = size.width * animated),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(8f, 8f)
        )
    }
}
