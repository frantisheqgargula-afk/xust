package com.zhou.kebiao.life.parcel

import com.zhou.kebiao.data.Retry

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.webkit.CookieManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit

sealed class MtopResult {
    data class Success(val data: JsonObject, val rawRet: List<String> = emptyList()) : MtopResult()
    data class NeedLogin(val message: String) : MtopResult()
    data class NeedCaptcha(val verifyUrl: String, val message: String) : MtopResult()
    data class Failure(val code: String, val message: String) : MtopResult()
}

data class TaobaoQrSession(
    val t: String,
    val ck: String,
    val codeContent: String,
)

enum class QrPollStatus {
    WAITING,
    SCANNED,
    CONFIRMED,
    EXPIRED,
    CANCELED,
    ERROR,
}

data class QrPollResult(
    val status: QrPollStatus,
    val message: String = "",
    val session: CainiaoSession? = null,
)

data class LogisticsTraceNode(
    val time: String,
    val desc: String,
    val status: String = "",
)

data class LogisticsQueryResult(
    val mailNo: String,
    val cpName: String,
    val statusDesc: String,
    val authCode: String = "",
    val stationName: String = "",
    val traces: List<LogisticsTraceNode> = emptyList(),
)

/**
 * 淘宝 / 菜鸟 H5 MTOP 客户端：
 * - 登录：淘宝扫码（login.taobao.com/havanaone/loginLegacy/qrCode/{generate,query}.do）+ CONFIRMED 后遍历 asyncUrls 补全 Cookie，兼支持 WebView 网页登录回传；
 * - 网关：`https://h5api.m.taobao.com/h5/<api>/<version>/`（appKey = `12574478`，MD5 签名，首包 `FAIL_SYS_TOKEN_*` 自动换签重试）；
 * - 主动查询待取件列表（分页拉全）与免登录任意单号物流轨迹查询。
 */
