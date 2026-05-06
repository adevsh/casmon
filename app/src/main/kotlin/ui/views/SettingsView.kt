package ui.views

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import config.AppConfig
import config.ConfigLoader
import config.LokiConfig
import config.NodeConfig
import config.PollingConfig
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import poller.CasmonState
import sources.CqlSource
import sources.JmxSource
import ui.components.SectionTitle
import ui.theme.CasmonColors

// Purpose: Node configuration, polling intervals, Loki settings, and live connection testing.

internal sealed class ConnectionTestResult {
    data object Pending : ConnectionTestResult()
    data object Success : ConnectionTestResult()
    data class Failure(val message: String) : ConnectionTestResult()
}

internal data class NodeFormState(
    val id: String = "",
    val host: String = "",
    val cqlPort: String = "9042",
    val jmxPort: String = "7199",
)

@Composable
fun SettingsView(state: CasmonState, config: AppConfig, modifier: Modifier = Modifier) {
    var editConfig    by remember(config) { mutableStateOf(config) }
    var newNodeForm   by remember { mutableStateOf(NodeFormState()) }
    var cqlIntervalTx by remember(config) { mutableStateOf(config.polling.cqlInterval.toString()) }
    var jmxIntervalTx by remember(config) { mutableStateOf(config.polling.jmxInterval.toString()) }
    var lokiUrl       by remember(config) { mutableStateOf(config.loki.url) }
    var lokiNodeLabel by remember(config) { mutableStateOf(config.loki.nodeLabel) }
    var pendingRemoval by remember { mutableStateOf<NodeConfig?>(null) }
    var saveStatus    by remember { mutableStateOf<String?>(null) }
    val testResults    = remember { mutableStateMapOf<String, ConnectionTestResult>() }
    val scope          = rememberCoroutineScope()

    LazyColumn(
        modifier = modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item { SectionTitle("Settings") }

        // ── Nodes ─────────────────────────────────────────────────────────
        item {
            Text("Nodes", style = MaterialTheme.typography.titleMedium, color = CasmonColors.text)
        }
        items(editConfig.nodes, key = { it.id }) { node ->
            NodeRow(
                node = node,
                testResult = testResults[node.id],
                onTest = {
                    testResults[node.id] = ConnectionTestResult.Pending
                    scope.launch {
                        testResults[node.id] = testConnection(node)
                    }
                },
                onRemove = { pendingRemoval = node },
            )
        }
        item {
            AddNodeForm(
                state = newNodeForm,
                onChange = { newNodeForm = it },
                onAdd = {
                    newNodeForm.toNode()?.let { n ->
                        editConfig = addNode(editConfig, n)
                        newNodeForm = NodeFormState()
                    }
                },
            )
        }

        // ── Polling ───────────────────────────────────────────────────────
        item {
            Text("Polling", style = MaterialTheme.typography.titleMedium, color = CasmonColors.text)
        }
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedTextField(
                    value = cqlIntervalTx,
                    onValueChange = { cqlIntervalTx = it.filter(Char::isDigit).take(4) },
                    label = { Text("CQL interval (s)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = jmxIntervalTx,
                    onValueChange = { jmxIntervalTx = it.filter(Char::isDigit).take(4) },
                    label = { Text("JMX interval (s)") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
        }

        // ── Loki ──────────────────────────────────────────────────────────
        item {
            Text("Loki", style = MaterialTheme.typography.titleMedium, color = CasmonColors.text)
        }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = lokiUrl,
                    onValueChange = { lokiUrl = it },
                    label = { Text("URL") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = lokiNodeLabel,
                    onValueChange = { lokiNodeLabel = it },
                    label = { Text("Node label") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        // ── Save ──────────────────────────────────────────────────────────
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = {
                        val cql = cqlIntervalTx.toIntOrNull()?.takeIf { it > 0 }
                        val jmx = jmxIntervalTx.toIntOrNull()?.takeIf { it > 0 }
                        if (cql == null || jmx == null) {
                            saveStatus = "Invalid polling intervals"
                            return@Button
                        }
                        val updated = editConfig.copy(
                            polling = PollingConfig(cqlInterval = cql, jmxInterval = jmx),
                            loki = LokiConfig(url = lokiUrl.trim(), nodeLabel = lokiNodeLabel.trim()),
                        )
                        ConfigLoader.save(updated)
                        saveStatus = "Saved · pollers will restart"
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = CasmonColors.accent),
                ) {
                    Text("Save", color = Color.White)
                }
                saveStatus?.let { msg ->
                    Text(msg, style = MaterialTheme.typography.bodySmall, color = CasmonColors.sub)
                }
            }
        }
    }

    pendingRemoval?.let { node ->
        AlertDialog(
            onDismissRequest = { pendingRemoval = null },
            title = { Text("Remove node ${node.id}?") },
            text = { Text("This will remove ${node.id} (${node.host}) from the configuration. Save to apply.") },
            confirmButton = {
                TextButton(onClick = {
                    editConfig = removeNode(editConfig, node.id)
                    testResults.remove(node.id)
                    pendingRemoval = null
                }) {
                    Text("Remove", color = Color(0xFFD94040))
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRemoval = null }) { Text("Cancel") }
            },
        )
    }
}

// ── Private composables ───────────────────────────────────────────────────────

@Composable
private fun NodeRow(
    node: NodeConfig,
    testResult: ConnectionTestResult?,
    onTest: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CasmonColors.panel, RoundedCornerShape(6.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(node.id, style = MaterialTheme.typography.bodyMedium, color = CasmonColors.text)
            Text(
                "${node.host}:${node.cqlPort} (CQL) · ${node.jmxPort} (JMX)",
                style = MaterialTheme.typography.bodySmall,
                color = CasmonColors.sub,
            )
            Spacer(modifier = Modifier.weight(1f))
            OutlinedButton(onClick = onTest) { Text("Test") }
            OutlinedButton(onClick = onRemove) { Text("Remove", color = Color(0xFFD94040)) }
        }
        TestResultLabel(testResult)
    }
}

