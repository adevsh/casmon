package config

import config.AppConfig
import config.LokiConfig
import config.NodeConfig
import config.PollingConfig
import java.nio.file.Files
import java.util.Properties
import kotlin.io.path.deleteIfExists
import kotlin.io.path.inputStream
import kotlin.io.path.writeText
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class ConfigLoaderTest {
    @AfterTest
    fun cleanupOverride() {
        ConfigLoader.configPathOverride = null
    }

    @Test
    fun `save delete file reload stays equal for default config`() {
        val tempDir = Files.createTempDirectory("casmon-config-test")
        val configFile = tempDir.resolve("casmon.properties")
        ConfigLoader.configPathOverride = configFile

        val defaultConfig = ConfigLoader.load()
        ConfigLoader.save(defaultConfig)
        configFile.deleteIfExists()

        val reloaded = ConfigLoader.load()
        assertEquals(defaultConfig, reloaded)
    }

    @Test
    fun `save writes correct indexed node keys to file`() {
        val tempDir = Files.createTempDirectory("casmon-config-test")
        val configFile = tempDir.resolve("casmon.properties")
        ConfigLoader.configPathOverride = configFile

        val config = AppConfig(
            nodes = listOf(
                NodeConfig(id = "cassandra-1", host = "10.0.0.1", cqlPort = 9042, jmxPort = 7199),
                NodeConfig(id = "cassandra-2", host = "10.0.0.2", cqlPort = 9043, jmxPort = 7200),
                NodeConfig(id = "cassandra-3", host = "10.0.0.3", cqlPort = 9044, jmxPort = 7201),
            ),
            polling = PollingConfig(cqlInterval = 30, jmxInterval = 10),
            loki = LokiConfig(url = "http://127.0.0.1:3100", nodeLabel = "nodeLabel"),
        )
        ConfigLoader.save(config)

        val props = Properties()
        configFile.inputStream().use(props::load)

        assertEquals("3", props.getProperty("nodes.count"))
        assertEquals("cassandra-1", props.getProperty("nodes.0.id"))
        assertEquals("10.0.0.1", props.getProperty("nodes.0.host"))
        assertEquals("cassandra-2", props.getProperty("nodes.1.id"))
        assertEquals("10.0.0.2", props.getProperty("nodes.1.host"))
        assertEquals("cassandra-3", props.getProperty("nodes.2.id"))
        assertEquals("10.0.0.3", props.getProperty("nodes.2.host"))
        assertEquals("9043", props.getProperty("nodes.1.cqlPort"))
        assertEquals("7201", props.getProperty("nodes.2.jmxPort"))
    }

    @Test
    fun `missing optional keys fall back to defaults`() {
        val tempDir = Files.createTempDirectory("casmon-config-test")
        val configFile = tempDir.resolve("casmon.properties")
        ConfigLoader.configPathOverride = configFile
        configFile.writeText(
            """
            nodes.count=1
            nodes.0.id=n1
            nodes.0.host=10.0.0.1
            """.trimIndent()
        )

        val config = ConfigLoader.load()
        assertEquals(9042, config.nodes.single().cqlPort)
        assertEquals(7199, config.nodes.single().jmxPort)
        assertEquals(30, config.polling.cqlInterval)
        assertEquals(10, config.polling.jmxInterval)
        assertEquals("http://127.0.0.1:3100", config.loki.url)
        assertEquals("nodeLabel", config.loki.nodeLabel)
    }
}
