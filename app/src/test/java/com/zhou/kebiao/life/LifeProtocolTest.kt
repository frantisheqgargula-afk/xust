package com.zhou.kebiao.life

import com.zhou.kebiao.life.quzhi.QzBleCrypto
import com.zhou.kebiao.life.quzhi.QzBleFrame
import com.zhou.kebiao.life.quzhi.QzBleSigner
import com.zhou.kebiao.life.quzhi.QzDeviceQueryParser
import com.zhou.kebiao.life.quzhi.QzMacFormat
import com.zhou.kebiao.life.quzhi.QzSignUtils
import com.zhou.kebiao.life.quzhi.parseQzQrSnCode
import com.zhou.kebiao.life.ujing.UjingAddOnParser
import com.zhou.kebiao.life.ujing.UjingBleUuids
import com.zhou.kebiao.life.ujing.UjingCreateOrderRequest
import com.zhou.kebiao.life.ujing.UjingDeviceResolver
import com.zhou.kebiao.life.ujing.UjingFrameCodec
import com.zhou.kebiao.life.ujing.UjingGear
import com.zhou.kebiao.life.ujing.UjingJson
import com.zhou.kebiao.life.ujing.UjingOrderData
import com.zhou.kebiao.life.ujing.UjingProgramInfo
import com.zhou.kebiao.life.ujing.UjingWashModel
import com.zhou.kebiao.life.ujing.UjingWashTemperature
import com.zhou.kebiao.life.ujing.UjingWasherStatus
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

class LifeProtocolTest {

    @Test
    fun qzSignUtils_smsSecretAndPasswordEncryption() {
        // MD5("1388000klcx")
        assertEquals("f000554d9cb90c44bd0ae2ded9a847aa", QzSignUtils.smsSecret("13800138000"))
        // MD5("123456") = e10adc3949ba59abbe56e057f20f883e -> last 10 uppercase = 57F20F883E
        assertEquals("57F20F883E", QzSignUtils.encryptPassword("123456"))
    }

    @Test
    fun qzBleSigner_producesDeterministicNestedMd5() {
        val sign = QzBleSigner.signRateOrder(
            loginCode = "SESSION_KEY_01",
            telephone = "13800138000",
            deviceId = "12345",
            xfModel = "1",
            randomNumber = "AABBCCDD",
        )
        assertNotNull(sign)
        assertEquals(32, sign!!.length)
        // 大小写 randomNumber 应生成一致签名
        val signLower = QzBleSigner.signRateOrder(
            loginCode = "SESSION_KEY_01",
            telephone = "13800138000",
            deviceId = "12345",
            xfModel = "1",
            randomNumber = "aabbccdd",
        )
        assertEquals(sign, signLower)
        assertEquals("050a", QzBleSigner.macType(5, 10))
    }

