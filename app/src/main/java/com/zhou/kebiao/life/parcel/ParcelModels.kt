package com.zhou.kebiao.life.parcel

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.net.URLDecoder
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

val ParcelJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    encodeDefaults = true
    explicitNulls = false
}

@Serializable
data class ParcelItem(
    val id: String,
    val station: String,
    val code: String,
    val carrier: String = "",
    val lockerNumber: String = "",
    val compartmentNumber: String = "",
    val rawBody: String = "",
    val receivedAtMs: Long = 0L,
    val source: String = "短信", // 短信 / 通知 / 手动 / 菜鸟
    val pickedUp: Boolean = false,
    val pickedUpAtMs: Long = 0L,
    val note: String = "",
    val mailNo: String = "",
    val openTime: String = "",
    val stayDays: Int = 0,
    val goodsTitle: String = "",
    val cainiaoPackageId: String = "",
) {
    val dedupKey: String
        get() = "${code.uppercase().replace(" ", "")}|${station.trim()}"

    fun formattedTime(): String {
        if (receivedAtMs <= 0L) return ""
        return runCatching {
            Instant.ofEpochMilli(receivedAtMs)
                .atZone(ZoneId.systemDefault())
                .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
        }.getOrDefault("")
    }

    /** 推断更匹配的身份码平台，用于卡片快捷亮码。 */
    fun suggestedPlatform(): String {
        val all = "$carrier $station $rawBody"
        return when {
            all.contains("驿收发") || all.contains("顺丰") || all.contains("驿小店") -> "顺丰·驿收发"
            all.contains("拼多多") || all.contains("多多买菜") || all.contains("兔喜") -> "拼多多"
            else -> "淘宝"
        }
    }
}

@Serializable
data class ParcelRules(
    val customCodeKeywords: List<String> = emptyList(),
    val customStations: List<String> = emptyList(),
    val ignoreKeywords: List<String> = emptyList(),
)

@Serializable
data class ParcelSavedState(
    val items: List<ParcelItem> = emptyList(),
    val rules: ParcelRules = ParcelRules(),
    val scanDays: Int = 14,
    val smsAutoCapture: Boolean = true,
    val lastScanAt: String = "",
    val customQrLabel: String = "我的固定驿站码",
    val lastCainiaoSyncMs: Long = 0L,
    val lastCainiaoSyncAt: String = "",
) {
    val pendingItems: List<ParcelItem>
        get() = items.filterNot { it.pickedUp }.sortedByDescending { it.receivedAtMs }

    val pickedItems: List<ParcelItem>
        get() = items.filter { it.pickedUp }.sortedByDescending { it.pickedUpAtMs.coerceAtLeast(it.receivedAtMs) }
}

class ParcelStore(private val file: File) {
    fun load(): ParcelSavedState {
        if (!file.exists()) return ParcelSavedState()
        return runCatching {
            ParcelJson.decodeFromString(ParcelSavedState.serializer(), file.readText(Charsets.UTF_8))
        }.getOrDefault(ParcelSavedState())
    }

    fun save(state: ParcelSavedState) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(ParcelJson.encodeToString(state), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(ParcelJson.encodeToString(state), Charsets.UTF_8)
            tmp.delete()
        }
    }
}

/**
 * 淘宝 / 菜鸟登录态（仅存本机私有目录 `cainiao_session.json`，不进明文 JSON 备份导出文件）。
 */
@Serializable
data class CainiaoSession(
    val cookies: Map<String, String> = emptyMap(),
    val accountNick: String = "",
    val updatedAtMs: Long = 0L,
) {
    val isLoggedIn: Boolean
        get() = AUTH_COOKIE_KEYS.any { !cookies[it].isNullOrBlank() }

    fun displayNick(): String {
        val raw = accountNick.ifBlank {
            cookies["_nk_"]
                ?: cookies["tracknick"]
                ?: cookies["lgc"]
                ?: ""
        }.trim()
        if (raw.isBlank()) return "淘宝账号"
        val urlDecoded = runCatching {
            URLDecoder.decode(raw, Charsets.UTF_8.name())
        }.getOrDefault(raw)
        val unescaped = decodeUnicodeEscapes(urlDecoded).trim()
        return unescaped.ifBlank { "淘宝账号" }
    }

    companion object {
        private val AUTH_COOKIE_KEYS = setOf(
            "cookie2",
            "unb",
            "munb",
            "_nk_",
            "tracknick",
            "lgc",
            "sgcookie",
            "csg",
        )

        private val UNICODE_ESCAPE_REGEX = Regex("""\\u([0-9a-fA-F]{4})""")

        internal fun decodeUnicodeEscapes(input: String): String {
            if (!input.contains("\\u")) return input
            return UNICODE_ESCAPE_REGEX.replace(input) { m ->
                m.groupValues[1].toIntOrNull(16)?.toChar()?.toString() ?: m.value
            }
        }
    }
}

class CainiaoSessionStore(private val file: File) {
    fun load(): CainiaoSession {
        if (!file.exists()) return CainiaoSession()
        return runCatching {
            ParcelJson.decodeFromString(CainiaoSession.serializer(), file.readText(Charsets.UTF_8))
        }.getOrDefault(CainiaoSession())
    }

    fun save(session: CainiaoSession) {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(ParcelJson.encodeToString(session), Charsets.UTF_8)
        if (!tmp.renameTo(file)) {
            file.writeText(ParcelJson.encodeToString(session), Charsets.UTF_8)
            tmp.delete()
        }
    }

    fun clear() {
        runCatching { file.delete() }
    }
}
