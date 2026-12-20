package dev.renakoni.voicebox.api

import java.net.InetAddress
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalHttpApiAuthTest {
    private val lanAddress = InetAddress.getByName("192.168.1.10")
    private val loopbackAddress = InetAddress.getByName("127.0.0.1")

    @Test
    fun loopbackRequestsAreAlwaysAuthorized() {
        assertTrue(isAuthorizedApiRequest(loopbackAddress, emptyMap(), "secret-key"))
        assertTrue(isAuthorizedApiRequest(loopbackAddress, emptyMap(), ""))
        assertTrue(isAuthorizedApiRequest(loopbackAddress, mapOf("authorization" to "Bearer wrong"), "secret-key"))
    }

    @Test
    fun lanRequestsAcceptMatchingBearerOrApiKeyHeader() {
        assertTrue(isAuthorizedApiRequest(lanAddress, mapOf("authorization" to "Bearer secret-key"), "secret-key"))
        assertTrue(isAuthorizedApiRequest(lanAddress, mapOf("authorization" to "bearer secret-key"), "secret-key"))
        assertTrue(isAuthorizedApiRequest(lanAddress, mapOf("x-api-key" to "secret-key"), "secret-key"))
    }

    @Test
    fun lanRequestsWithoutTheCorrectKeyAreRejected() {
        assertFalse(isAuthorizedApiRequest(lanAddress, emptyMap(), "secret-key"))
        assertFalse(isAuthorizedApiRequest(lanAddress, mapOf("authorization" to "Bearer wrong"), "secret-key"))
        assertFalse(isAuthorizedApiRequest(lanAddress, mapOf("authorization" to "Basic secret-key"), "secret-key"))
        assertFalse(isAuthorizedApiRequest(lanAddress, mapOf("x-api-key" to "wrong"), "secret-key"))
    }

    @Test
    fun blankKeyDisablesAuthenticationForLanClients() {
        assertTrue(isAuthorizedApiRequest(lanAddress, emptyMap(), ""))
        assertTrue(isAuthorizedApiRequest(lanAddress, emptyMap(), "   "))
    }
}
