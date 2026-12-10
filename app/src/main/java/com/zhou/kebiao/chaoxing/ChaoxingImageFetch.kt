package com.zhou.kebiao.chaoxing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.Base64
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import kotlin.math.max

/**
 * 题目图片 → JPEG base64（喂给多模态模型）。
 *
 * ## 三道必须同时满足的关卡（真机踩坑记录）
 *
 * ### 1. 强制 https —— 否则被 Android 系统层拦截
 * `network_security_config.xml` 的 base-config 是 `cleartextTrafficPermitted="false"`，
 * 只放行 xust.edu.cn。学习通部分页面的图片是裸 `http://p.ananas.chaoxing.com/...`，
 * 明文请求**在系统层就被拒**，异常到不了 OkHttp，只能报"取图失败"这种空话。
 * 实测：同批图片改 https 后全部 200。
 *
 * ### 2. User-Agent 必须是桌面浏览器 —— 否则 403
 * 实测结论（用户验证）：
 *  - 裸 socket 无 header            → 403
 *  - UA = python-requests/2.31.0    → 403
 *  - UA = 空字符串                  → 403
 *  - UA = Chrome/118                → 200
 *  - UA = Dalvik/2.1.0              → 200
 * Referer 完全不起作用，**唯一判据是 UA**。
 *
 * ### 3. 透明底必须铺白 —— 否则公式变黑块
 * 超星公式图多为 RGBA 透明 PNG，JPEG 无 alpha 通道，直接压缩透明区会写成黑色，
 * 模型看到黑块只能瞎选。
 *
 * 另注：`/star3/` 会被服务端重写成 `/star4/`，所以**不要自己拼 CDN 路径**，
 * 主机名之外的部分一律保持 HTML 原文。
 */
object ImageFetch {

    const val MAX_EDGE = 1024
    private const val JPEG_QUALITY = 80
    private const val TAG = "ChaoxingAI"

    private val client: OkHttpClient get() = ChaoxingImageClient

    /** 取图失败的完整信息，便于区分 UA 403 / 明文拦截 / 404 / SSL */
    data class FailedImg(
        val url: String,
        val httpStatus: Int? = null,
        val errType: String = "",
        val detail: String = "",
    ) {
        fun describe(): String = buildString {
            append(url.take(100))
            append("  [")
            append(if (httpStatus != null) "HTTP $httpStatus" else errType.ifBlank { "未知" })
            append("]")
            if (detail.isNotBlank()) append("  ").append(detail.take(80))
        }
    }

    /** 取图结果：成功给 base64，失败给结构化原因 */
    sealed interface Result {
        data class Ok(val base64: String) : Result
        data class Fail(val failed: FailedImg) : Result
    }

    suspend fun fetch(
        url: String,
        cookies: Map<String, String> = emptyMap(),
        maxEdge: Int = MAX_EDGE,
        quality: Int = JPEG_QUALITY,
    ): Result = withContext(Dispatchers.IO) {
        val safeUrl = forceHttps(url)
        if (safeUrl.isBlank()) {
            return@withContext Result.Fail(FailedImg(url, errType = "InvalidUrl", detail = "地址为空或不可识别"))
        }

        // 带 Cookie 优先；失败再试裸请求（实测图片不需要 cookie，只要 UA 像浏览器）
        val (bytes, fail) = fetchBytesDetailed(safeUrl, cookies, withCookies = true)
            .let { if (it.first != null) it else fetchBytesDetailed(safeUrl, cookies, withCookies = false) }
        if (bytes == null) {
            return@withContext Result.Fail(fail ?: FailedImg(safeUrl, errType = "Unknown"))
        }

        val decoded = decodeScaled(bytes, maxEdge)
        if (decoded == null) {
            return@withContext Result.Fail(
                FailedImg(safeUrl, errType = "Decode", detail = "字节 ${bytes.size} 无法解码为图片"),
            )
        }

        val flat = flattenOnWhite(decoded)
        if (flat !== decoded) decoded.recycle()

        val out = ByteArrayOutputStream()
        val ok = flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
        val w = flat.width
        val h = flat.height
        flat.recycle()
        if (!ok) {
            return@withContext Result.Fail(FailedImg(safeUrl, errType = "Encode", detail = "JPEG 压缩失败"))
        }
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        Log.d(TAG, "取图成功 ${w}x${h} jpeg=${out.size()}B b64=${b64.length}B url=${safeUrl.take(80)}")
        Result.Ok(b64)
    }