    @Test
    fun qzBleCrypto_decryptsAesEcbPkcs7() {
        val plain = "600004808600010716"
        val cipher = Cipher.getInstance("AES/ECB/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec("20210118klcx@002".toByteArray(Charsets.US_ASCII), "AES"))
        val b64 = Base64.getEncoder().encodeToString(cipher.doFinal(plain.toByteArray(Charsets.UTF_8)))
        assertEquals(plain, QzBleCrypto.decryptByAes(b64))
    }

    @Test
    fun qzMacFormat_convertsPublicAndConnectAddress() {
        assertEquals("C0158304D300", QzMacFormat.normalize("c0:15:83:04:d3:00"))
        assertEquals("C0:15:83:04:D3:00", QzMacFormat.withColons("c0158304d300"))
        assertEquals("00158304D300", QzMacFormat.publicAddressOf("C0:15:83:04:D3:00"))
        assertEquals("C0158304D300", QzMacFormat.connectAddressFor("00158304D300"))
        assertEquals("C0158304D300", QzMacFormat.connectAddressFor("C0158304D300"))
        val variants = QzMacFormat.lookupVariants("C0:15:83:04:D3:00")
        assertTrue(variants.contains("c0158304d300"))
        assertTrue(variants.contains("00158304d300"))
    }

    @Test
    fun qzBleFrame_buildToWireParseAndVerify() {
        val payload = byteArrayOf(0x01, 0x02, 0x7F)
        val frame = QzBleFrame.build(0x83, payload)
        assertTrue(QzBleFrame.verify(frame))
        assertEquals(0x83, QzBleFrame.cmdOf(frame))
        assertArrayEquals(payload, QzBleFrame.payloadOf(frame))

        val wire = QzBleFrame.toWire(frame)
        assertEquals(QzBleFrame.WIRE_START, wire.first().toInt() and 0xFF)
        assertEquals(QzBleFrame.WIRE_END, wire.last().toInt() and 0xFF)

        val parsed = QzBleFrame.parseWire(wire)
        assertNotNull(parsed)
        assertArrayEquals(frame, parsed)

        // 破坏校验位应返回 null
        val corrupted = frame.copyOf().also { it[it.size - 2] = (it[it.size - 2].toInt() xor 0xFF).toByte() }
        assertFalse(QzBleFrame.verify(corrupted))
        assertNull(QzBleFrame.parseWire(QzBleFrame.toWire(corrupted)))
    }

    @Test
    fun qzDeviceQueryParser_parsesBothShortAndLongLayouts() {
        val shortPayload = ByteArray(28).apply {
            this[0] = 0x80.toByte()
            this[19] = 0x03
            this[21] = 0xAB.toByte()
            this[22] = 0xCD.toByte()
            this[23] = 0x05
            this[24] = 0x09
        }
        val shortState = QzDeviceQueryParser.parse(shortPayload)
        assertNotNull(shortState)
        assertEquals("", shortState!!.protocolType)
        assertEquals("ABCD", shortState.randomNumber)
        assertEquals(3, shortState.state)
        assertEquals(5, shortState.devType)
        assertEquals(9, shortState.a1)

        val longPayload = ByteArray(31).apply {
            this[0] = 0x80.toByte()
            this[19] = 0x1A
            this[24] = 0x11
            this[25] = 0x22
            this[26] = 0x33
            this[27] = 0x44
            this[28] = 0x01
            this[29] = 0x06
            this[30] = 0x02
        }
        val longState = QzDeviceQueryParser.parse(longPayload)
        assertNotNull(longState)
        assertEquals("1A", longState!!.protocolType)
        assertEquals("11223344", longState.randomNumber)
        assertEquals(1, longState.state)
        assertEquals(6, longState.devType)
        assertEquals(2, longState.a1)
    }

    @Test
    fun qzQrParser_extractsSnFromVariousFormats() {
        assertEquals("C47F0EDDD7C0", parseQzQrSnCode("https://china-qzxy.cn/app?sn=1,C47F0EDDD7C0"))
        assertEquals("C47F0EDDD7C0", parseQzQrSnCode("c4:7f:0e:dd:d7:c0"))
        assertEquals("00158304D300", parseQzQrSnCode("https://qr.example.com/dev/00158304d300?v=2"))
        assertNull(parseQzQrSnCode("invalid-qr-code"))
    }

    @Test
    fun ujingFrameCodec_assemblesMultiPacketFramesAndBuildsAck() {
        val f1 = UjingFrameCodec.parseFrame("05020104AABBCCDD")
        val f2 = UjingFrameCodec.parseFrame("05020202EEFF")
        assertNotNull(f1)
        assertNotNull(f2)

        val assembler = UjingFrameCodec.Assembler()
        assertFalse(assembler.offer(f1!!))
        assertTrue(assembler.offer(f2!!))

        val collected = assembler.collected()
        assertEquals(2, collected.size)
        // frameNum=05, total=02, xorPkg=(1 xor 2)=03, sumLen=(4+2)=06, done=00
        assertEquals("0502030600", UjingFrameCodec.buildAck(collected))
        // 未收全时 done=01
        assertEquals("0502010401", UjingFrameCodec.buildAck(listOf(f1)))
    }

    @Test
    fun ujingFlexibleJsonAndMacHelpers() {
        val washJson = """
            {
              "workModelId": 12,
              "workModelName": "标准洗",
              "basePrice": 400,
              "promotionPrice": 350,
              "isPromotion": 1,
              "isDefault": "0",
              "hide": false,
              "time": 35
            }
        """.trimIndent()
        val model = UjingJson.decodeFromString<UjingWashModel>(washJson)
        assertTrue(model.isPromotion)
        assertFalse(model.isDefault)
        assertFalse(model.hide)
        assertEquals(350, model.displayPriceCents)
        assertEquals("3.50", model.displayPriceYuan)

        val orderJson = """
            {
              "orderId": "998877",
              "status": "40",
              "deviceWashModelId": "12",
              "workTime": 35,
              "remainTime": 1080
            }
        """.trimIndent()
        val order = UjingJson.decodeFromString<UjingOrderData>(orderJson)
        assertEquals(40, order.status)
        assertEquals(12, order.deviceWashModelId)
        assertTrue(order.running)
        assertEquals(1080, order.remainSeconds)
        assertEquals(35 * 60, order.totalSeconds)

        assertEquals("AA:BB:CC:DD:EE:FF", UjingDeviceResolver.normalize("aabb-ccdd-eeff"))
        assertEquals("wash_mode", UjingBleUuids.commandTypeOf("startWash"))
        assertEquals(UjingBleUuids.NORDIC_WASH_MODE, UjingBleUuids.nordicWriteTarget("wash_mode"))
    }

    @Test
    fun ujingCreateOrderRequest_omitsNullsAndSerializesAddOns() {
        val plain = UjingCreateOrderRequest(
            type = 1,
            deviceTypeId = 2,
            deviceId = "dev-1",
            deviceWashModelId = 5,
            storeId = "store-1",
        )
        val plainJson = UjingJson.encodeToString(plain)
        assertFalse(plainJson.contains("wp_detergentGearId"))
        assertFalse(plainJson.contains("wp_disinfectantGearId"))
        assertFalse(plainJson.contains("washTemperatureId"))
        assertFalse(plainJson.contains("dryTime"))

        val full = UjingCreateOrderRequest(
            type = 1,
            deviceTypeId = 2,
            deviceId = "dev-1",
            deviceWashModelId = 5,
            storeId = "store-1",
            wp_detergentGearId = UjingGear.DETERGENT_STANDARD,
            wp_disinfectantGearId = UjingGear.DISINFECTANT_STANDARD,
            washTemperatureId = UjingWashTemperature.C40,
            dryTime = 3,
            additionParams = mapOf("selfClean" to "1"),
        )
        val fullJson = UjingJson.encodeToString(full)
        assertTrue(fullJson.contains(""""wp_detergentGearId":1"""))
        assertTrue(fullJson.contains(""""wp_disinfectantGearId":4"""))
        assertTrue(fullJson.contains(""""washTemperatureId":3"""))
        assertTrue(fullJson.contains(""""dryTime":3"""))
        assertTrue(fullJson.contains(""""selfClean":"1""""))
    }

    @Test
    fun ujingProgramInfo_andAddOnParser_extractsHardwareOptionsAndFallbacks() {
        val richJson = """
            {
              "deviceId": "dev-rich",
              "deviceTypeId": 2,
              "isWashTemperatureEnable": 1,
              "isForceDetergent": "1",
              "isForceDisinfectant": 0,
              "skuConfig": {
                "detergent": [
                  {"gearId": 1, "name": "洗衣液(标准)", "price": 50},
                  {"gearId": 3, "name": "洗衣液(加量)", "price": 1.0}
                ],
                "disinfectant": [
                  {"gearId": 4, "name": "除菌液(标准)", "price": 80}
                ],
                "selfClean": {"paramKey": "selfClean", "paramValue": "1", "name": "洗前桶自洁", "price": 50}
              },
              "deviceWashModel": [
                {
                  "workModelId": 10,
                  "workModelName": "标准洗",
                  "basePrice": 400,
                  "time": 35,
                  "tags": ["筒自洁"]
                }
              ]
            }
        """.trimIndent()
        val richProg = UjingJson.decodeFromString<UjingProgramInfo>(richJson)
        val richModel = richProg.deviceWashModel.first()
        assertTrue(richModel.mentionsSelfClean)
        val richAddOns = UjingAddOnParser.extract(richProg, richModel)
        assertTrue(richAddOns.temperatureEnabled)
        assertEquals(4, richAddOns.temperatures.size)
        assertTrue(richAddOns.forceDetergent)
        assertFalse(richAddOns.forceDisinfectant)
        assertTrue(richAddOns.hasServerDosingConfig)
        assertEquals(2, richAddOns.detergentOptions.size)
        assertEquals(50, richAddOns.detergentOptions[0].priceCents)
        assertEquals(100, richAddOns.detergentOptions[1].priceCents)
        assertEquals(1, richAddOns.disinfectantOptions.size)
        assertEquals(80, richAddOns.disinfectantOptions[0].priceCents)
        assertNotNull(richAddOns.selfCleanOption)
        assertEquals("selfClean", richAddOns.selfCleanOption!!.paramKey)
        assertEquals(50, richAddOns.selfCleanOption!!.priceCents)

        val minimalJson = """
            {
              "deviceId": "dev-min",
              "deviceTypeId": 1,
              "isWashTemperatureEnable": false,
              "deviceWashModel": [
                {"workModelId": 1, "workModelName": "快洗", "basePrice": 200, "time": 20}
              ]
            }
        """.trimIndent()
        val minProg = UjingJson.decodeFromString<UjingProgramInfo>(minimalJson)
        val minAddOns = UjingAddOnParser.extract(minProg, minProg.deviceWashModel.first())
        assertFalse(minAddOns.temperatureEnabled)
        assertTrue(minAddOns.temperatures.isEmpty())
        assertFalse(minAddOns.hasServerDosingConfig)
        assertNull(minAddOns.selfCleanOption)
        assertEquals(2, minAddOns.detergentOptions.size)
        assertEquals(2, minAddOns.disinfectantOptions.size)

        val selfCleanDoneOrder = UjingJson.decodeFromString<UjingOrderData>(
            """{"orderId":"111","status":35,"cycle":"普通洗 | 筒自洁"}"""
        )
        assertEquals(UjingWasherStatus.SELF_CLEANING_COMPLETED, selfCleanDoneOrder.status)
        assertEquals("普通洗 | 筒自洁", selfCleanDoneOrder.cycle)
    }

    @Test
    fun ujingProgramInfo_toleratesNullBooleansStringTypeAndObjectTags() {
        val quirkyJson = """
            {
              "deviceId": "dev-quirk",
              "deviceTypeId": 1,
              "type": "1",
              "isWashTemperatureEnable": null,
              "isForceDetergent": null,
              "isForceDisinfectant": null,
              "skuConfig": {
                "a": {"b": {"c": {"d": {"e": {"f": {"g": {"h": {"i": {"j": {"gearId": 99, "name": "深层洗衣液"}}}}}}}}}}
              },
              "deviceWashModel": [
                {
                  "workModelId": 5,
                  "workModelName": "标准洗",
                  "basePrice": 300,
                  "time": 35,
                  "tags": [{"name": "含筒自洁", "color": "#2563EB"}],
                  "additionDevices": null,
                  "additionParams": {"selfClean": null}
                }
              ]
            }
        """.trimIndent()
        val prog = UjingJson.decodeFromString<UjingProgramInfo>(quirkyJson)
        assertEquals(1, prog.type)
        assertFalse(prog.isWashTemperatureEnable)
        val model = prog.deviceWashModel.first()
        assertTrue(model.mentionsSelfClean)
        val addOns = UjingAddOnParser.extract(prog, model)
        // depth > 8 保护生效，不崩溃且安全回退
        assertFalse(addOns.hasServerDosingConfig)
        assertEquals(2, addOns.detergentOptions.size)
    }
}
