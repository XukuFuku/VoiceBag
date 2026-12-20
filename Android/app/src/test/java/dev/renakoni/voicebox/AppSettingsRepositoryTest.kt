package dev.renakoni.voicebox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppSettingsRepositoryTest {
    private class FakeStorage : AppSettingsRepository.Storage {
        private val values = mutableMapOf<String, Any>()

        override fun getString(key: String, defaultValue: String): String =
            values[key] as? String ?: defaultValue

        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            values[key] as? Boolean ?: defaultValue

        override fun getInt(key: String, defaultValue: Int): Int =
            values[key] as? Int ?: defaultValue

        override fun putString(key: String, value: String) {
            values[key] = value
        }

        override fun putBoolean(key: String, value: Boolean) {
            values[key] = value
        }

        override fun putInt(key: String, value: Int) {
            values[key] = value
        }
    }

    @Test
    fun lanAccessDefaultsOffAndPersistsAcrossRepositoryInstances() {
        val storage = FakeStorage()
        val settings = AppSettingsRepository(storage)
        assertFalse(settings.apiAllowLan)

        settings.apiAllowLan = true
        assertTrue(settings.apiAllowLan)
        assertTrue(AppSettingsRepository(storage).apiAllowLan)

        settings.apiAllowLan = false
        assertFalse(settings.apiAllowLan)
    }

    @Test
    fun apiKeyIsOnlyEffectiveWhileLanAccessIsEnabled() {
        val storage = FakeStorage()
        val settings = AppSettingsRepository(storage)
        assertEquals("", settings.apiKey)
        assertEquals("", settings.effectiveApiKey)

        settings.apiKey = "  secret-key  "
        assertEquals("  secret-key  ", settings.apiKey)
        assertEquals("", settings.effectiveApiKey)

        settings.apiAllowLan = true
        assertEquals("secret-key", settings.effectiveApiKey)

        val reloaded = AppSettingsRepository(storage)
        assertEquals("  secret-key  ", reloaded.apiKey)
        assertEquals("secret-key", reloaded.effectiveApiKey)

        reloaded.apiKey = "   "
        assertEquals("", reloaded.effectiveApiKey)
    }
}
