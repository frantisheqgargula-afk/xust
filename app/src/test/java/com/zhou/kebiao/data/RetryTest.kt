package com.zhou.kebiao.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/**
 * 重试策略测试（D-2）。
 *
 * 关键约束：**只重试幂等操作**，且鉴权/参数错误不重试。
 * 误重试会导致重复下单、重复提交作业 —— 比不重试更糟。
 */
class RetryTest {

    @Test
    fun `首次成功不重试`() = runBlocking {
        var calls = 0
        val v = Retry.withRetry { calls++; "ok" }
        assertEquals("ok", v)
        assertEquals(1, calls)
    }

    @Test
    fun `超时重试后成功`() = runBlocking {
        var calls = 0
        val v = Retry.withRetry {
            calls++
            if (calls < 2) throw SocketTimeoutException("timeout") else "ok"
        }
        assertEquals("ok", v)
        assertEquals(2, calls)
    }

    @Test
    fun `重试次数耗尽后抛出原异常`() = runBlocking {
        var calls = 0
        val e = runCatching {
            Retry.withRetry(maxAttempts = 3) {
                calls++
                throw SocketTimeoutException("timeout")
            }
        }.exceptionOrNull()
        assertEquals("应尝试满 3 次，实际 $calls", 3, calls)
        assertTrue("应抛出原异常", e is SocketTimeoutException)
    }

    @Test
    fun `401不重试`() = runBlocking {
        var calls = 0
        runCatching {
            Retry.withRetry { calls++; throw Exception("HTTP 401 Unauthorized") }
        }
        assertEquals("鉴权失败不应重试", 1, calls)
    }

    @Test
    fun `403不重试`() = runBlocking {
        var calls = 0
        runCatching { Retry.withRetry { calls++; throw Exception("HTTP 403") } }
        assertEquals(1, calls)
    }

    @Test
    fun `400不重试`() = runBlocking {
        var calls = 0
        runCatching { Retry.withRetry { calls++; throw Exception("HTTP 400 bad request") } }
        assertEquals("参数错误重试无意义", 1, calls)
    }

    @Test
    fun `502可重试`() = runBlocking {
        var calls = 0
        runCatching {
            Retry.withRetry(maxAttempts = 2) { calls++; throw Exception("HTTP 502 bad gateway") }
        }
        assertEquals(2, calls)
    }

    @Test
    fun `协程取消立即传播不重试`() = runBlocking {
        var calls = 0
        val e = runCatching {
            Retry.withRetry { calls++; throw CancellationException("cancelled") }
        }.exceptionOrNull()
        assertTrue("取消必须向外抛", e is CancellationException)
        assertEquals("取消不应被重试", 1, calls)
    }

    @Test
    fun `默认判定分类正确`() {
        assertTrue(Retry.isDefaultRetryable(SocketTimeoutException("timeout")))
        assertTrue(Retry.isDefaultRetryable(UnknownHostException("Unable to resolve host")))
        assertTrue(Retry.isDefaultRetryable(Exception("HTTP 503")))
        assertFalse(Retry.isDefaultRetryable(Exception("HTTP 401")))
        assertFalse(Retry.isDefaultRetryable(Exception("HTTP 403")))
        assertFalse(Retry.isDefaultRetryable(Exception("HTTP 422")))
        assertFalse(Retry.isDefaultRetryable(IllegalStateException("业务状态不对")))
    }

    @Test
    fun `自定义判定可覆盖默认`() = runBlocking {
        var calls = 0
        val e = runCatching {
            Retry.withRetry(isRetryable = { false }) {
                calls++
                throw RuntimeException("anything")
            }
        }.exceptionOrNull()
        // isRetryable=false → 不重试，第一次就抛
        assertEquals("自定义判定为 false 时不应重试", 1, calls)
        assertTrue("应抛出原异常", e is RuntimeException)
    }
}