@Composable
private fun TestResultLabel(result: ConnectionTestResult?) {
    when (result) {
        null -> {}
        ConnectionTestResult.Pending -> Text(
            "Testing…",
            style = MaterialTheme.typography.labelSmall,
            color = CasmonColors.muted,
        )
        ConnectionTestResult.Success -> Text(
            "✓ Connected",
            style = MaterialTheme.typography.labelSmall,
            color = CasmonColors.accent,
        )
        is ConnectionTestResult.Failure -> Text(
            "✗ Failed: ${result.message}",
            style = MaterialTheme.typography.labelSmall,
            color = Color(0xFFD94040),
        )
    }
}

@Composable
private fun AddNodeForm(
    state: NodeFormState,
    onChange: (NodeFormState) -> Unit,
    onAdd: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(CasmonColors.canvas, RoundedCornerShape(6.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Add node", style = MaterialTheme.typography.bodyMedium, color = CasmonColors.text)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = state.id,
                onValueChange = { onChange(state.copy(id = it)) },
                label = { Text("ID") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
                value = state.host,
                onValueChange = { onChange(state.copy(host = it)) },
                label = { Text("Host") },
                singleLine = true,
                modifier = Modifier.weight(1.5f),
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = state.cqlPort,
                onValueChange = { onChange(state.copy(cqlPort = it.filter(Char::isDigit).take(5))) },
                label = { Text("CQL port") },
                singleLine = true,
                modifier = Modifier.width(120.dp),
            )
            OutlinedTextField(
                value = state.jmxPort,
                onValueChange = { onChange(state.copy(jmxPort = it.filter(Char::isDigit).take(5))) },
                label = { Text("JMX port") },
                singleLine = true,
                modifier = Modifier.width(120.dp),
            )
            Spacer(modifier = Modifier.weight(1f))
            val isValid = state.toNode() != null
            Button(
                onClick = onAdd,
                enabled = isValid,
                colors = ButtonDefaults.buttonColors(containerColor = CasmonColors.accent),
            ) {
                Text("Add", color = Color.White)
            }
        }
    }
}

// ── Internal helpers (tested in SettingsViewTest) ─────────────────────────────

internal fun validatePort(text: String): Int? =
    text.toIntOrNull()?.takeIf { it in 1..65535 }

internal fun addNode(config: AppConfig, node: NodeConfig): AppConfig =
    config.copy(nodes = config.nodes + node)

internal fun removeNode(config: AppConfig, nodeId: String): AppConfig =
    config.copy(nodes = config.nodes.filterNot { it.id == nodeId })

internal fun NodeFormState.toNode(): NodeConfig? {
    val cql = validatePort(cqlPort) ?: return null
    val jmx = validatePort(jmxPort) ?: return null
    if (id.isBlank() || host.isBlank()) return null
    return NodeConfig(id = id.trim(), host = host.trim(), cqlPort = cql, jmxPort = jmx)
}

internal suspend fun testConnection(node: NodeConfig): ConnectionTestResult =
    try {
        withTimeout(5_000L) {
            CqlSource.queryNodeMetrics(node)
            JmxSource.queryNodeMetrics(node)
            ConnectionTestResult.Success
        }
    } catch (_: TimeoutCancellationException) {
        ConnectionTestResult.Failure("timeout after 5s")
    } catch (e: Exception) {
        ConnectionTestResult.Failure(e.message?.take(80) ?: e::class.simpleName ?: "unknown error")
    }
