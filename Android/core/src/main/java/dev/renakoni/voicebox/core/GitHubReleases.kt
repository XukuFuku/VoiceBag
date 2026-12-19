package dev.renakoni.voicebox.core

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

object GitHubReleases {
    /** Upstream repository that publishes bridge and runtime release assets. */
    const val repository = "Renakoni/VoiceBag"
    const val projectUrl = "https://github.com/$repository"
    const val releasesUrl = "$projectUrl/releases"

    internal fun published(): List<JSONObject> = try {
        githubPublished()
    } catch (error: Exception) {
        val items = JSONArray(indexText("${DownloadSources.cnbIndex}/bridges.json"))
        List(items.length()) { items.getJSONObject(it) }
    }

    private fun githubPublished(): List<JSONObject> = buildList {
        var page = 1
        do {
            val items = JSONArray(indexText("https://api.github.com/repos/$repository/releases?per_page=50&page=${page++}"))
            for (i in 0 until items.length()) {
                val release = items.getJSONObject(i)
                if (!release.optBoolean("draft") && !release.optBoolean("prerelease")) add(release)
            }
        } while (items.length() == 50)
    }

    fun latestTag(repository: String = this.repository): String? {
        val repositoryReleasesUrl = "https://github.com/$repository/releases"
        return request("$repositoryReleasesUrl/latest", "HEAD", followRedirects = false, timeout = 4_000) { connection ->
            val status = connection.responseCode
            if (status == HttpURLConnection.HTTP_NOT_FOUND) return@request null
            check(status in 300..399) { "HTTP $status from ${connection.url.host}" }
            val releaseUrl = URL(connection.url, checkNotNull(connection.getHeaderField("Location"))).toExternalForm()
            if (releaseUrl == repositoryReleasesUrl) null else {
                val prefix = "$repositoryReleasesUrl/tag/"
                check(releaseUrl.startsWith(prefix)) { "Unexpected latest release URL" }
                releaseUrl.removePrefix(prefix)
            }
        }
    }

    fun size(url: String): Long = request(url, "HEAD") {
        checkResponse(it)
        it.contentLengthLong.also { length -> check(length > 0) { "Missing download size" } }
    }

    fun releaseNotesHtml(tag: String, repository: String = this.repository): String? {
        val release = JSONObject(text("https://api.github.com/repos/$repository/releases/tags/$tag", "application/vnd.github.html+json"))
        return if (release.isNull("body_html")) null else release.getString("body_html")
    }

    fun text(url: String): String = text(url, null)

    fun indexText(url: String): String = text(url, null, 4_000)

    private fun text(url: String, accept: String?, timeout: Int = 10_000): String = request(url, timeout = timeout) {
        if (accept != null) it.setRequestProperty("Accept", accept)
        checkResponse(it)
        it.inputStream.bufferedReader(Charsets.UTF_8).use { reader -> reader.readText() }
    }

    private fun checkResponse(connection: HttpURLConnection) {
        check(connection.responseCode == HttpURLConnection.HTTP_OK) { "HTTP ${connection.responseCode} from ${connection.url.host}" }
    }

    private fun <T> request(url: String, method: String = "GET", followRedirects: Boolean = true, timeout: Int = 10_000,
        read: (HttpURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = timeout
            connection.readTimeout = timeout
            connection.useCaches = false
            connection.requestMethod = method
            connection.instanceFollowRedirects = followRedirects
            connection.setRequestProperty("User-Agent", "VoiceBag/${BuildConfig.VERSION_NAME}")
            return read(connection)
        } finally {
            connection.disconnect()
        }
    }
}