class CainiaoMtopClient(
    private val sessionStore: CainiaoSessionStore,
    private val http: OkHttpClient = defaultHttpClient(),
) {

    @Synchronized
    fun currentSession(): CainiaoSession = sessionStore.load()

    @Synchronized
    private fun updateAndPersistCookies(
        newSetCookies: List<String>,
        nickHint: String = "",
        forcePersistEvenAnonymous: Boolean = false,
    ): CainiaoSession {
        val prev = sessionStore.load()
        val merged = prev.cookies.toMutableMap()
        applySetCookieHeaders(merged, newSetCookies)
        val nextNick = nickHint.ifBlank { prev.accountNick }
        val next = CainiaoSession(
            cookies = merged,
            accountNick = nextNick,
            updatedAtMs = System.currentTimeMillis(),
        )
        if (next.isLoggedIn || forcePersistEvenAnonymous || prev.cookies.isNotEmpty()) {
            sessionStore.save(next)
        }
        return next
    }

    @Synchronized
    fun saveWebViewCookies(cookies: Map<String, String>, nickHint: String = ""): CainiaoSession {
        val prev = sessionStore.load()
        val merged = prev.cookies.toMutableMap()
        cookies.forEach { (k, v) ->
            if (k.isNotBlank() && v.isNotBlank()) merged[k] = v
        }
        val next = CainiaoSession(
            cookies = merged,
            accountNick = nickHint.ifBlank { prev.accountNick },
            updatedAtMs = System.currentTimeMillis(),
        )
        sessionStore.save(next)
        return next
    }

    @Synchronized
    fun logout(context: Context? = null) {
        sessionStore.clear()
        if (context != null) {
            runCatching {
                val cm = CookieManager.getInstance()
                for (domain in COOKIE_DOMAINS) {
                    val raw = cm.getCookie(domain).orEmpty()
                    if (raw.isBlank()) continue
                    raw.split(';').forEach { pair ->
                        val name = pair.substringBefore('=').trim()
                        if (name.isNotEmpty()) {
                            cm.setCookie(domain, "$name=; Max-Age=0; path=/")
                        }
                    }
                }
                cm.flush()
            }
        }
    }

    /** 发起一次淘宝登录二维码生成请求。 */
    suspend fun generateQrCode(): Result<TaobaoQrSession> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "$QR_GENERATE_URL?bizEntrance=taobao_pc&appName=taobao&fromSite=0&isMobile=false"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://login.taobao.com/")
                .get()
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("二维码接口异常 (${resp.code})")
                val body = resp.body?.string().orEmpty()
                val setCookies = resp.headers("Set-Cookie")
                if (setCookies.isNotEmpty()) {
                    updateAndPersistCookies(setCookies, forcePersistEvenAnonymous = true)
                }
                val root = ParcelJson.parseToJsonElement(unwrapJsonpIfNeeded(body)).jsonObject
                val content = root["content"]?.jsonObject ?: error("二维码返回结构异常")
                val data = content["data"]?.jsonObject ?: error("未返回二维码数据")
                val t = data.str("t")
                val ck = data.str("ck")
                val codeContent = data.str("codeContent")
                if (t.isBlank() || ck.isBlank() || codeContent.isBlank()) {
                    error("二维码参数缺失，请改用网页登录")
                }
                TaobaoQrSession(t = t, ck = ck, codeContent = codeContent)
            }
        }
    }

    /** 轮询扫码状态；CONFIRMED 时顺带遍历 asyncUrls 集齐跨域 Cookie。 */
    suspend fun pollQrCode(qr: TaobaoQrSession): QrPollResult = withContext(Dispatchers.IO) {
        runCatching {
            val cookieHeader = buildCookieHeader(sessionStore.load().cookies)
            val url = "$QR_QUERY_URL?t=${enc(qr.t)}&ck=${enc(qr.ck)}&bizEntrance=taobao_pc&appName=taobao&fromSite=0"
            val reqBuilder = Request.Builder()
                .url(url)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://login.taobao.com/")
                .get()
            if (cookieHeader.isNotBlank()) reqBuilder.header("Cookie", cookieHeader)

            val workingCookies = sessionStore.load().cookies.toMutableMap()
            var qrStatus = ""
            val asyncUrls = mutableListOf<String>()
            var nickHint = ""
            var resultMsg = ""

            http.newCall(reqBuilder.build()).execute().use { resp ->
                applySetCookieHeaders(workingCookies, resp.headers("Set-Cookie"))
                val body = resp.body?.string().orEmpty()
                val root = ParcelJson.parseToJsonElement(unwrapJsonpIfNeeded(body)).jsonObject
                val content = root["content"]?.jsonObject
                val data = content?.get("data")?.jsonObject
                qrStatus = data?.str("qrCodeStatus").orEmpty().uppercase()
                resultMsg = data?.str("resultMsg").orEmpty()
                nickHint = data?.str("nick").orEmpty()

                data?.get("asyncUrls")?.asArrayOrNull()?.forEach { el ->
                    val u = (el as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    if (u.startsWith("http")) asyncUrls += u
                }
                listOf("iframeRedirectUrl", "redirectUrl").forEach { key ->
                    val u = data?.str(key).orEmpty()
                    if (u.startsWith("http") && u !in asyncUrls) asyncUrls += u
                }
            }

            when (qrStatus) {
                "CONFIRMED" -> {
                    for (asyncUrl in asyncUrls) {
                        followAndHarvestCookies(asyncUrl, workingCookies)
                    }
                    val saved = CainiaoSession(
                        cookies = workingCookies,
                        accountNick = nickHint,
                        updatedAtMs = System.currentTimeMillis(),
                    )
                    sessionStore.save(saved)
                    QrPollResult(QrPollStatus.CONFIRMED, "登录成功", saved)
                }
                "SCANED", "SCANNED" -> QrPollResult(QrPollStatus.SCANNED, "已扫码，请在淘宝手机端点击确认登录")
                "EXPIRED" -> QrPollResult(QrPollStatus.EXPIRED, "二维码已过期，请点击刷新")
                "CANCELED", "CANCELLED" -> QrPollResult(QrPollStatus.CANCELED, "已取消扫码登录")
                "NEW", "" -> QrPollResult(QrPollStatus.WAITING, "等待使用淘宝扫码")
                else -> QrPollResult(QrPollStatus.WAITING, resultMsg.ifBlank { "等待确认 ($qrStatus)" })
            }
        }.getOrElse { err ->
            QrPollResult(QrPollStatus.ERROR, err.message ?: "轮询失败")
        }
    }

    private fun followAndHarvestCookies(url: String, cookieMap: MutableMap<String, String>) {
        var currentUrl: String? = url
        var hops = 0
        while (currentUrl != null && hops < 5) {
            hops++
            val cookieHeader = buildCookieHeader(cookieMap)
            val req = Request.Builder()
                .url(currentUrl)
                .header("User-Agent", DESKTOP_UA)
                .header("Referer", "https://login.taobao.com/")
                .apply { if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader) }
                .get()
                .build()
            val nextUrl = runCatching {
                http.newCall(req).execute().use { resp ->
                    applySetCookieHeaders(cookieMap, resp.headers("Set-Cookie"))
                    val loc = resp.header("Location")
                    if (resp.code in 300..399 && !loc.isNullOrBlank()) {
                        currentUrl.toHttpUrl().resolve(loc)?.toString()
                    } else {
                        null
                    }
                }
            }.getOrNull()
            currentUrl = nextUrl
        }
    }

    /** 通用 MTOP 请求（带 `_m_h5_tk` MD5 签名，首次遇 `TOKEN_EMPTY` / `TOKEN_EXPIRED` 自动携新 token 重试）。 */
    suspend fun callMtop(
        api: String,
        version: String,
        dataJson: String,
        referer: String = CAINIAO_REFERER,
    ): MtopResult = withContext(Dispatchers.IO) {
        /*
         * D-2：网络层指数退避重试。
         *
         * MTOP 查询是幂等的（拉列表/查物流），校园网偶发超时很常见，
         * 一次性失败就让用户手动再点一次体验很差。
         *
         * 只重试这里的**查询类**调用；下单/提交等写操作不走这条路。
         * 鉴权失败（401/403）与业务错误由 Retry.isDefaultRetryable 排除。
         */
        var first: InternalMtopOutcome = InternalMtopOutcome.Ready(
            MtopResult.Failure("NO_ATTEMPT", "未发起请求"),
        )
        Retry.withRetry {
            first = executeMtopOnce(api, version, dataJson, referer)
            // 网络层异常会直接抛出并被 Retry 捕获；MtopResult 业务失败不算异常
            first
        }
        if (first is InternalMtopOutcome.TokenRetry) {
            executeMtopOnce(api, version, dataJson, referer).toPublicResult()
        } else {
            first.toPublicResult()
        }
    }

    private sealed class InternalMtopOutcome {
        data class Ready(val result: MtopResult) : InternalMtopOutcome()
        data object TokenRetry : InternalMtopOutcome()

        fun toPublicResult(): MtopResult = when (this) {
            is Ready -> result
            is TokenRetry -> MtopResult.Failure("TOKEN_RETRY_EXHAUSTED", "网关令牌刷新失败，请稍后重试")
        }
    }

    private fun executeMtopOnce(
        api: String,
        version: String,
        dataJson: String,
        referer: String,
    ): InternalMtopOutcome {
        return runCatching {
            val session = sessionStore.load()
            val token = extractTokenFromCookie(session.cookies["_m_h5_tk"])
            val ts = System.currentTimeMillis()
            val sign = computeMtopSign(token = token, timestampMs = ts, appKey = MTOP_APP_KEY, dataJson = dataJson)

            val url = "$MTOP_GATEWAY/$api/$version/" +
                "?jsv=$MTOP_JSV&appKey=$MTOP_APP_KEY&t=$ts&sign=$sign" +
                "&api=${enc(api)}&v=${enc(version)}&type=originaljson&dataType=json" +
                "&data=${enc(dataJson)}"

            val cookieHeader = buildCookieHeader(session.cookies)
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", MOBILE_UA)
                .header("Referer", referer)
                .header("Accept", "application/json, text/plain, */*")
                .apply { if (cookieHeader.isNotBlank()) header("Cookie", cookieHeader) }
                .get()
                .build()

            http.newCall(req).execute().use { resp ->
                val setCookies = resp.headers("Set-Cookie")
                if (setCookies.isNotEmpty()) {
                    updateAndPersistCookies(setCookies, forcePersistEvenAnonymous = true)
                }
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) {
                    return InternalMtopOutcome.Ready(
                        MtopResult.Failure("HTTP_${resp.code}", "网关未返回内容 (${resp.code})")
                    )
                }
                val classification = inspectMtopBody(body)
                if (classification.needsTokenRetry) {
                    return InternalMtopOutcome.TokenRetry
                }
                InternalMtopOutcome.Ready(classification.result)
            }
        }.getOrElse { err ->
            /*
             * D-2：可重试的网络异常必须**向上抛**，否则 Retry 捕获不到，重试等于无效。
             *
             * 只有"网络抖动"类（超时/DNS/连接重置）值得重试；
             * 业务失败（HTTP 4xx、响应格式异常）仍然包成 Failure 返回，
             * 让上层按原有逻辑处理，不要用重试掩盖真实问题。
             */
            if (Retry.isDefaultRetryable(err)) throw err
            InternalMtopOutcome.Ready(MtopResult.Failure("NETWORK_ERROR", err.message ?: "网络请求失败"))
        }
    }

    /** 分页拉取菜鸟所有待取件包裹，返回规范化后的 `ParcelItem` 列表。 */
    suspend fun fetchPendingPackages(): Result<List<ParcelItem>> = withContext(Dispatchers.IO) {
        val collected = mutableListOf<ParcelItem>()
        val seenKeys = mutableSetOf<String>()
        var apiVersion = "1.0"
        val nowMs = System.currentTimeMillis()
        val pageSize = 20

        for (page in 1..10) {
            val payload = buildJsonObject {
                put("tabCode", "WAIT_PICK")
                put("pageIndex", page)
                put("pageNo", page)
                put("pageSize", pageSize)
                put("scene", "TAOBAO_H5")
            }.toString()

            var outcome = callMtop(API_PENDING_LIST, apiVersion, payload)
            if (page == 1 && apiVersion == "1.0" && outcome is MtopResult.Failure &&
                outcome.code.contains("API_NOT_FOUND", ignoreCase = true)
            ) {
                apiVersion = "2.0"
                outcome = callMtop(API_PENDING_LIST, apiVersion, payload)
            }

            when (outcome) {
                is MtopResult.Success -> {
                    val pageItems = parsePendingPackageList(outcome.data, nowMs)
                    var newlyAdded = 0
                    for (item in pageItems) {
                        val key = item.cainiaoPackageId.ifBlank { item.dedupKey }
                        if (seenKeys.add(key)) {
                            collected += item
                            newlyAdded++
                        }
                    }
                    val hasMore = extractHasMore(outcome.data, pageItems.size, pageSize)
                    if (!hasMore || newlyAdded == 0) break
                }
                is MtopResult.NeedLogin -> return@withContext Result.failure(MtopNeedLoginException(outcome.message))
                is MtopResult.NeedCaptcha -> return@withContext Result.failure(
                    MtopNeedCaptchaException(outcome.verifyUrl, outcome.message)
                )
                is MtopResult.Failure -> return@withContext Result.failure(
                    IllegalStateException("${outcome.code}: ${outcome.message}")
                )
            }
        }
        Result.success(collected)
    }

    /** 免登录查询任意快递单号物流轨迹（可选手机号后四位）。 */
    suspend fun queryLogisticsByMailNo(
        mailNo: String,
        phoneTail: String = "",
    ): Result<LogisticsQueryResult> = withContext(Dispatchers.IO) {
        val cleanNo = mailNo.trim()
        if (cleanNo.isBlank()) return@withContext Result.failure(IllegalArgumentException("请输入快递单号"))

        val cleanTail = phoneTail.filter { it.isDigit() }.takeLast(4)
        val payload = buildJsonObject {
            put("mailNo", cleanNo)
            if (cleanTail.isNotEmpty()) {
                put("phone", cleanTail)
                put("receiverPhone", cleanTail)
            }
        }.toString()

        when (val res = callMtop(API_LOGISTICS_GET, "1.0", payload, referer = "https://www.cainiao.com/")) {
            is MtopResult.Success -> Result.success(parseLogisticsDetail(res.data, cleanNo))
            is MtopResult.NeedLogin -> Result.failure(MtopNeedLoginException(res.message))
            is MtopResult.NeedCaptcha -> Result.failure(MtopNeedCaptchaException(res.verifyUrl, res.message))
            is MtopResult.Failure -> Result.failure(IllegalStateException(res.message))
        }
    }

    companion object {
        const val MTOP_GATEWAY = "https://h5api.m.taobao.com/h5"
        const val MTOP_APP_KEY = "12574478"
        const val MTOP_JSV = "2.7.2"
        const val API_PENDING_LIST = "mtop.cainiao.lpc.packageservice.queryPdsPackageDataList"
        const val API_LOGISTICS_GET = "mtop.cainiao.logisticsdetail.packages.pid.orderCode.mailNo.get"
        const val QR_GENERATE_URL = "https://login.taobao.com/havanaone/loginLegacy/qrCode/generate.do"
        const val QR_QUERY_URL = "https://login.taobao.com/havanaone/loginLegacy/qrCode/query.do"
        const val CAINIAO_REFERER = "https://pages-fast.m.taobao.com/"

        const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"
        const val MOBILE_UA =
            "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Mobile Safari/537.36"

        val COOKIE_DOMAINS = listOf(
            "https://h5api.m.taobao.com",
            "https://www.taobao.com",
            "https://m.taobao.com",
            "https://login.taobao.com",
            "https://login.m.taobao.com",
            "https://pages-fast.m.taobao.com",
            "https://m.cainiao.com",
        )

        private val DATE_FMT_DASH = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")

        fun defaultHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .followRedirects(false)
            .build()

        fun extractTokenFromCookie(mh5tk: String?): String =
            mh5tk.orEmpty().substringBefore('_').trim()

        fun computeMtopSign(
            token: String,
            timestampMs: Long,
            appKey: String = MTOP_APP_KEY,
            dataJson: String,
        ): String {
            val raw = "$token&$timestampMs&$appKey&$dataJson"
            val digest = MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { b -> "%02x".format(b) }
        }

        fun unwrapJsonpIfNeeded(raw: String): String {
            val t = raw.trim()
            if (t.startsWith("{") || t.startsWith("[")) return t
            val l = t.indexOf('(')
            val r = t.lastIndexOf(')')
            if (l in 0 until r) {
                val inner = t.substring(l + 1, r).trim()
                if (inner.startsWith("{") || inner.startsWith("[")) return inner
            }
            return t
        }

        data class MtopInspection(
            val needsTokenRetry: Boolean,
            val result: MtopResult,
        )

        fun inspectMtopBody(rawBody: String): MtopInspection {
            val parsed = runCatching {
                ParcelJson.parseToJsonElement(unwrapJsonpIfNeeded(rawBody)).jsonObject
            }.getOrNull() ?: return MtopInspection(
                needsTokenRetry = false,
                result = MtopResult.Failure("BAD_JSON", "网关返回了非 JSON 数据"),
            )

            val retList = parsed["ret"]?.asArrayOrNull()?.mapNotNull {
                (it as? JsonPrimitive)?.contentOrNull
            }.orEmpty()
            val dataObj = parsed["data"] as? JsonObject ?: buildJsonObject { }

            if (retList.any { it.startsWith("SUCCESS::", ignoreCase = true) || it.equals("SUCCESS", true) }) {
                return MtopInspection(false, MtopResult.Success(dataObj, retList))
            }

            val firstRet = retList.firstOrNull().orEmpty()
            val code = firstRet.substringBefore("::")
            val msg = firstRet.substringAfter("::", firstRet).ifBlank { code.ifBlank { "请求失败" } }

            if (code == "FAIL_SYS_TOKEN_EMPTY" ||
                code == "FAIL_SYS_TOKEN_EXPIRED" ||
                code == "FAIL_SYS_TOKEN_ILLEGAL"
            ) {
                return MtopInspection(true, MtopResult.Failure(code, msg))
            }

            if (code.contains("RGV587", ignoreCase = true) ||
                code.contains("USER_VALIDATE", ignoreCase = true)
            ) {
                val verifyUrl = dataObj.str("url")
                if (verifyUrl.startsWith("http")) {
                    return MtopInspection(false, MtopResult.NeedCaptcha(verifyUrl, "需要完成淘宝人机滑块验证"))
                }
            }

            if (code.contains("SESSION_EXPIRED", ignoreCase = true) ||
                code.contains("SID_INVALID", ignoreCase = true) ||
                code.contains("NOT_LOGIN", ignoreCase = true) ||
                code.contains("LOGIN_REQUIRED", ignoreCase = true)
            ) {
                return MtopInspection(false, MtopResult.NeedLogin("淘宝登录态已失效，请重新扫码或网页登录"))
            }

            return MtopInspection(false, MtopResult.Failure(code.ifBlank { "MTOP_ERR" }, msg))
        }

        /** 解析一条或多条 Set-Cookie 响应头并写入可变 Cookie Map（支持 Max-Age=0 删除）。 */
        fun applySetCookieHeaders(cookieMap: MutableMap<String, String>, setCookies: List<String>) {
            for (header in setCookies) {
                val segments = header.split(';')
                val kv = segments.firstOrNull()?.trim().orEmpty()
                val eq = kv.indexOf('=')
                if (eq <= 0) continue
                val name = kv.substring(0, eq).trim()
                val value = kv.substring(eq + 1).trim()
                val isDeleted = value.isEmpty() ||
                    segments.drop(1).any { attr ->
                        attr.trim().equals("Max-Age=0", ignoreCase = true) ||
                            attr.trim().equals("max-age=-1", ignoreCase = true)
                    }
                if (isDeleted) {
                    cookieMap.remove(name)
                } else {
                    cookieMap[name] = value
                }
            }
        }

        private fun buildCookieHeader(cookies: Map<String, String>): String =
            cookies.entries
                .filter { it.key.isNotBlank() && it.value.isNotBlank() }
                .joinToString("; ") { "${it.key}=${it.value}" }

        /** 解析 `mtop.cainiao.lpc.packageservice.queryPdsPackageDataList` 返回的待取件清单。 */
        fun parsePendingPackageList(
            data: JsonObject,
            nowMs: Long = System.currentTimeMillis(),
        ): List<ParcelItem> {
            val array = findFirstArray(
                data,
                listOf("packageList", "dataList", "list", "packages", "items"),
                nestedContainers = listOf("result", "model", "data"),
            ) ?: return emptyList()

            val out = mutableListOf<ParcelItem>()
            for ((idx, el) in array.withIndex()) {
                val obj = el as? JsonObject ?: continue
                val stationObj = (obj["packageStation"] as? JsonObject)
                    ?: (obj["stationInfo"] as? JsonObject)
                    ?: (obj["station"] as? JsonObject)
                    ?: (obj["pickUpStation"] as? JsonObject)

                val authCode = (
                    stationObj?.str("authCode")
                        ?.ifBlank { stationObj.str("pickupCode") }
                        ?.ifBlank { stationObj.str("takeCode") }
                        ?: ""
                    ).ifBlank {
                        obj.str("authCode")
                            .ifBlank { obj.str("pickupCode") }
                            .ifBlank { obj.str("takeCode") }
                    }.trim()
                if (authCode.isBlank()) continue

                val stationName = (
                    stationObj?.str("stationName")
                        ?.ifBlank { stationObj.str("name") }
                        ?.ifBlank { stationObj.str("stationAddress") }
                        ?.ifBlank { stationObj.str("address") }
                        ?: ""
                    ).ifBlank {
                        obj.str("stationName")
                            .ifBlank { obj.str("stationAddress") }
                            .ifBlank { "菜鸟驿站" }
                    }.trim()

                val openTime = (
                    stationObj?.str("businessTime")
                        ?.ifBlank { stationObj.str("openTime") }
                        ?.ifBlank { stationObj.str("workTime") }
                        ?.ifBlank { stationObj.str("serviceTime") }
                        ?: ""
                    ).ifBlank {
                        obj.str("businessTime").ifBlank { obj.str("openTime") }
                    }.trim()

                val stayDays = parseStayDays(
                    obj["stayDays"] ?: obj["retentionDays"] ?: obj["stayDay"] ?: stationObj?.get("stayDays")
                )

                val mailNo = obj.str("mailNo")
                    .ifBlank { obj.str("waybillNo") }
                    .ifBlank { obj.str("logisticsNo") }
                    .trim()

                val carrier = obj.str("cpName")
                    .ifBlank { obj.str("expressCompanyName") }
                    .ifBlank { obj.str("companyName") }
                    .ifBlank { "菜鸟驿站" }
                    .trim()

                val goodsTitle = obj.str("goodsTitle")
                    .ifBlank { obj.str("itemTitle") }
                    .ifBlank { extractFirstGoodsTitle(obj) }
                    .trim()

                val pkgId = obj.str("packageId")
                    .ifBlank { obj.str("id") }
                    .ifBlank { mailNo }
                    .trim()

                val tsMs = parseTimestampMs(
                    obj["inTime"] ?: obj["inStationTime"] ?: obj["gmtModified"] ?: obj["gmtCreate"],
                    fallbackMs = nowMs,
                )

                val summaryBody = buildString {
                    append(carrier)
                    if (mailNo.isNotBlank()) append(" · 单号 $mailNo")
                    if (goodsTitle.isNotBlank()) append(" · $goodsTitle")
                }

                out += ParcelItem(
                    id = "cainiao:${pkgId.ifBlank { "$idx:$authCode" }}",
                    station = stationName,
                    code = authCode,
                    carrier = carrier,
                    rawBody = summaryBody,
                    receivedAtMs = tsMs,
                    source = "菜鸟",
                    mailNo = mailNo,
                    openTime = openTime,
                    stayDays = stayDays,
                    goodsTitle = goodsTitle,
                    cainiaoPackageId = pkgId,
                )
            }
            return out
        }

        fun extractHasMore(data: JsonObject, currentPageCount: Int, pageSize: Int): Boolean {
            if (currentPageCount == 0) return false
            val flag = data.boolOrNull("hasMore")
                ?: data.boolOrNull("hasNextPage")
                ?: (data["result"] as? JsonObject)?.boolOrNull("hasMore")
                ?: (data["result"] as? JsonObject)?.boolOrNull("hasNextPage")
                ?: (data["model"] as? JsonObject)?.boolOrNull("hasMore")
            if (flag != null) return flag
            return currentPageCount >= pageSize
        }

        /** 解析免登录单号物流详情 `mtop.cainiao.logisticsdetail.packages.pid.orderCode.mailNo.get`。 */
        fun parseLogisticsDetail(data: JsonObject, fallbackMailNo: String): LogisticsQueryResult {
            val container = (data["packageDetail"] as? JsonObject)
                ?: (data["data"] as? JsonObject)
                ?: (data["result"] as? JsonObject)
                ?: data

            val stationObj = (container["packageStation"] as? JsonObject)
                ?: (data["packageStation"] as? JsonObject)

            val mailNo = container.str("mailNo")
                .ifBlank { data.str("mailNo") }
                .ifBlank { fallbackMailNo }

            val cpName = container.str("cpName")
                .ifBlank { container.str("companyName") }
                .ifBlank { (container["cp"] as? JsonObject)?.str("cpName").orEmpty() }
                .ifBlank { "快递物流" }

            val statusDesc = container.str("logisticsStatusDesc")
                .ifBlank { container.str("statusDesc") }
                .ifBlank { container.str("status") }

            val authCode = (stationObj?.str("authCode") ?: container.str("authCode")).trim()
            val stationName = (stationObj?.str("stationName") ?: container.str("stationName")).trim()

            val traceArr = findFirstArray(
                container,
                listOf("fullTraceDetail", "transitList", "sectionList", "traceList", "detailList", "traces"),
                nestedContainers = listOf("logisticsTrace", "trace"),
            )
            val traces = traceArr?.mapNotNull { el ->
                val node = el as? JsonObject ?: return@mapNotNull null
                val desc = node.str("desc")
                    .ifBlank { node.str("standerdDesc") }
                    .ifBlank { node.str("traceDesc") }
                    .ifBlank { node.str("content") }
                    .trim()
                if (desc.isBlank()) return@mapNotNull null
                val time = node.str("time")
                    .ifBlank { node.str("timeStr") }
                    .ifBlank { node.str("acceptTime") }
                    .trim()
                val st = node.str("statusDesc").ifBlank { node.str("status") }.trim()
                LogisticsTraceNode(time = time, desc = desc, status = st)
            }.orEmpty()

            return LogisticsQueryResult(
                mailNo = mailNo,
                cpName = cpName,
                statusDesc = statusDesc.ifBlank { traces.firstOrNull()?.status.orEmpty() },
                authCode = authCode,
                stationName = stationName,
                traces = traces,
            )
        }

        private fun findFirstArray(
            root: JsonObject,
            keys: List<String>,
            nestedContainers: List<String>,
        ): JsonArray? {
            for (k in keys) {
                (root[k] as? JsonArray)?.let { return it }
            }
            for (containerKey in nestedContainers) {
                val child = root[containerKey] as? JsonObject ?: continue
                for (k in keys) {
                    (child[k] as? JsonArray)?.let { return it }
                }
            }
            return null
        }

        private fun extractFirstGoodsTitle(obj: JsonObject): String {
            val arr = (obj["goodsList"] as? JsonArray) ?: (obj["itemList"] as? JsonArray) ?: return ""
            val first = arr.firstOrNull() as? JsonObject ?: return ""
            return first.str("title").ifBlank { first.str("itemName") }.ifBlank { first.str("goodsName") }
        }

        private fun parseStayDays(el: JsonElement?): Int {
            val raw = (el as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (raw.isBlank()) return 0
            return raw.toIntOrNull() ?: Regex("""(\d+)""").find(raw)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        }

        private fun parseTimestampMs(el: JsonElement?, fallbackMs: Long): Long {
            val raw = (el as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (raw.isBlank()) return fallbackMs
            raw.toLongOrNull()?.let { num ->
                return if (num in 1_000_000_000L..9_999_999_999L) num * 1000L else if (num > 0L) num else fallbackMs
            }
            return runCatching {
                LocalDateTime.parse(raw.take(19), DATE_FMT_DASH)
                    .atZone(ZoneId.systemDefault())
                    .toInstant()
                    .toEpochMilli()
            }.getOrDefault(fallbackMs)
        }

        private fun JsonObject.str(key: String): String =
            (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

        private fun JsonObject.boolOrNull(key: String): Boolean? =
            (this[key] as? JsonPrimitive)?.contentOrNull?.toBooleanStrictOrNull()

        private fun JsonElement.asArrayOrNull(): JsonArray? = this as? JsonArray

        private fun enc(v: String): String = URLEncoder.encode(v, Charsets.UTF_8.name())

        // ---------------- 二维码渲染 / 保存相册 / 唤起淘宝确认 ----------------

        fun renderQrBitmap(content: String, sizePx: Int = 520): Bitmap? = runCatching {
            val hints = mapOf(
                EncodeHintType.CHARACTER_SET to "UTF-8",
                EncodeHintType.MARGIN to 1,
            )
            val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
            val pixels = IntArray(sizePx * sizePx)
            for (y in 0 until sizePx) {
                val offset = y * sizePx
                for (x in 0 until sizePx) {
                    pixels[offset + x] = if (matrix[x, y]) Color.BLACK else Color.WHITE
                }
            }
            Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
            }
        }.getOrNull()

        fun saveQrBitmapToGallery(context: Context, bitmap: Bitmap): Boolean = runCatching {
            val filename = "xust_taobao_qr_${System.currentTimeMillis()}.png"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME, filename)
                    put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/XustHelper")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
                resolver.openOutputStream(uri)?.use { out ->
                    bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                } ?: return false
                values.clear()
                values.put(MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                true
            } else {
                @Suppress("DEPRECATION")
                val inserted = MediaStore.Images.Media.insertImage(
                    context.contentResolver,
                    bitmap,
                    filename,
                    "淘宝扫码登录二维码",
                )
                !inserted.isNullOrBlank()
            }
        }.getOrDefault(false)

        fun openTaobaoQrConfirm(context: Context, codeContent: String): Boolean {
            val tbOpenUrl = "tbopen://m.taobao.com/tbopen/index.html?h5Url=${Uri.encode(codeContent)}"
            val attempts = listOf(
                Intent(Intent.ACTION_VIEW, Uri.parse(tbOpenUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                Intent(Intent.ACTION_VIEW, Uri.parse(codeContent)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    setClassName("com.taobao.taobao", "com.taobao.browser.BrowserActivity")
                },
                Intent(Intent.ACTION_VIEW, Uri.parse(codeContent)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    setPackage("com.taobao.taobao")
                },
            )
            for (intent in attempts) {
                if (runCatching { context.startActivity(intent); true }.getOrDefault(false)) return true
            }
            return false
        }
    }
}

class MtopNeedLoginException(message: String) : Exception(message)
class MtopNeedCaptchaException(val verifyUrl: String, message: String) : Exception(message)
