package com.zhou.kebiao.life.ujing

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class UjingStatusTest {
    @Test
    fun `缺失状态和查询异常保留旧值并从空闲计数排除`() = runBlocking {
        val cached = washer("cached").withScanStatus(UjingScanResult(createOrderEnabled = true)) { "08:30" }
        val unknown = washer("unknown")
        val recovered = washer("recovered").copy(lastRefreshFailed = true)
        val busy = washer("busy")
        val list = listOf(cached, unknown, recovered, busy)
        val updates = refreshWasherStatuses(list, Semaphore(4), { "09:15" }) { qr ->
            when (qr) {
                cached.qrCode -> throw IOException("offline fixture")
                unknown.qrCode -> null
                recovered.qrCode -> UjingScanResult(createOrderEnabled = true)
                else -> UjingScanResult(reason = "使用中")
            }
        }
        val current = mergeWasherStatusUpdates(list, updates)

        assertEquals(cached.copy(lastRefreshFailed = true), current[0])
        assertEquals("空闲可洗", current[0].cachedStatusLabel)
        assertEquals(unknown.copy(lastRefreshFailed = true), current[1])
        assertNull(current[1].cachedStatusLabel)
        assertEquals(recovered.withScanStatus(UjingScanResult(createOrderEnabled = true)) { "09:15" }, current[2])
        assertEquals("使用中", current[3].cachedStatusLabel)
        assertEquals(WasherStatusCounts(total = 4, available = 1, failed = 2), summarizeWasherStatuses(current))
    }

    @Test
    fun `刷新保持当前排序和资料且不覆盖已更新的状态`() {
        val renamed = washer("renamed")
        val removed = washer("removed")
        val changedQr = washer("changed")
        val rescanned = washer("rescanned")
        val before = listOf(renamed, removed, changedQr, rescanned)
        val updates = before.map { old ->
            WasherStatusUpdate(old, old.withScanStatus(UjingScanResult(createOrderEnabled = true)) { "09:15" })
        }
        val new = washer("new")
        val changed = changedQr.copy(qrCode = "new-qr")
        val renamedCurrent = renamed.copy(alias = "新名称", storeName = "新店名")
        val fresh = rescanned.withScanStatus(UjingScanResult(reason = "使用中")) { "09:16" }
        val current = listOf(new, changed, renamedCurrent, fresh)

        assertEquals(
            listOf(new, changed, renamedCurrent.withScanStatus(UjingScanResult(createOrderEnabled = true)) { "09:15" }, fresh),
            mergeWasherStatusUpdates(current, updates),
        )
    }

    @Test
    fun `同一批设备查询最多四路并发且不改变结果顺序`() = runBlocking {
        withTimeout(5_000) {
            val washers = List(7) { washer("$it") }
            val entered = Channel<String>(Channel.UNLIMITED)
            val release = Channel<Unit>(Channel.UNLIMITED)
            var inFlight = 0
            var peak = 0
            val batch = async {
                refreshWasherStatuses(washers, Semaphore(WASHER_REFRESH_CONCURRENCY), { "10:00" }) { qr ->
                    inFlight++
                    peak = maxOf(peak, inFlight)
                    try {
                        entered.send(qr)
                        release.receive()
                        UjingScanResult(createOrderEnabled = true)
                    } finally {
                        inFlight--
                    }
                }
            }
            val firstWave = List(4) { entered.receive() }
            assertEquals(4, firstWave.toSet().size)
            assertEquals(4, inFlight)
            assertFalse(entered.tryReceive().isSuccess)
            repeat(washers.size) { release.send(Unit) }
            assertEquals(washers, batch.await().map { it.before })
            assertEquals(4, peak)
        }
    }

    @Test
    fun `取消刷新不把取消记录为失败也不会开始排队的查询`() = runBlocking {
        withTimeout(5_000) {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var started = 0
            val batch = async {
                refreshWasherStatuses(List(7) { washer("$it") }, Semaphore(1), { "10:00" }) {
                    started++
                    entered.complete(Unit)
                    release.await()
                    UjingScanResult()
                }
            }
            entered.await()
            batch.cancelAndJoin()
            assertEquals(1, started)
            assertTrue(batch.isCancelled)
        }
    }

    @Test
    fun `付款轮询忽略暂时错误并在服务端首次确认结束`() = runBlocking {
        var waits = 0
        var requests = 0
        val confirmation = awaitUjingPaymentConfirmation(waitBeforePoll = { waits++ }) {
            when (++requests) {
                1 -> throw IOException("offline fixture")
                2 -> UjingPayStatusData(status = "2")
                3 -> UjingPayStatusData(status = "3")
                else -> error("确认后不应再查询")
            }
        }
        assertEquals(UjingPaymentConfirmation.CONFIRMED, confirmation)
        assertEquals(3, waits)
        assertEquals(3, requests)
    }

    @Test
    fun `无服务端确认时查询五次并提示核对订单而非成功`() = runBlocking {
        var requests = 0
        val confirmation = awaitUjingPaymentConfirmation(waitBeforePoll = {}) {
            if (++requests % 2 == 0) null else UjingPayStatusData(status = "2", payFlag = 1)
        }
        assertEquals(5, requests)
        assertEquals(UjingPaymentConfirmation.UNCONFIRMED, confirmation)
        assertTrue(confirmation.message.contains("刷新订单"))
        assertTrue(confirmation.message.contains("避免重复付款"))
    }

    @Test
    fun `取消付款查询立即向上传播`() = runBlocking {
        val canceled = CancellationException("cancel fixture")
        var requests = 0
        val failure = runCatching {
            awaitUjingPaymentConfirmation(waitBeforePoll = {}) {
                requests++
                throw canceled
            }
        }.exceptionOrNull()
        assertSame(canceled, failure)
        assertEquals(1, requests)
    }

    @Test
    fun `待核对仅在手动查询同一订单且确为待付款时显示条件付款入口`() {
        val unpaid = UjingOrderData(orderId = "a", status = UjingWasherStatus.RESERVED)
        val review = UjingPaymentReview("a", UjingPaymentConfirmation.UNCONFIRMED)
        assertFalse(review.mayOfferRetry(unpaid.status))
        assertFalse(review.afterManualOrderCheck(unpaid.copy(orderId = "b")).mayOfferRetry(unpaid.status))
        assertFalse(review.afterManualOrderCheck(unpaid.copy(status = UjingWasherStatus.PAYING)).mayOfferRetry(unpaid.status))
        assertTrue(review.afterManualOrderCheck(unpaid).mayOfferRetry(unpaid.status))
        assertFalse(review.afterManualOrderCheck(unpaid).mayOfferRetry(UjingWasherStatus.PAID))
        assertFalse(review.copy(confirmation = UjingPaymentConfirmation.CONFIRMED).afterManualOrderCheck(unpaid).mayOfferRetry(unpaid.status))
    }

    @Test
    fun `旧存档兼容且重开页面后待核对订单仍需刷新`() {
        val previous = UjingJson.decodeFromString<UjingSavedState>(
            """{"washers":[{"deviceId":"demo","qrCode":"demo-qr","lastAvailable":true}]}""",
        )
        assertFalse(previous.washers.single().lastRefreshFailed)
        assertNull(previous.paymentReview)

        val saved = previous.copy(
            activeOrderId = "a",
            paymentReview = UjingPaymentReview("a", UjingPaymentConfirmation.UNCONFIRMED, checkedUnpaidOrder = true),
        )
        val restored = UjingJson.decodeFromString<UjingSavedState>(UjingJson.encodeToString(saved))
        assertEquals(saved.paymentReview?.copy(checkedUnpaidOrder = false), restored.paymentReview)
    }

    private fun washer(id: String) = SavedWasher(deviceId = id, qrCode = "qr-$id")
}
