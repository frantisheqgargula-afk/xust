package com.zhou.kebiao.life.ujing

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encodeToString
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonDecoder
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset
import kotlin.math.roundToInt

object FlexibleBoolSerializer : KSerializer<Boolean> {
    override val descriptor = PrimitiveSerialDescriptor("FlexibleBool", PrimitiveKind.BOOLEAN)
    override fun deserialize(decoder: Decoder): Boolean {
        val input = decoder as? JsonDecoder ?: return false
        val prim = input.decodeJsonElement() as? JsonPrimitive ?: return false
        val raw = prim.content.trim().lowercase()
        return when (raw) {
            "1", "true" -> true
            "0", "0.0", "", "false", "null" -> false
            else -> raw.toDoubleOrNull()?.let { it != 0.0 } ?: false
        }
    }
    override fun serialize(encoder: Encoder, value: Boolean) = encoder.encodeBoolean(value)
}

object FlexibleIntSerializer : KSerializer<Int> {
    override val descriptor = PrimitiveSerialDescriptor("FlexibleInt", PrimitiveKind.LONG)
    override fun deserialize(decoder: Decoder): Int {
        val input = decoder as? JsonDecoder ?: return 0
        val prim = input.decodeJsonElement() as? JsonPrimitive ?: return 0
        val raw = prim.content.trim()
        if (raw.isEmpty() || raw.equals("null", ignoreCase = true)) return 0
        return raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt() ?: 0
    }
    override fun serialize(encoder: Encoder, value: Int) = encoder.encodeInt(value)
}

val UjingJson: Json = Json {
    ignoreUnknownKeys = true
    isLenient = true
    explicitNulls = false
    encodeDefaults = true
    coerceInputValues = true
}

@Serializable
data class UjingEnvelope<T>(
    val code: Int = 0,
    val reason: String? = null,
    val message: String? = null,
    val data: T? = null,
) {
    val isOk: Boolean get() = code == 0 || code == 200
}

@Serializable
data class UjingLoginRequest(val captcha: String, val mobile: String)

@Serializable
data class UjingLoginData(val token: String = "")

@Serializable
data class UjingScanRequest(val qrCode: String)

@Serializable
data class UjingScanResultWrap(val result: UjingScanResult? = null)

@Serializable
data class UjingScanResult(
    val orderId: Long = 0,
    val deviceId: String = "",
    val macAddress: String = "",
    val moduleType: Int = -1,
    val status: Int = 0,
    val createOrderEnabled: Boolean = false,
    val reason: String? = null,
    val deviceTypeId: Int = 0,
)

@Serializable
data class UjingProgramInfo(
    val deviceId: String = "",
    val deviceNo: String = "",
    val deviceTypeId: Int = 0,
    val deviceTypeName: String = "",
    val deviceWashModel: List<UjingWashModel> = emptyList(),
    @Serializable(with = FlexibleBoolSerializer::class) val isWashTemperatureEnable: Boolean = false,
    @Serializable(with = FlexibleBoolSerializer::class) val isOpenDoubleExposure: Boolean = false,
    @Serializable(with = FlexibleBoolSerializer::class) val isForceDetergent: Boolean = false,
    @Serializable(with = FlexibleBoolSerializer::class) val isForceDisinfectant: Boolean = false,
    @Serializable(with = FlexibleIntSerializer::class) val type: Int = 1,
    val skuConfig: JsonElement? = null,
    val macAddress: String = "",
    val moduleType: Int = -1,
    val serviceSubjectId: Long = 0,
    val storeId: String = "",
    val storeName: String = "",
    val warmTip: String = "",
)

@Serializable
data class UjingWashModel(
    val workModelId: Int = 0,
    val workModelName: String = "",
    val basePrice: Int = 0,
    val promotionPrice: Int? = null,
    @Serializable(with = FlexibleBoolSerializer::class) val isPromotion: Boolean = false,
    @Serializable(with = FlexibleBoolSerializer::class) val isDefault: Boolean = false,
    @Serializable(with = FlexibleBoolSerializer::class) val hide: Boolean = false,
    val time: Int = 0,
    val description: String = "",
    val tags: List<JsonElement> = emptyList(),
    val additionDevices: JsonElement? = null,
    val additionParams: JsonElement? = null,
) {
    val displayPriceCents: Int get() = (promotionPrice ?: 0).takeIf { it > 0 } ?: basePrice
    val displayPriceYuan: String get() = "%.2f".format(displayPriceCents / 100.0)
    val mentionsSelfClean: Boolean
        get() = workModelName.contains("自洁") ||
            description.contains("自洁") ||
            tags.any { it.toString().contains("自洁") }
}

