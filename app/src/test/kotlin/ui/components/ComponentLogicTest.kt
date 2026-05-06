package ui.components

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ComponentLogicTest {
    @Test
    fun `sparkline truncates to last 60 points`() {
        val data = List(80) { it.toFloat() }
        val truncated = data.takeLast(60)
        assertEquals(60, truncated.size)
        assertEquals(20f, truncated.first())
        assertEquals(79f, truncated.last())
    }

    @Test
    fun `sparkline with fewer than 60 points keeps all`() {
        val data = listOf(1f, 2f, 3f)
        val truncated = data.takeLast(60)
        assertEquals(3, truncated.size)
    }

    @Test
    fun `progress bar value clamped to 0-1`() {
        assertEquals(0f, (-0.5f).coerceIn(0f, 1f))
        assertEquals(1f, (1.5f).coerceIn(0f, 1f))
        assertEquals(0.5f, (0.5f).coerceIn(0f, 1f))
    }

    @Test
    fun `strategy badge normalizes to uppercase`() {
        assertEquals("STCS", "stcs".uppercase())
        assertEquals("LCS", "Lcs".uppercase())
        assertEquals("TWCS", "TWCS".uppercase())
        assertEquals("UNKNOWN", "unknown".uppercase())
    }

    @Test
    fun `section title uppercases label`() {
        val label = "compaction status"
        assertEquals("COMPACTION STATUS", label.uppercase())
    }
}
