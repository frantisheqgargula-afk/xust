package com.zhou.kebiao.life.ujing

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import androidx.annotation.RequiresApi
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Calendar
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * U净蓝牙洗衣机双硬件通道（Nordic nRF51822 + Cypress CYBLE-20736），参考 MIT 项目 baijuqi/ujing-mini。
 */
object UjingBleUuids {
    val NORDIC_SERVICE: UUID = UUID.fromString("4A323000-79A1-44DE-A67E-11071F138630")
    val NORDIC_BLE_VERSION: UUID = UUID.fromString("4A320001-79A1-44DE-A67E-11071F138630")
    val NORDIC_POWER: UUID = UUID.fromString("4A320002-79A1-44DE-A67E-11071F138630")
    val NORDIC_WASH_MODE: UUID = UUID.fromString("4A320003-79A1-44DE-A67E-11071F138630")
    val NORDIC_START: UUID = UUID.fromString("4A320004-79A1-44DE-A67E-11071F138630")
    val NORDIC_RANDOM: UUID = UUID.fromString("4A320006-79A1-44DE-A67E-11071F138630")
    val NORDIC_STATUS: UUID = UUID.fromString("4A320009-79A1-44DE-A67E-11071F138630")
    val NORDIC_WASH_COUNT: UUID = UUID.fromString("4A32000A-79A1-44DE-A67E-11071F138630")
    val NORDIC_ORDER_NO: UUID = UUID.fromString("4A32000B-79A1-44DE-A67E-11071F138630")

    val CYPRESS_SERVICE: UUID = UUID.fromString("6569A8E8-1C4D-A184-5C4B-3D365C6DF1F3")
    val CYPRESS_DEVICE_APP_DATA: UUID = UUID.fromString("27BF7B55-19B2-44B3-414B-4E37809D959E")
    val CYPRESS_APP_DEVICE_DATA: UUID = UUID.fromString("195FB501-E2ED-14B0-984C-041AE69F1A39")
    val CYPRESS_DEVICE_APP_ACK: UUID = UUID.fromString("239B91E2-66A0-18BF-8D44-05515BC685C4")
    val CYPRESS_APP_DEVICE_ACK: UUID = UUID.fromString("6E2C0961-AB91-2481-BC4E-3D0DB126FDD7")
    val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    const val CYPRESS_READ_RANDOM_PAYLOAD = "00010100FFFFFFFF"

    fun nordicWriteTarget(commandType: String): UUID? = when (commandType) {
        "switch" -> NORDIC_POWER
        "wash_mode" -> NORDIC_WASH_MODE
        "wash" -> NORDIC_START
        else -> null
    }

    fun commandTypeOf(command: String): String = when (command) {
        "startWash", "selfClean" -> "wash_mode"
        "continueWash", "pauseWash" -> "wash"
        "switchOn", "switchOff" -> "switch"
        else -> ""
    }
}

object UjingFrameCodec {
    data class Frame(
        val frameNum: Int,
        val total: Int,
        val pkgNum: Int,
        val pkgLen: Int,
        val payload: String,
        val raw: String,
    )

    fun parseFrame(rawHex: String): Frame? {
        val hex = rawHex.trim()
        if (hex.length < 8) return null
        return runCatching {
            Frame(
                frameNum = hex.substring(0, 2).toInt(16),
                total = hex.substring(2, 4).toInt(16),
                pkgNum = hex.substring(4, 6).toInt(16),
                pkgLen = hex.substring(6, 8).toInt(16),
                payload = hex.substring(8),
                raw = hex,
            )
        }.getOrNull()
    }

    fun buildAck(frames: List<Frame>): String? {
        if (frames.isEmpty()) return null
        var frameNum = 0
        var total = 0
        var xorPkg = 0
        var sumLen = 0
        for (f in frames) {
            frameNum = f.frameNum
            total = f.total
            xorPkg = xorPkg xor f.pkgNum
            sumLen += f.pkgLen
        }
        val done = if (frames.size < total) "01" else "00"
        return "%02X%02X%02X%02X%s".format(frameNum and 0xFF, total and 0xFF, xorPkg and 0xFF, sumLen and 0xFF, done)
    }

