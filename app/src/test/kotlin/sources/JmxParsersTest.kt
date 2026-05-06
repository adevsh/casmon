package sources

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class JmxParsersTest {

    // Cassandra 5 getAllEndpointStates() returns named application states (STATUS, SCHEMA, etc.)
    // This fixture matches the actual format from a 3-node Docker compose cluster.
    private val threeNodeGossip = """
/172.18.0.2
  generation:1714500000
  heartbeat:1234
  STATUS:4:NORMAL,-9223372036854775808
  SCHEMA:3:a1b2c3d4-e5f6-7890-abcd-ef1234567890
  LOAD:5:1048576.0
  RELEASE_VERSION:4:5.0.0
/172.18.0.3
  generation:1714500001
  heartbeat:5678
  STATUS:4:NORMAL,-4611686018427387904
  SCHEMA:3:a1b2c3d4-e5f6-7890-abcd-ef1234567890
  LOAD:5:2097152.0
  RELEASE_VERSION:4:5.0.0
/172.18.0.4
  generation:1714500002
  heartbeat:9012
  STATUS:4:NORMAL,4611686018427387903
  SCHEMA:3:a1b2c3d4-e5f6-7890-abcd-ef1234567890
  LOAD:5:3145728.0
  RELEASE_VERSION:4:5.0.0
""".trimIndent()

    @Test
    fun `parses three-node gossip into three NodeGossip entries`() {
        val result = JmxSource.parseEndpointStates(threeNodeGossip)
        assertEquals(3, result.size, "Expected 3 gossip entries, got ${result.size}")
    }

    @Test
    fun `extracts correct IP addresses`() {
        val result = JmxSource.parseEndpointStates(threeNodeGossip)
        val addresses = result.map { it.address }.toSet()
        assertTrue("172.18.0.2" in addresses, "Missing 172.18.0.2 in $addresses")
        assertTrue("172.18.0.3" in addresses, "Missing 172.18.0.3 in $addresses")
        assertTrue("172.18.0.4" in addresses, "Missing 172.18.0.4 in $addresses")
    }

    @Test
    fun `extracts NORMAL status for all nodes`() {
        val result = JmxSource.parseEndpointStates(threeNodeGossip)
        result.forEach { gossip ->
            assertEquals(
                "NORMAL", gossip.status,
                "Expected NORMAL status for ${gossip.address} but got '${gossip.status}'"
            )
        }
    }

    @Test
    fun `blank input returns empty list`() {
        assertTrue(JmxSource.parseEndpointStates("").isEmpty())
        assertTrue(JmxSource.parseEndpointStates("   ").isEmpty())
        assertTrue(JmxSource.parseEndpointStates("\n\n\n").isEmpty())
    }

    @Test
    fun `single-node gossip with port in address strips the port`() {
        val single = """
/192.168.1.10:7000
  generation:100
  heartbeat:1
  STATUS:1:NORMAL,-1
  SCHEMA:1:cafe1234-dead-beef-0000-000000000000
""".trimIndent()
        val result = JmxSource.parseEndpointStates(single)
        assertEquals(1, result.size)
        assertEquals("192.168.1.10", result.first().address)
        assertEquals("NORMAL", result.first().status)
    }

    @Test
    fun `extracts schema version`() {
        val schemaId = "a1b2c3d4-e5f6-7890-abcd-ef1234567890"
        val result = JmxSource.parseEndpointStates(threeNodeGossip)
        result.forEach { gossip ->
            assertEquals(schemaId, gossip.schemaVersion, "Schema version mismatch for ${gossip.address}")
        }
    }
}
