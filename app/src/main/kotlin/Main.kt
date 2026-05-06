import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.application
import config.ConfigLoader
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import model.NodeHealth
import poller.CasmonState
import poller.LokiPoller
import poller.NodePollerSet
import sources.CqlSource
import sources.JmxSource
import sources.LokiSource
import ui.App
import ui.clusterStatusText  // window title formatter
import ui.theme.CasmonTheme

// Purpose: Desktop entry point that wires app lifecycle, pollers, and the CasmonTheme shell.

fun main() = application {
    val appScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.IO) }
    val appConfig by ConfigLoader.state
    val casmonState = remember { CasmonState() }

    val title by remember(casmonState.nodeHealth, appConfig) {
        derivedStateOf {
            val total = appConfig.nodes.size
            val connected = casmonState.nodeHealth.values.count { it == NodeHealth.CONNECTED }
            clusterStatusText(connected, total)
        }
    }

    // Pollers restart whenever appConfig changes (e.g. after Settings → Save).
    DisposableEffect(appConfig) {
        val pollers = appConfig.nodes.map { node ->
            NodePollerSet(scope = appScope, state = casmonState).also {
                it.start(config = node, polling = appConfig.polling)
            }
        }
        val lokiJob = LokiPoller(
            scope = appScope,
            state = casmonState,
            loki = appConfig.loki,
            nodes = appConfig.nodes,
        ).start()

        onDispose {
            pollers.forEach { it.stop() }
            lokiJob.cancel()
            CqlSource.closeAllSessions()
            runBlocking { JmxSource.closeAllConnectors() }
        }
    }

    // Long-lived clients closed only on app exit.
    DisposableEffect(Unit) {
        onDispose {
            LokiSource.close()
            appScope.cancel()
        }
    }

    Window(
        onCloseRequest = ::exitApplication,
        title = title,
        state = WindowState(width = 1280.dp, height = 800.dp),
    ) {
        CasmonTheme {
            App(state = casmonState, config = appConfig)
        }
    }
}
