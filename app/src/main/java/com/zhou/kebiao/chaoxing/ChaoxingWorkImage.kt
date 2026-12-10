package com.zhou.kebiao.chaoxing

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 题干 / 选项图片加载（不引 Coil 等新依赖）。
 *
 * 与实现规格的差异（性能修正）：规格示例里每张图都 `OkHttpClient()` 新建客户端，
 * 20 题约 60 张图会造成连接池/线程池反复创建。这里改为进程级单例 client + LruCache。
 */
/** 进程级图片 client：UI 显示与 AI 取图共用，避免重复建连接池。 */
internal val ChaoxingImageClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(22, TimeUnit.SECONDS)
        .build()
}

private object WorkImageLoader {

    /** 一份作业 20 题约 60 张图，按 1/8 可用内存缓存位图 */
    private val cache: LruCache<String, Bitmap> by lazy {
        val maxKb = (Runtime.getRuntime().maxMemory() / 1024 / 8).toInt()
        object : LruCache<String, Bitmap>(maxKb) {
            override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
        }
    }

    suspend fun load(url: String, cookies: Map<String, String>): Bitmap? = withContext(Dispatchers.IO) {
        cache.get(url)?.let { return@withContext it }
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
        val bmp = runCatching {
            ChaoxingImageClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                // 先读 bounds 再按需降采样，避免大图 OOM
                val bytes = resp.body?.bytes() ?: return@use null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                val target = 1080
                while (bounds.outWidth / (sample * 2) >= target) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            }
        }.getOrNull()
        if (bmp != null) cache.put(url, bmp)
        bmp
    }
}

/**
 * 作业题干/选项图片。加载失败或为空时显示占位底色，不阻塞答题。
 */
@Composable
fun WorkImage(
    url: String,
    cookies: Map<String, String>,
    modifier: Modifier = Modifier,
) {
    var bmp by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        if (url.isNotBlank()) bmp = WorkImageLoader.load(url, cookies)
    }
    val shape = RoundedCornerShape(10.dp)
    val current = bmp
    if (current != null) {
        Image(
            bitmap = current.asImageBitmap(),
            contentDescription = null,
            contentScale = ContentScale.FillWidth,
            modifier = modifier.fillMaxWidth().clip(shape),
        )
    } else {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clip(shape)
                .background(Color(0xFFF3F4F6)),
        )
    }
}