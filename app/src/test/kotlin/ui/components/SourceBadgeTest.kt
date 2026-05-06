package ui.components

import model.MetricSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SourceBadgeTest {
    @Test
    fun `goes stale when age exceeds two intervals`() {
        val now = 200_000L
        val model = sourceBadgeModel(
            source = MetricSource.Cql,
            lastUpdatedMs = now - 21_000L,
            intervalSecs = 10,
            nowMs = now
        )

        assertTrue(model.stale)
        assertEquals("CQL", model.label)
        assertEquals("21s ago", model.age)
    }

    @Test
    fun `stays fresh within two intervals`() {
        val now = 200_000L
        val model = sourceBadgeModel(
            source = MetricSource.Jmx,
            lastUpdatedMs = now - 19_000L,
            intervalSecs = 10,
            nowMs = now
        )

        assertFalse(model.stale)
        assertEquals("JMX", model.label)
    }
}
