package com.zhou.kebiao.life.parcel

import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CainiaoMtopTest {

    @Test
    fun `extractTokenFromCookie and computeMtopSign match MTOP spec`() {
        val tkCookie = "f1e2d3c4b5a69788_1733376000000"
        val token = CainiaoMtopClient.extractTokenFromCookie(tkCookie)
        assertEquals("f1e2d3c4b5a69788", token)

        // md5("f1e2d3c4b5a69788&1733370000000&12574478&{\"pageIndex\":1}")
        val sign = CainiaoMtopClient.computeMtopSign(
            token = token,
            timestampMs = 1733370000000L,
            appKey = "12574478",
            dataJson = """{"pageIndex":1}""",
        )
        assertEquals(32, sign.length)
        assertTrue(sign.all { it in '0'..'9' || it in 'a'..'f' })
        // Empty token on first handshake also hashes cleanly
        val anonSign = CainiaoMtopClient.computeMtopSign("", 1733370000000L, "12574478", "{}")
        assertEquals(32, anonSign.length)
    }

    @Test
    fun `unwrapJsonpIfNeeded handles raw JSON and JSONP callbacks`() {
        assertEquals("""{"ret":["SUCCESS::调用成功"]}""", CainiaoMtopClient.unwrapJsonpIfNeeded(""" {"ret":["SUCCESS::调用成功"]} """))
        assertEquals("""{"ok":true}""", CainiaoMtopClient.unwrapJsonpIfNeeded("""mtopjsonp3({"ok":true})"""))
    }

    @Test
    fun `inspectMtopBody classifies token retry, session expired, captcha, and success`() {
        val tokenEmpty = CainiaoMtopClient.inspectMtopBody("""{"ret":["FAIL_SYS_TOKEN_EMPTY::令牌为空"],"data":{}}""")
        assertTrue(tokenEmpty.needsTokenRetry)

        val tokenExpired = CainiaoMtopClient.inspectMtopBody("""{"ret":["FAIL_SYS_TOKEN_EXPIRED::令牌过期"],"data":{}}""")
        assertTrue(tokenExpired.needsTokenRetry)

        val needLogin = CainiaoMtopClient.inspectMtopBody("""{"ret":["FAIL_SYS_SESSION_EXPIRED::Session过期"],"data":{}}""")
        assertFalse(needLogin.needsTokenRetry)
        assertTrue(needLogin.result is MtopResult.NeedLogin)

        val captcha = CainiaoMtopClient.inspectMtopBody(
            """{"ret":["RGV587_ERROR::SM::哎哟喂"],"data":{"url":"https://h5api.m.taobao.com/punish?x=1"}}"""
        )
        assertFalse(captcha.needsTokenRetry)
        val capRes = captcha.result as MtopResult.NeedCaptcha
        assertEquals("https://h5api.m.taobao.com/punish?x=1", capRes.verifyUrl)

        val ok = CainiaoMtopClient.inspectMtopBody("""{"ret":["SUCCESS::调用成功"],"data":{"hasMore":false}}""")
        assertFalse(ok.needsTokenRetry)
        assertTrue(ok.result is MtopResult.Success)
    }

    @Test
    fun `applySetCookieHeaders merges updates and honors Max-Age=0 deletion`() {
        val map = mutableMapOf("_m_h5_tk" to "old_1", "cookie2" to "keep")
        CainiaoMtopClient.applySetCookieHeaders(
            map,
            listOf(
                "_m_h5_tk=newtok_2; Path=/; Domain=.taobao.com",
                "cookie2=; Max-Age=0; Path=/",
                "sgcookie=sg123; HttpOnly",
            ),
        )
        assertEquals("newtok_2", map["_m_h5_tk"])
        assertFalse(map.containsKey("cookie2"))
        assertEquals("sg123", map["sgcookie"])
    }

    @Test
    fun `parsePendingPackageList extracts authCode, station, openTime, stayDays, mailNo and skips blank code`() {
        val payload = ParcelJson.parseToJsonElement(
            """
            {
              "hasMore": false,
              "result": {
                "packageList": [
                  {
                    "packageId": "pkg-101",
                    "mailNo": "YT7412589630",
                    "cpName": "圆通速递",
                    "stayDays": 3,
                    "goodsTitle": "无线鼠标静音版",
                    "inTime": "2026-12-04 14:20:00",
                    "packageStation": {
                      "stationName": "西科大临潼北门菜鸟驿站",
                      "authCode": "12-3-408",
                      "businessTime": "09:00-21:00"
                    }
                  },
                  {
                    "packageId": "pkg-no-code",
                    "mailNo": "ZT11111111",
                    "cpName": "中通快递",
                    "packageStation": {
                      "stationName": "测试驿站",
                      "authCode": ""
                    }
                  }
                ]
              }
            }
            """.trimIndent()
        ).jsonObject

        val parsed = CainiaoMtopClient.parsePendingPackageList(payload, nowMs = 1_764_850_000_000L)
        assertEquals(1, parsed.size)
        val item = parsed.first()
        assertEquals("12-3-408", item.code)
        assertEquals("西科大临潼北门菜鸟驿站", item.station)
        assertEquals("09:00-21:00", item.openTime)
        assertEquals(3, item.stayDays)
        assertEquals("YT7412589630", item.mailNo)
        assertEquals("无线鼠标静音版", item.goodsTitle)
        assertEquals("菜鸟", item.source)
        assertEquals("pkg-101", item.cainiaoPackageId)
    }

    @Test
    fun `mergeCainiaoSyncResult deduplicates SMS, enriches metadata, auto-marks disappeared Cainiao items and keeps SMS items`() {
        val now = 1_764_850_000_000L
        val existing = listOf(
            // Will match incoming by code and get enriched, keeping user note
            ParcelItem(
                id = "sms:1:0:12-3-408",
                station = "校园快递点",
                code = "12-3-408",
                carrier = "圆通",
                receivedAtMs = now - 3600_000L,
                source = "短信",
                note = "我的鼠标",
            ),
            // Previously synced from Cainiao, no longer in pending -> should auto-mark pickedUp
            ParcelItem(
                id = "cainiao:old-1",
                station = "菜鸟驿站",
                code = "5-1-209",
                receivedAtMs = now - 7200_000L,
                source = "菜鸟",
                cainiaoPackageId = "old-1",
                pickedUp = false,
            ),
            // Non-Cainiao SF Yishoufa item -> must NOT be auto-marked picked up
            ParcelItem(
                id = "sms:2:0:SF889",
                station = "顺丰 · 驿收发",
                code = "SF889",
                receivedAtMs = now - 5000_000L,
                source = "短信",
                pickedUp = false,
            ),
        )
        val fetched = listOf(
            ParcelItem(
                id = "cainiao:pkg-101",
                station = "西科大临潼北门菜鸟驿站",
                code = "12-3-408",
                carrier = "圆通速递",
                receivedAtMs = now,
                source = "菜鸟",
                mailNo = "YT7412589630",
                openTime = "09:00-21:00",
                stayDays = 2,
                goodsTitle = "静音鼠标",
                cainiaoPackageId = "pkg-101",
            ),
            ParcelItem(
                id = "cainiao:pkg-202",
                station = "西科大临潼北门菜鸟驿站",
                code = "8-2-104",
                carrier = "中通快递",
                receivedAtMs = now,
                source = "菜鸟",
                mailNo = "ZT22222",
                cainiaoPackageId = "pkg-202",
            ),
        )

        val summary = ParcelParser.mergeCainiaoSyncResult(existing, fetched, nowMs = now)
        assertEquals(1, summary.addedCount)
        assertEquals(1, summary.autoPickedCount)

        val enriched = summary.items.first { it.code == "12-3-408" }
        assertEquals("西科大临潼北门菜鸟驿站", enriched.station)
        assertEquals("我的鼠标", enriched.note)
        assertEquals("YT7412589630", enriched.mailNo)
        assertEquals("09:00-21:00", enriched.openTime)
        assertEquals(2, enriched.stayDays)
        assertFalse(enriched.pickedUp)

        val sfItem = summary.items.first { it.code == "SF889" }
        assertFalse(sfItem.pickedUp)

        val autoPicked = summary.items.first { it.cainiaoPackageId == "old-1" }
        assertTrue(autoPicked.pickedUp)
    }

    @Test
    fun `parseLogisticsDetail extracts carrier, status, authCode and trace nodes`() {
        val payload = ParcelJson.parseToJsonElement(
            """
            {
              "packageDetail": {
                "mailNo": "SF1029384756",
                "cpName": "顺丰速运",
                "logisticsStatusDesc": "待取件",
                "packageStation": {
                  "stationName": "西科大顺丰驿收发",
                  "authCode": "A-09-12"
                },
                "fullTraceDetail": [
                  {
                    "time": "2026-12-05 11:20:00",
                    "standerdDesc": "快件已暂存西科大顺丰驿收发，请凭取件码领取",
                    "statusDesc": "待取件"
                  },
                  {
                    "time": "2026-12-05 08:10:00",
                    "standerdDesc": "快件正在派送中",
                    "statusDesc": "派送中"
                  }
                ]
              }
            }
            """.trimIndent()
        ).jsonObject

        val result = CainiaoMtopClient.parseLogisticsDetail(payload, "SF1029384756")
        assertEquals("顺丰速运", result.cpName)
        assertEquals("待取件", result.statusDesc)
        assertEquals("A-09-12", result.authCode)
        assertEquals("西科大顺丰驿收发", result.stationName)
        assertEquals(2, result.traces.size)
        assertTrue(result.traces[0].desc.contains("西科大顺丰驿收发"))
    }

    @Test
    fun `CainiaoSession decodes nick and checks auth cookies`() {
        val loggedOut = CainiaoSession(cookies = mapOf("_m_h5_tk" to "abc_123"))
        assertFalse(loggedOut.isLoggedIn)

        val unicodeNick = CainiaoSession(
            cookies = mapOf("cookie2" to "c2", "_nk_" to """\u897f\u79d1\u540c\u5b66"""),
        )
        assertTrue(unicodeNick.isLoggedIn)
        assertEquals("西科同学", unicodeNick.displayNick())

        val urlEncodedNick = CainiaoSession(
            cookies = mapOf("unb" to "123", "tracknick" to "%E9%95%BF%E5%AE%89%E9%A3%9E%E9%B1%BC"),
        )
        assertEquals("长安飞鱼", urlEncodedNick.displayNick())

        // Session store round-trip
        val tmp = File.createTempFile("cainiao_sess_", ".json")
        tmp.deleteOnExit()
        val store = CainiaoSessionStore(tmp)
        store.save(unicodeNick)
        assertEquals(unicodeNick.cookies["cookie2"], store.load().cookies["cookie2"])
        store.clear()
        assertFalse(store.load().isLoggedIn)
    }
}
