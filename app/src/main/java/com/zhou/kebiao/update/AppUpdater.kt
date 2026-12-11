package com.zhou.kebiao.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

data class AppReleaseInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Int = 0,
    val changelog: String = "",
    val apkUrl: String,
    val apkName: String = "",
    val apkSizeBytes: Long = 0L,
    val sha256: String = "",
    val htmlUrl: String = AppUpdater.RELEASES_PAGE_URL,
    val publishedAt: String = "",
)

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: AppReleaseInfo) : UpdateCheckResult()
    data class UpToDate(val currentVersionName: String, val note: String = "") : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

/**
 * GitHub Releases 应用内自动更新管理器（仓库：frantisheqgargula-afk/xust）：
 * - 优先查询 GitHub Releases API；若校园网限流或直连超时，自动回退 jsDelivr / raw 托管的 `update.json`；
 * - 下载 APK 时支持国内加速线路与 GitHub 直连自动切换，自动校验 ZIP/APK 文件头与 SHA-256 哈希；
 * - 下载存至 App 私有 `cacheDir/updates/`，通过 FileProvider 直接唤起系统覆盖安装，无需外部存储权限。
 */
object AppUpdater {

    const val GITHUB_OWNER = "frantisheqgargula-afk"
    const val GITHUB_REPO = "xust"
    const val RELEASES_PAGE_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases"
    const val RELEASES_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    val MANIFEST_FALLBACK_URLS = listOf(
        "https://cdn.jsdelivr.net/gh/$GITHUB_OWNER/$GITHUB_REPO@main/update.json",
        "https://fastly.jsdelivr.net/gh/$GITHUB_OWNER/$GITHUB_REPO@main/update.json",
        "https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/main/update.json",
    )

    private val DOWNLOAD_MIRROR_PREFIXES = listOf(
        "https://gh-proxy.com/",
        "https://ghfast.top/",
    )

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val checkHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(12, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private val downloadHttp: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(12, TimeUnit.SECONDS)
            .readTimeout(45, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    fun installedVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }.getOrDefault("2.2.0").ifBlank { "2.2.0" }

    fun installedVersionCode(context: Context): Int = runCatching {
        val pi = context.packageManager.getPackageInfo(context.packageName, 0)
        PackageInfoCompat.getLongVersionCode(pi).toInt()
    }.getOrDefault(0)

    /** 检查远端最新版本（纯 IO，异常全部封装在 `UpdateCheckResult` 中）。 */
    suspend fun checkLatestRelease(context: Context): UpdateCheckResult = withContext(Dispatchers.IO) {
        val curVerName = installedVersionName(context)
        val curVerCode = installedVersionCode(context)

        var lastError = ""
        var sawNotFound = false

        // 1. 优先尝试 GitHub Releases API
        val apiAttempt = fetchText(
            url = RELEASES_API_URL,
            accept = "application/vnd.github+json",
        )
        when (apiAttempt) {
            is FetchOutcome.Ok -> {
                val info = parseGitHubReleaseJson(apiAttempt.body)
                if (info != null) {
                    return@withContext evaluateRelease(info, curVerCode, curVerName)
                }
                lastError = "最新发布中未找到可安装的 APK 文件"
            }
            is FetchOutcome.HttpError -> {
                if (apiAttempt.code == 404) sawNotFound = true
                lastError = "GitHub 接口返回 ${apiAttempt.code}"
            }
            is FetchOutcome.NetworkError -> {
                lastError = apiAttempt.message
            }
        }

        // 2. 回退到仓库根目录 update.json（走 jsDelivr CDN / raw，规避校园网共享 IP 的 GitHub API 限流）
        for (manifestUrl in MANIFEST_FALLBACK_URLS) {
            when (val res = fetchText(manifestUrl, accept = "application/json")) {
                is FetchOutcome.Ok -> {
                    val info = parseUpdateManifestJson(res.body)
                    if (info != null) {
                        return@withContext evaluateRelease(info, curVerCode, curVerName)
                    }
                }
                is FetchOutcome.HttpError -> {
                    if (res.code == 404) sawNotFound = true
                    if (lastError.isBlank()) lastError = "清单源返回 ${res.code}"
                }
                is FetchOutcome.NetworkError -> {
                    if (lastError.isBlank()) lastError = res.message
                }
            }
        }

        if (sawNotFound) {
            UpdateCheckResult.UpToDate(curVerName, note = "仓库暂未发布新版本")
        } else {
            UpdateCheckResult.Error(lastError.ifBlank { "检查更新失败，请检查网络或稍后再试" })
        }
    }

    private fun evaluateRelease(
        info: AppReleaseInfo,
        currentVersionCode: Int,
        currentVersionName: String,
    ): UpdateCheckResult {
        return if (isNewerRelease(info, currentVersionCode, currentVersionName)) {
            UpdateCheckResult.UpdateAvailable(info)
        } else {
            UpdateCheckResult.UpToDate(currentVersionName)
        }
    }

    private sealed class FetchOutcome {
        data class Ok(val body: String) : FetchOutcome()
        data class HttpError(val code: Int) : FetchOutcome()
        data class NetworkError(val message: String) : FetchOutcome()
    }

    private fun fetchText(url: String, accept: String): FetchOutcome = runCatching {
        val req = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("User-Agent", "XustHelper-Android")
            .get()
            .build()
        checkHttp.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return FetchOutcome.HttpError(resp.code)
            /*
             * 必须显式按 UTF-8 解码。
             *
             * 事故修复：原来用 `resp.body?.string()`，它按响应头里的 charset 猜编码，
             * 而 GitHub API / jsDelivr 返回 UTF-8 JSON 时不带 `charset` 参数，
             * OkHttp 会退化成 ISO-8859-1，导致更新说明里的中文全变乱码（"鏇存柊" 之类）。
             */
            val bytes = resp.body?.bytes() ?: ByteArray(0)
            FetchOutcome.Ok(String(bytes, Charsets.UTF_8))
        }
    }.getOrElse { err ->
        FetchOutcome.NetworkError(err.message ?: "网络连接失败")
    }

