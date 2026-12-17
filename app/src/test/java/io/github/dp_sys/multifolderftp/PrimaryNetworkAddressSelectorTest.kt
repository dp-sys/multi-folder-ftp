package io.github.dp_sys.multifolderftp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.net.InetAddress

class PrimaryNetworkAddressSelectorTest {
    @Test
    fun prefersPrivateWifiOverHotspotAndOtherInterfaces() {
        val selected = PrimaryNetworkAddressSelector.select(
            listOf(
                candidate("tun0", "10.1.0.2"),
                candidate("ap0", "192.168.43.1"),
                candidate("wlan2", "172.31.8.9"),
                candidate("wlan0", "8.8.8.8")
            )
        )

        assertEquals("wlan2", selected?.interfaceName)
        assertEquals("172.31.8.9", selected?.address?.hostAddress)
    }

    @Test
    fun prefersHotspotOrEthernetBeforeOtherIpv4Addresses() {
        val selected = PrimaryNetworkAddressSelector.select(
            listOf(
                candidate("tun0", "10.1.0.2"),
                candidate("eth0", "192.168.1.20")
            )
        )

        assertEquals("eth0", selected?.interfaceName)
    }

    @Test
    fun fallsBackToAnyValidIpv4Address() {
        val selected = PrimaryNetworkAddressSelector.select(
            listOf(candidate("rmnet0", "10.30.22.232"))
        )

        assertEquals("10.30.22.232", selected?.address?.hostAddress)
    }

    @Test
    fun excludesDummySipaLoopbackAndIpv6FromThePrimaryChoice() {
        val selected = PrimaryNetworkAddressSelector.select(
            listOf(
                candidate("dummy0", "10.0.0.2"),
                candidate("sipa_eth0", "192.168.1.20"),
                candidate("wlan0", "127.0.0.1"),
                candidate("wlan0", "fe80::1"),
                candidate("wlan0", "10.0.0.8")
            )
        )

        assertEquals("10.0.0.8", selected?.address?.hostAddress)
    }

    @Test
    fun returnsNullWhenThereIsNoUsableIpv4Address() {
        assertNull(
            PrimaryNetworkAddressSelector.select(
                listOf(
                    candidate("wlan0", "fe80::1"),
                    candidate("lo", "127.0.0.1"),
                    candidate("dummy0", "10.0.0.2")
                )
            )
        )
    }

    private fun candidate(interfaceName: String, address: String) =
        NetworkAddressCandidate(interfaceName, InetAddress.getByName(address))
}
