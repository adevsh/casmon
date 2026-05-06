package config

// Purpose: Defines strongly-typed app configuration models loaded from properties.

data class AppConfig(
    val nodes: List<NodeConfig>,
    val polling: PollingConfig = PollingConfig(),
    val loki: LokiConfig = LokiConfig()
)

data class NodeConfig(
    val id: String,
    val host: String,
    val cqlPort: Int = 9042,
    val jmxPort: Int = 7199
)

data class PollingConfig(
    val cqlInterval: Int = 30,
    val jmxInterval: Int = 10
)

data class LokiConfig(
    val url: String = "http://127.0.0.1:3100",
    val nodeLabel: String = "nodeLabel"
)
