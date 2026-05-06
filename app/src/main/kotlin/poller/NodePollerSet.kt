package poller

import config.NodeConfig
import config.PollingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import model.MetricSource
import model.NodeHealth
import model.NodeMetrics
import sources.queryCqlMetrics
import sources.queryJmxMetrics
import kotlin.math.min

// Purpose: Runs per-node CQL/JMX polling loops with retry backoff and health marking.

class NodePollerSet(
    private val scope: CoroutineScope,
    private val state: CasmonState,
    private val cqlQuery: suspend (NodeConfig) -> NodeMetrics = ::queryCqlMetrics,
    private val jmxQuery: suspend (NodeConfig) -> NodeMetrics = ::queryJmxMetrics
) {
    private val jobs = mutableListOf<Job>()

    fun start(config: NodeConfig, polling: PollingConfig) {
        stop()

        jobs += scope.launch {
            loop(
                nodeId = config.id,
                intervalSecs = polling.cqlInterval,
                query = { cqlQuery(config) }
            ) { metrics ->
                state.emit(config.id, MetricSource.Cql, metrics)
            }
        }

        jobs += scope.launch {
            loop(
                nodeId = config.id,
                intervalSecs = polling.jmxInterval,
                query = { jmxQuery(config) }
            ) { metrics ->
                state.emit(config.id, MetricSource.Jmx, metrics)
            }
        }
    }

    fun stop() {
        jobs.forEach { it.cancel() }
        jobs.clear()
    }

    private suspend fun <T> loop(
        nodeId: String,
        intervalSecs: Int,
        query: suspend () -> T,
        onSuccess: (T) -> Unit
    ) {
        var backoffMs = 1_000L
        val normalDelayMs = (intervalSecs.coerceAtLeast(1) * 1_000L)

        while (currentCoroutineContext().isActive) {
            try {
                val value = query()
                onSuccess(value)
                backoffMs = 1_000L
                delay(normalDelayMs)
            } catch (ce: CancellationException) {
                throw ce
            } catch (t: Throwable) {
                // Only alert when a previously-healthy node breaks — not during cold-start connection
                // warmup where nodeHealth is null and the driver hasn't established a pool yet.
                val hadData = state.snapshots[nodeId]?.isNotEmpty() == true
                val wasConnected = state.nodeHealth[nodeId] == NodeHealth.CONNECTED
                state.markDegraded(nodeId)
                if (hadData && wasConnected) {
                    state.lastError = "$nodeId: ${t.message?.take(120) ?: t::class.simpleName ?: "unknown error"}"
                }
                delay(backoffMs)
                backoffMs = min(backoffMs * 2, 5 * 60 * 1_000L)
                if (backoffMs == 5 * 60 * 1_000L) {
                    state.markOffline(nodeId)
                }
            }
        }
    }
}
