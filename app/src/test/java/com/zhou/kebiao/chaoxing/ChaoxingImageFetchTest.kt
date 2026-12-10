package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 取图三道关卡的回归测试（第二十一歩）。
 *
 * ## 真机诊断（用户实测提供）
 * | 请求条件 | 结果 |
 * |---|---|
 * | 裸 socket 无 header | 403 |
 * | UA = python-requests | 403 |
 * | UA = 空 | 403 |
 * | UA = Chrome/118 | 200 |
 * | UA = Dalvik/2.1.0 | 200 |
 * | Referer | 完全不起作用 |
 *
 * 结论：**唯一判据是 User-Agent**；图片不需要 cookie。
 *
 * ## 另一个独立故障
 * 失败的恰好是裸 `http://` 的两题，Q3/Q4 是 https 所以正常。
 * 本项目 network_security_config 的 base-config 是
 * cleartextTrafficPermitted="false"，只放行 xust.edu.cn，
 * 所以 chaoxing.com 的明文图片**在系统层就被拦**，异常到不了 OkHttp。
 *
 * 修法：强制 https。不改系统配置。
 */
class ChaoxingImageFetchTest {

    @Test
    fun `http地址被强制升级为https`() {
        assertEquals(
            "https://p.ananas.chaoxing.com/star3/origin/a.png",
            ImageFetch.forceHttps("http://p.ananas.chaoxing.com/star3/origin/a.png"),
        )
    }

    @Test
    fun `https地址保持不变`() {
        val u = "https://p.ananas.chaoxing.com/star3/origin/b.png"
        assertEquals(u, ImageFetch.forceHttps(u))
    }

    @Test
    fun `协议相对地址补全https`() {
        assertEquals(
            "https://p.ananas.chaoxing.com/c.png",
            ImageFetch.forceHttps("//p.ananas.chaoxing.com/c.png"),
        )
    }

    @Test
    fun `升级后不含明文http前缀`() {
        val upgraded = ImageFetch.forceHttps("http://p.ananas.chaoxing.com/x.png")
        assertFalse("不得残留 http://", upgraded.startsWith("http://"))
        assertTrue(upgraded.startsWith("https://"))
    }

    @Test
    fun `空地址返回空`() {
        assertEquals("", ImageFetch.forceHttps(""))
        assertEquals("", ImageFetch.forceHttps("   "))
    }

    @Test
    fun `star3路径保持原样不自己拼star4`() {
        // 服务端会把 /star3/ 重写为 /star4/，客户端不应预先改写
        val raw = "http://p.ananas.chaoxing.com/star3/origin/6b0b.png"
        val upgraded = ImageFetch.forceHttps(raw)
        assertTrue("路径应保持 /star3/", upgraded.contains("/star3/origin/6b0b.png"))
        assertFalse("不应预先改成 /star4/", upgraded.contains("/star4/"))
    }

    @Test
    fun `UA常量是桌面浏览器而非okhttp`() {
        val ua = ChaoxingApi.UA
        assertTrue("UA 必须像浏览器否则 403", ua.contains("Mozilla/5.0"))
        assertTrue(ua.contains("Chrome/"))
        assertFalse("不能是 okhttp 默认 UA", ua.contains("okhttp", ignoreCase = true))
        assertFalse("不能是 Dalvik 之外的默认值", ua.contains("python", ignoreCase = true))
    }

    @Test
    fun `FailedImg能区分错误类型并给出可读描述`() {
        val forbidden = ImageFetch.FailedImg(
            url = "https://p.ananas.chaoxing.com/a.png",
            httpStatus = 403,
            detail = "被防盗链拒绝（UA 需为桌面浏览器）",
        )
        val desc = forbidden.describe()
        assertTrue(desc.contains("HTTP 403"))
        assertTrue(desc.contains("防盗链"))

        val cleartext = ImageFetch.FailedImg(
            url = "http://p.ananas.chaoxing.com/b.png",
            errType = "CleartextBlocked",
            detail = "非 https 地址会被系统明文策略拦截",
        )
        val desc2 = cleartext.describe()
        assertTrue("必须能区分明文拦截与 403", desc2.contains("CleartextBlocked"))
        assertTrue(desc2.contains("明文"))
    }

    @Test
    fun `取图失败描述包含地址便于定位`() {
        val f = ImageFetch.FailedImg(url = "https://p.ananas.chaoxing.com/star3/origin/zzz.png", httpStatus = 404)
        assertTrue(f.describe().contains("zzz.png"))
    }
}