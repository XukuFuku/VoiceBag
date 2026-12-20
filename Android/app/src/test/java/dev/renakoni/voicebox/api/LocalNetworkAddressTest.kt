package dev.renakoni.voicebox.api

import java.net.Inet4Address
import java.net.InetAddress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LocalNetworkAddressTest {
    private fun ipv4(value: String): Inet4Address = InetAddress.getByName(value) as Inet4Address

    @Test
    fun prefersWifiOverCellularAndVpnInterfaces() {
        val result = bestLocalIpv4(
            listOf(
                "rmnet_data0" to ipv4("10.0.0.5"),
                "tun0" to ipv4("10.8.0.2"),
                "wlan0" to ipv4("192.168.1.20"),
            ),
        )
        assertEquals("192.168.1.20", result)
    }

    @Test
    fun usesHotspotAddressWhenWifiIsNotAvailable() {
        val result = bestLocalIpv4(
            listOf(
                "rmnet_data0" to ipv4("10.0.0.5"),
                "swlan0" to ipv4("192.168.43.1"),
            ),
        )
        assertEquals("192.168.43.1", result)
    }

    @Test
    fun returnsNullWithoutAUsableLanInterface() {
        val result = bestLocalIpv4(
            listOf(
                "rmnet_data0" to ipv4("10.0.0.5"),
                "tun0" to ipv4("10.8.0.2"),
                "wlan0" to ipv4("127.0.0.1"),
                "eth0" to ipv4("169.254.10.20"),
            ),
        )
        assertNull(result)
    }

    @Test
    fun keepsUnknownUsableInterfacesAsFallback() {
        val result = bestLocalIpv4(listOf("lan0" to ipv4("192.168.10.8")))
        assertEquals("192.168.10.8", result)
    }
}
