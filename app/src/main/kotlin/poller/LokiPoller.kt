package poller

import config.LokiConfig
import config.NodeConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import model.MetricSource
import model.NodeMetrics
import sources.LokiSource

// Purpose: Runs shared Loki polling loop with per-node event emission and graceful unavailability handling.

class LokiPoller(
    private val scope: CoroutineScope,
    private val state: CasmonState,
    private val loki: LokiConfig,
    private val nodes: List<NodeConfig>,
) {
    fun start(): Job = scope.launch {
        while (isActive) {
            try {
                val events = LokiSource.queryLogEvents(loki)
                // Emit for every configured node — even nodes with no events get an empty emit
                // so their LOG SourceBadge timestamp stays fresh when Loki is reachable.
                nodes.forEach { node ->
                    state.emit(
                        node.id,
                        MetricSource.Loki,
                        NodeMetrics(logEvents = events.getOrDefault(node.id, emptyList())),
                    )
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                // Loki unavailable: log warning, skip emit — badges go stale naturally
                System.err.println("casmon: Loki unavailable — ${e.message}")
            }
            delay(5_000)
        }
    }
}
