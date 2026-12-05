package com.zhou.kebiao.life.ujing

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface as M3Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.journeyapps.barcodescanner.ScanContract
import com.zhou.kebiao.life.LifePermissions
import com.zhou.kebiao.notify.LiveCapsuleNotifier
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.HeroEnd
import com.zhou.kebiao.ui.theme.HeroOnBg
import com.zhou.kebiao.ui.theme.HeroStart
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.theme.UrgentFill
import com.zhou.kebiao.ui.theme.UrgentText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private data class WasherOrderSheetData(
    val washer: SavedWasher,
    val program: UjingProgramInfo,
)

private data class WashOrderSelection(
    val model: UjingWashModel,
    val detergentGearId: Int? = null,
    val disinfectantGearId: Int? = null,
    val washTemperatureId: Int? = null,
    val additionParams: Map<String, String> = emptyMap(),
)

/**
 * U净校园洗衣全功能面板（基于 MIT 项目 baijuqi/ujing-mini 协议）：
 * 短信登录、常用洗衣机空闲看板、扫码识机、选模式下单、官方支付宝拉起、蓝牙启动与剩余倒计时。
 */
@Composable
fun UjingPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { UjingStore(File(context.applicationContext.filesDir, "ujing_state.json")) }
    val api = remember { UjingApi() }

    var saved by remember {
        val loaded = store.load()
        api.token = loaded.token.takeIf { it.isNotBlank() }
        mutableStateOf(loaded)
    }
    var activeOrder by remember { mutableStateOf<UjingOrderData?>(null) }
    var countdownSec by remember { mutableIntStateOf(0) }
    var orderSheet by remember { mutableStateOf<WasherOrderSheetData?>(null) }
    var renamingWasher by remember { mutableStateOf<SavedWasher?>(null) }
    var showManualQr by remember { mutableStateOf(false) }

    var busyMsg by remember { mutableStateOf<String?>(null) }
    var statusTip by remember { mutableStateOf<String?>(null) }
    var pendingBleAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun persist(next: UjingSavedState) {
        api.token = next.token.takeIf { it.isNotBlank() }
        store.save(next)
        saved = next
    }

    fun nowHHmm(): String = LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm"))

    fun upsertWasher(washer: SavedWasher) {
        val existing = saved.washers.firstOrNull { it.deviceId == washer.deviceId }
        val merged = if (existing != null && existing.alias.isNotBlank() && washer.alias.isBlank()) {
            washer.copy(alias = existing.alias)
        } else {
            washer
        }
        val nextList = listOf(merged) + saved.washers.filterNot { it.deviceId == washer.deviceId }
        persist(saved.copy(washers = nextList))
    }

    fun syncOrderRemain(order: UjingOrderData) {
        activeOrder = order
        val serverRem = order.remainSeconds
        val nextCountdown = when {
            serverRem > 0 -> serverRem
            order.running && order.startMs > 0 && order.totalSeconds > 0 -> {
                val elapsed = ((System.currentTimeMillis() - order.startMs) / 1000L).toInt().coerceAtLeast(0)
                (order.totalSeconds - elapsed).coerceAtLeast(0)
            }
            else -> 0
        }
        countdownSec = nextCountdown
        if (order.running && nextCountdown > 0) {
            val title = saved.activeWasherTitle.ifBlank { order.deviceNo ?: "U净洗衣机" }
            LiveCapsuleNotifier.updateWasherCapsule(
                context = context.applicationContext,
                title = title,
                modeName = order.deviceWashModel?.workModelName,
                totalSec = order.totalSeconds,
                remainSec = nextCountdown,
                running = true,
            )
        } else if (!order.running || order.status in UjingWasherStatus.TERMINAL) {
            LiveCapsuleNotifier.cancelWasherCapsule(context.applicationContext)
        }
        if (order.status in UjingWasherStatus.TERMINAL) {
            persist(saved.copy(activeOrderId = ""))
        }
    }

    fun refreshActiveOrder(silent: Boolean = false) {
        val oid = saved.activeOrderId
        if (!saved.isLoggedIn || oid.isBlank()) return
        scope.launch {
            if (!silent) busyMsg = "正在查询订单状态…"
            runCatching { api.orderDetail(oid).data }
                .onSuccess { data ->
                    if (data != null) syncOrderRemain(data)
                }
                .onFailure { if (!silent) statusTip = it.message ?: "查询订单失败" }
            if (!silent) busyMsg = null
        }
    }

    fun handleQrCode(rawQr: String, openOrderAfterScan: Boolean = true) {
        val qr = rawQr.trim()
        if (qr.isBlank()) return
        scope.launch {
            busyMsg = "正在识别洗衣机…"
            runCatching {
                val scan = api.scanWasherCode(qr).data?.result
                    ?: error("未能识别该 U净 二维码")
                val prog = api.programInfo(scan.deviceId).data
                val washer = SavedWasher(
                    deviceId = scan.deviceId,
                    qrCode = qr,
                    deviceNo = prog?.deviceNo.orEmpty(),
                    storeId = prog?.storeId.orEmpty(),
                    storeName = prog?.storeName.orEmpty(),
                    macAddress = scan.macAddress.ifBlank { prog?.macAddress.orEmpty() },
                    moduleType = if (scan.moduleType >= 0) scan.moduleType else (prog?.moduleType ?: -1),
                    deviceTypeId = if (scan.deviceTypeId > 0) scan.deviceTypeId else (prog?.deviceTypeId ?: 0),
                    lastAvailable = scan.createOrderEnabled,
                    lastStatusNote = if (scan.createOrderEnabled) "空闲可洗" else (scan.reason?.ifBlank { "使用中" } ?: "使用中"),
                    lastCheckedAt = nowHHmm(),
                )
                upsertWasher(washer)
                if (scan.orderId > 0) {
                    persist(
                        saved.copy(
                            activeOrderId = scan.orderId.toString(),
                            activeDeviceId = washer.deviceId,
                            activeMacAddress = washer.macAddress,
                            activeModuleType = washer.moduleType,
                            activeWasherTitle = washer.displayTitle,
                        )
                    )
                    refreshActiveOrder(silent = true)
                    statusTip = "检测到该洗衣机上有你正在进行的订单，已自动恢复"
                } else if (openOrderAfterScan && prog != null) {
                    if (scan.createOrderEnabled) {
                        orderSheet = WasherOrderSheetData(washer, prog)
                    } else {
                        statusTip = "已添加到常用洗衣机；当前状态：${washer.lastStatusNote}"
                    }
                } else {
                    Toast.makeText(context, "已更新：${washer.displayTitle}（${washer.lastStatusNote}）", Toast.LENGTH_SHORT).show()
                }
            }.onFailure { e ->
                statusTip = e.message ?: "识别洗衣机失败"
            }
            busyMsg = null
        }
    }

    fun refreshAllWashersIdle() {
        if (saved.washers.isEmpty()) {
            statusTip = "先扫描宿舍楼洗衣机二维码添加进来，以后在寝室就能一键查哪台空闲"
            return
        }
        scope.launch {
            busyMsg = "正在查询 ${saved.washers.size} 台洗衣机空闲状态…"
            val updated = saved.washers.map { w ->
                runCatching {
                    val scan = api.scanWasherCode(w.qrCode).data?.result
                    if (scan != null) {
                        w.copy(
                            lastAvailable = scan.createOrderEnabled,
                            lastStatusNote = if (scan.createOrderEnabled) "空闲可洗" else (scan.reason?.ifBlank { "使用中" } ?: "使用中"),
                            lastCheckedAt = nowHHmm(),
                        )
                    } else w
                }.getOrDefault(w)
            }
            persist(saved.copy(washers = updated))
            busyMsg = null
            val freeCount = updated.count { it.lastAvailable == true }
            Toast.makeText(context, "刷新完成：$freeCount / ${updated.size} 台空闲", Toast.LENGTH_SHORT).show()
        }
    }

    fun openWasherProgram(washer: SavedWasher) {
        scope.launch {
            busyMsg = "正在拉取洗衣模式与最新状态…"
            runCatching {
                val scan = api.scanWasherCode(washer.qrCode).data?.result
                val prog = api.programInfo(washer.deviceId).data
                    ?: error("未能获取洗衣模式列表")
                val latest = washer.copy(
                    storeId = prog.storeId.ifBlank { washer.storeId },
                    storeName = prog.storeName.ifBlank { washer.storeName },
                    deviceNo = prog.deviceNo.ifBlank { washer.deviceNo },
                    macAddress = prog.macAddress.ifBlank { washer.macAddress },
                    moduleType = if (prog.moduleType >= 0) prog.moduleType else washer.moduleType,
                    deviceTypeId = if (prog.deviceTypeId > 0) prog.deviceTypeId else washer.deviceTypeId,
                    lastAvailable = scan?.createOrderEnabled ?: washer.lastAvailable,
                    lastStatusNote = when (scan?.createOrderEnabled) {
                        true -> "空闲可洗"
                        false -> scan.reason?.ifBlank { "使用中" } ?: "使用中"
                        null -> washer.lastStatusNote
                    },
                    lastCheckedAt = nowHHmm(),
                )
                upsertWasher(latest)
                if (scan != null && !scan.createOrderEnabled && scan.orderId == 0L) {
                    statusTip = "该机器当前不可下单：${latest.lastStatusNote}"
                } else {
                    orderSheet = WasherOrderSheetData(latest, prog)
                }
            }.onFailure { statusTip = it.message ?: "读取洗衣模式失败" }
            busyMsg = null
        }
    }

    fun payOrderWithAlipay(orderId: String) {
        val activity = LifePermissions.findActivity(context)
        if (activity == null) {
            statusTip = "无法获取当前页面上下文以唤起支付宝"
            return
        }
        scope.launch {
            busyMsg = "正在向 U净获取支付宝订单…"
            runCatching {
                val args = api.payArguments(orderId, channel = "alipay").data
                    ?: error("未获取到支付宝支付参数")
                if (args.skipPay) {
                    refreshActiveOrder(silent = true)
                    Toast.makeText(context, "已自动免密支付完成", Toast.LENGTH_SHORT).show()
                    return@runCatching
                }
                val orderStr = args.orderStr
                if (orderStr.isBlank()) error("支付订单串为空")
                if (!UjingAlipayLauncher.isInstalled(context)) {
                    error("未检测到支付宝客户端，请先安装支付宝")
                }
                busyMsg = "正在拉起支付宝收银台…"
                val (code, memo) = UjingAlipayLauncher.pay(activity, orderStr)
                when (code) {
                    UjingAlipayLauncher.ResultStatus.SUCCESS -> {
                        runCatching { api.payStatusCommon(orderId, "alipay") }
                        busyMsg = "正在确认支付结果…"
                        repeat(5) {
                            delay(1_000)
                            val st = runCatching { api.lastPayStatus(orderId).data }.getOrNull()
                            if (st?.success == true) return@repeat
                        }
                        refreshActiveOrder(silent = true)
                        Toast.makeText(context, "付款成功！请靠近洗衣机点击「蓝牙启动」", Toast.LENGTH_LONG).show()
                    }
                    UjingAlipayLauncher.ResultStatus.USER_CANCELED -> {
                        statusTip = "已取消支付，你可以稍后在订单卡片继续付款或取消订单"
                    }
                    else -> {
                        refreshActiveOrder(silent = true)
                        statusTip = "支付返回状态 $code${if (memo.isNotBlank()) "（$memo）" else ""}，已刷新订单状态确认"
                    }
                }
            }.onFailure { statusTip = it.message ?: "拉起支付宝失败" }
            busyMsg = null
        }
    }

    fun placeOrderAndPay(sheet: WasherOrderSheetData, selection: WashOrderSelection) {
        orderSheet = null
        scope.launch {
            busyMsg = "正在创建 U净 订单…"
            runCatching {
                val deviceTypeId = sheet.program.deviceTypeId.takeIf { it > 0 } ?: sheet.washer.deviceTypeId
                val dryTime = if (deviceTypeId in UjingWasherDeviceType.DRYER_TYPES && selection.model.time > 0) {
                    (selection.model.time / 10).takeIf { it > 0 }
                } else null

                val created = api.createOrder(
                    UjingCreateOrderRequest(
                        type = sheet.program.type.takeIf { it > 0 } ?: 1,
                        deviceTypeId = deviceTypeId,
                        deviceId = sheet.washer.deviceId,
                        deviceWashModelId = selection.model.workModelId,
                        storeId = sheet.program.storeId.ifBlank { sheet.washer.storeId },
                        wp_detergentGearId = selection.detergentGearId,
                        wp_disinfectantGearId = selection.disinfectantGearId,
                        washTemperatureId = selection.washTemperatureId,
                        dryTime = dryTime,
                        additionParams = selection.additionParams,
                    )
                ).data ?: error("下单失败，未返回订单号")

                persist(
                    saved.copy(
                        activeOrderId = created.orderId,
                        activeDeviceId = sheet.washer.deviceId,
                        activeMacAddress = sheet.washer.macAddress,
                        activeModuleType = sheet.washer.moduleType,
                        activeWasherTitle = sheet.washer.displayTitle,
                    )
                )
                syncOrderRemain(created)
                busyMsg = null
                payOrderWithAlipay(created.orderId)
            }.onFailure {
                busyMsg = null
                statusTip = it.message ?: "创建订单失败"
            }
        }
    }

    val blePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants.values.all { it }
        val act = pendingBleAction
        pendingBleAction = null
        if (ok) act?.invoke() else statusTip = "需要蓝牙权限才能连接并启动 U净 洗衣机"
    }

    fun withBlePermission(block: () -> Unit) {
        if (LifePermissions.hasBlePermissions(context)) block()
        else {
            pendingBleAction = block
            blePermLauncher.launch(LifePermissions.requiredBlePermissions())
        }
    }

    fun startActiveWasherBle(command: String = "startWash") = withBlePermission {
        val oid = saved.activeOrderId
        val mac = saved.activeMacAddress
        val did = saved.activeDeviceId
        val mtype = saved.activeModuleType
        if (oid.isBlank() || mac.isBlank() || did.isBlank()) {
            statusTip = "当前订单缺少蓝牙信息，请重新扫码识别洗衣机"
            return@withBlePermission
        }
        scope.launch {
            busyMsg = if (command == "selfClean") {
                "正在蓝牙触发筒自洁（请靠近机身）…"
            } else {
                "正在搜索并蓝牙启动洗衣机（请靠近机身）…"
            }
            when (val res = UjingBleDispatcher.startWasher(context.applicationContext, api, mac, did, oid, mtype, command)) {
                is UjingBleOutcome.Success -> {
                    res.remainMinutes?.takeIf { it > 0 }?.let { countdownSec = it * 60 }
                    Toast.makeText(context, res.message, Toast.LENGTH_LONG).show()
                    refreshActiveOrder(silent = true)
                }
                is UjingBleOutcome.Failed -> statusTip = res.message
            }
            busyMsg = null
        }
    }

    fun syncWasherDisplayBle() = withBlePermission {
        val mac = saved.activeMacAddress
        val did = saved.activeDeviceId
        val mtype = saved.activeModuleType
        if (mac.isBlank() || did.isBlank()) return@withBlePermission
        scope.launch {
            busyMsg = "正在蓝牙读取洗衣机机身剩余时间…"
            when (val res = UjingBleDispatcher.syncStatus(context.applicationContext, api, mac, did, mtype)) {
                is UjingBleOutcome.Success -> {
                    res.remainMinutes?.takeIf { it > 0 }?.let { countdownSec = it * 60 }
                    Toast.makeText(context, res.message, Toast.LENGTH_SHORT).show()
                }
                is UjingBleOutcome.Failed -> statusTip = res.message
            }
            busyMsg = null
        }
    }

    val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let { handleQrCode(it, openOrderAfterScan = true) }
    }

    // 活跃订单进入页面即刷新 + 运行中每 15 秒轮询一次 + 每秒本地倒计时
    LaunchedEffect(saved.isLoggedIn, saved.activeOrderId) {
        if (saved.isLoggedIn && saved.activeOrderId.isNotBlank()) {
            refreshActiveOrder(silent = true)
        }
    }
    LaunchedEffect(activeOrder?.orderId, activeOrder?.running) {
        val ord = activeOrder ?: return@LaunchedEffect
        if (!ord.running) return@LaunchedEffect
        var tick = 0
        while (true) {
            delay(1_000)
            if (countdownSec > 0) countdownSec--
            tick++
            if (tick % 15 == 0) refreshActiveOrder(silent = true)
        }
    }

    Column(Modifier.fillMaxWidth()) {
        if (!saved.isLoggedIn) {
            UjingLoginCard(
                api = api,
                onLoginSuccess = { mobile, token ->
                    persist(saved.copy(mobile = mobile, token = token))
                    Toast.makeText(context, "U净登录成功", Toast.LENGTH_SHORT).show()
                },
                onError = { statusTip = it },
            )
        } else {
            UjingHeaderCard(
                mobile = saved.mobile,
                washerCount = saved.washers.size,
                freeCount = saved.washers.count { it.lastAvailable == true },
                onRefreshAll = ::refreshAllWashersIdle,
                onLogout = {
                    activeOrder = null
                    countdownSec = 0
                    LiveCapsuleNotifier.cancelWasherCapsule(context.applicationContext)
                    persist(UjingSavedState())
                },
            )

            // 当前进行中/待付款订单卡
            activeOrder?.takeIf { it.status !in UjingWasherStatus.TERMINAL }?.let { ord ->
                ActiveWasherOrderCard(
                    order = ord,
                    title = saved.activeWasherTitle.ifBlank { ord.deviceNo ?: "U净洗衣机" },
                    moduleType = saved.activeModuleType,
                    countdownSec = countdownSec,
                    busy = busyMsg != null,
                    onPay = { payOrderWithAlipay(ord.orderId) },
                    onStartBle = { startActiveWasherBle("startWash") },
                    onSelfCleanBle = { startActiveWasherBle("selfClean") },
                    onSyncBle = ::syncWasherDisplayBle,
                    onRefresh = { refreshActiveOrder(silent = false) },
                    onCancel = {
                        scope.launch {
                            busyMsg = "正在取消订单…"
                            runCatching { api.cancelOrder(ord.orderId) }
                                .onSuccess {
                                    activeOrder = null
                                    LiveCapsuleNotifier.cancelWasherCapsule(context.applicationContext)
                                    persist(saved.copy(activeOrderId = ""))
                                    Toast.makeText(context, "订单已取消", Toast.LENGTH_SHORT).show()
                                }
                                .onFailure { statusTip = it.message ?: "取消失败" }
                            busyMsg = null
                        }
                    },
                )
            }

            if (busyMsg != null) {
                UjingBusyStrip(busyMsg!!)
            }

            // 快捷操作行
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UjingPillBtn("扫码识机/下单", primary = true, modifier = Modifier.weight(1.1f)) {
                    qrLauncher.launch(LifePermissions.createQrScanOptions("对准 U净 洗衣机机身二维码"))
                }
                UjingPillBtn("刷空闲状态", primary = false, modifier = Modifier.weight(0.95f)) {
                    refreshAllWashersIdle()
                }
                UjingPillBtn("输二维码", primary = false, modifier = Modifier.weight(0.8f)) {
                    showManualQr = true
                }
            }

            // 常用宿舍洗衣机空闲看板
            UjingSectionLabel("常用宿舍洗衣机 (${saved.washers.size})")
            if (saved.washers.isEmpty()) {
                UjingEmptyCard(
                    "还没有收藏本楼洗衣机",
                    "去洗衣房时用「扫码识机/下单」把常去的几台机器扫一遍，以后在寝室就能直接刷新看哪台空闲、一键下单蓝牙启动。",
                )
            } else {
                saved.washers.forEach { w ->
                    SavedWasherCard(
                        washer = w,
                        busy = busyMsg != null,
                        onOrder = { openWasherProgram(w) },
                        onRename = { renamingWasher = w },
                        onRemove = {
                            persist(saved.copy(washers = saved.washers.filterNot { it.deviceId == w.deviceId }))
                        },
                    )
                }
            }
        }
    }

    // 选模式与下单弹窗
    orderSheet?.let { sheet ->
        WashProgramDialog(
            sheet = sheet,
            onDismiss = { orderSheet = null },
            onConfirm = { selection -> placeOrderAndPay(sheet, selection) },
        )
    }

    // 重命名洗衣机弹窗
    renamingWasher?.let { w ->
        var alias by remember(w) { mutableStateOf(w.alias.ifBlank { w.displayTitle }) }
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { renamingWasher = null },
            title = { Text("给洗衣机起个名字", style = TextTitle) },
            text = {
                OutlinedTextField(
                    value = alias,
                    onValueChange = { alias = it },
                    singleLine = true,
                    placeholder = { Text("例如：4楼东侧1号波轮", style = TextCaption) },
                    textStyle = TextBodySmall,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    upsertWasher(w.copy(alias = alias.trim()))
                    renamingWasher = null
                }) {
                    Text("保存", style = TextItem, color = SemanticBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { renamingWasher = null }) {
                    Text("取消", style = TextBodySmall, color = InkTertiary)
                }
            },
        )
    }

    if (showManualQr) {
        var qrText by remember { mutableStateOf("") }
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { showManualQr = false },
            title = { Text("手动输入 U净 二维码链接", style = TextTitle) },
            text = {
                OutlinedTextField(
                    value = qrText,
                    onValueChange = { qrText = it },
                    singleLine = true,
                    placeholder = { Text("粘贴机身二维码链接或设备码", style = TextCaption) },
                    textStyle = TextBodySmall,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = qrText
                    showManualQr = false
                    handleQrCode(v, openOrderAfterScan = true)
                }) {
                    Text("识别", style = TextItem, color = SemanticBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualQr = false }) {
                    Text("取消", style = TextBodySmall, color = InkTertiary)
                }
            },
        )
    }

    statusTip?.let { msg ->
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { statusTip = null },
            title = { Text("U净洗衣提示", style = TextTitle) },
            text = { Text(msg, style = TextBodySmall) },
            confirmButton = {
                TextButton(onClick = { statusTip = null }) {
                    Text("知道了", style = TextItem, color = SemanticBlue)
                }
            },
        )
    }
}

