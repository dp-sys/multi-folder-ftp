package io.github.dp_sys.multifolderftp

import java.net.Inet4Address
import java.net.InetAddress
import java.util.Locale

internal data class NetworkAddressCandidate(
    val interfaceName: String,
    val address: InetAddress
)

internal object PrimaryNetworkAddressSelector {
    fun select(candidates: List<NetworkAddressCandidate>): NetworkAddressCandidate? =
        candidates.asSequence()
            .filter(::isPrimaryCandidate)
            .sortedWith(
                compareBy<NetworkAddressCandidate> { priority(it) }
                    .thenBy { it.interfaceName.lowercase(Locale.ROOT) }
                    .thenBy { it.address.hostAddress.orEmpty() }
            )
            .firstOrNull()

    private fun isPrimaryCandidate(candidate: NetworkAddressCandidate): Boolean {
        val interfaceName = candidate.interfaceName.lowercase(Locale.ROOT)
        if (interfaceName.startsWith("dummy") || interfaceName.startsWith("sipa")) return false
        val address = candidate.address
        return address is Inet4Address &&
            !address.isAnyLocalAddress &&
            !address.isLoopbackAddress &&
            !address.isLinkLocalAddress &&
            !address.isMulticastAddress
    }

    private fun priority(candidate: NetworkAddressCandidate): Int {
        val interfaceName = candidate.interfaceName.lowercase(Locale.ROOT)
        return when {
            interfaceName.startsWith("wlan") && isPrivateIPv4(candidate.address) -> 0
            interfaceName.startsWith("eth") ||
                interfaceName.startsWith("ap") ||
                interfaceName.startsWith("rndis") -> 1
            else -> 2
        }
    }

    private fun isPrivateIPv4(address: InetAddress): Boolean {
        val octets = address.address.map { it.toInt() and 0xff }
        return octets.size == 4 && (
            octets[0] == 10 ||
                (octets[0] == 192 && octets[1] == 168) ||
                (octets[0] == 172 && octets[1] in 16..31)
            )
    }
}
