package com.zhou.kebiao.web

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File

@Serializable
data class EmptyRoomItem(
    val name: String,
    val building: String = "",
    val campus: String = "",
    val seats: Int = 0,
    val roomType: String = "",
)

@Serializable
data class CampusOption(
    val id: String,
    val name: String,
)

@Serializable
data class EmptyRoomCache(
    val querySummary: String = "",
    val updatedAt: String = "",
    val campuses: List<CampusOption> = emptyList(),
    val items: List<EmptyRoomItem> = emptyList(),
)

/**
 * 正方新教务空教室查询（`/cdjy/cdjy_cxKxcdlb.html`）参数构造与响应解析。
 */
object EmptyRoomParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        prettyPrint = true
        encodeDefaults = true
    }

    /** 正方 `zcd` 周次掩码：`1L shl (week - 1)`。 */
    fun weekMask(week: Int): Long = 1L shl (week - 1).coerceIn(0, 29)

    /** 正方 `jcd` 节次掩码：对去重后的节次 `1..15` 按位或累加。 */
    fun periodMask(periods: Collection<Int>): Long {
        var mask = 0L
        for (p in periods.toSet()) {
            if (p in 1..15) mask = mask or (1L shl (p - 1))
        }
        return mask
    }

    fun parseRooms(rawJson: String): List<EmptyRoomItem> {
        val root = runCatching { json.parseToJsonElement(rawJson) as? JsonObject }.getOrNull() ?: return emptyList()
        val arr = (root["items"] ?: root["rows"] ?: (root["data"] as? JsonObject)?.get("items")) as? JsonArray
            ?: return emptyList()

        return arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val name = str(obj, "cdmc", "jsmc", "mc", "cdbh") ?: return@mapNotNull null
            val building = str(obj, "jxlmc", "lhmc", "lh", "jxldm").orEmpty()
                .ifBlank { inferBuilding(name) }
            val campus = str(obj, "xqmc", "xqh_mc", "xqm").orEmpty()
            val seats = int(obj, "zws", "kszw", "rs") ?: 0
            val type = str(obj, "cdlbmc", "cdlxmc", "xslx").orEmpty()
            EmptyRoomItem(
                name = name,
                building = building,
                campus = campus,
                seats = seats,
                roomType = type,
            )
        }.sortedWith(compareBy<EmptyRoomItem> { it.campus }.thenBy { it.building }.thenBy { it.name })
    }

    private fun inferBuilding(roomName: String): String {
        val dash = roomName.indexOf('-')
        if (dash > 0) return roomName.substring(0, dash)
        return "教学楼"
    }

    private fun str(obj: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val prim = obj[k] as? JsonPrimitive ?: continue
            val v = prim.content.trim()
            if (v.isNotEmpty() && !v.equals("null", ignoreCase = true)) return v
        }
        return null
    }

    private fun int(obj: JsonObject, vararg keys: String): Int? {
        for (k in keys) {
            val prim = obj[k] as? JsonPrimitive ?: continue
            val v = prim.content.trim().toIntOrNull() ?: prim.content.trim().toDoubleOrNull()?.toInt()
            if (v != null) return v
        }
        return null
    }
}

class EmptyRoomStore(private val file: File) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun load(): EmptyRoomCache {
        if (!file.exists()) return EmptyRoomCache()
        return runCatching { json.decodeFromString<EmptyRoomCache>(file.readText()) }
            .getOrDefault(EmptyRoomCache())
    }

    fun save(cache: EmptyRoomCache) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(cache))
    }
}