@Composable
private fun UjingLoginCard(
    api: UjingApi,
    onLoginSuccess: (mobile: String, token: String) -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var mobile by remember { mutableStateOf("") }
    var captcha by remember { mutableStateOf("") }
    var countdown by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(false) }

    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1_000)
            countdown--
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(18.dp),
    ) {
        Text("登录 U净洗衣", style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(4.dp))
        Text("无广告纯净版 U净 客户端：查宿舍洗衣机空闲、选模式下单、官方支付宝付款、蓝牙直连启动。", style = TextCaption, color = InkTertiary)
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = mobile,
            onValueChange = { mobile = it.filter(Char::isDigit).take(11) },
            label = { Text("手机号", style = TextCaption) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SemanticBlue, unfocusedBorderColor = DividerLine),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = captcha,
                onValueChange = { captcha = it.filter(Char::isDigit).take(6) },
                label = { Text("短信验证码", style = TextCaption) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SemanticBlue, unfocusedBorderColor = DividerLine),
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                enabled = mobile.length == 11 && countdown == 0 && !loading,
                onClick = {
                    scope.launch {
                        loading = true
                        runCatching { api.sendCaptcha(mobile) }
                            .onSuccess { countdown = 60 }
                            .onFailure { onError(it.message ?: "发送验证码失败") }
                        loading = false
                    }
                },
            ) {
                Text(if (countdown > 0) "${countdown}s" else "发验证码", style = TextCaption)
            }
        }
        Spacer(Modifier.height(14.dp))
        Button(
            enabled = mobile.length == 11 && captcha.length >= 4 && !loading,
            onClick = {
                scope.launch {
                    loading = true
                    runCatching { api.login(mobile, captcha) }
                        .onSuccess { env ->
                            val tok = env.data?.token.orEmpty()
                            if (tok.isNotBlank()) onLoginSuccess(mobile, tok)
                            else onError(env.message ?: "未返回登录凭证")
                        }
                        .onFailure { onError(it.message ?: "登录失败") }
                    loading = false
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (loading) "登录中…" else "登录 U净", style = TextItem)
        }
    }
}

