package dev.renakoni.voicebox

/**
 * Fork-specific app links. Runtime bridge and model downloads still use the upstream release assets.
 */
internal object AppRepository {
    const val repository = "XukuFuku/VoiceBag"
    const val projectUrl = "https://github.com/$repository"
    const val releasesUrl = "$projectUrl/releases"

    fun matchesReleaseTag(tag: String, version: String): Boolean =
        tag == "v$version" || tag == "v$version-openai"

    fun checksumLinePattern(version: String): Regex =
        Regex("([0-9a-fA-F]{64})[ \\t]+\\*?((?:Voicebox|VoiceBag)-${Regex.escape(version)}-arm64(?:-openai)?\\.apk)")
}
