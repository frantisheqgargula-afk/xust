package com.zhou.kebiao.chaoxing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream

/**
 * 题目图片 → base64（喂给多模态模型）。
 *
 * 为什么要处理：学习通题干图动辄 2000px 宽，直接原始字节喂模型会
 * ① 流量大 ② token 浪费 ③ 超过部分接口的上限。
 * 长边压到 [MAX_EDGE] 再 JPEG 质量 80，数学公式图仍足够识别，体积通常降一个数量级。
 *
 * 与 [WorkImageLoader] 共用同一个 OkHttpClient（不重复建连接池）。
 */
object ImageFetch {

    const val MAX_EDGE = 1024
    private const val JPEG_QUALITY = 80

    /** 复用 UI 那边的进程级 client，避免每次调用新建连接池。 */
    private val client: OkHttpClient get() = ChaoxingImageClient

    suspend fun toBase64(
        url: String,
        cookies: Map<String, String> = emptyMap(),
        maxEdge: Int = MAX_EDGE,
    ): String? = withContext(Dispatchers.IO) {
        if (url.isBlank()) return@withContext null
        val bytes = runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ChaoxingApi.UA)
                .header("Referer", "https://mooc1.chaoxing.com/")
                .apply {
                    if (cookies.isNotEmpty()) {
                        header("Cookie", cookies.entries.joinToString("; ") { "${it.key}=${it.value}" })
                    }
                }
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                resp.body?.bytes()
            }
        }.getOrNull() ?: return@withContext null

        val decoded = decodeScaled(bytes, maxEdge) ?: return@withContext null
        val out = ByteArrayOutputStream()
        decoded.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        decoded.recycle()
        Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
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

        val longEdge = maxOf(raw.width, raw.height)
        if (longEdge <= maxEdge) return raw

        val ratio = maxEdge.toFloat() / longEdge
        val w = (raw.width * ratio).toInt().coerceAtLeast(1)
        val h = (raw.height * ratio).toInt().coerceAtLeast(1)
        val scaled = Bitmap.createScaledBitmap(raw, w, h, true)
        if (scaled !== raw) raw.recycle()
        scaled
    }.getOrNull()
}