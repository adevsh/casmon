package ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import ui.theme.CasmonColors

// Purpose: Animated placeholder rectangle for first-poll loading states.

@Composable
fun ShimmerSkeleton(modifier: Modifier = Modifier, heightDp: Int = 16) {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1_200, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmer-progress",
    )

    Canvas(modifier = modifier.fillMaxWidth().height(heightDp.dp)) {
        val sweepWidth = size.width * 0.5f
        val x = -sweepWidth + (size.width + sweepWidth) * progress
        val brush = Brush.horizontalGradient(
            colors = listOf(
                CasmonColors.panel,
                CasmonColors.light,
                CasmonColors.panel,
            ),
            startX = x,
            endX = x + sweepWidth,
        )
        drawRect(brush = brush, topLeft = Offset.Zero, size = Size(size.width, size.height))
    }
}