@Composable
private fun UjingHeaderCard(
    mobile: String,
    washerCount: Int,
    freeCount: Int,
    onRefreshAll: () -> Unit,
    onLogout: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .shadow(4.dp, RoundedCornerShape(22.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "U净校园洗衣 · ${mobile.take(3)}****${mobile.takeLast(4)}",
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.88f),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (washerCount == 0) "扫码收藏本楼洗衣机" else "$freeCount / $washerCount 台空闲",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = HeroOnBg,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "一键查空闲",
                style = TextCaption.copy(fontWeight = FontWeight.Bold),
                color = HeroOnBg,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.20f))
                    .clickable(onClick = onRefreshAll)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = "退出登录",
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.78f),
                modifier = Modifier.clickable(onClick = onLogout),
            )
        }
    }
}

@Composable
private fun ActiveWasherOrderCard(
    order: UjingOrderData,
    title: String,
    moduleType: Int,
    countdownSec: Int,
    busy: Boolean,
    onPay: () -> Unit,
    onStartBle: () -> Unit,
    onSelfCleanBle: () -> Unit,
    onSyncBle: () -> Unit,
    onRefresh: () -> Unit,
    onCancel: () -> Unit,
) {
    val isUnpaid = order.status == UjingWasherStatus.RESERVED || order.status == UjingWasherStatus.PAYING
    val isSelfCleanDone = order.status == UjingWasherStatus.SELF_CLEANING_COMPLETED
    val isPaidReady = order.status == UjingWasherStatus.PAID || isSelfCleanDone
    val isRunning = order.running
    val isBle = UjingModuleType.supportsBle(moduleType)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(NextCourseFill)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "当前洗衣订单 · ${UjingWasherStatus.displayName(order.status)}",
                    style = TextCaption.copy(fontWeight = FontWeight.Bold),
                    color = SemanticBlue,
                )
                Text(
                    text = title + (order.deviceWashModel?.workModelName?.let { " · $it" } ?: ""),
                    style = TextTitle,
                    color = InkPrimary,
                )
                val extraLine = buildList {
                    order.cycle?.takeIf { it.isNotBlank() }?.let { add(it) }
                    order.payPrice?.takeIf { it > 0 }?.let { add("实付 ¥%.2f".format(it)) }
                }.joinToString(" · ")
                if (extraLine.isNotBlank()) {
                    Spacer(Modifier.height(2.dp))
                    Text(extraLine, style = TextCaption, color = InkSecondary)
                }
            }
            if (isRunning && countdownSec > 0) {
                val m = countdownSec / 60
                val s = countdownSec % 60
                Text("%02d:%02d".format(m, s), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = SemanticBlue)
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isUnpaid) {
                Button(onClick = onPay, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("支付宝付款", style = TextItem)
                }
                OutlinedButton(onClick = onCancel, enabled = !busy) {
                    Text("取消", style = TextCaption)
                }
            } else if (isPaidReady && isBle) {
                Button(onClick = onStartBle, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text(
                        if (isSelfCleanDone) "放衣物后蓝牙启动" else "蓝牙连接并启动洗衣机",
                        style = TextItem,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (order.status == UjingWasherStatus.PAID) {
                    OutlinedButton(onClick = onSelfCleanBle, enabled = !busy) {
                        Text("先筒自洁", style = TextCaption)
                    }
                }
            } else if (isRunning) {
                if (isBle) {
                    Button(onClick = onSyncBle, enabled = !busy, modifier = Modifier.weight(1f)) {
                        Text("蓝牙同步机身时间", style = TextCaption.copy(fontWeight = FontWeight.Bold))
                    }
                }
                OutlinedButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.weight(0.75f)) {
                    Text("刷新进度", style = TextCaption)
                }
            } else {
                OutlinedButton(onClick = onRefresh, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Text("刷新订单状态", style = TextCaption)
                }
            }
        }
    }
}

