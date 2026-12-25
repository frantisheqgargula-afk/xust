package com.zhou.kebiao.life.ujing

import android.app.Activity
import android.content.Context
import com.alipay.sdk.app.PayTask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.KSerializer
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.HttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * U净云端 API 客户端（参考 MIT 开源项目 baijuqi/ujing-mini）。
 */
class UjingApi {

    @Volatile var token: String? = null

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(25, TimeUnit.SECONDS)
        .writeTimeout(25, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    class ApiException(val code: Int, message: String) : IOException(message)

    companion object {
        private const val HOST = "phoenix.ujing.online"
        /*
         * 2026-12 起 U净服务端要求较新版本（旧版请求会被拒：提示「版本过低」）。
         * 数值对齐官方 2.4.21（2026-11-23 更新）与 12 月可用的第三方客户端实现：
         *   x-app-code = BA，x-app-version = 2.4.21，weex-version = 1.1.85
         * 登录（ZI）与业务（BI）两组头都同步升级版本号。
         */
        private const val APP_VERSION_CODE = "2.4.21"
        private const val APP_VERSION_BIZ = "2.4.21"
        private const val WEEX_VERSION = "1.1.85"
        private const val UA = "okhttp/4.3.1"
        private const val BRAND = "Xiaomi"
        private const val MODEL = "2211133C"
    }

    private fun ziHeaders(withJson: Boolean = false): Map<String, String> = buildMap {
        put("x-app-code", "BA")
        put("x-app-version", APP_VERSION_CODE)
        put("weex-version", WEEX_VERSION)
        put("User-Agent", UA)
        put("Accept", "application/json")
        put("x-mobile-brand", BRAND)
        put("x-mobile-model", MODEL)
        put("x-user-geo", "-180.000000,-180.000000")
        if (withJson) put("Content-Type", "application/json")
    }

    private fun biHeaders(): Map<String, String> {
        val t = token ?: throw ApiException(401, "未登录 U净账号")
        return mapOf(
            "x-app-code" to "BA",
            "x-app-version" to APP_VERSION_BIZ,
            "weex-version" to WEEX_VERSION,
            "User-Agent" to UA,
            "Accept" to "application/json",
            "x-mobile-brand" to BRAND,
            "x-mobile-model" to MODEL,
            "x-user-geo" to "-180.000000,-180.000000",
            "Content-Type" to "application/json",
            "Authorization" to "Bearer $t",
        )
    }

    private fun urlOf(path: String, query: Map<String, String?>): HttpUrl {
        val b = HttpUrl.Builder()
            .scheme("https")
            .host(HOST)
            .addPathSegments(path.trimStart('/'))
        query.forEach { (k, v) -> if (v != null) b.addQueryParameter(k, v) }
        return b.build()
    }

    private suspend fun raw(
        method: String,
        path: String,
        headers: Map<String, String>,
        query: Map<String, String?> = emptyMap(),
        bodyJson: String? = null,
    ): String = withContext(Dispatchers.IO) {
        val req = Request.Builder().url(urlOf(path, query))
        headers.forEach { (k, v) -> req.header(k, v) }
        when (method) {
            "GET" -> req.get()
            "POST" -> req.post((bodyJson ?: "{}").toRequestBody(jsonMedia))
            else -> error("unsupported method $method")
        }
        client.newCall(req.build()).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            if (text.isBlank()) {
                if (resp.isSuccessful) return@withContext "{}"
                throw ApiException(resp.code, "HTTP ${resp.code}")
            }
            val parsedObj = runCatching { UjingJson.parseToJsonElement(text) as? JsonObject }.getOrNull()
            val code = parsedObj?.get("code")?.let { (it as? JsonPrimitive)?.content?.toIntOrNull() }
            if (code != null && code != 0 && code != 200) {
                val msg = parsedObj["message"]?.let { (it as? JsonPrimitive)?.content }
                    ?: parsedObj["reason"]?.let { (it as? JsonPrimitive)?.content }
                    ?: "错误码 $code"
                throw ApiException(code, msg)
            }
            if (code == null && !resp.isSuccessful) {
                throw ApiException(resp.code, "HTTP ${resp.code}")
            }
            text
        }
    }

    private fun <T> decode(text: String, serializer: KSerializer<T>): UjingEnvelope<T> {
        val root = UjingJson.parseToJsonElement(text)
        val obj = root as? JsonObject
        if (obj != null && obj.isEmpty()) return UjingEnvelope(code = 200, data = null)
        return if (obj != null && obj.containsKey("data")) {
            UjingJson.decodeFromJsonElement(UjingEnvelope.serializer(serializer), root)
        } else {
            UjingEnvelope(code = 200, data = UjingJson.decodeFromJsonElement(serializer, root))
        }
    }

    private suspend fun <T> call(
        method: String,
        path: String,
        headers: Map<String, String>,
        query: Map<String, String?> = emptyMap(),
        bodyJson: String? = null,
        serializer: KSerializer<T>,
    ): UjingEnvelope<T> = decode(raw(method, path, headers, query, bodyJson), serializer)

    // ---------- 鉴权 ----------

    suspend fun sendCaptcha(mobile: String): UjingEnvelope<JsonElement> = call(
        method = "GET",
        path = "/api/v1/captcha",
        headers = ziHeaders(),
        // 新版（BA/2.4.21）只要 mobile；旧的 AFS_SWITCH_OFF 占位参数已不需要
        query = mapOf("mobile" to mobile),
        serializer = JsonElement.serializer(),
    )

