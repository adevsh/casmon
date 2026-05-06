package poller

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import model.MetricSource
import model.MetricsUpdate
import model.NodeHealth
import model.NodeMetrics

// Purpose: Holds reactive in-memory monitoring state for snapshots and node health.

class CasmonState {
    val snapshots: SnapshotStateMap<String, ArrayDeque<MetricsUpdate>> = mutableStateMapOf()
    val nodeHealth: SnapshotStateMap<String, NodeHealth> = mutableStateMapOf()
    var selectedNode by mutableStateOf<String?>(null)
    var lastError by mutableStateOf<String?>(null)

    fun emit(nodeId: String, source: MetricSource, metrics: NodeMetrics) {
        val deque = snapshots.getOrPut(nodeId) { ArrayDeque(60) }
        deque.addLast(
            MetricsUpdate(
                nodeId = nodeId,
                source = source,
                timestamp = System.currentTimeMillis(),
                data = metrics,
            )
        )
        while (deque.size > 60) {
            deque.removeFirst()
        }
        nodeHealth[nodeId] = NodeHealth.CONNECTED
    }

    fun markDegraded(nodeId: String) {
        if (nodeHealth[nodeId] != NodeHealth.OFFLINE) {
            nodeHealth[nodeId] = NodeHealth.DEGRADED
        }
    }

    fun markOffline(nodeId: String) {
        nodeHealth[nodeId] = NodeHealth.OFFLINE
    }
}