@Composable
private fun SavedWasherCard(
    washer: SavedWasher,
    busy: Boolean,
    onOrder: () -> Unit,
    onRename: () -> Unit,
    onRemove: () -> Unit,
) {
    val free = washer.lastAvailable
    val badgeBg = when (free) {
        true -> Color(0xFFDCFCE7)
        false -> UrgentFill
        null -> SurfaceMuted
    }
    val badgeColor = when (free) {
        true -> Color(0xFF15803D)
        false -> UrgentText
        null -> InkTertiary
    }
    val badgeText = when (free) {
        true -> "空闲可洗"
        false -> washer.lastStatusNote.ifBlank { "使用中" }
        null -> "待刷新"
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = washer.displayTitle,
                        style = TextItem.copy(fontSize = 15.sp),
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = badgeText,
                        style = TextCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                        color = badgeColor,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(badgeBg)
                            .padding(horizontal = 7.dp, vertical = 2.dp),
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = buildString {
                        if (washer.storeName.isNotBlank()) append(washer.storeName).append(" · ")
                        append(UjingModuleType.label(washer.moduleType))
                        if (washer.lastCheckedAt.isNotBlank()) append(" · ${washer.lastCheckedAt}更新")
                    },
                    style = TextCaption,
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onOrder, enabled = !busy) {
                Text("选模式", style = TextCaption.copy(fontWeight = FontWeight.Bold))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("重命名", style = TextCaption, color = SemanticBlue, modifier = Modifier.clickable(onClick = onRename))
            Spacer(Modifier.weight(1f))
            Text("移除", style = TextCaption, color = InkTertiary, modifier = Modifier.clickable(onClick = onRemove))
        }
    }
}

