package com.zhou.kebiao.life.quzhi

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.os.Build
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import java.io.ByteArrayOutputStream
import java.util.UUID

sealed interface QzBleConnectResult {
    data object Ready : QzBleConnectResult
    data object NoService : QzBleConnectResult
    data class Failed(val reason: String) : QzBleConnectResult
}

data class QzBleOpenSession(
    val device: QzDevice,
    val connectMac: String,
    val protocolType: String,
    val randomNumber: String,
    val consumeDate: String,
    val orderNo: String,
)

sealed interface QzBleOpenOutcome {
    data class Opened(val session: QzBleOpenSession) : QzBleOpenOutcome
    data class Recovered(val message: String) : QzBleOpenOutcome
    data class Failed(val message: String) : QzBleOpenOutcome
}

/**
 * 趣智校园 BLE 水控设备控制器（GATT FF00/FF01/FF02 + 20B 分片写入 + 完整开阀/关阀/结算闭环）。
 */
@SuppressLint("MissingPermission")
class QzBleController(private val context: Context) {

    companion object {
        val SERVICE_UUID: UUID = UUID.fromString("0000FF00-0000-1000-8000-00805F9B34FB")
        val NOTIFY_UUID: UUID = UUID.fromString("0000FF01-0000-1000-8000-00805F9B34FB")
        val WRITE_UUID: UUID = UUID.fromString("0000FF02-0000-1000-8000-00805F9B34FB")
        val CCCD_UUID: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")

        private const val CHUNK = 20
        private const val CHUNK_GAP_MS = 20L
        private const val ACK_OK = 0x80
        private const val CMD_QUERY = 0x23
        private const val CMD_RATE = 0x21
        private const val CMD_CLOSE = 0x22
        private const val CMD_COLLECT = 0x85
        private const val CMD_WRITE_BACK = 0x86
    }

    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager)?.adapter

    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private val incoming = Channel<Pair<Int, ByteArray>>(Channel.UNLIMITED)
    private val rxBuf = ByteArrayOutputStream()
    private var notifySignal: CompletableDeferred<Boolean>? = null
    private var writeSignal: CompletableDeferred<Boolean>? = null
    @Volatile private var ready = false
    @Volatile private var sawNoService = false

    fun isBluetoothEnabled(): Boolean = adapter?.isEnabled == true

    /** 扫描附近广播名包含 `KLCXKJ-Water` 的趣智水控设备。 */
    suspend fun scanNearby(durationMs: Long = 5_000L): List<QzNearbyDevice> {
        val a = adapter ?: return emptyList()
        if (!a.isEnabled) return emptyList()
        val scanner = a.bluetoothLeScanner ?: return emptyList()
        val found = LinkedHashMap<String, QzNearbyDevice>()

        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val dev = result.device ?: return
                val name = runCatching { dev.name }.getOrNull() ?: return
                if (!name.contains("KLCXKJ-Water", ignoreCase = true)) return
                val addr = dev.address ?: return
                found[addr] = QzNearbyDevice(name = name, mac = addr, rssi = result.rssi)
            }
        }
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        return try {
            scanner.startScan(null, settings, cb)
            delay(durationMs)
            found.values.sortedByDescending { it.rssi }
        } finally {
            runCatching { scanner.stopScan(cb) }
        }
    }

    suspend fun connect(mac: String, timeoutMs: Long = 15_000L): QzBleConnectResult {
        val a = adapter ?: return QzBleConnectResult.Failed("本机没有蓝牙适配器")
        if (!a.isEnabled) return QzBleConnectResult.Failed("请先开启手机蓝牙")
        val colonMac = QzMacFormat.withColons(mac)
            ?: return QzBleConnectResult.Failed("设备 MAC 地址无效")

        val device = runCatching { a.getRemoteDevice(colonMac) }.getOrNull()
            ?: return QzBleConnectResult.Failed("无法构建蓝牙设备对象")

        disconnect()
        ready = false
        sawNoService = false
        val notifyDone = CompletableDeferred<Boolean>()
        notifySignal = notifyDone

        return try {
            withTimeout(timeoutMs) {
                gatt = device.connectGatt(context, false, callback)
                when {
                    notifyDone.await() -> QzBleConnectResult.Ready
                    sawNoService -> QzBleConnectResult.NoService
                    else -> QzBleConnectResult.Failed("蓝牙连接中断，请靠近设备重试")
                }
            }
        } catch (_: TimeoutCancellationException) {
            if (sawNoService) QzBleConnectResult.NoService
            else QzBleConnectResult.Failed("蓝牙连接超时，请靠近设备后重试")
        } catch (t: Throwable) {
            QzBleConnectResult.Failed(t.message ?: "蓝牙连接异常")
        } finally {
            notifySignal = null
            if (sawNoService || !ready) disconnect()
        }
    }

    fun disconnect() {
        ready = false
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        writeChar = null
        synchronized(rxBuf) { rxBuf.reset() }
        notifySignal?.takeIf { !it.isCompleted }?.complete(false)
        writeSignal?.takeIf { !it.isCompleted }?.complete(false)
    }

    /** 完整蓝牙开阀流程（支持遗留数据自动补结算）。 */
    suspend fun openBleValve(
        api: QzApi,
        session: QzSession,
        device: QzDevice,
    ): QzBleOpenOutcome {
        val ledgerMac = QzMacFormat.normalize(device.realMac.ifBlank { device.macAddress })
            ?: return QzBleOpenOutcome.Failed("设备缺少有效 MAC 地址")
        val connectMac = device.realMac.takeIf { it.isNotBlank() }
            ?: QzMacFormat.connectAddressFor(device.macAddress)

        when (val cr = connect(connectMac)) {
            is QzBleConnectResult.Ready -> Unit
            is QzBleConnectResult.NoService ->
                return QzBleOpenOutcome.Failed("该设备无蓝牙水控服务，请切换回「云端模式」")
            is QzBleConnectResult.Failed ->
                return QzBleOpenOutcome.Failed(cr.reason)
        }

        val st = query() ?: run {
            disconnect()
            return QzBleOpenOutcome.Failed("蓝牙设备无响应，请靠近后重试")
        }

        if (st.state == 3 || st.state == 6) {
            val settled = settlePending(api, session, device, st)
            disconnect()
            return if (settled.first) {
                QzBleOpenOutcome.Recovered("已自动结清设备上一笔遗留账单，请重新点击开启")
            } else {
                QzBleOpenOutcome.Failed("设备有遗留未结算记录，自动补结算失败：${settled.second}")
            }
        }
        if (st.state != 0) {
            disconnect()
            return QzBleOpenOutcome.Failed("设备正在使用中（状态=${st.state}）")
        }

        val rateRes = api.bluetoothRateOrder(session, device, ledgerMac, st)
        val rate = rateRes.data
        if (!rateRes.success || rate == null) {
            disconnect()
            return QzBleOpenOutcome.Failed(rateRes.message.ifBlank { "获取费率包失败" })
        }
        val downBytes = QzBleFrame.fromHex(rate.downData)
        if (downBytes == null || downBytes.isEmpty()) {
            disconnect()
            return QzBleOpenOutcome.Failed("服务端返回的费率包格式无效")
        }

        val written = writeRate(downBytes)
        if (!written) {
            api.bluetoothFailOrder(session, device, rate.consumeDate)
            disconnect()
            return QzBleOpenOutcome.Failed("开阀指令未确认，请检查设备是否出水后重试")
        }

        return QzBleOpenOutcome.Opened(
            QzBleOpenSession(
                device = device,
                connectMac = connectMac,
                protocolType = st.protocolType,
                randomNumber = st.randomNumber,
                consumeDate = rate.consumeDate,
                orderNo = rate.orderNo,
            )
        )
    }

    /** 完整蓝牙关阀 + 断开重连采集 + 上传结算 + 0x86 写回清表。 */
    suspend fun closeAndSettleBleValve(
        api: QzApi,
        session: QzSession,
        bleSession: QzBleOpenSession,
    ): Pair<Boolean, String> {
        if (!ready) {
            if (connect(bleSession.connectMac) !is QzBleConnectResult.Ready) {
                return false to "蓝牙重连失败，请靠近设备后再次点击结束"
            }
        }
        if (!closeValve()) {
            api.bluetoothFailOrder(session, bleSession.device, bleSession.consumeDate)
            disconnect()
            return false to "关阀未收到设备确认，请靠近设备重试"
        }

        // 关阀后必须断开重连再采集上传，避免 226 校验失败
        disconnect()
        var reconnected = connect(bleSession.connectMac) is QzBleConnectResult.Ready
        if (!reconnected) {
            delay(500)
            reconnected = connect(bleSession.connectMac) is QzBleConnectResult.Ready
        }
        if (!reconnected) {
            return true to "已关阀停水，但重连结算失败；下次靠近连接时会自动补结算"
        }

        val st = query()
        if (st == null) {
            disconnect()
            return true to "已关阀停水，读取结算状态失败，下次靠近会自动补结算"
        }

        val (ok, msg) = settlePending(api, session, bleSession.device, st)
        if (!ok) {
            api.bluetoothFailOrder(session, bleSession.device, bleSession.consumeDate)
        }
        disconnect()
        return true to msg
    }

    private suspend fun settlePending(
        api: QzApi,
        session: QzSession,
        device: QzDevice,
        st: QzDeviceQueryState,
    ): Pair<Boolean, String> {
        val payload = collect()
        if (payload == null || payload.size < 42 || (payload[0].toInt() and 0xFF) != ACK_OK) {
            return false to "未能读取完整消费数据"
        }
        val xfData = QzBleFrame.toHex(payload).lowercase()
        val upload = api.bluetoothUploadData(session, device, st, xfData)
        if (!upload.success || upload.data == null) {
            return false to upload.message.ifBlank { "结算上传失败" }
        }
        val plain = QzBleCrypto.decryptByAes(upload.data.clData)
        val backHex = plain?.substringAfter("-", "")?.takeIf { it.isNotBlank() }
        val backBytes = backHex?.let { QzBleFrame.fromHex(it) }
        if (backBytes != null && backBytes.isNotEmpty()) {
            writeBack(backBytes)
        }
        return true to "已关阀并完成结算，余额将在稍后刷新"
    }

    // ---------- 底层命令 ----------

    private suspend fun query(timeoutMs: Long = 8_000L): QzDeviceQueryState? {
        val p = sendAndAwait(CMD_QUERY, QzDeviceQueryParser.requestData(), timeoutMs = timeoutMs) ?: return null
        return QzDeviceQueryParser.parse(p)
    }

    private suspend fun writeRate(downData: ByteArray): Boolean {
        val p = sendAndAwait(CMD_RATE, downData) ?: return false
        return p.isNotEmpty() && (p[0].toInt() and 0xFF) == ACK_OK
    }

    private suspend fun closeValve(): Boolean {
        val p = sendAndAwait(CMD_CLOSE, byteArrayOf(0)) ?: return false
        return p.isNotEmpty() && (p[0].toInt() and 0xFF) == ACK_OK
    }

    private suspend fun collect(): ByteArray? = sendAndAwait(CMD_COLLECT, byteArrayOf(0))

    private suspend fun writeBack(data: ByteArray): Boolean {
        val p = sendAndAwait(CMD_WRITE_BACK, data) ?: return false
        return p.isNotEmpty() && (p[0].toInt() and 0xFF) == ACK_OK
    }

    private suspend fun sendAndAwait(
        cmd: Int,
        data: ByteArray = ByteArray(0),
        timeoutMs: Long = 8_000L,
    ): ByteArray? {
        if (!ready) return null
        while (incoming.tryReceive().isSuccess) { /* drain stale frames */ }
        if (!writeWire(QzBleFrame.cmdToWire(cmd, data))) return null
        return try {
            withTimeout(timeoutMs) {
                while (true) {
                    val (got, payload) = incoming.receive()
                    if (got == cmd) return@withTimeout payload
                }
                @Suppress("UNREACHABLE_CODE") null
            }
        } catch (_: TimeoutCancellationException) {
            null
        }
    }

    private suspend fun writeWire(wire: ByteArray): Boolean {
        val c = writeChar ?: return false
        val g = gatt ?: return false
        var offset = 0
        while (offset < wire.size) {
            val len = minOf(CHUNK, wire.size - offset)
            val chunk = wire.copyOfRange(offset, offset + len)
            val signal = CompletableDeferred<Boolean>()
            writeSignal = signal
            val accepted = runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeCharacteristic(c, chunk, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) ==
                        BluetoothStatusCodes.SUCCESS
                } else {
                    @Suppress("DEPRECATION")
                    c.value = chunk
                    @Suppress("DEPRECATION")
                    c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    @Suppress("DEPRECATION")
                    g.writeCharacteristic(c)
                }
            }.getOrDefault(false)
            if (!accepted) {
                writeSignal = null
                return false
            }
            val ok = try {
                withTimeout(3_000L) { signal.await() }
            } catch (_: TimeoutCancellationException) {
                false
            } finally {
                writeSignal = null
            }
            if (!ok) return false
            offset += len
            if (offset < wire.size) delay(CHUNK_GAP_MS)
        }
        return true
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> runCatching { g.discoverServices() }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    ready = false
                    notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                return
            }
            val svc = g.getService(SERVICE_UUID)
            val notify = svc?.getCharacteristic(NOTIFY_UUID)
            val write = svc?.getCharacteristic(WRITE_UUID)
            if (svc == null || notify == null || write == null) {
                sawNoService = true
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                return
            }
            writeChar = write
            runCatching { g.setCharacteristicNotification(notify, true) }
            val cccd = notify.getDescriptor(CCCD_UUID) ?: run {
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
                return
            }
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    g.writeDescriptor(cccd, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE)
                } else {
                    @Suppress("DEPRECATION")
                    cccd.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                    @Suppress("DEPRECATION")
                    g.writeDescriptor(cccd)
                }
            }.onFailure {
                notifySignal?.takeIf { !it.isCompleted }?.complete(false)
            }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            val ok = status == BluetoothGatt.GATT_SUCCESS
            ready = ok
            notifySignal?.takeIf { !it.isCompleted }?.complete(ok)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            writeSignal?.takeIf { !it.isCompleted }?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            c.value?.let(::appendAndDispatch)
        }

        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            appendAndDispatch(value)
        }
    }

    private fun appendAndDispatch(bytes: ByteArray) {
        val frames = mutableListOf<ByteArray>()
        synchronized(rxBuf) {
            rxBuf.write(bytes)
            val all = rxBuf.toByteArray()
            var start = 0
            for (i in all.indices) {
                if ((all[i].toInt() and 0xFF) == QzBleFrame.WIRE_END) {
                    frames += all.copyOfRange(start, i + 1)
                    start = i + 1
                }
            }
            rxBuf.reset()
            if (start < all.size) rxBuf.write(all, start, all.size - start)
        }
        for (raw in frames) {
            val frame = QzBleFrame.parseWire(raw) ?: continue
            val cmd = QzBleFrame.cmdOf(frame)
            val payload = QzBleFrame.payloadOf(frame) ?: ByteArray(0)
            incoming.trySend(cmd to payload)
        }
    }
}
