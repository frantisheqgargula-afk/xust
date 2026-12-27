package com.zhou.kebiao.life.ujing

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient

internal const val WASHER_REFRESH_CONCURRENCY = 4
internal val washerRefreshLimiter = Semaphore(WASHER_REFRESH_CONCURRENCY)

internal val SavedWasher.cachedStatusLabel: String?
    get() = when (lastAvailable) {
        true -> "空闲可洗"
        false -> lastStatusNote.ifBlank { "使用中" }
        null -> null
    }

internal fun SavedWasher.withScanStatus(scan: UjingScanResult?, nowHHmm: () -> String): SavedWasher =
    if (scan == null) copy(lastRefreshFailed = true)
    else copy(
        lastAvailable = scan.createOrderEnabled,
        lastStatusNote = if (scan.createOrderEnabled) "空闲可洗" else scan.reason.orEmpty().ifBlank { "使用中" },
        lastCheckedAt = nowHHmm(),
        lastRefreshFailed = false,
    )

internal data class WasherStatusCounts(val total: Int, val available: Int, val failed: Int)

internal fun summarizeWasherStatuses(washers: List<SavedWasher>) = WasherStatusCounts(
    total = washers.size,
    available = washers.count { it.lastAvailable == true && !it.lastRefreshFailed },
    failed = washers.count { it.lastRefreshFailed },
)

internal data class WasherStatusUpdate(val before: SavedWasher, val after: SavedWasher)

internal suspend fun refreshWasherStatuses(
    washers: List<SavedWasher>,
    limiter: Semaphore,
    nowHHmm: () -> String,
    scan: suspend (qrCode: String) -> UjingScanResult?,
): List<WasherStatusUpdate> = coroutineScope {
    washers.map { washer ->
        async {
            val latest = limiter.withPermit { queryUjingStatusOrNull { scan(washer.qrCode) } }
            WasherStatusUpdate(washer, washer.withScanStatus(latest, nowHHmm))
        }
    }.awaitAll()
}

/** 只更新仍存在、且状态未被其他查询更新的设备；保留当前列表和设备资料。 */
internal fun mergeWasherStatusUpdates(
    washers: List<SavedWasher>,
    updates: List<WasherStatusUpdate>,
): List<SavedWasher> {
    val byDevice = updates.associateBy { it.before.deviceId }
    return washers.map { washer ->
        val update = byDevice[washer.deviceId] ?: return@map washer
        if (
            washer.qrCode != update.before.qrCode ||
            washer.withStatusFrom(update.before) != washer
        ) washer else washer.withStatusFrom(update.after)
    }
}

private fun SavedWasher.withStatusFrom(other: SavedWasher) = copy(
    lastAvailable = other.lastAvailable,
    lastStatusNote = other.lastStatusNote,
    lastCheckedAt = other.lastCheckedAt,
    lastRefreshFailed = other.lastRefreshFailed,
)

@Serializable
enum class UjingPaymentConfirmation(val message: String) {
    CONFIRMED("U净已确认付款。如订单尚未更新，请刷新订单状态。"),
    UNCONFIRMED("暂未收到 U净的付款确认。请刷新订单并核对支付宝账单，避免重复付款。"),
}

@Serializable
data class UjingPaymentReview(
    val orderId: String,
    val confirmation: UjingPaymentConfirmation,
    // 再次打开页面时重新查单，避免沿用上次的待付款结果。
    @Transient val checkedUnpaidOrder: Boolean = false,
) {
    fun afterManualOrderCheck(order: UjingOrderData) = if (order.orderId != orderId) this else copy(
        checkedUnpaidOrder = order.status == UjingWasherStatus.RESERVED,
    )

    fun mayOfferRetry(orderStatus: Int) = confirmation == UjingPaymentConfirmation.UNCONFIRMED &&
        checkedUnpaidOrder && orderStatus == UjingWasherStatus.RESERVED
}

internal suspend fun awaitUjingPaymentConfirmation(
    waitBeforePoll: suspend () -> Unit = { delay(1_000) },
    query: suspend () -> UjingPayStatusData?,
): UjingPaymentConfirmation {
    repeat(5) {
        waitBeforePoll()
        if (queryUjingStatusOrNull(query)?.success == true) return UjingPaymentConfirmation.CONFIRMED
    }
    return UjingPaymentConfirmation.UNCONFIRMED
}

internal suspend fun <T> queryUjingStatusOrNull(query: suspend () -> T): T? = try {
    currentCoroutineContext().ensureActive()
    val result = query()
    currentCoroutineContext().ensureActive()
    result
} catch (e: CancellationException) {
    throw e
} catch (_: Exception) {
    currentCoroutineContext().ensureActive()
    null
}
