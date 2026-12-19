package dev.renakoni.voicebox.studio

import dev.renakoni.voicebox.bridge.ModelRef
import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

internal fun defaultVoiceId(ref: ModelRef): String =
    "default:${ref.backendId}/${ref.variant}/${ref.modelId}"

data class StudioVoice(
    val id: String,
    val name: String,
    val model: ModelRef,
    val audioPath: String,
    val audioName: String,
    val transcript: String,
    val durationMs: Long = 0,
    val builtIn: Boolean = false,
    val referenceLanguage: String = "auto",
    val avatarPath: String = "",
    val communityPreset: Boolean = false,
    val updatedAt: Long = 0,
)

internal data class CommunityReferenceLink(val bundleId: String, val path: String?)

data class StudioOutput(
    val path: String,
    val voiceName: String,
    val text: String,
    val durationMs: Long,
)

/** User-authored voices live outside the engine's disposable feature cache. */
class StudioStore(context: Context) {
    private val preferences = context.getSharedPreferences("voice_studio", Context.MODE_PRIVATE)

    var selectedId: String
        get() = preferences.getString("selected_voice", "").orEmpty()
        set(value) { preferences.edit().putString("selected_voice", value).apply() }
    var text: String
        get() = preferences.getString("text", "").orEmpty()
        set(value) { preferences.edit().putString("text", value).apply() }

    fun outputLanguage(backendId: String) = preferences.getString("language/$backendId", null)
    fun saveLanguage(backendId: String, language: String) {
        preferences.edit().putString("language/$backendId", language).apply()
    }

    fun voicePreset(ref: ModelRef): String? = preferences.getString("voice_preset/${ref.backendId}/${ref.variant}/${ref.modelId}", null)

    fun saveVoicePreset(ref: ModelRef, preset: String?) {
        preferences.edit().putString("voice_preset/${ref.backendId}/${ref.variant}/${ref.modelId}", preset).apply()
    }

    fun options(backendId: String): Map<String, String> {
        val data = JSONObject(preferences.getString("options/$backendId", null) ?: "{}")
        return data.keys().asSequence().associateWith { data.getString(it) }
    }

    fun saveOptions(backendId: String, values: Map<String, String>) {
        preferences.edit().putString("options/$backendId", JSONObject(values).toString()).apply()
    }

    fun voices(): List<StudioVoice> {
        val array = JSONArray(preferences.getString("voices", "[]"))
        return List(array.length()) { index ->
            val item = array.getJSONObject(index)
            StudioVoice(item.getString("id"), item.getString("name"),
                ModelRef(item.getString("backend"), item.getString("variant"), item.getString("model")),
                item.getString("audio"), item.getString("audioName"), item.getString("transcript"),
                item.getLong("duration"), referenceLanguage = item.getString("referenceLanguage"),
                communityPreset = item.optBoolean("communityPreset"), updatedAt = item.optLong("updatedAt", 0L))
        }
    }

    fun save(voices: List<StudioVoice>) {
        val array = JSONArray()
        voices.forEach { voice ->
            array.put(JSONObject().put("id", voice.id).put("name", voice.name)
                .put("backend", voice.model.backendId).put("variant", voice.model.variant)
                .put("model", voice.model.modelId).put("audio", voice.audioPath)
                .put("audioName", voice.audioName).put("transcript", voice.transcript)
                .put("duration", voice.durationMs).put("referenceLanguage", voice.referenceLanguage)
                .put("updatedAt", voice.updatedAt)
                .apply { if (voice.communityPreset) put("communityPreset", true) })
        }
        val previous = preferences.getString("voices", null)
        if (!preferences.edit().putString("voices", array.toString()).commit()) {
            // SharedPreferences updates its in-memory value even when the disk write fails.
            preferences.edit().putString("voices", previous).apply()
            error("Could not persist studio voices.")
        }
    }

    internal fun isDefaultVoiceHidden(id: String): Boolean =
        preferences.getBoolean("hidden_default/$id", false)

    /** Restores imported model voices after sync reinstalls their models. */
    internal fun clearDefaultVoiceHidden(ids: Collection<String>): Boolean {
        val keys = ids.map { "hidden_default/$it" }.distinct().filter { preferences.contains(it) }
        if (keys.isEmpty()) return false
        val editor = preferences.edit()
        keys.forEach { editor.remove(it) }
        return editor.commit()
    }

    internal fun deleteVoice(voice: StudioVoice) {
        if (!voice.builtIn) {
            save(voices().filterNot { it.id == voice.id })
            return
        }
        val key = "hidden_default/${voice.id}"
        if (!preferences.edit().putBoolean(key, true).commit()) {
            preferences.edit().remove(key).apply()
            error("Could not hide the default voice.")
        }
    }

    internal fun communityReferenceLink(voiceId: String): CommunityReferenceLink? =
        preferences.getString("community_reference/$voiceId", null)?.let { raw ->
            runCatching {
                val link = JSONObject(raw)
                CommunityReferenceLink(link.getString("bundle"), link.optString("path").ifEmpty { null })
            }.getOrNull()
        }

    internal fun saveCommunityReferenceLink(voiceId: String, link: CommunityReferenceLink) {
        val value = JSONObject().put("bundle", link.bundleId).put("path", link.path.orEmpty())
        preferences.edit().putString("community_reference/$voiceId", value.toString()).apply()
    }

    internal fun releaseCommunityReferenceLink(voiceId: String): String? {
        val bundle = communityReferenceLink(voiceId)?.bundleId
        preferences.edit().remove("community_reference/$voiceId").apply()
        return bundle?.takeUnless(::usesCommunityReferenceBundle)
    }

    internal fun usesCommunityReferenceBundle(bundle: String) = preferences.all.keys.asSequence()
        .filter { it.startsWith("community_reference/") }
        .any { communityReferenceLink(it.removePrefix("community_reference/"))?.bundleId == bundle }

    var output: StudioOutput?
        get() = preferences.getString("output", null)?.let { raw ->
            val item = JSONObject(raw)
            StudioOutput(item.getString("path"), item.getString("voice"), item.getString("text"),
                item.getLong("duration"))
        }
        set(value) {
            val json = value?.let { JSONObject().put("path", it.path).put("voice", it.voiceName)
                .put("text", it.text).put("duration", it.durationMs).toString() }
            preferences.edit().putString("output", json).apply()
        }
}