    /**
     * 下载 APK 至私有 `cacheDir/updates/`，自动切换加速镜像/直连并校验 APK 魔数与 SHA-256。
     */
    suspend fun downloadApk(
        context: Context,
        info: AppReleaseInfo,
        preferMirror: Boolean = true,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
        // 清理旧的更新缓存包，避免占用空间
        updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }

        val safeName = info.apkName
            .ifBlank { "xust-helper-${info.versionName}.apk" }
            .replace(Regex("""[^A-Za-z0-9._-]"""), "_")
            .let { if (it.endsWith(".apk", ignoreCase = true)) it else "$it.apk" }
        val finalFile = File(updatesDir, safeName)
        val partFile = File(updatesDir, "$safeName.part")

        val candidates = buildDownloadCandidates(info.apkUrl, preferMirror)
        var lastErr = "下载失败"

        for (candidateUrl in candidates) {
            coroutineContext.ensureActive()
            runCatching { partFile.delete() }
            val attempt = runCatching {
                val req = Request.Builder()
                    .url(candidateUrl)
                    .header("User-Agent", "XustHelper-Android")
                    .get()
                    .build()
                downloadHttp.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) error("HTTP ${resp.code}")
                    val body = resp.body ?: error("响应体为空")
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: info.apkSizeBytes
                    val digest = MessageDigest.getInstance("SHA-256")
                    val buf = ByteArray(16 * 1024)
                    var downloaded = 0L
                    var checkedMagic = false

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            while (true) {
                                coroutineContext.ensureActive()
                                val n = input.read(buf)
                                if (n < 0) break
                                if (!checkedMagic) {
                                    checkedMagic = true
                                    if (n < 4 ||
                                        buf[0] != 0x50.toByte() ||
                                        buf[1] != 0x4B.toByte() ||
                                        buf[2] != 0x03.toByte() ||
                                        buf[3] != 0x04.toByte()
                                    ) {
                                        error("下载到的不是有效 APK 文件（镜像返回了错误页）")
                                    }
                                }
                                output.write(buf, 0, n)
                                digest.update(buf, 0, n)
                                downloaded += n
                                onProgress(downloaded, totalBytes)
                            }
                            output.flush()
                        }
                    }

                    if (downloaded < 100_000L) {
                        error("安装包体积异常（仅 $downloaded 字节）")
                    }

                    val actualSha = digest.digest().joinToString("") { b -> "%02x".format(b) }
                    if (info.sha256.isNotBlank() && !actualSha.equals(info.sha256.trim(), ignoreCase = true)) {
                        error("APK SHA-256 校验未通过，已自动丢弃")
                    }

                    if (finalFile.exists()) finalFile.delete()
                    if (!partFile.renameTo(finalFile)) {
                        partFile.copyTo(finalFile, overwrite = true)
                        partFile.delete()
                    }
                    finalFile
                }
            }
            if (attempt.isSuccess) {
                return@withContext attempt
            } else {
                lastErr = attempt.exceptionOrNull()?.message ?: "网络异常"
                runCatching { partFile.delete() }
            }
        }

        Result.failure(IllegalStateException("所有下载线路均失败：$lastErr"))
    }

    fun canInstallPackages(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()

    fun openUnknownSourcesSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    fun launchApkInstaller(context: Context, apkFile: File): Boolean = runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        true
    }.getOrDefault(false)

    // ---------------- 纯函数解析与版本比对（便于 JVM 单元测试） ----------------

    /**
     * 解析版本号为可比较的数字序列。
     *
     * ## 事故修复
     * 原实现 `cleaned.substringBefore('-')` 会把 `2.2.5-2` 和 `2.2.5-1`
     * 都截成 `2.2.5`，导致两个不同版本被判为相等 —— 用户点检查更新时
     * 明明有新版却提示"已是最新"。
     *
     * 现在把连字符后缀也纳入比较：
     *  - `2.2.5`      → [2,2,5]
     *  - `2.2.5-1`    → [2,2,5,1]
     *  - `2.2.5-2`    → [2,2,5,2]   （比 -1 新）
     *  - `2.2.4-ai-r11` → [2,2,4,11]（把 r 后面的序号也算进去）
     * 纯字母后缀（如 `-beta`）不参与，避免把 beta 判得比正式版新。
     */
    fun parseSemVer(raw: String): List<Int> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").removePrefix("V")
        // 主版本：2.2.5
        val core = cleaned.substringBefore('-').substringBefore('+')
        val nums = core.split('.').mapNotNull { part ->
            Regex("""\d+""").find(part)?.value?.toIntOrNull()
        }.toMutableList()

        // 后缀里的数字：-2 / -ai-r11 等
        val suffix = cleaned.substringAfter('-', "")
        if (suffix.isNotBlank()) {
            val suffixNums = Regex("""\d+""").findAll(suffix).mapNotNull { it.value.toIntOrNull() }.toList()
            if (suffixNums.isNotEmpty()) {
                // 保留主版本长度，把后缀数字接在后面
                nums.addAll(suffixNums)
            }
        }
        return nums
    }

    fun isNewerRelease(
        remote: AppReleaseInfo,
        currentVersionCode: Int,
        currentVersionName: String,
    ): Boolean {
        if (remote.versionCode > 0 && currentVersionCode > 0) {
            return remote.versionCode > currentVersionCode
        }
        // 版本名比较作为兜底（Release 正文未写 versionCode 时走这里）
        val r = parseSemVer(remote.versionName.ifBlank { remote.tagName })
        val c = parseSemVer(currentVersionName)
        if (r.isEmpty() || c.isEmpty()) return false
        val len = maxOf(r.size, c.size)
        for (i in 0 until len) {
            val rv = r.getOrElse(i) { 0 }
            val cv = c.getOrElse(i) { 0 }
            if (rv != cv) return rv > cv
        }
        return false
    }

    fun parseGitHubReleaseJson(rawJson: String): AppReleaseInfo? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        if (root.bool("draft") == true) return null

        val tagName = root.str("tag_name")
        if (tagName.isBlank()) return null
        val versionName = tagName.removePrefix("v").removePrefix("V")
        val body = root.str("body")
        val htmlUrl = root.str("html_url").ifBlank { RELEASES_PAGE_URL }
        val publishedAt = root.str("published_at")

        val assets = (root["assets"] as? JsonArray)?.mapNotNull { it as? JsonObject }.orEmpty()
        val apkAssets = assets.filter { asset ->
            val name = asset.str("name")
            val dl = asset.str("browser_download_url")
            name.endsWith(".apk", ignoreCase = true) && dl.startsWith("http")
        }
        if (apkAssets.isEmpty()) return null

        // 优先挑正式 release 包，避开 debug 过渡包
        val picked = apkAssets.firstOrNull { a ->
            val n = a.str("name").lowercase()
            n.contains("release") && !n.contains("debug")
        } ?: apkAssets.firstOrNull { a ->
            !a.str("name").lowercase().contains("debug")
        } ?: apkAssets.first()

        val apkUrl = picked.str("browser_download_url")
        val apkName = picked.str("name")
        val apkSize = (picked["size"] as? JsonPrimitive)?.longOrNull ?: 0L

        // GitHub Releases 原生 digest（如 "sha256:xxxx..."）优先，否则从正文提取
        val assetDigest = picked.str("digest")
            .removePrefix("sha256:")
            .removePrefix("SHA256:")
            .trim()
            .takeIf { it.matches(Regex("^[0-9a-fA-F]{64}$")) }
            .orEmpty()
        val bodySha256 = if (assetDigest.isNotBlank()) assetDigest else extractSha256FromText(body)
        val bodyVersionCode = extractVersionCodeFromText(body)

        return AppReleaseInfo(
            tagName = tagName,
            versionName = versionName,
            versionCode = bodyVersionCode,
            changelog = body.ifBlank { "包含性能优化与功能更新" },
            apkUrl = apkUrl,
            apkName = apkName,
            apkSizeBytes = apkSize,
            sha256 = bodySha256,
            htmlUrl = htmlUrl,
            publishedAt = publishedAt,
        )
    }

    fun parseUpdateManifestJson(rawJson: String): AppReleaseInfo? {
        val root = runCatching { json.parseToJsonElement(rawJson).jsonObject }.getOrNull() ?: return null
        val versionName = root.str("versionName").removePrefix("v").removePrefix("V")
        val tagName = root.str("tagName").ifBlank { if (versionName.isNotBlank()) "v$versionName" else "" }
        val apkUrl = root.str("apkUrl")
        if (tagName.isBlank() || !apkUrl.startsWith("http")) return null

        return AppReleaseInfo(
            tagName = tagName,
            versionName = versionName.ifBlank { tagName.removePrefix("v").removePrefix("V") },
            versionCode = (root["versionCode"] as? JsonPrimitive)?.intOrNull ?: 0,
            changelog = root.str("changelog").ifBlank { "包含性能优化与功能更新" },
            apkUrl = apkUrl,
            apkName = root.str("apkName"),
            apkSizeBytes = (root["apkSizeBytes"] as? JsonPrimitive)?.longOrNull ?: 0L,
            sha256 = root.str("sha256").trim(),
            htmlUrl = root.str("htmlUrl").ifBlank { RELEASES_PAGE_URL },
            publishedAt = root.str("publishedAt"),
        )
    }

    fun buildDownloadCandidates(directUrl: String, preferMirror: Boolean = true): List<String> {
        val clean = directUrl.trim()
        if (clean.isBlank()) return emptyList()
        val isGitHubDownload = clean.startsWith("https://github.com/") ||
            clean.startsWith("https://objects.githubusercontent.com/")
        if (!isGitHubDownload) return listOf(clean)

        val mirrors = DOWNLOAD_MIRROR_PREFIXES.map { prefix -> "$prefix$clean" }
        return if (preferMirror) mirrors + clean else listOf(clean) + mirrors
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { b -> "%02x".format(b) }
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return ""
        val mb = bytes / (1024.0 * 1024.0)
        return if (mb >= 1.0) "%.1f MB".format(mb) else "${bytes / 1024} KB"
    }

    private fun extractSha256FromText(text: String): String {
        if (text.isBlank()) return ""
        val tagged = Regex("""(?i)sha-?256\s*[:：=]?\s*`?([0-9a-f]{64})`?""").find(text)
        return tagged?.groupValues?.get(1).orEmpty()
    }

    private fun extractVersionCodeFromText(text: String): Int {
        if (text.isBlank()) return 0
        val m = Regex("""(?i)versionCode\s*[:：=]\s*(\d+)""").find(text)
        return m?.groupValues?.get(1)?.toIntOrNull() ?: 0
    }

    private fun JsonObject.str(key: String): String =
        (this[key] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()

    private fun JsonObject.bool(key: String): Boolean? =
        (this[key] as? JsonPrimitive)?.booleanOrNull
}