    /** 兼容旧调用点：只要 base64，失败返回 null */
    suspend fun toBase64(
        url: String,
        cookies: Map<String, String> = emptyMap(),
        maxEdge: Int = MAX_EDGE,
        quality: Int = JPEG_QUALITY,
    ): String? = when (val r = fetch(url, cookies, maxEdge, quality)) {
        is Result.Ok -> r.base64
        is Result.Fail -> {
            Log.w(TAG, "取图失败：${r.failed.describe()}")
            null
        }
    }

    /** 强制 https：从根上绕开 Android 明文拦截，不需要改系统配置 */
    fun forceHttps(raw: String): String {
        val s = raw.trim()
        if (s.isBlank()) return ""
        return when {
            s.startsWith("https://") -> s
            s.startsWith("http://") -> "https://" + s.substring(7)
            s.startsWith("//") -> "https:" + s
            else -> s
        }
    }

    private fun fetchBytesDetailed(
        url: String,
        cookies: Map<String, String>,
        withCookies: Boolean,
    ): Pair<ByteArray?, FailedImg?> {
        if (!url.startsWith("https://")) {
            return null to FailedImg(
                url = url,
                errType = "CleartextBlocked",
                detail = "非 https 地址会被系统明文策略拦截",
            )
        }
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ChaoxingApi.UA)
                .header("Referer", "https://mooc1.chaoxing.com/")
                .header("Accept", "image/*,*/*;q=0.8")
                .apply {
                    if (withCookies && cookies.isNotEmpty()) {
                        header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                    }
                }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    Log.w(
                        TAG,
                        "取图 HTTP ${resp.code} cookie=$withCookies host=${resp.request.url.host} url=${url.take(100)}",
                    )
                    return null to FailedImg(
                        url = url,
                        httpStatus = resp.code,
                        detail = when (resp.code) {
                            403 -> "被防盗链拒绝（UA 需为桌面浏览器）"
                            404 -> "地址不存在"
                            301, 302 -> "需要跟随重定向"
                            else -> ""
                        },
                    )
                }
                val b = resp.body?.bytes()
                if (b == null || b.isEmpty()) {
                    return null to FailedImg(url, resp.code, detail = "响应体为空")
                }
                Log.d(TAG, "取图原始 ${b.size}B cookie=$withCookies host=${resp.request.url.host}")
                b to null
            }
        } catch (e: Throwable) {
            val type = when {
                e.message?.contains("CLEARTEXT", ignoreCase = true) == true -> "CleartextBlocked"
                e is javax.net.ssl.SSLException -> "Ssl"
                e is java.net.SocketTimeoutException -> "Timeout"
                e is java.net.UnknownHostException -> "Dns"
                else -> e::class.simpleName ?: "Unknown"
            }
            Log.w(TAG, "取图异常 $type: ${e.message?.take(120)} url=${url.take(100)}")
            null to FailedImg(url = url, errType = type, detail = e.message?.take(120).orEmpty())
        }
    }

    /**
     * 把带 alpha 的图铺到白底上。
     *
     * 不铺白 → 透明区在 JPEG 里变黑 → 公式/文字不可读 → 模型瞎选。
     */
    private fun flattenOnWhite(src: Bitmap): Bitmap {
        val flat = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(flat)
        canvas.drawColor(Color.WHITE)
        canvas.drawBitmap(src, 0f, 0f, Paint(Paint.FILTER_BITMAP_FLAG))
        return flat
    }

    /** 先读 bounds 再按 2 的幂降采样，最后精确缩放到长边 ≤ maxEdge。 */
    private fun decodeScaled(bytes: ByteArray, maxEdge: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxEdge || bounds.outHeight / (sample * 2) >= maxEdge) {
            sample *= 2
        }
        val raw = BitmapFactory.decodeByteArray(
            bytes, 0, bytes.size,
            BitmapFactory.Options().apply { inSampleSize = sample },
        ) ?: return null

        val longEdge = max(raw.width, raw.height)
        if (longEdge <= maxEdge) return raw

        val ratio = maxEdge.toFloat() / longEdge
        val w = max(1, (raw.width * ratio).toInt())
        val h = max(1, (raw.height * ratio).toInt())
        val scaled = Bitmap.createScaledBitmap(raw, w, h, true)
        if (scaled !== raw) raw.recycle()
        scaled
    }.getOrNull()
}