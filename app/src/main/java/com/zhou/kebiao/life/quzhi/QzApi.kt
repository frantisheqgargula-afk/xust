package com.zhou.kebiao.life.quzhi

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class QzApiResult<T>(
    val success: Boolean,
    val data: T? = null,
    val errorCode: Int = 0,
    val message: String = "",
)

data class QzBleRateData(
    val downData: String,
    val consumeDate: String,
    val orderNo: String,
)

data class QzBleUploadData(
    val clData: String,
    val upMoney: Int?,
)

/**
 * 趣智校园 v3 云端 API 客户端（基于 OkHttp + kotlinx.serialization）。
 */
class QzApi {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .writeTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    companion object {
        private const val HOST = "v3-api.china-qzxy.cn"
        private const val CONFIG_KEYS =
            "module_list,advertise_type,question_list,service_phone_list,banner_list_app,activity_list_app,aliCard_popup_config"
    }

    private suspend fun getJson(
        path: String,
        query: Map<String, String> = emptyMap(),
        session: QzSession? = null,
        targetProjectId: String? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val urlBuilder = HttpUrl.Builder()
            .scheme("https")
            .host(HOST)
            .addPathSegments(path.trimStart('/'))

        val merged = LinkedHashMap<String, String>()
        if (session != null && session.isLoggedIn && !path.contains("verification")) {
            merged.putAll(session.fieldsFor(targetProjectId))
        }
        merged.putAll(query)
        merged.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }

