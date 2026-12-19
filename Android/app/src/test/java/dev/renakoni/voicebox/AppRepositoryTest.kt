package dev.renakoni.voicebox

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppRepositoryTest {
    @Test
    fun aboutLinksPointAtTheFork() {
        assertEquals("XukuFuku/VoiceBag", AppRepository.repository)
        assertEquals("https://github.com/XukuFuku/VoiceBag", AppRepository.projectUrl)
        assertEquals("https://github.com/XukuFuku/VoiceBag/releases", AppRepository.releasesUrl)
    }

    @Test
    fun releaseTagsAcceptForkNames() {
        assertTrue(AppRepository.matchesReleaseTag("v1.3.1.6-openai", "1.3.1.6"))
        assertTrue(AppRepository.matchesReleaseTag("v1.3.1.6", "1.3.1.6"))
        assertFalse(AppRepository.matchesReleaseTag("v1.3.1.6-other", "1.3.1.6"))
        assertFalse(AppRepository.matchesReleaseTag("v1.3.1.6-openai", "1.3.1.5"))
    }

    @Test
    fun checksumPatternMatchesForkApkNames() {
        val hash = "0123456789abcdef".repeat(4)
        val pattern = AppRepository.checksumLinePattern("1.3.1.6")
        val openAi = pattern.matchEntire("$hash  VoiceBag-1.3.1.6-arm64-openai.apk")
        assertNotNull(openAi)
        assertEquals("VoiceBag-1.3.1.6-arm64-openai.apk", openAi?.groupValues?.get(2))
        val plain = pattern.matchEntire("$hash  VoiceBag-1.3.1.6-arm64.apk")
        assertEquals("VoiceBag-1.3.1.6-arm64.apk", plain?.groupValues?.get(2))
        assertNull(pattern.matchEntire("$hash  VoiceBag-1.3.1.6-arm64-other.apk"))
        assertNull(pattern.matchEntire("$hash  VoiceBag-1.3.1.7-arm64-openai.apk"))
    }
}