    class Assembler {
        private val buffer = LinkedHashMap<Int, Frame>()
        private var currentFrameNum = -1
        private var expectedTotal = -1

        fun offer(frame: Frame): Boolean {
            if (frame.pkgNum == 1) {
                reset()
                currentFrameNum = frame.frameNum
                expectedTotal = frame.total
            }
            if (frame.frameNum != currentFrameNum) return false
            buffer[frame.pkgNum] = frame
            return expectedTotal > 0 && buffer.size >= expectedTotal
        }

        fun collected(): List<Frame> = buffer.entries.sortedBy { it.key }.map { it.value }
        fun reset() {
            buffer.clear()
            currentFrameNum = -1
            expectedTotal = -1
        }
    }
}

object UjingDeviceResolver {
    fun adapter(context: Context): BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    fun isEnabled(context: Context): Boolean = adapter(context)?.isEnabled == true

    fun normalize(mac: String): String? {
        val h = mac.trim().replace(":", "").replace("-", "").replace(" ", "").uppercase()
        if (h.length != 12 || !h.all { it in '0'..'9' || it in 'A'..'F' }) return null
        return h.chunked(2).joinToString(":")
    }

    @SuppressLint("MissingPermission")
    suspend fun scanFor(context: Context, macAddress: String, timeoutMs: Long = 10_000L): BluetoothDevice? {
        val adapter = adapter(context) ?: return null
        if (!adapter.isEnabled) return null
        val normalized = normalize(macAddress) ?: return null
        val scanner = adapter.bluetoothLeScanner ?: return null
        val hit = CompletableDeferred<BluetoothDevice>()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                if (dev.address.equals(normalized, ignoreCase = true) && !hit.isCompleted) {
                    hit.complete(dev)
                }
            }
            override fun onScanFailed(errorCode: Int) {
                if (!hit.isCompleted) hit.completeExceptionally(IllegalStateException("scan failed $errorCode"))
            }
        }
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build()
        return try {
            scanner.startScan(null, settings, cb)
            val dev = withTimeout(timeoutMs) { hit.await() }
            runCatching { scanner.stopScan(cb) }
            delay(400)
            dev
        } catch (_: Exception) {
            null
        } finally {
            runCatching { scanner.stopScan(cb) }
        }
    }

    @SuppressLint("MissingPermission")
    fun resolveFallback(context: Context, macAddress: String): BluetoothDevice? {
        val a = adapter(context) ?: return null
        if (!a.isEnabled) return null
        val normalized = normalize(macAddress) ?: return null
        return runCatching { a.getRemoteDevice(normalized) }.getOrNull()
    }
}

sealed interface UjingBleOutcome {
    data class Success(val message: String, val remainMinutes: Int? = null) : UjingBleOutcome
    data class Failed(val message: String) : UjingBleOutcome
}

/**
 * 统一入口：根据洗衣机 [moduleType] 自动分派 Nordic 或 Cypress 蓝牙启动 / 机身时间同步。
 */
object UjingBleDispatcher {
    suspend fun startWasher(
        context: Context,
        api: UjingApi,
        macAddress: String,
        deviceId: String,
        orderId: String,
        moduleType: Int,
        command: String = "startWash",
    ): UjingBleOutcome {
        if (!UjingDeviceResolver.isEnabled(context)) {
            return UjingBleOutcome.Failed("请先开启手机蓝牙并靠近洗衣机")
        }
        return if (moduleType == UjingModuleType.TYPE_BLE_CYPRESS) {
            UjingCypressWasher(context, api).run(macAddress, command = command, control = true)
        } else {
            UjingNordicWasher(context, api).run(macAddress, deviceId, orderId, command = command, reportType = 2)
        }
    }

