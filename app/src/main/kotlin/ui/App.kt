package ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import config.AppConfig
import model.NodeHealth
import poller.CasmonState
import ui.components.Sidebar
import ui.theme.CasmonColors
import ui.views.CompactionView
import ui.views.EventFeedView
import ui.views.LatencyView
import ui.views.MemoryGcView
import ui.views.OverviewView
import ui.views.SettingsView
import ui.views.TableHealthView

// Purpose: Root composable providing the View enum, navigation state, keyboard shortcuts, and shell layout.

enum class CasmonView { Overview, Compaction, TableHealth, Latency, MemoryGc, EventFeed, Settings }

@Composable
fun App(state: CasmonState, config: AppConfig) {
    var currentView by remember { mutableStateOf(CasmonView.Overview) }
    val focusRequester = remember { FocusRequester() }
    val snackbarHost = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }

    // Surface poller errors as a transient snackbar.
    LaunchedEffect(state.lastError) {
        val msg = state.lastError ?: return@LaunchedEffect
        snackbarHost.showSnackbar(message = msg)
        state.lastError = null
    }

    Surface(color = CasmonColors.bg, modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .focusRequester(focusRequester)
                .focusable()
                .onKeyEvent { event ->
                    if (event.type == KeyEventType.KeyDown) {
                        val target = keyToView(event.key)
                        if (target != null) { currentView = target; true } else false
                    } else false
                }
        ) {
            Row(modifier = Modifier.fillMaxSize()) {
                Sidebar(
                    state = state,
                    config = config,
                    currentView = currentView,
                    onSelectView = { currentView = it },
                )
                MainContent(
                    view = currentView,
                    state = state,
                    config = config,
                    modifier = Modifier.weight(1f),
                )
            }
            SnackbarHost(
                hostState = snackbarHost,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp),
            ) { data ->
                Snackbar(snackbarData = data, containerColor = CasmonColors.text, contentColor = CasmonColors.bg)
            }
        }
    }
}

@Composable
private fun MainContent(
    view: CasmonView,
    state: CasmonState,
    config: AppConfig,
    modifier: Modifier = Modifier,
) {
    when (view) {
        CasmonView.Overview    -> OverviewView(state, config, modifier)
        CasmonView.Compaction  -> CompactionView(state, config, modifier)
        CasmonView.TableHealth -> TableHealthView(state, config, modifier)
        CasmonView.Latency     -> LatencyView(state, config, modifier)
        CasmonView.MemoryGc    -> MemoryGcView(state, config, modifier)
        CasmonView.EventFeed   -> EventFeedView(state, config, modifier)
        CasmonView.Settings    -> SettingsView(state, config, modifier)
    }
}

internal fun keyToView(key: Key): CasmonView? = when (key) {
    Key.One   -> CasmonView.Overview
    Key.Two   -> CasmonView.Compaction
    Key.Three -> CasmonView.TableHealth
    Key.Four  -> CasmonView.Latency
    Key.Five  -> CasmonView.MemoryGc
    Key.Six   -> CasmonView.EventFeed
    Key.S     -> CasmonView.Settings
    else      -> null
}

internal fun clusterDotColor(health: Map<String, NodeHealth>): Color = when {
    health.values.any { it == NodeHealth.OFFLINE }  -> Color(0xFFD94040)
    health.values.any { it == NodeHealth.DEGRADED } -> CasmonColors.accent
    else                                            -> Color(0xFF2E7D32)
}

internal fun clusterStatusText(connected: Int, total: Int): String =
    "casmon — $connected/$total nodes"
