package com.zhou.kebiao.life.quzhi

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class QzSession(
    val loginCode: String = "",
    val userId: String = "",
    val accountId: String = "",
    val projectId: String = "",
    val telephone: String = "",
    val projectName: String = "",
    val userName: String = "",
    val projectAccounts: Map<String, String> = emptyMap(),
) {
    val isLoggedIn: Boolean get() = loginCode.isNotBlank() && userId.isNotBlank()

    fun fieldsFor(targetProjectId: String? = null): Map<String, String> {
        val pid = targetProjectId?.takeIf { it.isNotBlank() && it != "0" } ?: projectId
        val aid = if (pid == projectId) accountId else (projectAccounts[pid] ?: accountId)
        return mapOf(
            "loginCode" to loginCode,
            "userId" to userId,
            "accountId" to aid,
            "projectId" to pid,
            "telephone" to telephone,
            "telPhone" to telephone,
            "phoneSystem" to "android",
            "version" to "6.5.28",
        )
    }

    fun targetProjectId(deviceProjectId: Long?): String {
        val dp = deviceProjectId?.takeIf { it > 0 }?.toString()
        return if (dp != null && (dp == projectId || projectAccounts.containsKey(dp))) dp else projectId
    }
}

@Serializable
data class QzDevice(
    val deviceId: Int = 0,
    val deviceName: String = "",
    val snCode: String = "",
    val macAddress: String = "",
    val realMac: String = "",
    val withholdMoney: Double = 0.0,
    val bigTypeId: Int = 0,
    val smallTypeId: Int = 0,
    val bigTypeName: String = "",
    val smallTypeName: String = "",
    val isBle: Boolean = false,
    val forceBle: Boolean = false,
    val projectId: Long = 0L,
) {
    val useBle: Boolean get() = isBle || forceBle

    val isDrinkingWater: Boolean
        get() = bigTypeId == 5 ||
            bigTypeName.contains("饮") ||
            deviceName.contains("饮水") ||
            deviceName.contains("直饮") ||
            deviceName.contains("开水机") ||
            deviceName.contains("开水器") ||
            deviceName.contains("冷水")

    val typeBadge: String
        get() = when {
            isDrinkingWater -> {
                val temp = when {
                    smallTypeName.contains("温水") || deviceName.contains("温水") -> "温水"
                    smallTypeName.contains("冷水") || deviceName.contains("冷水") -> "冷水"
                    smallTypeName.contains("热水") || smallTypeName.contains("开水") ||
                        deviceName.contains("热水") || deviceName.contains("开水") -> "热水"
                    else -> ""
                }
                if (temp.isNotEmpty()) "饮水机 · $temp" else "饮水机"
            }
            deviceName.contains("洗手台") -> "洗手台"
            else -> "热水器"
        }

    val displayName: String
        get() = deviceName
            .replace(Regex("^热水[器表变][- ]*"), "")
            .replace(Regex("^直饮[- ]*(开水|冷水|热水|温水)[- ]*"), "")
            .replace(Regex("^(开水|冷水|温水|饮水机)[- ]*"), "")
            .replace("-", " ")
            .trim()
            .ifBlank { deviceName.ifBlank { snCode } }
}

@Serializable
data class QzWallet(
    val realMoney: Double = 0.0,
    val givenMoney: Double = 0.0,
    val displayMoney: String = "0.00",
    val campusBalance: String = "",
)

@Serializable
data class QzBill(
    val orderId: String = "",
    val consumeDate: String = "",
    val consumeMoney: String = "",
    val description: String = "",
    val deviceTypeName: String = "",
)

data class QzNearbyDevice(
    val name: String,
    val mac: String,
    val rssi: Int,
    val resolved: QzDevice? = null,
)

@Serializable
data class QzSavedState(
    val session: QzSession = QzSession(),
    val devices: List<QzDevice> = emptyList(),
    val wallet: QzWallet = QzWallet(),
)

class QzStore(private val file: File) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun load(): QzSavedState {
        if (!file.exists()) return QzSavedState()
        return runCatching { json.decodeFromString<QzSavedState>(file.readText()) }
            .getOrDefault(QzSavedState())
    }

    fun save(state: QzSavedState) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(state))
    }
}
