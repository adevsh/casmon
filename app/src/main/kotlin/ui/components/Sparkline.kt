package ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

// Purpose: Draws lightweight trend lines from recent metric history points.

@Composable
fun Sparkline(data: List<Float>, color: Color, modifier: Modifier = Modifier) {
    val points = data.takeLast(60)
    Canvas(modifier = modifier.fillMaxSize()) {
        if (points.size < 2) return@Canvas
        val min = points.minOrNull() ?: 0f
        val max = points.maxOrNull() ?: 1f
        val span = (max - min).takeIf { it > 0f } ?: 1f

        val dx = size.width / (points.size - 1)
        val path = Path()
        points.forEachIndexed { i, value ->
            val x = i * dx
            val norm = (value - min) / span
            val y = size.height - (norm * size.height)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }

        drawPath(path = path, color = color, style = Stroke(width = 1.5.dp.toPx()))
    }
}
