package com.zhou.kebiao.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdaterTest {

    @Test
    fun `isNewerRelease compares versionCode and semantic versions numerically`() {
        val base = AppReleaseInfo(
            tagName = "v2.2.0",
            versionName = "2.2.0",
            versionCode = 11,
            apkUrl = "https://github.com/frantisheqgargula-afk/xust/releases/download/v2.2.0/app.apk",
        )
        assertFalse(AppUpdater.isNewerRelease(base, 11, "2.2.0"))
        assertTrue(AppUpdater.isNewerRelease(base.copy(versionCode = 12), 11, "2.2.0"))
        assertFalse(AppUpdater.isNewerRelease(base.copy(versionCode = 10), 11, "2.2.0"))

        // Without versionCode: semantic version numeric comparison (2.10.0 > 2.2.0)
        val semVerHigher = base.copy(tagName = "v2.10.0", versionName = "2.10.0", versionCode = 0)
        assertTrue(AppUpdater.isNewerRelease(semVerHigher, 11, "2.2.0"))

        val semVerSame = base.copy(tagName = "v2.2.0", versionName = "2.2.0", versionCode = 0)
        assertFalse(AppUpdater.isNewerRelease(semVerSame, 11, "2.2.0"))

        val semVerOlder = base.copy(tagName = "v2.1.9", versionName = "2.1.9", versionCode = 0)
        assertFalse(AppUpdater.isNewerRelease(semVerOlder, 11, "2.2.0"))
    }

    @Test
    fun `parseGitHubReleaseJson prefers release apk, parses digest and versionCode, skips draft`() {
        val sha = "a".repeat(64)
        val raw = """
            {
              "tag_name": "v2.3.0",
              "draft": false,
              "html_url": "https://github.com/frantisheqgargula-afk/xust/releases/tag/v2.3.0",
              "published_at": "2026-12-06T08:00:00Z",
              "body": "### 更新内容\n- 新增功能\nversionCode: 12\n",
              "assets": [
                {
                  "name": "xust-helper-v2.3.0-debug.apk",
                  "size": 24000000,
                  "browser_download_url": "https://github.com/frantisheqgargula-afk/xust/releases/download/v2.3.0/xust-helper-v2.3.0-debug.apk"
                },
                {
                  "name": "xust-helper-v2.3.0-release.apk",
                  "size": 18500000,
                  "digest": "sha256:$sha",
                  "browser_download_url": "https://github.com/frantisheqgargula-afk/xust/releases/download/v2.3.0/xust-helper-v2.3.0-release.apk"
                }
              ]
            }
        """.trimIndent()

        val info = AppUpdater.parseGitHubReleaseJson(raw)
        assertNotNull(info)
        info!!
        assertEquals("v2.3.0", info.tagName)
        assertEquals("2.3.0", info.versionName)
        assertEquals(12, info.versionCode)
        assertEquals("xust-helper-v2.3.0-release.apk", info.apkName)
        assertEquals(18500000L, info.apkSizeBytes)
        assertEquals(sha, info.sha256)

        val draftJson = raw.replace("\"draft\": false", "\"draft\": true")
        assertNull(AppUpdater.parseGitHubReleaseJson(draftJson))
    }

    @Test
    fun `parseGitHubReleaseJson falls back to SHA-256 in release body`() {
        val bodySha = "0123456789abcdef".repeat(4)
        val raw = """
            {
              "tag_name": "v2.2.1",
              "draft": false,
              "body": "修复若干问题\nSHA-256: `$bodySha`",
              "assets": [
                {
                  "name": "xust-helper-v2.2.1.apk",
                  "size": 18000000,
                  "browser_download_url": "https://github.com/frantisheqgargula-afk/xust/releases/download/v2.2.1/xust-helper-v2.2.1.apk"
                }
              ]
            }
        """.trimIndent()
        val info = AppUpdater.parseGitHubReleaseJson(raw)!!
        assertEquals(bodySha, info.sha256)
    }

    @Test
    fun `parseUpdateManifestJson parses update json fallback cleanly`() {
        val sha = "f".repeat(64)
        val manifest = """
            {
              "versionCode": 12,
              "versionName": "2.3.0",
              "tagName": "v2.3.0",
              "apkName": "xust-helper-v2.3.0-release.apk",
              "apkUrl": "https://github.com/frantisheqgargula-afk/xust/releases/download/v2.3.0/xust-helper-v2.3.0-release.apk",
              "apkSizeBytes": 18432000,
              "sha256": "$sha",
              "changelog": "优化体验"
            }
        """.trimIndent()
        val info = AppUpdater.parseUpdateManifestJson(manifest)!!
        assertEquals(12, info.versionCode)
        assertEquals("2.3.0", info.versionName)
        assertEquals(sha, info.sha256)
        assertEquals("优化体验", info.changelog)
    }

    @Test
    fun `buildDownloadCandidates orders mirrors and direct url and sha256Hex matches vector`() {
        val ghUrl = "https://github.com/frantisheqgargula-afk/xust/releases/download/v2.2.0/app.apk"
        val mirrorFirst = AppUpdater.buildDownloadCandidates(ghUrl, preferMirror = true)
        assertTrue(mirrorFirst.size >= 3)
        assertTrue(mirrorFirst.first().contains(ghUrl))
        assertEquals(ghUrl, mirrorFirst.last())

        val directFirst = AppUpdater.buildDownloadCandidates(ghUrl, preferMirror = false)
        assertEquals(ghUrl, directFirst.first())

        val customUrl = "https://example.com/app.apk"
        assertEquals(listOf(customUrl), AppUpdater.buildDownloadCandidates(customUrl, preferMirror = true))

        // SHA-256("") == e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855
        assertEquals(
            "e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855",
            AppUpdater.sha256Hex(ByteArray(0)),
        )
    }

    @Test
    fun `连字符后缀参与版本比较`() {
        // 事故回归：substringBefore('-') 会把 2.2.5-2 和 2.2.5-1 都截成 2.2.5，
        // 两个不同版本被判为相等，用户点检查更新永远提示"已是最新"。
        assertFalse(
            "2.2.5-2 应比 2.2.5-1 新",
            !AppUpdater.isNewerRelease(
                releaseInfo(name = "2.2.5-2", code = 0),
                0,
                "2.2.5-1",
            ),
        )
        assertTrue(
            "2.2.5-1 不应比 2.2.5-2 新",
            !AppUpdater.isNewerRelease(
                releaseInfo(name = "2.2.5-1", code = 0),
                0,
                "2.2.5-2",
            ),
        )
        // 无后缀的正式版应比带后缀的旧
        assertTrue(
            "2.2.5 不应比 2.2.5-1 新",
            !AppUpdater.isNewerRelease(releaseInfo(name = "2.2.5", code = 0), 0, "2.2.5-1"),
        )
    }

    @Test
    fun `parseSemVer 保留后缀数字`() {
        assertEquals(listOf(2, 2, 5), AppUpdater.parseSemVer("2.2.5"))
        assertEquals(listOf(2, 2, 5, 1), AppUpdater.parseSemVer("2.2.5-1"))
        assertEquals(listOf(2, 2, 5, 2), AppUpdater.parseSemVer("v2.2.5-2"))
        // r11 这种后缀的序号也要保留
        assertEquals(listOf(2, 2, 4, 11), AppUpdater.parseSemVer("2.2.4-ai-r11"))
    }

    @Test
    fun `纯字母后缀不影响新旧判定`() {
        // -beta 这类预发布后缀不应被判定为比正式版新
        assertFalse(
            "2.2.5-beta 不应比 2.2.5 新",
            AppUpdater.isNewerRelease(releaseInfo(name = "2.2.5-beta", code = 0), 0, "2.2.5"),
        )
    }

    private fun releaseInfo(name: String, code: Int) = AppReleaseInfo(
        tagName = "v$name",
        versionName = name,
        versionCode = code,
        apkUrl = "https://example.com/app.apk",
    )
}