@Composable
private fun WashProgramDialog(
    sheet: WasherOrderSheetData,
    onDismiss: () -> Unit,
    onConfirm: (WashOrderSelection) -> Unit,
) {
    val models = remember(sheet) {
        sheet.program.deviceWashModel.filterNot { it.hide }
    }
    var selected by remember(models) {
        mutableStateOf(models.firstOrNull { it.isDefault } ?: models.firstOrNull())
    }
    val addOns = remember(sheet.program, selected) {
        runCatching { UjingAddOnParser.extract(sheet.program, selected) }
            .getOrElse {
                UjingResolvedAddOns(
                    temperatureEnabled = false,
                    temperatures = emptyList(),
                    detergentOptions = listOf(
                        UjingGearOption(UjingGear.DETERGENT_STANDARD, "标准洗衣液", null),
                        UjingGearOption(UjingGear.DETERGENT_HEAVY, "加量洗衣液", null),
                    ),
                    disinfectantOptions = listOf(
                        UjingGearOption(UjingGear.DISINFECTANT_STANDARD, "标准除菌液", null),
                        UjingGearOption(UjingGear.DISINFECTANT_HEAVY, "加量除菌液", null),
                    ),
                    forceDetergent = false,
                    forceDisinfectant = false,
                    hasServerDosingConfig = false,
                    selfCleanOption = null,
                )
            }
    }

    var selectedTempId by remember(addOns.temperatureEnabled, addOns.temperatures) {
        mutableStateOf(
            if (addOns.temperatureEnabled) {
                addOns.temperatures.firstOrNull()?.tempId ?: UjingWashTemperature.NORMAL
            } else null
        )
    }
    var selectedDetergentId by remember(addOns.forceDetergent, addOns.detergentOptions) {
        mutableStateOf(
            if (addOns.forceDetergent) addOns.detergentOptions.firstOrNull()?.gearId else null
        )
    }
    var selectedDisinfectantId by remember(addOns.forceDisinfectant, addOns.disinfectantOptions) {
        mutableStateOf(
            if (addOns.forceDisinfectant) addOns.disinfectantOptions.firstOrNull()?.gearId else null
        )
    }
    var enableSelfClean by remember(addOns.selfCleanOption) { mutableStateOf(false) }
    var expandManualDosing by remember(addOns.hasServerDosingConfig, addOns.forceDetergent, addOns.forceDisinfectant) {
        mutableStateOf(addOns.hasServerDosingConfig || addOns.forceDetergent || addOns.forceDisinfectant)
    }

    val chosenTemp = addOns.temperatures.firstOrNull { it.tempId == selectedTempId }
    val chosenDetergent = addOns.detergentOptions.firstOrNull { it.gearId == selectedDetergentId }
    val chosenDisinfectant = addOns.disinfectantOptions.firstOrNull { it.gearId == selectedDisinfectantId }
    val chosenSelfClean = addOns.selfCleanOption?.takeIf { enableSelfClean }

    val baseCents = selected?.displayPriceCents ?: 0
    val knownExtraCents = (chosenTemp?.priceCents ?: 0) +
        (chosenDetergent?.priceCents ?: 0) +
        (chosenDisinfectant?.priceCents ?: 0) +
        (chosenSelfClean?.priceCents ?: 0)
    val hasUnpricedSelection = (chosenDetergent != null && chosenDetergent.priceCents == null) ||
        (chosenDisinfectant != null && chosenDisinfectant.priceCents == null) ||
        (chosenSelfClean != null && chosenSelfClean.priceCents == null) ||
        (chosenTemp != null && chosenTemp.tempId != UjingWashTemperature.NORMAL && chosenTemp.priceCents == null)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        M3Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 580.dp),
            shape = RoundedCornerShape(RadiusPanel),
            color = Surface,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text("选择洗衣模式与选项", style = TextTitle, color = InkPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    sheet.washer.displayTitle + if (sheet.program.storeName.isNotBlank()) " · ${sheet.program.storeName}" else "",
                    style = TextCaption,
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                Spacer(Modifier.height(12.dp))

                if (models.isEmpty()) {
                    Text(
                        text = "服务端未返回可用洗衣模式，请稍后重试。",
                        style = TextBodySmall,
                        color = InkSecondary,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .animateContentSize(),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        models.forEach { m ->
                            val active = selected?.workModelId == m.workModelId
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .bouncyClick { selected = m }
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (active) NextCourseFill else SurfaceMuted)
                                    .border(
                                        width = if (active) 1.5.dp else 1.dp,
                                        color = if (active) SemanticBlue else DividerLine,
                                        shape = RoundedCornerShape(12.dp),
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(m.workModelName, style = TextItem, color = InkPrimary)
                                        if (m.mentionsSelfClean) {
                                            Spacer(Modifier.width(6.dp))
                                            Text(
                                                text = "含筒自洁",
                                                style = TextCaption.copy(fontSize = 10.sp, fontWeight = FontWeight.SemiBold),
                                                color = SemanticBlue,
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(6.dp))
                                                    .background(Surface)
                                                    .padding(horizontal = 5.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${m.time} 分钟" + if (m.description.isNotBlank()) " · ${m.description}" else "",
                                        style = TextCaption,
                                        color = InkSecondary,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(
                                    text = "¥${m.displayPriceYuan}",
                                    style = TextTitle,
                                    color = SemanticBlue,
                                )
                            }
                        }

                        // ── 洗涤温度 ──
                        Spacer(Modifier.height(2.dp))
                        Text("洗涤温度", style = TextCaption.copy(fontWeight = FontWeight.SemiBold), color = InkSecondary)
                        if (addOns.temperatureEnabled && addOns.temperatures.isNotEmpty()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                addOns.temperatures.forEach { t ->
                                    val active = selectedTempId == t.tempId
                                    val priceTail = t.priceCents?.takeIf { it > 0 }?.let { " +¥%.2f".format(it / 100.0) }.orEmpty()
                                    OptionChip(
                                        label = t.label + priceTail,
                                        selected = active,
                                        onClick = { selectedTempId = t.tempId },
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = "当前机型未开放水温调节（保持常温默认）",
                                style = TextCaption,
                                color = InkTertiary,
                            )
                        }

                        // ── 桶自洁 ──
                        addOns.selfCleanOption?.let { sc ->
                            val scPrice = sc.priceCents?.takeIf { it > 0 }?.let { " +¥%.2f".format(it / 100.0) }.orEmpty()
                            Text("桶自洁", style = TextCaption.copy(fontWeight = FontWeight.SemiBold), color = InkSecondary)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                OptionChip("不开启", selected = !enableSelfClean) { enableSelfClean = false }
                                OptionChip(sc.label + scPrice, selected = enableSelfClean) { enableSelfClean = true }
                            }
                        } ?: Text(
                            text = "桶自洁：若上方模式含「筒自洁」可直接选用；部分机型付款后支持点击「先筒自洁」蓝牙触发。",
                            style = TextCaption,
                            color = InkTertiary,
                        )

                        // ── 洗衣液 / 除菌液自动投放 ──
                        if (!addOns.hasServerDosingConfig && !addOns.forceDetergent && !addOns.forceDisinfectant) {
                            Text(
                                text = if (expandManualDosing) "收起：洗衣液 / 除菌液自动投放 ▴" else "展开可选：加购洗衣液 / 除菌液（仅自动投放机型）▾",
                                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                                color = SemanticBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .bouncyClick { expandManualDosing = !expandManualDosing }
                                    .padding(vertical = 4.dp),
                            )
                        }

                        if (expandManualDosing) {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(
                                    text = if (addOns.forceDetergent) "加购洗衣液（必选）" else "加购洗衣液",
                                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                                    color = InkSecondary,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (!addOns.forceDetergent) {
                                        OptionChip("不加", selected = selectedDetergentId == null) {
                                            selectedDetergentId = null
                                        }
                                    }
                                    addOns.detergentOptions.forEach { opt ->
                                        val tail = opt.priceCents?.takeIf { it > 0 }?.let { " +¥%.2f".format(it / 100.0) }.orEmpty()
                                        OptionChip(
                                            label = opt.label + tail,
                                            selected = selectedDetergentId == opt.gearId,
                                            onClick = { selectedDetergentId = opt.gearId },
                                        )
                                    }
                                }

                                Text(
                                    text = if (addOns.forceDisinfectant) "加购除菌液（必选）" else "加购除菌液",
                                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                                    color = InkSecondary,
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    if (!addOns.forceDisinfectant) {
                                        OptionChip("不加", selected = selectedDisinfectantId == null) {
                                            selectedDisinfectantId = null
                                        }
                                    }
                                    addOns.disinfectantOptions.forEach { opt ->
                                        val tail = opt.priceCents?.takeIf { it > 0 }?.let { " +¥%.2f".format(it / 100.0) }.orEmpty()
                                        OptionChip(
                                            label = opt.label + tail,
                                            selected = selectedDisinfectantId == opt.gearId,
                                            onClick = { selectedDisinfectantId = opt.gearId },
                                        )
                                    }
                                }

                                if (!addOns.hasServerDosingConfig) {
                                    Text(
                                        text = "提示：仅带自动投放盒的机型生效；若机器无投放盒请保持「不加」，最终计费以支付宝收银台为准。",
                                        style = TextCaption,
                                        color = InkTertiary,
                                    )
                                }
                            }
                        }

                        // ── 已选摘要与预计总额 ──
                        val summaryParts = buildList {
                            selected?.workModelName?.let { add(it) }
                            chosenTemp?.let { add(it.label) }
                            chosenDetergent?.let { add(it.label) }
                            chosenDisinfectant?.let { add(it.label) }
                            chosenSelfClean?.let { add(it.label) }
                        }
                        if (summaryParts.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(NextCourseFill)
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Text(
                                    text = "已选：" + summaryParts.joinToString(" · "),
                                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                                    color = SemanticBlue,
                                )
                                Text(
                                    text = "预计总计：¥%.2f".format((baseCents + knownExtraCents) / 100.0) +
                                        if (hasUnpricedSelection) "（附加项加价以收银台为准）" else "",
                                    style = TextCaption,
                                    color = InkSecondary,
                                )
                            }
                        }

                        if (sheet.program.warmTip.isNotBlank()) {
                            Text(sheet.program.warmTip, style = TextCaption, color = InkTertiary)
                        }
                    }
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("取消", style = TextBodySmall, color = InkTertiary)
                    }
                    Spacer(Modifier.width(8.dp))
                    TextButton(
                        enabled = selected != null,
                        onClick = {
                            val m = selected ?: return@TextButton
                            val params = buildMap {
                                chosenSelfClean?.let { put(it.paramKey, it.paramValue) }
                            }
                            onConfirm(
                                WashOrderSelection(
                                    model = m,
                                    detergentGearId = selectedDetergentId,
                                    disinfectantGearId = selectedDisinfectantId,
                                    washTemperatureId = selectedTempId,
                                    additionParams = params,
                                )
                            )
                        },
                    ) {
                        Text("下单并支付宝付款", style = TextItem, color = SemanticBlue)
                    }
                }
            }
        }
    }
}

