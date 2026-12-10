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
import kotlin.math.min

/**
 * 题目图片 → JPEG base64（喂给多模态模型）。
 *
 * ## 关键修复（真机全错的直接原因之一）
 *
 * 超星的公式图大量是 **RGBA 透明底 PNG**。JPEG 没有 alpha 通道，
 * 直接 `compress(JPEG)` 会把透明区域写成黑色 —— 模型看到的是"黑底黑字"或整块黑，
 * 根本读不到公式，于是只能瞎选（表现为全部落到兜底值）。
 *
 * 修法：转码前先用白底铺平（[flattenOnWhite]），再做 JPEG。
 * 这是必须的，不是可选优化。
 */
object ImageFetch {

    const val MAX_EDGE = 1024
    private const val JPEG_QUALITY = 80
    private const val TAG = "ChaoxingAI"

    private val client: OkHttpClient get() = ChaoxingImageClient

    /**
     * 抓图 → 铺白底 → 缩放 → JPEG → base64。
     *
     * 事故修复：超星图片托管在 p.ananas.chaoxing.com 等**独立子域**，
     * 若 Cookie 处理不当（例如只带原始 host 的 Cookie）会 403/404。
     * 这里用两级尝试：
     *   1) 带上全部 Cookie（学习通的图片鉴权通常接受主站 Cookie）
     *   2) 失败后尝试不带 Cookie 的裸请求（部分公共图片资源可直连）
     * 并把 HTTP 状态码写进日志，便于定位是鉴权问题还是地址问题。
     */
    suspend fun toBase64(
        url: String,
        cookies: Map<String, String> = emptyMap(),
        maxEdge: Int = MAX_EDGE,
        quality: Int = JPEG_QUALITY,
    ): String? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null

        val bytes = fetchBytes(url, cookies, withCookies = true)
            ?: fetchBytes(url, cookies, withCookies = false)
            ?: run {
                Log.w(TAG, "取图彻底失败 url=${url.take(120)}")
                return@withContext null
            }

        val decoded = decodeScaled(bytes, maxEdge)
        if (decoded == null) {
            Log.w(TAG, "图片解码失败 bytes=${bytes.size} url=${url.take(120)}")
            return@withContext null
        }

        val flat = flattenOnWhite(decoded)
        if (flat !== decoded) decoded.recycle()

        val out = ByteArrayOutputStream()
        val ok = flat.compress(Bitmap.CompressFormat.JPEG, quality, out)
        val w = flat.width
        val h = flat.height
        flat.recycle()
        if (!ok) {
            Log.w(TAG, "JPEG 编码失败 url=${url.take(120)}")
            return@withContext null
        }
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        Log.d(TAG, "取图成功 ${w}x${h} jpeg=${out.size()}B b64=${b64.length}B url=${url.take(80)}")
        b64
    }

    private fun fetchBytes(
        url: String,
        cookies: Map<String, String>,
        withCookies: Boolean,
    ): ByteArray? = runCatching {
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
                    "取图 HTTP ${resp.code} cookie=${withCookies} host=${resp.request.url.host} url=${url.take(100)}",
                )
                return@use null
            }
            val b = resp.body?.bytes()
            if (b == null || b.isEmpty()) {
                Log.w(TAG, "取图空体 cookie=$withCookies url=${url.take(100)}")
                return@use null
            }
            Log.d(TAG, "取图原始 ${b.size}B cookie=$withCookies host=${resp.request.url.host}")
            b
        }
    }.getOrNull()

    /**
     * 把带 alpha 的图铺到白底上。
     *
     * 不铺白 → 透明区在 JPEG 里变黑 → 公式/文字不可读 → 模型瞎选。
     * 注意：即使原图本来就有 alpha，这里也统一重建一次，
     * 因为 BitmapFactory 解码出的 Bitmap 可能带 Config.HARDWARE 或复用池，不可预测。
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