    suspend fun login(mobile: String, captcha: String): UjingEnvelope<UjingLoginData> {
        val body = UjingJson.encodeToString(UjingLoginRequest.serializer(), UjingLoginRequest(captcha, mobile))
        val env = call("POST", "/api/v1/login", ziHeaders(withJson = true), bodyJson = body, serializer = UjingLoginData.serializer())
        env.data?.token?.takeIf { it.isNotBlank() }?.let { token = it }
        return env
    }

    // ---------- 扫码 / 查空闲 / 模式 ----------

    suspend fun scanWasherCode(qrCode: String): UjingEnvelope<UjingScanResultWrap> {
        val body = UjingJson.encodeToString(UjingScanRequest.serializer(), UjingScanRequest(qrCode))
        return call("POST", "/api/v1/devices/scanWasherCode", biHeaders(), bodyJson = body, serializer = UjingScanResultWrap.serializer())
    }

    suspend fun programInfo(deviceId: String): UjingEnvelope<UjingProgramInfo> = call(
        method = "GET",
        path = "/api/v1/app/washer/devices/program/info",
        headers = biHeaders(),
        query = mapOf("deviceId" to deviceId),
        serializer = UjingProgramInfo.serializer(),
    )

    // ---------- 订单 & 支付 ----------

    suspend fun createOrder(req: UjingCreateOrderRequest): UjingEnvelope<UjingOrderData> {
        val body = UjingJson.encodeToString(UjingCreateOrderRequest.serializer(), req)
        return call("POST", "/api/v1/orders/create", biHeaders(), bodyJson = body, serializer = UjingOrderData.serializer())
    }

    suspend fun orderDetail(orderId: String): UjingEnvelope<UjingOrderData> = call(
        method = "GET",
        path = "/api/v1/orders/$orderId/detail",
        headers = biHeaders(),
        query = mapOf("additional" to "price"),
        serializer = UjingOrderData.serializer(),
    )

    suspend fun cancelOrder(orderId: String): UjingEnvelope<JsonElement> = call(
        method = "POST",
        path = "/api/v1/orders/$orderId/cancel",
        headers = biHeaders(),
        bodyJson = """{"orderId":"$orderId"}""",
        serializer = JsonElement.serializer(),
    )

    suspend fun payArguments(orderId: String, channel: String = "alipay"): UjingEnvelope<UjingPayArgumentsData> = call(
        method = "GET",
        path = "/api/v1/payment/arguments",
        headers = biHeaders(),
        query = mapOf(
            "channel" to channel,
            "orderId" to orderId,
            "payVersion" to "1",
        ),
        serializer = UjingPayArgumentsData.serializer(),
    )

    suspend fun payStatusCommon(orderId: String, channel: String = "alipay"): UjingEnvelope<JsonElement> = call(
        method = "GET",
        path = "/api/v1/payment/$orderId/payStatus",
        headers = biHeaders(),
        query = mapOf("channel" to channel),
        serializer = JsonElement.serializer(),
    )

    suspend fun lastPayStatus(orderId: String): UjingEnvelope<UjingPayStatusData> = call(
        method = "GET",
        path = "/api/v1/app/payment/$orderId/lastPayStatus",
        headers = biHeaders(),
        serializer = UjingPayStatusData.serializer(),
    )

    // ---------- BLE 云端协作 ----------

    suspend fun nordicReport(report: UjingNordicReport): UjingNordicCommandResponse {
        val body = UjingJson.encodeToString(UjingNordicReport.serializer(), report)
        val env = call(
            method = "POST",
            path = "/api/v1/ble/data/report/nordic",
            headers = biHeaders(),
            bodyJson = body,
            serializer = UjingNordicCommandResponse.serializer(),
        )
        return env.data ?: UjingNordicCommandResponse(errorCode = 0)
    }

    suspend fun bleDataReport(macAddress: String, reportData: List<String>): UjingEnvelope<JsonElement> {
        val body = UjingJson.encodeToString(
            UjingBleDataReport.serializer(),
            UjingBleDataReport(macAddress, reportData.map { it.uppercase() }),
        )
        return call("POST", "/api/v1/ble/data/report", biHeaders(), bodyJson = body, serializer = JsonElement.serializer())
    }

    suspend fun bleCommandAcquire(macAddress: String, command: String): List<UjingBleCommandPackage> {
        val body = UjingJson.encodeToString(
            UjingBleCommandAcquireRequest.serializer(),
            UjingBleCommandAcquireRequest(macAddress, command),
        )
        val env = call(
            method = "POST",
            path = "/api/v1/ble/command/acquire",
            headers = biHeaders(),
            bodyJson = body,
            serializer = ListSerializer(UjingBleCommandPackage.serializer()),
        )
        return env.data.orEmpty()
    }
}

/**
 * 支付宝官方 SDK 唤起封装（资金直入 U净官方商户账户，本应用不经手资金）。
 */
object UjingAlipayLauncher {
    const val ALIPAY_PACKAGE = "com.eg.android.AlipayGphone"

    object ResultStatus {
        const val SUCCESS = "9000"
        const val PAYING = "8000"
        const val USER_CANCELED = "6001"
        const val UNKNOWN = "6004"
    }

    fun isInstalled(context: Context): Boolean = runCatching {
        context.packageManager.getPackageInfo(ALIPAY_PACKAGE, 0)
        true
    }.getOrDefault(false)

    suspend fun pay(activity: Activity, orderInfo: String): Pair<String, String> =
        withContext(Dispatchers.IO) {
            runCatching {
                val res = PayTask(activity).payV2(orderInfo, true)
                res["resultStatus"].orEmpty() to res["memo"].orEmpty()
            }.getOrElse { e ->
                ResultStatus.UNKNOWN to (e.message ?: "唤起支付宝失败")
            }
        }
}