@Composable
private fun OptionChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) NextCourseFill else SurfaceMuted)
            .border(
                width = if (selected) 1.2.dp else 0.8.dp,
                color = if (selected) SemanticBlue else DividerLine,
                shape = RoundedCornerShape(10.dp),
            )
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) SemanticBlue else InkSecondary,
        )
    }
}

@Composable
private fun UjingPillBtn(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .bouncyClick(onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary) SemanticBlue else Surface)
            .border(1.dp, if (primary) SemanticBlue else DividerLine, RoundedCornerShape(12.dp))
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = if (primary) Color.White else InkPrimary,
        )
    }
}

@Composable
private fun UjingSectionLabel(title: String) {
    Row(
        modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 3.5.dp, height = 12.dp).clip(RoundedCornerShape(2.dp)).background(Coral))
        Spacer(Modifier.width(7.dp))
        Text(title, style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold), color = InkPrimary)
    }
}

@Composable
private fun UjingBusyStrip(text: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(NextCourseFill)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = SemanticBlue)
        Spacer(Modifier.width(10.dp))
        Text(text, style = TextCaption, color = SemanticBlue)
    }
}

@Composable
private fun UjingEmptyCard(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(18.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = TextItem, color = InkPrimary)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = TextCaption, color = InkTertiary)
    }
}
