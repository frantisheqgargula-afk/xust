package com.zhou.kebiao.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 错误文案映射测试（C）。
 *
 * ## 问题背景
 * 全项目原有 61 处 Toast，失败时常把 `it.message` 直接丢给用户，
 * 出现 "HTTP 500" / "java.net.SocketTimeoutException: timeout" 这类技术文案。
 *
 * 这里验证映射规则：每种异常都翻译成用户能行动的一句话，
 * 且**不泄露堆栈/类名**。
 */
class DescribeErrorTest {

    @Test
    fun `超时翻译为可行动提示`() {
        val msg = describeError(SocketTimeoutException("timeout"))
        assertTrue(msg.contains("超时"))
        assertTrue(msg.contains("网络"))
    }

    @Test
    fun `DNS失败翻译为检查网络`() {
        val msg = describeError(UnknownHostException("Unable to resolve host"))
        assertTrue(msg.contains("无法连接") || msg.contains("网络"))
    }

    @Test
    fun `401翻译为重新登录`() {
        val msg = describeError(Exception("HTTP 401 Unauthorized"))
        assertTrue("应提示重新登录，实际=$msg", msg.contains("登录"))
    }

    @Test
    fun `403翻译为权限问题`() {
        val msg = describeError(Exception("HTTP 403"))
        assertTrue(msg.contains("权限"))
    }

    @Test
    fun `429翻译为操作频繁`() {
        val msg = describeError(Exception("HTTP 429 Too Many Requests"))
        assertTrue(msg.contains("频繁"))
    }

    @Test
    fun `5xx翻译为服务端暂时不可用`() {
        val msg = describeError(Exception("HTTP 503"))
        assertTrue(msg.contains("服务器") || msg.contains("稍后"))
    }

    @Test
    fun `解析错误提到数据格式而非堆栈`() {
        val msg = describeError(Exception("JSON parse error at offset 12"))
        assertTrue(msg.contains("数据"))
        assertFalse("不应出现 offset 这类技术细节", msg.contains("offset"))
    }

    @Test
    fun `空消息给通用兜底`() {
        assertEquals("操作失败，请稍后重试", describeError(Exception()))
    }

    @Test
    fun `未知异常文案被截断且不超长`() {
        val long = Exception("some very long technical message ".repeat(10))
        val msg = describeError(long)
        assertTrue("应截断到 80 字内，实际 ${msg.length}", msg.length <= 80)
    }

    @Test
    fun `SSL错误提到安全连接`() {
        val msg = describeError(javax.net.ssl.SSLException("certificate verify failed"))
        assertTrue(msg.contains("安全连接") || msg.contains("证书"))
    }

    @Test
    fun `任何异常都不返回空串`() {
        listOf(
            SocketTimeoutException("x"),
            UnknownHostException("y"),
            IllegalStateException(),
            RuntimeException("z"),
        ).forEach {
            assertTrue("${it::class.simpleName} 不应返回空文案", describeError(it).isNotBlank())
        }
    }
}