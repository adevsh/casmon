package ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import model.NodeHealth
import poller.CasmonState
import ui.theme.CasmonColors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class AppViewTest {

    @Test
    fun `keyboard shortcuts map to correct views`() {
        assertEquals(CasmonView.Overview,    keyToView(Key.One))
        assertEquals(CasmonView.Compaction,  keyToView(Key.Two))
        assertEquals(CasmonView.TableHealth, keyToView(Key.Three))
        assertEquals(CasmonView.Latency,     keyToView(Key.Four))
        assertEquals(CasmonView.MemoryGc,    keyToView(Key.Five))
        assertEquals(CasmonView.EventFeed,   keyToView(Key.Six))
        assertEquals(CasmonView.Settings,    keyToView(Key.S))
        assertNull(keyToView(Key.A))
    }

    @Test
    fun `node selector updates state selectedNode`() {
        val state = CasmonState()
        assertNull(state.selectedNode)

        state.selectedNode = "cassandra-1"
        assertEquals("cassandra-1", state.selectedNode)

        state.selectedNode = null
        assertNull(state.selectedNode)
    }

    @Test
    fun `cluster dot color reflects worst-case NodeHealth`() {
        assertEquals(Color(0xFF2E7D32), clusterDotColor(emptyMap()))
        assertEquals(Color(0xFF2E7D32), clusterDotColor(mapOf("n1" to NodeHealth.CONNECTED)))
        assertEquals(
            CasmonColors.accent,
            clusterDotColor(mapOf("n1" to NodeHealth.CONNECTED, "n2" to NodeHealth.DEGRADED))
        )
        assertEquals(
            Color(0xFFD94040),
            clusterDotColor(mapOf("n1" to NodeHealth.DEGRADED, "n2" to NodeHealth.OFFLINE))
        )
    }
}