        val reqBuilder = Request.Builder().url(urlBuilder.build()).get()
        val pid = targetProjectId ?: session?.projectId
        if (!pid.isNullOrBlank() && pid != "0") {
            reqBuilder.header("Config-Project", pid)
            reqBuilder.header("Config-Keys", CONFIG_KEYS)
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) throw IOException("空响应 HTTP ${resp.code}")
            (json.parseToJsonElement(body) as? JsonObject) ?: throw IOException("响应格式异常")
        }
    }

    private suspend fun postForm(
        path: String,
        fields: Map<String, String>,
        session: QzSession? = null,
        targetProjectId: String? = null,
    ): JsonObject = withContext(Dispatchers.IO) {
        val url = HttpUrl.Builder()
            .scheme("https")
            .host(HOST)
            .addPathSegments(path.trimStart('/'))
            .build()

        val form = FormBody.Builder()
        val merged = LinkedHashMap<String, String>()
        if (session != null && session.isLoggedIn) {
            merged.putAll(session.fieldsFor(targetProjectId))
        }
        merged.putAll(fields)
        merged.forEach { (k, v) -> form.add(k, v) }

        val reqBuilder = Request.Builder().url(url).post(form.build())
        val pid = merged["projectId"] ?: targetProjectId ?: session?.projectId
        if (!pid.isNullOrBlank() && pid != "0") {
            reqBuilder.header("Config-Project", pid)
            reqBuilder.header("Config-Keys", CONFIG_KEYS)
        }

        client.newCall(reqBuilder.build()).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (body.isBlank()) throw IOException("空响应 HTTP ${resp.code}")
            (json.parseToJsonElement(body) as? JsonObject) ?: throw IOException("响应格式异常")
        }
    }

    // ---------- 登录与账号 ----------

    suspend fun sendSmsCode(telephone: String): QzApiResult<Unit> = runCatching {
        val secret = QzSignUtils.smsSecret(telephone)
        val root = getJson(
            "/user/verification/code/get",
            query = mapOf(
                "telephone" to telephone,
                "secret" to secret,
                "typeId" to "3",
                "platform" to "1",
            ),
        )
        root.toResult { Unit }
    }.getOrElse { QzApiResult(false, message = it.message ?: "验证码发送失败") }

    suspend fun loginBySms(telephone: String, smsCode: String): QzApiResult<QzSession> = runCatching {
        val root = postForm(
            "/user/registerAndLogin",
            fields = mapOf(
                "telephone" to telephone,
                "smsCode" to smsCode,
                "type" to "5",
                "phoneSystem" to "android",
                "version" to "6.5.28",
            ),
        )
        parseLoginResponse(root, telephone)
    }.getOrElse { QzApiResult(false, message = it.message ?: "登录失败") }

    suspend fun loginByPassword(telephone: String, password: String): QzApiResult<QzSession> = runCatching {
        val root = postForm(
            "/user/login",
            fields = mapOf(
                "telephone" to telephone,
                "password" to QzSignUtils.encryptPassword(password),
                "phoneSystem" to "android",
                "type" to "0",
                "version" to "6.5.28",
            ),
        )
        parseLoginResponse(root, telephone)
    }.getOrElse { QzApiResult(false, message = it.message ?: "登录失败") }

    private suspend fun parseLoginResponse(root: JsonObject, telephone: String): QzApiResult<QzSession> {
        if (!root.bool("success")) {
            return QzApiResult(false, errorCode = root.int("errorCode"), message = root.msg("登录失败"))
        }
        val data = root["data"] as? JsonObject
            ?: return QzApiResult(false, message = "登录返回缺少用户数据")
        val ua = data["userAccount"] as? JsonObject
        val base = QzSession(
            loginCode = data.str("loginCode"),
            userId = data.str("userId"),
            accountId = ua?.str("accountId").orEmpty(),
            projectId = ua?.str("projectId").orEmpty(),
            telephone = telephone,
            userName = ua?.str("name").orEmpty(),
        )
        if (!base.isLoggedIn) return QzApiResult(false, message = "未获取到登录令牌")

        // 顺带拉取学校名称与多项目账户映射
        val projName = runCatching {
            val pr = getJson("/project/info/triple", session = base)
            (pr["data"] as? JsonObject)?.str("projectName").orEmpty()
        }.getOrDefault("")
        val accounts = runCatching {
            val lr = getJson("/user/project/list", session = base)
            val arr = lr["data"] as? JsonArray ?: return@runCatching emptyMap()
            arr.mapNotNull { it as? JsonObject }
                .filter { it.long("projectId") > 0L && it.long("accountId") > 0L }
                .associate { it.str("projectId") to it.str("accountId") }
        }.getOrDefault(emptyMap()) + (base.projectId to base.accountId)

        return QzApiResult(
            success = true,
            data = base.copy(projectName = projName, projectAccounts = accounts),
        )
    }

    suspend fun getWallet(session: QzSession): QzApiResult<QzWallet> = runCatching {
        val root = getJson("/account/wallet", session = session)
        if (!root.bool("success")) {
            return@runCatching QzApiResult<QzWallet>(false, errorCode = root.int("errorCode"), message = root.msg("获取余额失败"))
        }
        val d = root["data"] as? JsonObject
        val real = d?.double("accountRealMoney") ?: 0.0
        val given = d?.double("accountGivenMoney") ?: 0.0
        val money = d?.str("money")?.takeIf { it.isNotBlank() } ?: "%.2f".format(real + given)

        val campus = runCatching {
            val cr = getJson("/settlement/campus/userInfo", session = session)
            val cd = cr["data"] as? JsonObject
            if (cd?.int("signStatus") == 1) cd.str("amount") else ""
        }.getOrDefault("")

        QzApiResult(true, QzWallet(realMoney = real, givenMoney = given, displayMoney = money, campusBalance = campus))
    }.getOrElse { QzApiResult(false, message = it.message ?: "余额查询失败") }

    suspend fun getBills(session: QzSession, month: String): QzApiResult<List<QzBill>> = runCatching {
        val root = getJson(
            "/order/query/account/bill/list",
            query = mapOf("month" to month, "billRequestType" to "2"),
            session = session,
        )
        if (!root.bool("success")) {
            return@runCatching QzApiResult<List<QzBill>>(false, errorCode = root.int("errorCode"), message = root.msg("获取账单失败"))
        }
        val arr = root["data"] as? JsonArray ?: return@runCatching QzApiResult(true, emptyList())
        val bills = arr.mapNotNull { el ->
            val obj = el as? JsonObject ?: return@mapNotNull null
            val dto = (obj["consumeBillDTO"] as? JsonObject) ?: obj
            QzBill(
                orderId = dto.str("orderId"),
                consumeDate = dto.str("consumeDate").ifBlank { dto.str("createTime") },
                consumeMoney = dto.str("consumeMoney").ifBlank { dto.str("thirdTradeMoney") },
                description = dto.str("description"),
                deviceTypeName = dto.str("deviceTypeName"),
            )
        }
        QzApiResult(true, bills)
    }.getOrElse { QzApiResult(false, message = it.message ?: "账单查询失败") }

    suspend fun lookupDeviceByMac(session: QzSession, rawMac: String): QzApiResult<QzDevice> = runCatching {
        var lastMsg = "未查询到该设备"
        for (variant in QzMacFormat.lookupVariants(rawMac)) {
            val root = getJson("/device/info/mac", query = mapOf("macAddress" to variant), session = session)
            val d = root["data"] as? JsonObject
            if (root.bool("success") && d != null && d.str("snCode").isNotBlank()) {
                return@runCatching QzApiResult(
                    success = true,
                    data = QzDevice(
                        deviceId = d.int("deviceId"),
                        deviceName = d.str("deviceName"),
                        snCode = d.str("snCode"),
                        macAddress = d.str("macAddress").ifBlank { variant },
                        realMac = d.str("realMac"),
                        withholdMoney = d.double("withholdMoney"),
                        bigTypeId = d.int("bigTypeId"),
                        smallTypeId = d.int("smallTypeId"),
                        bigTypeName = d.str("bigTypeName"),
                        smallTypeName = d.str("smallTypeName"),
                        isBle = d.bool("isBle"),
                        projectId = d.long("projectId"),
                    ),
                )
            }
            if (root.msg("").isNotBlank()) lastMsg = root.msg("")
        }
        QzApiResult(false, message = lastMsg)
    }.getOrElse { QzApiResult(false, message = it.message ?: "查询设备信息失败") }

    // ---------- 云端 4G 通道 ----------

    suspend fun cloudOpenValve(session: QzSession, device: QzDevice): QzApiResult<String> = runCatching {
        val pid = session.targetProjectId(device.projectId)
        val using = postForm(
            "/order/tcpDevice/query/rateOrder/using",
            fields = mapOf("xfModel" to "0", "snCode" to device.snCode),
            session = session,
            targetProjectId = pid,
        )
        val usingData = using["data"] as? JsonObject
        val existingOrder = usingData?.str("orderNo").orEmpty()
        if (using.bool("success") && existingOrder.isNotBlank()) {
            val isOwner = usingData?.get("isOwner")?.let { (it as? JsonPrimitive)?.booleanOrNull }
            if (isOwner == false) {
                return@runCatching QzApiResult(false, message = "该设备正被他人使用")
            }
            return@runCatching QzApiResult(true, data = existingOrder, message = "已恢复进行中的用水订单")
        }

        val resp = postForm(
            "/order/tcpDevice/downRate/rateOrder",
            fields = mapOf("xfModel" to "0", "snCode" to device.snCode),
            session = session,
            targetProjectId = pid,
        )
        val errCode = resp.int("errorCode")
        if (!resp.bool("success") && errCode != 307) {
            return@runCatching QzApiResult(false, errorCode = errCode, message = resp.msg("开启失败"))
        }

        val directOrder = (resp["data"] as? JsonObject)?.str("orderNo").orEmpty()
            .ifBlank { (resp["data"] as? JsonPrimitive)?.content.orEmpty() }
        if (directOrder.isNotBlank() && directOrder != "null") {
            return@runCatching QzApiResult(true, data = directOrder)
        }

        // 轮询开阀结果（最多 6 秒）
        repeat(6) {
            delay(1_000)
            val poll = postForm(
                "/order/tcpDevice/query/downRateResult",
                fields = mapOf("snCode" to device.snCode),
                session = session,
                targetProjectId = pid,
            )
            val pd = poll["data"] as? JsonObject
            val orderNo = pd?.str("orderNo").orEmpty()
            val st = pd?.get("state")?.let { (it as? JsonPrimitive)?.intOrNull }
            val res = pd?.get("result")?.let { (it as? JsonPrimitive)?.intOrNull }
            if (poll.bool("success") && (st == 0 || res == 0 || orderNo.isNotBlank())) {
                return@runCatching QzApiResult(true, data = orderNo)
            }
        }
        QzApiResult(true, data = "", message = "指令已发送，请观察设备是否出水")
    }.getOrElse { QzApiResult(false, message = it.message ?: "云端开启失败") }

    suspend fun cloudCloseValve(
        session: QzSession,
        device: QzDevice,
        orderNo: String,
    ): QzApiResult<String> = runCatching {
        val pid = session.targetProjectId(device.projectId)
        var effectiveOrderNo = orderNo
        if (effectiveOrderNo.isBlank()) {
            val using = postForm(
                "/order/tcpDevice/query/rateOrder/using",
                fields = mapOf("xfModel" to "0", "snCode" to device.snCode),
                session = session,
                targetProjectId = pid,
            )
            effectiveOrderNo = (using["data"] as? JsonObject)?.str("orderNo").orEmpty()
        }
        val resp = postForm(
            "/order/tcpDevice/closeOrder",
            fields = mapOf("snCode" to device.snCode, "orderNo" to effectiveOrderNo),
            session = session,
            targetProjectId = pid,
        )
        if (!resp.bool("success") && resp.int("errorCode") != 307 && !resp.msg("").contains("已在")) {
            return@runCatching QzApiResult(false, errorCode = resp.int("errorCode"), message = resp.msg("关闭失败"))
        }

        repeat(5) {
            delay(900)
            val poll = postForm(
                "/order/tcpDevice/closeOrder/result/query",
                fields = mapOf("snCode" to device.snCode, "orderNo" to effectiveOrderNo),
                session = session,
                targetProjectId = pid,
            )
            val pd = poll["data"] as? JsonObject
            val moneyStr = pd?.str("consumeMoneyStr").orEmpty()
                .ifBlank { pd?.str("consumeMoney").orEmpty() }
            val st = pd?.get("state")?.let { (it as? JsonPrimitive)?.intOrNull }
            val res = pd?.get("result")?.let { (it as? JsonPrimitive)?.intOrNull }
            if (poll.bool("success") && (st == 0 || res == 0 || moneyStr.isNotBlank())) {
                val hint = if (moneyStr.isNotBlank()) "已关闭并结算 ¥$moneyStr" else "已关闭设备"
                return@runCatching QzApiResult(true, data = hint, message = hint)
            }
        }
        QzApiResult(true, data = "关闭指令已发送", message = "关闭指令已发送，请确认设备已停水")
    }.getOrElse { QzApiResult(false, message = it.message ?: "关闭失败") }

    // ---------- 蓝牙 BLE 水表通道 ----------

    suspend fun bluetoothRateOrder(
        session: QzSession,
        device: QzDevice,
        ledgerMacNoColon: String,
        queryState: QzDeviceQueryState,
    ): QzApiResult<QzBleRateData> = runCatching {
        val pid = session.targetProjectId(device.projectId)
        val sig = QzBleSigner.signRateOrder(
            loginCode = session.loginCode,
            telephone = session.telephone,
            deviceId = device.deviceId.toString(),
            xfModel = "0",
            randomNumber = queryState.randomNumber,
        ) ?: return@runCatching QzApiResult(false, message = "蓝牙签名失败")

        val resp = postForm(
            "/order/downRate/bluetooth/rateOrder",
            fields = mapOf(
                "deviceId" to device.deviceId.toString(),
                "macAddress" to ledgerMacNoColon,
                "macType" to QzBleSigner.macType(queryState.devType, queryState.a1),
                "bigTypeId" to device.bigTypeId.toString(),
                "smallTypeId" to device.smallTypeId.toString(),
                "protocolType" to queryState.protocolType,
                "randomNumber" to queryState.randomNumber.lowercase(),
                "xfModel" to "0",
                "signature" to sig,
            ),
            session = session,
            targetProjectId = pid,
        )
        if (!resp.bool("success")) {
            return@runCatching QzApiResult(false, errorCode = resp.int("errorCode"), message = resp.msg("获取蓝牙费率包失败"))
        }
        val d = resp["data"] as? JsonObject
            ?: return@runCatching QzApiResult(false, message = "费率包为空")
        val downData = d.str("downData")
        if (downData.isBlank()) {
            return@runCatching QzApiResult(false, message = "服务端未返回有效费率包")
        }
        QzApiResult(
            true,
            QzBleRateData(
                downData = downData,
                consumeDate = d.str("consumeDate"),
                orderNo = d.str("orderNo").ifBlank { d.str("liquidOrderNo") },
            ),
        )
    }.getOrElse { QzApiResult(false, message = it.message ?: "请求蓝牙费率失败") }

    suspend fun bluetoothUploadData(
        session: QzSession,
        device: QzDevice,
        queryState: QzDeviceQueryState,
        xfDataLower: String,
    ): QzApiResult<QzBleUploadData> = runCatching {
        val pid = session.targetProjectId(device.projectId)
        val sig = QzBleSigner.signUpload(session.loginCode, session.telephone, xfDataLower)
            ?: return@runCatching QzApiResult(false, message = "结算签名失败")

        val resp = postForm(
            "/order/upload/bluetooth/data",
            fields = mapOf(
                "protocolType" to queryState.protocolType,
                "randomNumber" to queryState.randomNumber.lowercase(),
                "xfData" to xfDataLower,
                "signature" to sig,
            ),
            session = session,
            targetProjectId = pid,
        )
        val code = resp.int("errorCode")
        val ok = resp.bool("success") || code in setOf(0, 206, 209)
        val d = resp["data"] as? JsonObject
        if (!ok || d == null) {
            return@runCatching QzApiResult(false, errorCode = code, message = resp.msg("结算上传失败"))
        }
        val money = d["upMoney"]?.let { (it as? JsonPrimitive)?.intOrNull }
            ?: d["consumeMoney"]?.let { (it as? JsonPrimitive)?.intOrNull }
        QzApiResult(true, QzBleUploadData(clData = d.str("clData"), upMoney = money))
    }.getOrElse { QzApiResult(false, message = it.message ?: "结算上传异常") }

    suspend fun bluetoothFailOrder(
        session: QzSession,
        device: QzDevice,
        consumeDate: String,
    ) {
        if (consumeDate.isBlank()) return
        runCatching {
            val pid = session.targetProjectId(device.projectId)
            val sig = QzBleSigner.signFail(session.loginCode, session.telephone, consumeDate) ?: return
            postForm(
                "/order/upload/bluetooth/fail",
                fields = mapOf("consumeDate" to consumeDate, "signature" to sig),
                session = session,
                targetProjectId = pid,
            )
        }
    }

    // ---------- JSON 读取工具 ----------

    private fun <T> JsonObject.toResult(mapper: (JsonElement?) -> T?): QzApiResult<T> =
        if (bool("success")) {
            QzApiResult(true, mapper(this["data"]), message = msg(""))
        } else {
            QzApiResult(false, errorCode = int("errorCode"), message = msg("操作失败"))
        }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() && it != "null" }.orEmpty()

    private fun JsonObject.int(key: String): Int =
        (this[key] as? JsonPrimitive)?.intOrNull ?: str(key).toIntOrNull() ?: 0

    private fun JsonObject.long(key: String): Long =
        (this[key] as? JsonPrimitive)?.longOrNull ?: str(key).toLongOrNull() ?: 0L

    private fun JsonObject.double(key: String): Double =
        (this[key] as? JsonPrimitive)?.doubleOrNull ?: str(key).toDoubleOrNull() ?: 0.0

    private fun JsonObject.bool(key: String): Boolean {
        val p = this[key] as? JsonPrimitive ?: return false
        p.booleanOrNull?.let { return it }
        return p.content == "true" || p.content == "1"
    }

    private fun JsonObject.msg(fallback: String): String =
        str("errorMessage").ifBlank { str("msg") }.ifBlank { fallback }
}
