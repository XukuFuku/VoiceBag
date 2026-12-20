package dev.renakoni.voicebox.api

import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Collections
import java.util.Locale

internal fun localIpv4Address(): String? = runCatching {
    val interfaces = NetworkInterface.getNetworkInterfaces()?.let { Collections.list(it) }.orEmpty()
    val candidates = interfaces.flatMap { network ->
        if (!network.isUp || network.isLoopback || network.isVirtual) {
            emptyList()
        } else {
            Collections.list(network.inetAddresses).mapNotNull { address ->
                (address as? Inet4Address)?.let { network.name to it }
            }
        }
    }
    bestLocalIpv4(candidates)
}.getOrNull()

internal fun bestLocalIpv4(candidates: List<Pair<String, Inet4Address>>): String? =
    candidates.asSequence()
        .mapNotNull { (name, address) ->
            if (address.isLoopbackAddress || address.isLinkLocalAddress || address.isAnyLocalAddress) {
                return@mapNotNull null
            }
            val rank = interfaceRank(name) ?: return@mapNotNull null
            val hostAddress = address.hostAddress ?: return@mapNotNull null
            Triple(rank, name, hostAddress)
        }
        .sortedWith(compareBy<Triple<Int, String, String>>({ it.first }, { it.second }, { it.third }))
        .map { it.third }
        .firstOrNull()

private fun interfaceRank(name: String): Int? {
    val normalized = name.lowercase(Locale.ROOT)
    return when {
        normalized.startsWith("wlan") || normalized.startsWith("wifi") || normalized.startsWith("eth") -> 0
        normalized.startsWith("swlan") || normalized.startsWith("ap") || normalized.startsWith("softap") ||
            normalized.startsWith("usb") || normalized.startsWith("rndis") -> 1
        normalized.startsWith("rmnet") || normalized.startsWith("ccmni") || normalized.startsWith("wwan") ||
            normalized.startsWith("pdp") || normalized.startsWith("tun") || normalized.startsWith("ppp") ||
            normalized.startsWith("ipsec") || normalized.startsWith("wg") -> null
        else -> 2
    }
}
