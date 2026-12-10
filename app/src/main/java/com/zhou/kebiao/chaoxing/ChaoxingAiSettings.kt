package com.zhou.kebiao.chaoxing

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * AI 答题配置（第八步）。
 *
 * 安全说明：
 * - API Key 存在 [EncryptedSharedPreferences]（AES256-GCM，主密钥在 Android Keystore 里）。
 * - 该文件不在 `AppBackupManager.DATA_FILES` 白名单内，导出备份不会带走 Key。
 *
 * 可测试性：构造函数接受 [SharedPreferences] 以便单测注入内存实现，不依赖 Android Context。
 */
data class AiConfig(
    val enabled: Boolean = false,
    val endpoint: String = DEFAULT_ENDPOINT,
    val model: String = DEFAULT_MODEL,
    val apiKey: String = "",
    val concurrency: Int = DEFAULT_CONCURRENCY,
    val retries: Int = DEFAULT_RETRIES,
    val allowAutoRedo: Boolean = true,
    val lowConfidenceThreshold: Float = DEFAULT_CONF_THRESHOLD,
) {
    val isUsable: Boolean
        get() = enabled && endpoint.isNotBlank() && model.isNotBlank() && apiKey.isNotBlank()

    companion object {
        const val DEFAULT_ENDPOINT = "https://api.deepseek.com/v1"
        const val DEFAULT_MODEL = "deepseek-vl2"
        const val DEFAULT_CONCURRENCY = 6
        const val DEFAULT_RETRIES = 3
        const val DEFAULT_CONF_THRESHOLD = 0.6f
        /** 并发上限：单人 key 超过 8 极易 429 */
        const val MAX_CONCURRENCY = 8
    }
}

class ChaoxingAiSettings(private val prefs: SharedPreferences) {

    var config: AiConfig
        get() = AiConfig(
            enabled = prefs.getBoolean(K_ENABLED, false),
            endpoint = prefs.getString(K_ENDPOINT, AiConfig.DEFAULT_ENDPOINT)
                ?.takeIf { it.isNotBlank() } ?: AiConfig.DEFAULT_ENDPOINT,
            model = prefs.getString(K_MODEL, AiConfig.DEFAULT_MODEL)
                ?.takeIf { it.isNotBlank() } ?: AiConfig.DEFAULT_MODEL,
            apiKey = prefs.getString(K_API_KEY, "").orEmpty(),
            concurrency = (prefs.getInt(K_CONCURRENCY, AiConfig.DEFAULT_CONCURRENCY))
                .coerceIn(1, AiConfig.MAX_CONCURRENCY),
            retries = (prefs.getInt(K_RETRIES, AiConfig.DEFAULT_RETRIES)).coerceIn(1, 6),
            allowAutoRedo = prefs.getBoolean(K_AUTO_REDO, true),
            lowConfidenceThreshold = prefs.getFloat(
                K_CONF_THRESHOLD, AiConfig.DEFAULT_CONF_THRESHOLD,
            ),
        )
        set(value) {
            prefs.edit()
                .putBoolean(K_ENABLED, value.enabled)
                .putString(K_ENDPOINT, value.endpoint.trim())
                .putString(K_MODEL, value.model.trim())
                .putString(K_API_KEY, value.apiKey.trim())
                .putInt(K_CONCURRENCY, value.concurrency.coerceIn(1, AiConfig.MAX_CONCURRENCY))
                .putInt(K_RETRIES, value.retries.coerceIn(1, 6))
                .putBoolean(K_AUTO_REDO, value.allowAutoRedo)
                .putFloat(K_CONF_THRESHOLD, value.lowConfidenceThreshold)
                .apply()
        }

    companion object {
        private const val FILE_NAME = "chaoxing_ai_prefs"
        private const val K_ENABLED = "ai_enabled"
        private const val K_ENDPOINT = "ai_endpoint"
        private const val K_MODEL = "ai_model"
        private const val K_API_KEY = "ai_api_key"
        private const val K_CONCURRENCY = "ai_concurrency"
        private const val K_RETRIES = "ai_retries"
        private const val K_AUTO_REDO = "ai_auto_redo"
        private const val K_CONF_THRESHOLD = "ai_conf_threshold"

        /**
         * 生产入口：Key 落盘前先经 Keystore 主密钥加密。
         * 密钥库异常（极少数机型 Keystore 损坏）时回退到普通 prefs，保证功能可用而不是崩溃。
         */
        fun create(context: Context): ChaoxingAiSettings {
            val prefs = runCatching {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    FILE_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
                ) as SharedPreferences
            }.getOrElse {
                context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)
            }
            return ChaoxingAiSettings(prefs)
        }
    }
}