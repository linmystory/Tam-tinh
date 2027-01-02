package com.docdoc.app

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.util.Locale

data class OnlineVoiceOption(
    val id: String,
    val label: String,
    val lang: String = "vi-VN"
)

/**
 * Cấu hình giọng đọc online thuần Android (thay thế www/online.js).
 * - Khóa API luôn mã hóa AES-256-GCM qua Android Keystore (SecureStore).
 * - Tự đếm ký tự theo tháng (yyyy-MM).
 * - Tải danh sách giọng Google Cloud / Azure bằng CronetHttpClient.
 */
class OnlineTtsConfig(
    context: Context,
    private val store: AppStore = AppStore(context),
    private val http: CronetHttpClient = CronetHttpClient(context)
) {
    private val keyCache = mutableMapOf<String, String>()

    fun setProvider(provider: String) {
        store.putString(KEY_PROVIDER, provider)
    }

    fun getProvider(): String = store.getString(KEY_PROVIDER, "")

    fun setVoice(provider: String, voiceId: String) {
        store.putString("online_voice_$provider", voiceId)
    }

    fun getVoice(provider: String): String = store.getString("online_voice_$provider", "")

    fun setLang(provider: String, lang: String) {
        val clean = lang.trim().takeIf { it in SUPPORTED_LANGS } ?: "vi-VN"
        store.putString("online_lang_$provider", clean)
    }

    fun getLang(provider: String): String =
        store.getString("online_lang_$provider", "vi-VN").takeIf { it in SUPPORTED_LANGS } ?: "vi-VN"

    fun setActiveMode(mode: String) {
        store.putString(KEY_ACTIVE_MODE, if (mode == "online") "online" else "offline")
    }

    fun getActiveMode(): String = store.getString(KEY_ACTIVE_MODE, "offline")

    fun isOnlineActive(): Boolean = getActiveMode() == "online" && buildConfig() != null

    fun setCacheMb(mb: Int) {
        store.putInt(KEY_CACHE_MB, mb.coerceIn(20, 2000))
    }

    fun getCacheMb(): Int = store.getInt(KEY_CACHE_MB, 200).coerceIn(20, 2000)

    fun setAzureRegion(region: String) {
        store.putString(KEY_AZURE_REGION, region.trim().lowercase(Locale.ROOT).ifEmpty { "southeastasia" })
    }

    fun getAzureRegion(): String = store.getString(KEY_AZURE_REGION, "southeastasia")

    fun setApiKey(provider: String, rawKey: String) {
        val clean = rawKey.trim()
        keyCache[provider] = clean
        val encrypted = SecureStore.encrypt(SecureStore.androidKey(), clean)
        store.putString("online_key_enc_$provider", encrypted)
    }

    fun getApiKey(provider: String): String {
        keyCache[provider]?.let { return it }
        val enc = store.getString("online_key_enc_$provider", "")
        if (enc.isBlank()) return ""
        val plain = SecureStore.decrypt(SecureStore.androidKey(), enc).orEmpty()
        keyCache[provider] = plain
        return plain
    }

    fun buildConfig(ignoreMode: Boolean = false): OnlineTts.Config? {
        if (!ignoreMode && getActiveMode() != "online") return null
        val provider = getProvider()
        if (provider.isBlank()) return null
        val key = getApiKey(provider)
        val voice = getVoice(provider)
        if (key.isBlank() || voice.isBlank()) return null
        return OnlineTts.Config(
            provider = provider,
            key = key,
            region = getAzureRegion(),
            voice = voice,
            lang = getLang(provider),
            cacheMb = getCacheMb()
        )
    }

    @Synchronized
    fun addUsageChars(count: Int) {
        if (count <= 0) return
        val ym = currentMonth()
        val savedMonth = store.getString(KEY_USAGE_MONTH, "")
        val current = if (savedMonth == ym) store.getInt(KEY_USAGE_CHARS, 0) else 0
        store.putString(KEY_USAGE_MONTH, ym)
        store.putInt(KEY_USAGE_CHARS, current + count)
    }

    fun getUsageChars(): Int {
        val savedMonth = store.getString(KEY_USAGE_MONTH, "")
        return if (savedMonth == currentMonth()) store.getInt(KEY_USAGE_CHARS, 0) else 0
    }

    suspend fun fetchVoices(provider: String): List<OnlineVoiceOption> {
        val key = getApiKey(provider)
        if (key.isBlank()) throw IllegalArgumentException("Chưa nhập khóa API cho $provider.")
        return when (provider) {
            "google" -> {
                val items = mutableListOf<OnlineVoiceOption>()
                val seen = mutableSetOf<String>()
                for (code in SUPPORTED_LANGS) {
                    val res = http.fetch(
                        url = "https://texttospeech.googleapis.com/v1/voices?languageCode=$code",
                        headers = mapOf("X-Goog-Api-Key" to key, "Accept" to "application/json")
                    )
                    if (res.status != 200) {
                        if (code == "vi-VN") {
                            throw IllegalStateException("Không tải được danh sách giọng Google (mã ${res.status}).")
                        }
                        continue
                    }
                    val arr = JSONObject(res.data).optJSONArray("voices") ?: JSONArray()
                    for (i in 0 until arr.length()) {
                        val v = arr.optJSONObject(i) ?: continue
                        val name = v.optString("name", "")
                        if (name.isBlank() || !seen.add(name)) continue
                        val gender = when (v.optString("ssmlGender", "")) {
                            "MALE" -> "nam"
                            "FEMALE" -> "nữ"
                            else -> "?"
                        }
                        val langTag = langDisplayTag(code)
                        val shortName = name.removePrefix("$code-")
                        items.add(OnlineVoiceOption(name, "[$langTag] $shortName ($gender)", code))
                    }
                }
                items.sortedWith(compareBy({ langRank(it.lang) }, { rankGoogleVoice(it.id) }, { it.id }))
            }
            "azure" -> {
                val region = getAzureRegion()
                if (!REGION_REGEX.matches(region)) {
                    throw IllegalArgumentException("Vùng Azure không hợp lệ.")
                }
                val res = http.fetch(
                    url = "https://$region.tts.speech.microsoft.com/cognitiveservices/voices/list",
                    headers = mapOf("Ocp-Apim-Subscription-Key" to key, "Accept" to "application/json")
                )
                if (res.status != 200) {
                    throw IllegalStateException("Không tải được danh sách giọng Azure (mã ${res.status}).")
                }
                val arr = JSONArray(res.data)
                val items = mutableListOf<OnlineVoiceOption>()
                for (i in 0 until arr.length()) {
                    val v = arr.optJSONObject(i) ?: continue
                    val locale = v.optString("Locale", "")
                    val code = SUPPORTED_LANGS.firstOrNull { it.equals(locale, ignoreCase = true) } ?: continue
                    val shortName = v.optString("ShortName", "")
                    if (shortName.isBlank()) continue
                    val gender = when (v.optString("Gender", "")) {
                        "Male" -> "nam"
                        "Female" -> "nữ"
                        else -> "?"
                    }
                    val langTag = langDisplayTag(code)
                    items.add(OnlineVoiceOption(shortName, "[$langTag] ${shortName.removePrefix("$code-")} ($gender)", code))
                }
                items.sortedWith(compareBy({ langRank(it.lang) }, { it.id }))
            }
            else -> emptyList()
        }
    }

    private fun rankGoogleVoice(name: String): Int = when {
        name.contains("Chirp3", ignoreCase = true) -> 0
        name.contains("Neural2", ignoreCase = true) -> 1
        name.contains("Wavenet", ignoreCase = true) -> 2
        else -> 3
    }

    private fun currentMonth(): String =
        YearMonth.now().format(MONTH_FMT)

    companion object {
        private const val KEY_PROVIDER = "online_provider"
        private const val KEY_ACTIVE_MODE = "online_active_mode"
        val SUPPORTED_LANGS = listOf("vi-VN", "en-US", "en-GB")
        private fun langRank(code: String): Int = when (code) {
            "vi-VN" -> 0
            "en-US" -> 1
            "en-GB" -> 2
            else -> 3
        }
        private fun langDisplayTag(code: String): String = when (code) {
            "vi-VN" -> "VI"
            "en-US" -> "US"
            "en-GB" -> "UK"
            else -> code
        }
        private const val KEY_AZURE_REGION = "online_azure_region"
        private const val KEY_CACHE_MB = "online_cache_mb"
        private const val KEY_USAGE_MONTH = "online_usage_month"
        private const val KEY_USAGE_CHARS = "online_usage_chars"
        private val MONTH_FMT: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM", Locale.US)
        private val REGION_REGEX = Regex("^[a-z0-9]+$")
    }
}