@Serializable
data class UjingCreateOrderRequest(
    val type: Int = 1,
    val deviceTypeId: Int,
    val deviceId: String,
    val deviceWashModelId: Int,
    val storeId: String,
    val wp_detergentGearId: Int? = null,
    val wp_disinfectantGearId: Int? = null,
    val washTemperatureId: Int? = null,
    val dryTime: Int? = null,
    @SerialName("additionParams") val additionParams: Map<String, String> = emptyMap(),
)

@Serializable
data class UjingOrderData(
    val orderId: String = "",
    val deviceId: String = "",
    val macAddress: String = "",
    val orderNo: String = "",
    @Serializable(with = FlexibleIntSerializer::class) val status: Int = 0,
    val statusRemark: String? = null,
    @Serializable(with = FlexibleIntSerializer::class) val deviceWashModelId: Int = 0,
    val deviceWashModel: UjingWashModel? = null,
    val workTime: Int? = null,
    val remainTime: Int? = null,
    val cycle: String? = null,
    val createAt: String? = null,
    val userClickWashStartTime: String? = null,
    val washStartTime: String? = null,
    val payPrice: Double? = null,
    val deviceNo: String? = null,
    val storeName: String? = null,
) {
    val running: Boolean get() = status in UjingWasherStatus.IN_PROGRESS
    val remainSeconds: Int get() = (remainTime ?: 0).coerceAtLeast(0)
    val totalSeconds: Int get() = (workTime ?: deviceWashModel?.time ?: 0) * 60
    val startMs: Long
        get() {
            val raw = (washStartTime ?: userClickWashStartTime ?: createAt)?.trim().orEmpty()
            if (raw.isBlank()) return 0L
            return runCatching { Instant.parse(raw).toEpochMilli() }
                .recoverCatching {
                    LocalDateTime.parse(raw).toInstant(ZoneOffset.UTC).toEpochMilli()
                }
                .getOrDefault(0L)
        }
}

@Serializable
data class UjingBleDataReport(val macAddress: String, val reportData: List<String>)

@Serializable
data class UjingBleCommandAcquireRequest(val macAddress: String, val command: String)

@Serializable
data class UjingBleCommandPackage(val packages: List<String> = emptyList())

@Serializable
data class UjingNordicReport(
    val type: Int,
    val deviceId: String,
    val command: String = "",
    val commandType: String = "",
    val originStr: String = "",
    val deviceInfoStr: String = "",
    val bleVersionStr: String = "",
    val random: String = "",
    val orderNoStr: String = "",
    val orderId: String? = null,
)

@Serializable
data class UjingNordicCommandResponse(
    val orderId: String? = null,
    val orderNo: String? = null,
    val command: String? = null,
    @Serializable(with = FlexibleIntSerializer::class) val errorCode: Int = 0,
    val deviceStatus: String? = null,
    val orderStatus: String? = null,
    val status: String? = null,
)

@Serializable
data class UjingPayInfo(val orderInfo: String = "")

@Serializable
data class UjingPayArgumentsData(
    val payInfo: UjingPayInfo? = null,
    val orderInfo: String? = null,
    @Serializable(with = FlexibleBoolSerializer::class) val skipPay: Boolean = false,
    @Serializable(with = FlexibleBoolSerializer::class) val jumpToQuery: Boolean = false,
    val orderNo: String? = null,
    val channel: String? = null,
) {
    val orderStr: String get() = payInfo?.orderInfo?.takeIf { it.isNotBlank() } ?: orderInfo.orEmpty()
}

@Serializable
data class UjingPayStatusData(
    val status: String = "",
    @Serializable(with = FlexibleIntSerializer::class) val payFlag: Int = 0,
) {
    val success: Boolean get() = status == "3"
}

object UjingModuleType {
    const val TYPE_2G = 0
    const val TYPE_BLE_NORDIC = 1
    const val TYPE_NB = 2
    const val TYPE_2G_BLE = 3
    const val TYPE_NB_BLE = 4
    const val TYPE_BLE_CYPRESS = 5
    const val TYPE_WIFI_MESH = 6
    const val TYPE_4G = 7

