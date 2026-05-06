package ui.views

import config.AppConfig
import config.ConfigLoader
import config.LokiConfig
import config.NodeConfig
import config.PollingConfig
import java.nio.file.Files
import java.util.Properties
import kotlin.io.path.inputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class SettingsViewTest {

    @AfterTest
    fun cleanupOverride() {
        ConfigLoader.configPathOverride = null
    }

    @Test
    fun `validatePort accepts 1 to 65535 and rejects out of range or non numeric`() {
        assertEquals(1,     validatePort("1"))
        assertEquals(9042,  validatePort("9042"))
        assertEquals(65535, validatePort("65535"))
        assertNull(validatePort("0"))
        assertNull(validatePort("65536"))
        assertNull(validatePort("-1"))
        assertNull(validatePort(""))
        assertNull(validatePort("abc"))
        assertNull(validatePort("90.42"))
    }

    @Test
    fun `addNode appends NodeConfig to existing list`() {
        val initial = AppConfig(nodes = listOf(NodeConfig("n1", "10.0.0.1")))
        val updated = addNode(initial, NodeConfig("n2", "10.0.0.2"))
        assertEquals(2, updated.nodes.size)
        assertEquals("n2", updated.nodes[1].id)
    }

    @Test
    fun `removeNode filters by id`() {
        val initial = AppConfig(nodes = listOf(
            NodeConfig("n1", "10.0.0.1"),
            NodeConfig("n2", "10.0.0.2"),
            NodeConfig("n3", "10.0.0.3"),
        ))
        val updated = removeNode(initial, "n2")
        assertEquals(listOf("n1", "n3"), updated.nodes.map { it.id })
    }

    @Test
    fun `NodeFormState toNode rejects invalid input`() {
        assertNull(NodeFormState(id = "",  host = "h", cqlPort = "9042", jmxPort = "7199").toNode())
        assertNull(NodeFormState(id = "n", host = "",  cqlPort = "9042", jmxPort = "7199").toNode())
        assertNull(NodeFormState(id = "n", host = "h", cqlPort = "0",    jmxPort = "7199").toNode())
        assertNull(NodeFormState(id = "n", host = "h", cqlPort = "9042", jmxPort = "70000").toNode())
        assertNull(NodeFormState(id = "n", host = "h", cqlPort = "abc",  jmxPort = "7199").toNode())

        val node = NodeFormState(id = "n4", host = "10.0.0.4", cqlPort = "9043", jmxPort = "7200").toNode()
        assertNotNull(node)
        assertEquals(NodeConfig(id = "n4", host = "10.0.0.4", cqlPort = 9043, jmxPort = 7200), node)
    }

    @Test
    fun `NodeFormState toNode trims whitespace from id and host`() {
        val node = NodeFormState(id = "  n4  ", host = "  10.0.0.4  ", cqlPort = "9042", jmxPort = "7199").toNode()
        assertNotNull(node)
        assertEquals("n4", node.id)
        assertEquals("10.0.0.4", node.host)
    }

    @Test
    fun `addNode + ConfigLoader save writes correct indexed keys to file`() {
        val tempDir = Files.createTempDirectory("casmon-settings-test")
        val configFile = tempDir.resolve("casmon.properties")
        ConfigLoader.configPathOverride = configFile

        val initial = AppConfig(
            nodes = listOf(NodeConfig("cassandra-1", "10.0.0.1", cqlPort = 9042, jmxPort = 7199)),
            polling = PollingConfig(cqlInterval = 30, jmxInterval = 10),
            loki = LokiConfig(),
        )
        val updated = addNode(initial, NodeConfig("cassandra-2", "10.0.0.2", cqlPort = 9043, jmxPort = 7200))
        ConfigLoader.save(updated)

        val props = Properties()
        configFile.inputStream().use(props::load)

        assertEquals("2",             props.getProperty("nodes.count"))
        assertEquals("cassandra-1",   props.getProperty("nodes.0.id"))
        assertEquals("cassandra-2",   props.getProperty("nodes.1.id"))
        assertEquals("10.0.0.2",      props.getProperty("nodes.1.host"))
        assertEquals("9043",          props.getProperty("nodes.1.cqlPort"))
        assertEquals("7200",          props.getProperty("nodes.1.jmxPort"))
    }

    @Test
    fun `removeNode + save removes matching indexed keys from file`() {
        val tempDir = Files.createTempDirectory("casmon-settings-test")
        val configFile = tempDir.resolve("casmon.properties")
        ConfigLoader.configPathOverride = configFile

        val initial = AppConfig(
            nodes = listOf(
                NodeConfig("n1", "10.0.0.1"),
                NodeConfig("n2", "10.0.0.2"),
                NodeConfig("n3", "10.0.0.3"),
            ),
        )
        val updated = removeNode(initial, "n2")
        ConfigLoader.save(updated)

        val props = Properties()
        configFile.inputStream().use(props::load)

        assertEquals("2",  props.getProperty("nodes.count"))
        assertEquals("n1", props.getProperty("nodes.0.id"))
        assertEquals("n3", props.getProperty("nodes.1.id"))
        assertTrue(props.getProperty("nodes.2.id") == null || props.getProperty("nodes.2.id").isBlank() ||
                   !props.containsKey("nodes.2.id"))
    }
}
