package dev.renakoni.voicebox.api

import java.net.InetAddress
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

internal fun isAuthorizedApiRequest(
    clientAddress: InetAddress,
    headers: Map<String, String>,
    requiredApiKey: String,
): Boolean {
    // Calls arriving over loopback are always trusted, even when LAN access and an API key are enabled.
    if (clientAddress.isLoopbackAddress) return true
    val expected = requiredApiKey.trim()
    if (expected.isEmpty()) return true
    val provided = bearerApiKey(headers) ?: headers["x-api-key"]?.trim().orEmpty()
    if (provided.isEmpty()) return false
    return MessageDigest.isEqual(
        provided.toByteArray(StandardCharsets.UTF_8),
        expected.toByteArray(StandardCharsets.UTF_8),
    )
}

private fun bearerApiKey(headers: Map<String, String>): String? {
    val authorization = headers["authorization"]?.trim() ?: return null
    if (!authorization.startsWith("Bearer ", ignoreCase = true)) return null
    return authorization.substring(7).trim().takeIf { it.isNotEmpty() }
}
