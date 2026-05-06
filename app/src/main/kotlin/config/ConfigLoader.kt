package config

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Properties
import kotlin.io.path.inputStream
import kotlin.io.path.outputStream

// Purpose: Loads/saves casmon properties config and exposes reactive app config state.

object ConfigLoader {
    private val defaultConfigPath: Path = Paths.get(
        System.getProperty("user.home"),
        ".config",
        "casmon",
        "casmon.properties"
    )
    internal var configPathOverride: Path? = null
    private val configPath: Path
        get() = configPathOverride ?: defaultConfigPath

    val state: MutableState<AppConfig> by lazy { mutableStateOf(load()) }

    private val _stateFlow: MutableStateFlow<AppConfig> by lazy { MutableStateFlow(state.value) }
    val stateFlow: StateFlow<AppConfig> get() = _stateFlow

    fun load(): AppConfig {
        val props = Properties()
        if (Files.exists(configPath)) {
            configPath.inputStream().use(props::load)
        } else {
            defaultConfigStream().use(props::load)
        }
        return props.toAppConfig()
    }

    fun reload(): AppConfig {
        val config = load()
        state.value = config
        _stateFlow.value = config
        return config
    }

    fun save(config: AppConfig) {
        val parent = configPath.parent
        if (parent != null && !Files.exists(parent)) {
            Files.createDirectories(parent)
        }
        val props = config.toProperties()
        configPath.outputStream().use { out ->
            props.store(out, "casmon configuration")
        }
        state.value = config
        _stateFlow.value = config
    }

    private fun defaultConfigStream(): InputStream {
        return ConfigLoader::class.java.getResourceAsStream("/default.properties")
            ?: error("Missing bundled resource: /default.properties")
    }
}

private fun Properties.toAppConfig(): AppConfig {
    val count = getProperty("nodes.count", "0").toIntOrNull() ?: 0
    if (count == 0) {
        System.err.println("casmon: nodes.count is 0 — no nodes configured, pollers will not start")
    }
    val nodes = (0 until count).map { i ->
        NodeConfig(
            id = getProperty("nodes.$i.id", "node-$i"),
            host = getProperty("nodes.$i.host", "127.0.0.1"),
            cqlPort = getProperty("nodes.$i.cqlPort", "9042").toIntOrNull() ?: 9042,
            jmxPort = getProperty("nodes.$i.jmxPort", "7199").toIntOrNull() ?: 7199
        )
    }
    return AppConfig(
        nodes = nodes,
        polling = PollingConfig(
            cqlInterval = getProperty("polling.cqlInterval", "30").toIntOrNull() ?: 30,
            jmxInterval = getProperty("polling.jmxInterval", "10").toIntOrNull() ?: 10
        ),
        loki = LokiConfig(
            url = getProperty("loki.url", "http://127.0.0.1:3100"),
            nodeLabel = getProperty("loki.nodeLabel", "nodeLabel")
        )
    )
}

private fun AppConfig.toProperties(): Properties {
    val props = Properties()
    props.setProperty("nodes.count", nodes.size.toString())
    nodes.forEachIndexed { i, node ->
        props.setProperty("nodes.$i.id", node.id)
        props.setProperty("nodes.$i.host", node.host)
        props.setProperty("nodes.$i.cqlPort", node.cqlPort.toString())
        props.setProperty("nodes.$i.jmxPort", node.jmxPort.toString())
    }
    props.setProperty("polling.cqlInterval", polling.cqlInterval.toString())
    props.setProperty("polling.jmxInterval", polling.jmxInterval.toString())
    props.setProperty("loki.url", loki.url)
    props.setProperty("loki.nodeLabel", loki.nodeLabel)
    return props
}