    suspend fun syncStatus(
        context: Context,
        api: UjingApi,
        macAddress: String,
        deviceId: String,
        moduleType: Int,
    ): UjingBleOutcome {
        if (!UjingDeviceResolver.isEnabled(context)) {
            return UjingBleOutcome.Failed("请先开启手机蓝牙并靠近洗衣机")
        }
        return if (moduleType == UjingModuleType.TYPE_BLE_CYPRESS) {
            UjingCypressWasher(context, api).run(macAddress, command = "queryDevice", control = false)
        } else {
            UjingNordicWasher(context, api).run(macAddress, deviceId, orderId = null, command = "", reportType = 3)
        }
    }

    internal fun hexToBytes(hex: String): ByteArray {
        var h = hex.trim().replace(" ", "").replace(":", "")
        if (h.length % 2 != 0) h = "0$h"
        return ByteArray(h.length / 2) { i ->
            ((Character.digit(h[i * 2], 16) shl 4) or Character.digit(h[i * 2 + 1], 16)).toByte()
        }
    }

    internal fun bytesToHex(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it) }
}

private class UjingNordicWasher(
    private val context: Context,
    private val api: UjingApi,
) {
    private var gatt: BluetoothGatt? = null
    private val available = HashSet<UUID>()
    private val readWaiters = ConcurrentHashMap<UUID, CompletableDeferred<ByteArray?>>()
    private val writeWaiters = ConcurrentHashMap<UUID, CompletableDeferred<Boolean>>()
    private var connected: CompletableDeferred<Boolean>? = null
    private var servicesReady: CompletableDeferred<Boolean>? = null

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                runCatching { g.discoverServices() }
                connected?.complete(true)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected?.complete(false)
                servicesReady?.complete(false)
                readWaiters.values.forEach { it.complete(null) }
                writeWaiters.values.forEach { it.complete(false) }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                available.clear()
                g.services.forEach { s -> s.characteristics.forEach { c -> available.add(c.uuid) } }
                runCatching { g.requestMtu(247) }
                servicesReady?.complete(true)
            } else {
                servicesReady?.complete(false)
            }
        }

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            readWaiters[c.uuid]?.complete(if (status == BluetoothGatt.GATT_SUCCESS) c.value else null)
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            readWaiters[c.uuid]?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value else null)
        }

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeWaiters[c.uuid]?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }
    }

    @SuppressLint("MissingPermission")
    suspend fun run(
        macAddress: String,
        deviceId: String,
        orderId: String?,
        command: String,
        reportType: Int,
    ): UjingBleOutcome = try {
        withTimeout(60_000L) {
            val device = UjingDeviceResolver.scanFor(context, macAddress)
                ?: UjingDeviceResolver.resolveFallback(context, macAddress)
                ?: return@withTimeout UjingBleOutcome.Failed("未扫描到附近洗衣机蓝牙，请走近机身后重试")

            var ok = false
            for (attempt in 1..2) {
                if (connect(device)) { ok = true; break }
                delay(600)
            }
            if (!ok) return@withTimeout UjingBleOutcome.Failed("蓝牙连接失败，请靠近洗衣机重试")
            if (!awaitServices()) return@withTimeout UjingBleOutcome.Failed("未发现洗衣机蓝牙服务")

            val statusHex = readChar(UjingBleUuids.NORDIC_STATUS)?.let(UjingBleDispatcher::bytesToHex).orEmpty()
            val washCount = readChar(UjingBleUuids.NORDIC_WASH_COUNT)?.let(UjingBleDispatcher::bytesToHex).orEmpty()
            val bleVer = readChar(UjingBleUuids.NORDIC_BLE_VERSION)?.let(UjingBleDispatcher::bytesToHex).orEmpty()
            val randomHex = readChar(UjingBleUuids.NORDIC_RANDOM)?.let(UjingBleDispatcher::bytesToHex).orEmpty()
            val orderNoHex = readChar(UjingBleUuids.NORDIC_ORDER_NO)?.let(UjingBleDispatcher::bytesToHex).orEmpty()
            val remainMin = parseRemainMinutes(statusHex)

            val cmdType = UjingBleUuids.commandTypeOf(command)
            val report = UjingNordicReport(
                type = reportType,
                deviceId = deviceId,
                command = command,
                commandType = cmdType,
                originStr = statusHex,
                deviceInfoStr = washCount,
                bleVersionStr = bleVer,
                random = randomHex,
                orderNoStr = orderNoHex,
                orderId = if (reportType == 2) orderId else null,
            )

            val resp = api.nordicReport(report)
            if (!resp.orderId.isNullOrBlank()) {
                return@withTimeout UjingBleOutcome.Failed("洗衣机已有进行中订单（${resp.orderId}）")
            }
            if (resp.errorCode != 0 && resp.errorCode != 200) {
                return@withTimeout UjingBleOutcome.Failed("U净云端返回错误码 ${resp.errorCode}")
            }

            if (reportType == 2) {
                val plain = resp.command
                if (plain.isNullOrBlank()) {
                    return@withTimeout UjingBleOutcome.Failed("服务端未签发启动指令，请确认订单已付款未过期")
                }
                val target = UjingBleUuids.nordicWriteTarget(cmdType)
                    ?: return@withTimeout UjingBleOutcome.Failed("不支持的指令类型：$cmdType")

                if (UjingBleUuids.NORDIC_ORDER_NO in available && !resp.orderNo.isNullOrBlank()) {
                    writeChar(UjingBleUuids.NORDIC_ORDER_NO, UjingBleDispatcher.hexToBytes(resp.orderNo))
                }
                val wrote = writeChar(target, UjingBleDispatcher.hexToBytes(plain))
                if (!wrote) return@withTimeout UjingBleOutcome.Failed("蓝牙写入启动指令失败，请重试")

                delay(2_000)
                runCatching { api.nordicReport(report.copy(type = 3, command = "", commandType = "", orderId = null)) }
                UjingBleOutcome.Success("洗衣机蓝牙启动成功！", remainMinutes = remainMin)
            } else {
                val msg = remainMin?.let { "机身同步成功，剩余约 $it 分钟" } ?: "蓝牙状态同步完成"
                UjingBleOutcome.Success(msg, remainMinutes = remainMin)
            }
        }
    } catch (_: TimeoutCancellationException) {
        UjingBleOutcome.Failed("蓝牙连接超时，请靠近洗衣机重试")
    } catch (e: Exception) {
        UjingBleOutcome.Failed(e.message ?: "蓝牙通信异常")
    } finally {
        close()
    }

    private fun parseRemainMinutes(statusHex: String): Int? {
        val b = runCatching { UjingBleDispatcher.hexToBytes(statusHex) }.getOrNull() ?: return null
        if (b.size < 13) return null
        val m = b[12].toInt() and 0xFF
        return if (m in 0..600) m else null
    }

    @SuppressLint("MissingPermission")
    private suspend fun connect(device: BluetoothDevice): Boolean {
        val d = CompletableDeferred<Boolean>()
        connected = d
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        return withTimeoutOrNull(15_000L) { d.await() } ?: false
    }

    private suspend fun awaitServices(): Boolean {
        val d = CompletableDeferred<Boolean>()
        servicesReady = d
        return withTimeoutOrNull(8_000L) { d.await() } ?: false
    }

    @SuppressLint("MissingPermission")
    private suspend fun readChar(uuid: UUID): ByteArray? {
        if (uuid !in available) return null
        val g = gatt ?: return null
        val ch = g.getService(UjingBleUuids.NORDIC_SERVICE)?.getCharacteristic(uuid) ?: return null
        val w = CompletableDeferred<ByteArray?>()
        readWaiters[uuid] = w
        @Suppress("DEPRECATION")
        if (!runCatching { g.readCharacteristic(ch) }.getOrDefault(false)) {
            readWaiters.remove(uuid)
            return null
        }
        return try {
            withTimeoutOrNull(3_000L) { w.await() }
        } finally {
            readWaiters.remove(uuid)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun writeChar(uuid: UUID, value: ByteArray): Boolean {
        val g = gatt ?: return false
        val ch = g.getService(UjingBleUuids.NORDIC_SERVICE)?.getCharacteristic(uuid) ?: return false
        val supportsResp = (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
        @Suppress("DEPRECATION")
        ch.writeType = if (supportsResp) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val w = CompletableDeferred<Boolean>()
        if (supportsResp) writeWaiters[uuid] = w
        @Suppress("DEPRECATION")
        val started = runCatching { ch.value = value; g.writeCharacteristic(ch) }.getOrDefault(false)
        if (!started) {
            writeWaiters.remove(uuid)
            return false
        }
        if (!supportsResp) return true
        return try {
            withTimeoutOrNull(3_000L) { w.await() } ?: false
        } finally {
            writeWaiters.remove(uuid)
        }
    }

    @SuppressLint("MissingPermission")
    private fun close() {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        readWaiters.clear()
        writeWaiters.clear()
    }
}

private class UjingCypressWasher(
    private val context: Context,
    private val api: UjingApi,
) {
    private var gatt: BluetoothGatt? = null
    private val writeWaiters = ConcurrentHashMap<UUID, CompletableDeferred<Boolean>>()
    private var connected: CompletableDeferred<Boolean>? = null
    private var servicesReady: CompletableDeferred<Boolean>? = null
    private var descriptorWaiter: CompletableDeferred<Boolean>? = null
    private var framesReady: CompletableDeferred<List<UjingFrameCodec.Frame>>? = null
    private val assembler = UjingFrameCodec.Assembler()

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                runCatching { g.discoverServices() }
                connected?.complete(true)
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                connected?.complete(false)
                servicesReady?.complete(false)
                descriptorWaiter?.complete(false)
                writeWaiters.values.forEach { it.complete(false) }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                runCatching { g.requestMtu(247) }
                servicesReady?.complete(true)
            } else {
                servicesReady?.complete(false)
            }
        }

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeWaiters[c.uuid]?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            descriptorWaiter?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (c.uuid == UjingBleUuids.CYPRESS_DEVICE_APP_DATA) c.value?.let(::handleData)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            if (c.uuid == UjingBleUuids.CYPRESS_DEVICE_APP_DATA) handleData(value)
        }
    }

    private fun handleData(value: ByteArray) {
        val frame = UjingFrameCodec.parseFrame(UjingBleDispatcher.bytesToHex(value)) ?: return
        var done: List<UjingFrameCodec.Frame>? = null
        synchronized(assembler) {
            if (assembler.offer(frame)) done = assembler.collected()
        }
        done?.let { framesReady?.complete(it) }
    }

    @SuppressLint("MissingPermission")
    suspend fun run(macAddress: String, command: String, control: Boolean): UjingBleOutcome = try {
        withTimeout(60_000L) {
            val dev = UjingDeviceResolver.scanFor(context, macAddress)
                ?: UjingDeviceResolver.resolveFallback(context, macAddress)
                ?: return@withTimeout UjingBleOutcome.Failed("未扫描到附近洗衣机蓝牙")

            var ok = false
            for (attempt in 1..2) {
                if (connect(dev)) { ok = true; break }
                delay(600)
            }
            if (!ok) return@withTimeout UjingBleOutcome.Failed("Cypress 蓝牙连接失败")
            if (!awaitServices()) return@withTimeout UjingBleOutcome.Failed("未发现 Cypress 蓝牙服务")
            if (!enableNotify(UjingBleUuids.CYPRESS_DEVICE_APP_DATA)) return@withTimeout UjingBleOutcome.Failed("开启数据通知失败")
            enableNotify(UjingBleUuids.CYPRESS_DEVICE_APP_ACK)

            val waiter = CompletableDeferred<List<UjingFrameCodec.Frame>>()
            synchronized(assembler) { assembler.reset() }
            framesReady = waiter
            writeChar(UjingBleUuids.CYPRESS_APP_DEVICE_DATA, UjingBleDispatcher.hexToBytes(UjingBleUuids.CYPRESS_READ_RANDOM_PAYLOAD))
            val frames = withTimeoutOrNull(12_000L) { waiter.await() }.orEmpty()
            framesReady = null
            if (frames.isEmpty()) return@withTimeout UjingBleOutcome.Failed("洗衣机无响应，请靠近后重试")

            UjingFrameCodec.buildAck(frames)?.let { ack ->
                runCatching { writeChar(UjingBleUuids.CYPRESS_APP_DEVICE_ACK, UjingBleDispatcher.hexToBytes(ack)) }
            }
            runCatching { api.bleDataReport(macAddress, frames.map { it.raw }) }

            val acquired = api.bleCommandAcquire(macAddress, command)
            if (acquired.isEmpty()) {
                return@withTimeout if (control) {
                    UjingBleOutcome.Failed("服务端未签发启动指令包，请确认订单状态")
                } else {
                    UjingBleOutcome.Success("状态同步完成")
                }
            }
            for (bundle in acquired) {
                for (pkg in bundle.packages) {
                    writeChar(UjingBleUuids.CYPRESS_APP_DEVICE_DATA, UjingBleDispatcher.hexToBytes(pkg))
                    delay(1_000)
                }
            }
            UjingBleOutcome.Success(if (control) "洗衣机蓝牙启动成功！" else "状态同步完成")
        }
    } catch (_: TimeoutCancellationException) {
        UjingBleOutcome.Failed("蓝牙超时，请靠近洗衣机重试")
    } catch (e: Exception) {
        UjingBleOutcome.Failed(e.message ?: "Cypress 蓝牙异常")
    } finally {
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
    }

    @SuppressLint("MissingPermission")
    private suspend fun connect(device: BluetoothDevice): Boolean {
        val d = CompletableDeferred<Boolean>()
        connected = d
        gatt = device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
        return withTimeoutOrNull(15_000L) { d.await() } ?: false
    }

    private suspend fun awaitServices(): Boolean {
        val d = CompletableDeferred<Boolean>()
        servicesReady = d
        return withTimeoutOrNull(8_000L) { d.await() } ?: false
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun enableNotify(uuid: UUID): Boolean {
        val g = gatt ?: return false
        val ch = g.getService(UjingBleUuids.CYPRESS_SERVICE)?.getCharacteristic(uuid) ?: return false
        if (!g.setCharacteristicNotification(ch, true)) return false
        val cccd = ch.getDescriptor(UjingBleUuids.CCCD) ?: return true
        val w = CompletableDeferred<Boolean>()
        descriptorWaiter = w
        cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
        if (!g.writeDescriptor(cccd)) {
            descriptorWaiter = null
            return false
        }
        return withTimeoutOrNull(3_000L) { w.await() } ?: false
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    private suspend fun writeChar(uuid: UUID, value: ByteArray): Boolean {
        val g = gatt ?: return false
        val ch = g.getService(UjingBleUuids.CYPRESS_SERVICE)?.getCharacteristic(uuid) ?: return false
        val supportsResp = (ch.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
        ch.writeType = if (supportsResp) BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT else BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        val w = CompletableDeferred<Boolean>()
        if (supportsResp) writeWaiters[uuid] = w
        ch.value = value
        if (!g.writeCharacteristic(ch)) {
            writeWaiters.remove(uuid)
            return false
        }
        if (!supportsResp) return true
        return try {
            withTimeoutOrNull(3_000L) { w.await() } ?: false
        } finally {
            writeWaiters.remove(uuid)
        }
    }
}
