package dev.renakoni.voicebox

import android.content.Context

class AppSettingsRepository(
    private val storage: Storage,
    private val webDavStorage: Storage = storage,
) {
    constructor(context: Context) : this(
        SharedPreferencesStorage(
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE),
        ),
        SharedPreferencesStorage(
            context.getSharedPreferences(WEBDAV_PREFERENCES_NAME, Context.MODE_PRIVATE),
        ),
    ) {
        if (storage.getString(KEY_ACCELERATION_MODE, "").isEmpty()) {
            val studio = context.getSharedPreferences("voice_studio", Context.MODE_PRIVATE)
            accelerationMode = when {
                !studio.getBoolean("gpu", true) -> AccelerationMode.OFF
                storage.getBoolean("device_acceleration", true) -> AccelerationMode.GPU_NPU
                else -> AccelerationMode.GPU
            }
        }
    }

    enum class AccelerationMode { OFF, GPU, GPU_NPU }

    enum class ThemeMode(
        val storageValue: String,
    ) {
        SYSTEM("system"),
        LIGHT("light"),
        DARK("dark"),
    }

    enum class ApiBusyPolicy(val storageValue: String) {
        QUEUE("queue"),
        REJECT("reject"),
    }

    enum class WebDavPriority(val storageValue: String) {
        LOCAL("local"),
        CLOUD("cloud"),
        NEWEST("newest"),
        LOCAL_OVERWRITE("local_overwrite"),
    }

    interface Storage {
        fun getString(key: String, defaultValue: String): String
        fun getBoolean(key: String, defaultValue: Boolean): Boolean
        fun getInt(key: String, defaultValue: Int): Int
        fun putString(key: String, value: String)
        fun putBoolean(key: String, value: Boolean)
        fun putInt(key: String, value: Int)
    }

    var themeMode: ThemeMode
        get() = ThemeMode.entries.firstOrNull {
            it.storageValue == storage.getString(KEY_THEME_MODE, ThemeMode.SYSTEM.storageValue)
        } ?: ThemeMode.SYSTEM
        set(value) {
            storage.putString(KEY_THEME_MODE, value.storageValue)
        }

    var apiEnabled: Boolean
        get() = storage.getBoolean(KEY_API_ENABLED, false)
        set(value) {
            storage.putBoolean(KEY_API_ENABLED, value)
        }

    var apiAllowLan: Boolean
        get() = storage.getBoolean(KEY_API_ALLOW_LAN, false)
        set(value) {
            storage.putBoolean(KEY_API_ALLOW_LAN, value)
        }

    var apiKey: String
        get() = storage.getString(KEY_API_KEY, "")
        set(value) {
            storage.putString(KEY_API_KEY, value)
        }

    val effectiveApiKey: String
        get() = if (apiAllowLan) apiKey.trim() else ""

    var accelerationMode: AccelerationMode
        get() = AccelerationMode.valueOf(storage.getString(KEY_ACCELERATION_MODE, AccelerationMode.GPU_NPU.name))
        set(value) { storage.putString(KEY_ACCELERATION_MODE, value.name) }

    var apiPort: Int
        get() = storage.getInt(KEY_API_PORT, DEFAULT_API_PORT).coerceIn(MIN_API_PORT, MAX_API_PORT)
        set(value) {
            storage.putInt(KEY_API_PORT, value.coerceIn(MIN_API_PORT, MAX_API_PORT))
        }

    var apiBusyPolicy: ApiBusyPolicy
        get() = ApiBusyPolicy.entries.firstOrNull {
            it.storageValue == storage.getString(KEY_API_BUSY_POLICY, ApiBusyPolicy.QUEUE.storageValue)
        } ?: ApiBusyPolicy.QUEUE
        set(value) {
            storage.putString(KEY_API_BUSY_POLICY, value.storageValue)
        }

    var webDavEnabled: Boolean
        get() = webDavStorage.getBoolean(KEY_WEBDAV_ENABLED, false)
        set(value) {
            webDavStorage.putBoolean(KEY_WEBDAV_ENABLED, value)
        }

    var webDavCheckOnLaunch: Boolean
        get() = webDavStorage.getBoolean(KEY_WEBDAV_CHECK_ON_LAUNCH, true)
        set(value) {
            webDavStorage.putBoolean(KEY_WEBDAV_CHECK_ON_LAUNCH, value)
        }

    var webDavUrl: String
        get() = webDavStorage.getString(KEY_WEBDAV_URL, "")
        set(value) {
            webDavStorage.putString(KEY_WEBDAV_URL, value)
        }

    var webDavUsername: String
        get() = webDavStorage.getString(KEY_WEBDAV_USERNAME, "")
        set(value) {
            webDavStorage.putString(KEY_WEBDAV_USERNAME, value)
        }

    var webDavPassword: String
        get() = webDavStorage.getString(KEY_WEBDAV_PASSWORD, "")
        set(value) {
            webDavStorage.putString(KEY_WEBDAV_PASSWORD, value)
        }

    var webDavPriority: WebDavPriority
        get() = WebDavPriority.entries.firstOrNull {
            it.storageValue == webDavStorage.getString(KEY_WEBDAV_PRIORITY, WebDavPriority.LOCAL.storageValue)
        } ?: WebDavPriority.LOCAL
        set(value) {
            webDavStorage.putString(KEY_WEBDAV_PRIORITY, value.storageValue)
        }

    var webDavSyncComponents: Boolean
        get() = webDavStorage.getBoolean(KEY_WEBDAV_SYNC_COMPONENTS, false)
        set(value) {
            webDavStorage.putBoolean(KEY_WEBDAV_SYNC_COMPONENTS, value)
        }

    var webDavSyncBaseModels: Boolean
        get() = webDavStorage.getBoolean(KEY_WEBDAV_SYNC_BASE_MODELS, false)
        set(value) {
            webDavStorage.putBoolean(KEY_WEBDAV_SYNC_BASE_MODELS, value)
        }

    var webDavSyncVoices: Boolean
        get() = webDavStorage.getBoolean(KEY_WEBDAV_SYNC_VOICES, true)
        set(value) {
            webDavStorage.putBoolean(KEY_WEBDAV_SYNC_VOICES, value)
        }

    var webDavSyncModels: Boolean
        get() = webDavStorage.getBoolean(KEY_WEBDAV_SYNC_MODELS, true)
        set(value) {
            webDavStorage.putBoolean(KEY_WEBDAV_SYNC_MODELS, value)
        }

    var t2sCpuThreads: Int
        get() = cpuThreadSetting(KEY_T2S_CPU_THREADS)
        set(value) {
            storage.putInt(KEY_T2S_CPU_THREADS, value.coerceAtLeast(AUTO_CPU_THREADS))
        }

    var vocoderCpuThreads: Int
        get() = cpuThreadSetting(KEY_VOCODER_CPU_THREADS)
        set(value) {
            storage.putInt(KEY_VOCODER_CPU_THREADS, value.coerceAtLeast(AUTO_CPU_THREADS))
        }

    private fun cpuThreadSetting(key: String): Int =
        storage.getInt(key, AUTO_CPU_THREADS).coerceAtLeast(AUTO_CPU_THREADS)

    private class SharedPreferencesStorage(
        private val preferences: android.content.SharedPreferences,
    ) : Storage {
        override fun getString(key: String, defaultValue: String): String =
            preferences.getString(key, defaultValue) ?: defaultValue

        override fun getBoolean(key: String, defaultValue: Boolean): Boolean =
            preferences.getBoolean(key, defaultValue)

        override fun getInt(key: String, defaultValue: Int): Int =
            preferences.getInt(key, defaultValue)

        override fun putString(key: String, value: String) {
            preferences.edit().putString(key, value).apply()
        }

        override fun putBoolean(key: String, value: Boolean) {
            preferences.edit().putBoolean(key, value).apply()
        }

        override fun putInt(key: String, value: Int) {
            preferences.edit().putInt(key, value).apply()
        }
    }

    companion object {
        private const val PREFERENCES_NAME = "voicebox_settings"
        private const val WEBDAV_PREFERENCES_NAME = "voicebox_webdav"
        private const val KEY_ACCELERATION_MODE = "acceleration_mode"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_API_ENABLED = "api_enabled"
        private const val KEY_API_ALLOW_LAN = "api_allow_lan"
        private const val KEY_API_KEY = "api_key"
        private const val KEY_API_PORT = "api_port"
        private const val KEY_API_BUSY_POLICY = "api_busy_policy"
        private const val KEY_WEBDAV_ENABLED = "webdav_enabled"
        private const val KEY_WEBDAV_CHECK_ON_LAUNCH = "webdav_check_on_launch"
        private const val KEY_WEBDAV_URL = "webdav_url"
        private const val KEY_WEBDAV_USERNAME = "webdav_username"
        private const val KEY_WEBDAV_PASSWORD = "webdav_password"
        private const val KEY_WEBDAV_PRIORITY = "webdav_priority"
        private const val KEY_WEBDAV_SYNC_COMPONENTS = "webdav_sync_components"
        private const val KEY_WEBDAV_SYNC_BASE_MODELS = "webdav_sync_base_models"
        private const val KEY_WEBDAV_SYNC_VOICES = "webdav_sync_voices"
        private const val KEY_WEBDAV_SYNC_MODELS = "webdav_sync_models"
        private const val KEY_T2S_CPU_THREADS = "t2s_cpu_threads"
        private const val KEY_VOCODER_CPU_THREADS = "vocoder_cpu_threads"
        private const val MIN_API_PORT = 1024
        private const val MAX_API_PORT = 65535
        const val AUTO_CPU_THREADS = 0
        const val DEFAULT_API_PORT = 16580
    }
}