    fun supportsBle(m: Int): Boolean = m in setOf(TYPE_BLE_NORDIC, TYPE_2G_BLE, TYPE_NB_BLE, TYPE_BLE_CYPRESS)
    fun label(m: Int): String = when (m) {
        TYPE_BLE_NORDIC -> "蓝牙(Nordic)"
        TYPE_BLE_CYPRESS -> "蓝牙(Cypress)"
        TYPE_2G_BLE, TYPE_NB_BLE -> "蓝牙+云端"
        TYPE_4G, TYPE_2G, TYPE_NB, TYPE_WIFI_MESH -> "云端联网"
        else -> "未知模块"
    }
}

object UjingWasherDeviceType {
    val DRYER_TYPES = setOf(3, 6, 10, 13)

    fun displayName(id: Int): String = when (id) {
        1 -> "波轮机"
        2 -> "滚筒机"
        3 -> "烘干机"
        4 -> "洗鞋机"
        6 -> "大型烘干机"
        8 -> "波轮机"
        9, 12 -> "10KG滚筒"
        10, 13 -> "烘干机"
        11 -> "6.5KG波轮"
        else -> "洗衣机"
    }
}

object UjingWasherStatus {
    const val RESERVED = 10
    const val PAYING = 17
    const val PAID = 20
    const val STARTING = 21
    const val SELF_CLEANING_STARTING = 22
    const val DETERGENT_DISPENSING = 24
    const val ORDER_PROTECTION = 29
    const val SELF_CLEANING = 30
    const val SELF_CLEANING_COMPLETED = 35
    const val RUNNING = 40
    const val COMPLETED = 50
    const val PAYMENT_TIMEOUT = 51
    const val START_FAILED = 52
    const val CANCELED = 53

    val IN_PROGRESS = setOf(STARTING, SELF_CLEANING_STARTING, DETERGENT_DISPENSING, SELF_CLEANING, RUNNING)
    val TERMINAL = setOf(COMPLETED, PAYMENT_TIMEOUT, START_FAILED, CANCELED)

    fun displayName(s: Int): String = when (s) {
        RESERVED -> "待付款"
        PAYING -> "支付中"
        PAID -> "已付款待启动"
        STARTING -> "启动中"
        SELF_CLEANING_STARTING -> "筒自洁启动中"
        DETERGENT_DISPENSING -> "投放洗涤剂"
        ORDER_PROTECTION -> "订单保护中"
        SELF_CLEANING -> "筒自洁中"
        SELF_CLEANING_COMPLETED -> "筒自洁完成"
        RUNNING -> "洗衣运行中"
        COMPLETED -> "已完成"
        PAYMENT_TIMEOUT -> "支付超时"
        START_FAILED -> "启动失败"
        CANCELED -> "已取消"
        else -> "状态#$s"
    }
}

/** 收藏的宿舍楼常用洗衣机（用于一键查空闲 + 快速下单）。 */
@Serializable
data class SavedWasher(
    val deviceId: String,
    val qrCode: String,
    val alias: String = "",
    val deviceNo: String = "",
    val storeId: String = "",
    val storeName: String = "",
    val macAddress: String = "",
    val moduleType: Int = -1,
    val deviceTypeId: Int = 0,
    val lastAvailable: Boolean? = null,
    val lastStatusNote: String = "",
    val lastCheckedAt: String = "",
    val lastRefreshFailed: Boolean = false,
) {
    val displayTitle: String
        get() = alias.ifBlank {
            buildString {
                if (deviceNo.isNotBlank()) append("#$deviceNo ")
                append(UjingWasherDeviceType.displayName(deviceTypeId))
            }
        }
}

@Serializable
data class UjingSavedState(
    val token: String = "",
    val mobile: String = "",
    val washers: List<SavedWasher> = emptyList(),
    val activeOrderId: String = "",
    val activeDeviceId: String = "",
    val activeMacAddress: String = "",
    val activeModuleType: Int = -1,
    val activeWasherTitle: String = "",
    val paymentReview: UjingPaymentReview? = null,
) {
    val isLoggedIn: Boolean get() = token.isNotBlank()
}

class UjingStore(private val file: File) {
    fun load(): UjingSavedState {
        if (!file.exists()) return UjingSavedState()
        return runCatching { UjingJson.decodeFromString<UjingSavedState>(file.readText()) }
            .getOrDefault(UjingSavedState())
    }

    fun save(state: UjingSavedState) {
        file.parentFile?.mkdirs()
        file.writeText(UjingJson.encodeToString(state))
    }
}

object UjingGear {
    const val DETERGENT_STANDARD = 1
    const val DETERGENT_HEAVY = 3
    const val DISINFECTANT_STANDARD = 4
    const val DISINFECTANT_HEAVY = 6
}

