package com.zhou.kebiao.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay

/**
 * 网络请求重试（D-2）。
 *
 * ## 为什么需要
 * 多数网络调用一次性失败即抛。校园网环境下偶发超时很常见，
 * 用户只能手动再点一次。
 *
 * ## 边界（很重要）
 * **只对幂等操作自动重试**。GET 查询（课表/成绩/空教室/物流）可以重试；
 * POST 下单、提交作业、扣费类**绝不能**自动重试 —— 网络超时不代表服务端没执行，
 * 重试会造成重复下单/重复提交。
 *
 * 所以这里不做"全局自动包装"，而是提供一个显式函数，调用方自己判断是否幂等。
 */
object Retry {

    /** 默认最多 2 次（即首次 + 1 次重试），避免拖长用户等待 */
    const val DEFAULT_MAX_ATTEMPTS = 2

    /** 基础退避毫秒。第 n 次重试等待 base * 2^(n-1) */
    private const val BASE_DELAY_MS = 400L

    /**
     * 对幂等操作执行带指数退避的重试。
     *
     * @param maxAttempts 最多尝试次数（含首次）
     * @param isRetryable 判断该异常是否值得重试。默认只重试网络类异常，
     *                    鉴权失败（401/403）、参数错误（4xx）不重试
     * @param block 实际执行的挂起操作
     *
     * 注意：`CancellationException` 一律向上抛，不吞（协程取消必须能传播）。
     */
    suspend fun <T> withRetry(
        maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
        isRetryable: (Throwable) -> Boolean = ::isDefaultRetryable,
        block: suspend () -> T,
    ): T {
        var lastThrowable: Throwable? = null
        val attempts = maxAttempts.coerceAtLeast(1)

        for (attempt in 1..attempts) {
            try {
                return block()
            } catch (ce: CancellationException) {
                throw ce // 协程取消必须传播，不能当作可重试错误
            } catch (t: Throwable) {
                lastThrowable = t
                val canRetry = attempt < attempts && isRetryable(t)
                if (!canRetry) throw t
                // 指数退避：400ms → 800ms → 1600ms…
                delay(BASE_DELAY_MS shl (attempt - 1))
            }
        }
        throw lastThrowable ?: IllegalStateException("重试失败")
    }

    /**
     * 默认重试判定：只重试"网络层抖动"和"服务端临时故障"。
     *
     * 明确**不重试**的情况：
     *  - 401 / 403：凭据无效，重试还是失败
     *  - 400 / 422：请求本身有问题
     *  - 业务异常（解析失败、状态不对）
     */
    fun isDefaultRetryable(t: Throwable): Boolean {
        val msg = t.message.orEmpty()
        val name = t::class.simpleName.orEmpty()
        return when {
            // 明确不可重试
            name.contains("Cancellation", true) -> false
            msg.contains("401") || msg.contains("403") -> false
            msg.contains("400") || msg.contains("422") -> false
            // 可重试：网络类
            name.contains("Timeout", true) || msg.contains("timeout", true) -> true
            name.contains("UnknownHost", true) || msg.contains("UnknownHost", true) -> true
            msg.contains("Connection reset", true) -> true
            msg.contains("Unable to resolve", true) -> true
            msg.contains("SocketException", true) -> true
            // 服务端临时故障
            msg.contains("500") || msg.contains("502") ||
                msg.contains("503") || msg.contains("504") -> true
            else -> false
        }
    }
}