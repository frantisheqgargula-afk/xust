package com.zhou.kebiao.life.parcel

import com.zhou.kebiao.widget.WidgetSnapshotBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParcelParserTest {

    @Test
    fun parseCainiaoMultiCodeSms() {
        val sms = "【菜鸟驿站】您的包裹已到达西安科技大学临潼校区菜鸟驿站，请凭取件码 12-3-4567、12-3-4568 及时领取。"
        val list = ParcelParser.parseMessage(sms)
        assertEquals(2, list.size)
        assertEquals("12-3-4567", list[0].code)
        assertEquals("12-3-4568", list[1].code)
        assertTrue(list[0].station.contains("菜鸟驿站"))
        assertEquals("菜鸟驿站", list[0].carrier)
    }

    @Test
    fun parseShunfengYishoufaAndPddSms() {
        val sfSms = "【顺丰速运】您的快件已到达临潼校区服务点驿收发，请凭取件码 5284 取件，勿忘携带身份码。"
        val sf = ParcelParser.parseMessage(sfSms)
        assertEquals(1, sf.size)
        assertEquals("5284", sf[0].code)
        val sfItem = ParcelItem("1", sf[0].station, sf[0].code, sf[0].carrier, rawBody = sfSms)
        assertEquals("顺丰·驿收发", sfItem.suggestedPlatform())

        val pddSms = "【拼多多】您的包裹已放至东区兔喜驿站，提货码：A-308，请尽快前往领取。"
        val pdd = ParcelParser.parseMessage(pddSms)
        assertEquals(1, pdd.size)
        assertEquals("A-308", pdd[0].code)
        val pddItem = ParcelItem("2", pdd[0].station, pdd[0].code, pdd[0].carrier, rawBody = pddSms)
        assertEquals("拼多多", pddItem.suggestedPlatform())
    }

    @Test
    fun parseChineseLockerNumberAndCompartment() {
        val sms = "【丰巢】您的包裹已放入西科大南门四号柜23-32格口，凭取件码 884210 取件，18小时免费。"
        val list = ParcelParser.parseMessage(sms)
        assertEquals(1, list.size)
        assertEquals("884210", list[0].code)
        assertEquals("4", list[0].lockerNumber)
        assertEquals("23-32", list[0].compartmentNumber)
        assertTrue(list[0].station.contains("4号柜"))
    }

    @Test
    fun rejectVerificationOtpSms() {
        val otp = "【某银行】您的登录验证码为 654321，5分钟内有效，切勿泄露给他人。"
        assertTrue(ParcelParser.parseMessage(otp).isEmpty())

        val promo = "【某商城】双十二大促满300减50，点击链接立领优惠券！"
        assertTrue(ParcelParser.parseMessage(promo).isEmpty())
    }

    @Test
    fun customRulesAndMergeAndWidgetSnapshot() {
        val rules = ParcelRules(
            customStations = listOf("北门小吃街代收"),
            customCodeKeywords = listOf("货架号"),
            ignoreKeywords = listOf("已签收"),
        )
        val customSms = "您好，快递已放北门小吃街代收，货架号：B9-112"
        val parsed = ParcelParser.parseMessage(customSms, rules)
        assertEquals(1, parsed.size)
        assertEquals("北门小吃街代收", parsed[0].station)
        assertEquals("B9-112", parsed[0].code)

        assertTrue(ParcelParser.parseMessage("您的快递已签收，货架号：B9-112", rules).isEmpty())

        val now = 1_796_300_000_000L
        val oldPicked = ParcelItem(
            id = "old1",
            station = "菜鸟驿站",
            code = "12-3-4567",
            receivedAtMs = now - 3600_000L,
            pickedUp = true,
            note = "耳机",
        )
        val duplicateIncoming = ParcelItem(
            id = "new1",
            station = "菜鸟驿站",
            code = "12-3-4567",
            receivedAtMs = now,
            pickedUp = false,
        )
        val freshPending = ParcelItem(
            id = "new2",
            station = "顺丰·驿收发",
            code = "5284",
            carrier = "顺丰速运",
            receivedAtMs = now,
        )
        val merged = ParcelParser.mergeParcels(listOf(oldPicked), listOf(duplicateIncoming, freshPending), now)
        assertEquals(2, merged.size)
        // 去重后保留已取状态与备注
        val kept = merged.first { it.code == "12-3-4567" }
        assertTrue(kept.pickedUp)
        assertEquals("耳机", kept.note)

        val snap = WidgetSnapshotBuilder.buildParcel(ParcelSavedState(items = merged))
        assertNull(snap.emptyMessage)
        assertTrue(snap.hasPending)
        assertEquals("待取 1", snap.countBadge)
        assertEquals("5284", snap.rows[0].code)
        assertEquals("顺丰·驿收发", snap.rows[0].platformHint)

        val emptySnap = WidgetSnapshotBuilder.buildParcel(ParcelSavedState())
        assertFalse(emptySnap.hasPending)
    }
}