object UjingWashTemperature {
    const val NORMAL = 1
    const val C30 = 2
    const val C40 = 3
    const val C60 = 4

    val ALL: List<Pair<Int, String>> = listOf(
        NORMAL to "常温",
        C30 to "30℃",
        C40 to "40℃",
        C60 to "60℃",
    )
}

data class UjingGearOption(
    val gearId: Int,
    val label: String,
    val priceCents: Int? = null,
)

data class UjingTempOption(
    val tempId: Int,
    val label: String,
    val priceCents: Int? = null,
)

data class UjingSelfCleanOption(
    val paramKey: String,
    val paramValue: String,
    val label: String,
    val priceCents: Int? = null,
)

data class UjingResolvedAddOns(
    val temperatureEnabled: Boolean,
    val temperatures: List<UjingTempOption>,
    val detergentOptions: List<UjingGearOption>,
    val disinfectantOptions: List<UjingGearOption>,
    val forceDetergent: Boolean,
    val forceDisinfectant: Boolean,
    val hasServerDosingConfig: Boolean,
    val selfCleanOption: UjingSelfCleanOption?,
)

/**
 * 从 U净 `program/info` 的 `skuConfig`、`additionDevices`、`additionParams` 中容错解析洗衣液、除菌液、水温与桶自洁配置。
 */
object UjingAddOnParser {

    fun extract(program: UjingProgramInfo, model: UjingWashModel?): UjingResolvedAddOns {
        val detergents = LinkedHashMap<Int, UjingGearOption>()
        val disinfectants = LinkedHashMap<Int, UjingGearOption>()
        val temps = LinkedHashMap<Int, UjingTempOption>()
        var selfClean: UjingSelfCleanOption? = null

        fun parseObj(obj: JsonObject, parentHint: String, depth: Int = 0) {
            if (depth > 8) return
            // 1) 桶自洁开关项：仅当服务端下发了明确可配键时提取，避免下单伪造参数
            if (selfClean == null) {
                val explicitKey = obj.keys.firstOrNull { k ->
                    k.contains("selfClean", ignoreCase = true) || k.contains("doubleExposure", ignoreCase = true)
                }
                if (explicitKey != null) {
                    val v = obj[explicitKey]
                    val strVal = (v as? JsonPrimitive)?.content?.trim().orEmpty()
                    if (strVal.equals("true", ignoreCase = true) || strVal == "1" || strVal.equals("false", ignoreCase = true) || strVal == "0") {
                        val price = extractPriceCents(obj)
                        selfClean = UjingSelfCleanOption(
                            paramKey = explicitKey,
                            paramValue = "1",
                            label = "开启桶自洁",
                            priceCents = price,
                        )
                    } else if (v is JsonObject) {
                        val pKey = strProp(v, "key", "paramKey", "code") ?: explicitKey
                        val pVal = strProp(v, "value", "paramValue", "enableValue") ?: "1"
                        val lbl = strProp(v, "name", "label", "title") ?: "开启桶自洁"
                        selfClean = UjingSelfCleanOption(
                            paramKey = pKey,
                            paramValue = pVal,
                            label = lbl,
                            priceCents = extractPriceCents(v),
                        )
                    }
                }
            }

            // 2) 检查当前对象是否为一个档位/水温/自洁条目
            val id = intProp(obj, "gearId", "washTemperatureId", "tempId", "workModelId", "id")
            val name = strProp(obj, "name", "gearName", "label", "title", "workModelName", "temperatureName")
            val priceCents = extractPriceCents(obj)

            if (id != null && !name.isNullOrBlank()) {
                val combinedHint = "$parentHint ${strProp(obj, "type", "category", "liquidType").orEmpty()} $name".lowercase()
                when {
                    combinedHint.contains("temp") || combinedHint.contains("水温") || combinedHint.contains("温度") ||
                        combinedHint.contains("常温") || combinedHint.contains("℃") -> {
                        if (id > 0 && id !in temps) {
                            temps[id] = UjingTempOption(id, name, priceCents)
                        }
                    }
                    combinedHint.contains("disinfect") || combinedHint.contains("除菌") || combinedHint.contains("消毒") -> {
                        if (id > 0 && id !in disinfectants) {
                            disinfectants[id] = UjingGearOption(id, name, priceCents)
                        }
                    }
                    combinedHint.contains("detergent") || combinedHint.contains("洗衣液") || combinedHint.contains("洗涤剂") -> {
                        if (id > 0 && id !in detergents) {
                            detergents[id] = UjingGearOption(id, name, priceCents)
                        }
                    }
                    combinedHint.contains("selfclean") || combinedHint.contains("自洁") -> {
                        if (selfClean == null) {
                            val pKey = strProp(obj, "paramKey", "key", "code") ?: "selfClean"
                            val pVal = strProp(obj, "paramValue", "value") ?: id.toString()
                            selfClean = UjingSelfCleanOption(pKey, pVal, name, priceCents)
                        }
                    }
                }
            }

            // 3) 递归遍历子字段
            for ((k, child) in obj) {
                val nextHint = "$parentHint $k".trim()
                when (child) {
                    is JsonObject -> parseObj(child, nextHint, depth + 1)
                    is JsonArray -> child.forEach { el ->
                        if (el is JsonObject) parseObj(el, nextHint, depth + 1)
                    }
                    else -> Unit
                }
            }
        }

        fun inspectRoot(root: JsonElement?, hint: String) {
            when (root) {
                is JsonObject -> parseObj(root, hint)
                is JsonArray -> root.forEach { if (it is JsonObject) parseObj(it, hint) }
                else -> Unit
            }
        }

        runCatching { inspectRoot(model?.additionDevices, "additionDevices") }
        runCatching { inspectRoot(model?.additionParams, "additionParams") }
        runCatching { inspectRoot(program.skuConfig, "skuConfig") }

        val tempList = when {
            temps.isNotEmpty() -> temps.values.toList()
            program.isWashTemperatureEnable -> UjingWashTemperature.ALL.map { (id, label) -> UjingTempOption(id, label, null) }
            else -> emptyList()
        }

        val hasServerDosing = detergents.isNotEmpty() || disinfectants.isNotEmpty()
        val finalDetergents = if (detergents.isNotEmpty()) {
            detergents.values.toList()
        } else {
            listOf(
                UjingGearOption(UjingGear.DETERGENT_STANDARD, "标准洗衣液", null),
                UjingGearOption(UjingGear.DETERGENT_HEAVY, "加量洗衣液", null),
            )
        }
        val finalDisinfectants = if (disinfectants.isNotEmpty()) {
            disinfectants.values.toList()
        } else {
            listOf(
                UjingGearOption(UjingGear.DISINFECTANT_STANDARD, "标准除菌液", null),
                UjingGearOption(UjingGear.DISINFECTANT_HEAVY, "加量除菌液", null),
            )
        }

        return UjingResolvedAddOns(
            temperatureEnabled = program.isWashTemperatureEnable || temps.isNotEmpty(),
            temperatures = tempList,
            detergentOptions = finalDetergents,
            disinfectantOptions = finalDisinfectants,
            forceDetergent = program.isForceDetergent,
            forceDisinfectant = program.isForceDisinfectant,
            hasServerDosingConfig = hasServerDosing,
            selfCleanOption = selfClean,
        )
    }

    private fun strProp(obj: JsonObject, vararg keys: String): String? {
        for (k in keys) {
            val prim = obj[k] as? JsonPrimitive ?: continue
            val s = prim.content.trim()
            if (s.isNotEmpty() && !s.equals("null", ignoreCase = true)) return s
        }
        return null
    }

    private fun intProp(obj: JsonObject, vararg keys: String): Int? {
        for (k in keys) {
            val prim = obj[k] as? JsonPrimitive ?: continue
            val raw = prim.content.trim()
            val v = raw.toIntOrNull() ?: raw.toDoubleOrNull()?.toInt()
            if (v != null) return v
        }
        return null
    }

    private fun extractPriceCents(obj: JsonObject): Int? {
        val promo = parsePricePrimitive(obj["promotionPrice"] as? JsonPrimitive)
        if (promo != null && promo > 0) return promo
        val base = parsePricePrimitive(obj["basePrice"] as? JsonPrimitive)
            ?: parsePricePrimitive(obj["price"] as? JsonPrimitive)
            ?: parsePricePrimitive(obj["addPrice"] as? JsonPrimitive)
        return base?.takeIf { it >= 0 }
    }

    private fun parsePricePrimitive(prim: JsonPrimitive?): Int? {
        val raw = prim?.content?.trim() ?: return null
        if (raw.isEmpty() || raw.equals("null", ignoreCase = true)) return null
        return if ('.' in raw) {
            raw.toDoubleOrNull()?.let { (it * 100.0).roundToInt() }
        } else {
            raw.toIntOrNull()
        }
    }
}
