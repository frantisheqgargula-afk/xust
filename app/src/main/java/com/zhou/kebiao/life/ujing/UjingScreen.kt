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
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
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
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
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
    var washerRefreshJob by remember { mutableStateOf<Job?>(null) }
    var sessionRevision by remember { mutableIntStateOf(0) }
    var orderRefreshRevision by remember { mutableIntStateOf(0) }
    var manualOrderRefresh by remember { mutableStateOf(false) }

    fun isBusy(): Boolean = busyMsg != null || washerRefreshJob != null

    fun persist(next: UjingSavedState) {
        val sanitized = if (next.paymentReview != null && next.paymentReview.orderId != next.activeOrderId) {
            next.copy(paymentReview = null)
        } else next
        api.token = sanitized.token.takeIf { it.isNotBlank() }
        store.save(sanitized)
        saved = sanitized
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
        if (!saved.isLoggedIn || oid.isBlank() || manualOrderRefresh || (!silent && isBusy())) return
        val session = sessionRevision
        val revision = ++orderRefreshRevision
        if (!silent) {
            manualOrderRefresh = true
            busyMsg = "正在查询订单状态…"
        }
        scope.launch {
            try {
                val data = queryUjingStatusOrNull { api.orderDetail(oid).data }
                    ?.takeIf { it.orderId.isBlank() || it.orderId == oid }
                    ?.let { if (it.orderId.isBlank()) it.copy(orderId = oid) else it }
                if (session != sessionRevision || oid != saved.activeOrderId || revision != orderRefreshRevision) {
                    return@launch
                }
                if (data != null) {
                    if (!silent) {
                        saved = saved.copy(paymentReview = saved.paymentReview?.afterManualOrderCheck(data))
                    }
                    syncOrderRemain(data)
                } else if (!silent) {
                    saved = saved.copy(paymentReview = saved.paymentReview?.copy(checkedUnpaidOrder = false))
                    statusTip = "订单状态查询失败，请稍后刷新。"
                }
            } finally {
                if (!silent && session == sessionRevision) {
                    manualOrderRefresh = false
                    busyMsg = null
                }
            }
        }
    }

    fun handleQrCode(rawQr: String, openOrderAfterScan: Boolean = true) {
        val qr = rawQr.trim()
        if (qr.isBlank() || !saved.isLoggedIn || isBusy()) return
        busyMsg = "正在识别洗衣机…"
        scope.launch {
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
                ).withScanStatus(scan, ::nowHHmm)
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
        if (!saved.isLoggedIn || isBusy()) return
        val washers = saved.washers
        if (washers.isEmpty()) {
            statusTip = "先扫描宿舍楼洗衣机二维码添加进来，以后在寝室就能一键查哪台空闲"
            return
        }
        val session = sessionRevision
        // 先登记 job，再启动；两处刷新入口都使用同一门闩。
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val results = refreshWasherStatuses(washers, washerRefreshLimiter, ::nowHHmm) { qrCode ->
                    api.scanWasherCode(qrCode).data?.result
                }
                if (session != sessionRevision) return@launch
                val current = saved.washers
                val updated = mergeWasherStatusUpdates(current, results)
                if (updated != current) persist(saved.copy(washers = updated))
                val counts = summarizeWasherStatuses(updated)
                Toast.makeText(
                    context,
                    "刷新完成：${counts.available} / ${counts.total} 台空闲" +
                        (if (counts.failed > 0) "，${counts.failed} 台查询失败" else ""),
                    Toast.LENGTH_SHORT,
                ).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                if (session == sessionRevision) statusTip = "刷新状态出错，请稍后再试。"
            } finally {
                if (washerRefreshJob === coroutineContext[Job]) washerRefreshJob = null
            }
        }
        washerRefreshJob = job
        job.start()
    }

    fun openWasherProgram(washer: SavedWasher) {
        if (isBusy()) return
        busyMsg = "正在拉取洗衣模式与最新状态…"
        scope.launch {
            try {
                val scan = api.scanWasherCode(washer.qrCode).data?.result
                val prog = api.programInfo(washer.deviceId).data
                    ?: error("未能获取洗衣模式列表")
                // 用户可在查询期间重命名或移除；只更新仍存在的原设备。
                val current = saved.washers.firstOrNull { it.deviceId == washer.deviceId && it.qrCode == washer.qrCode }
                    ?: return@launch
                val latest = current.copy(
                    storeId = prog.storeId.ifBlank { current.storeId },
                    storeName = prog.storeName.ifBlank { current.storeName },
                    deviceNo = prog.deviceNo.ifBlank { current.deviceNo },
                    macAddress = prog.macAddress.ifBlank { current.macAddress },
                    moduleType = if (prog.moduleType >= 0) prog.moduleType else current.moduleType,
                    deviceTypeId = if (prog.deviceTypeId > 0) prog.deviceTypeId else current.deviceTypeId,
                ).withScanStatus(scan, ::nowHHmm)
                upsertWasher(latest)
                if (scan != null && !scan.createOrderEnabled && scan.orderId == 0L) {
                    statusTip = "该机器当前不可下单：${latest.lastStatusNote}"
                } else {
                    orderSheet = WasherOrderSheetData(latest, prog)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                statusTip = e.message ?: "读取洗衣模式失败"
            } finally {
                busyMsg = null
            }
        }
    }

    fun payOrderWithAlipay(orderId: String) {
        if (isBusy() || !saved.isLoggedIn || orderId.isBlank() || saved.activeOrderId != orderId) return
        val previousReview = saved.paymentReview?.takeIf { it.orderId == orderId }
        if (previousReview != null && !previousReview.mayOfferRetry(activeOrder?.status ?: 0)) return

        val activity = LifePermissions.findActivity(context)
        if (activity == null) {
            statusTip = "无法获取当前页面上下文以唤起支付宝"
            return
        }
        busyMsg = "正在向 U净获取支付宝订单…"
        scope.launch {
            fun showPaymentReview(confirmation: UjingPaymentConfirmation, message: String = confirmation.message) {
                if (saved.activeOrderId != orderId) return
                persist(saved.copy(paymentReview = UjingPaymentReview(orderId, confirmation)))
                refreshActiveOrder(silent = true)
                statusTip = message
            }

            try {
                val args = api.payArguments(orderId, channel = "alipay").data
                    ?: error("未获取到支付宝支付参数")
                if (saved.activeOrderId != orderId) return@launch
                if (args.skipPay) {
                    showPaymentReview(
                        UjingPaymentConfirmation.UNCONFIRMED,
                        "U净提示本次无需在支付宝操作。请刷新订单核对状态，避免重复付款。",
                    )
                    return@launch
                }
                val orderStr = args.orderStr
                if (orderStr.isBlank()) error("支付订单串为空")
                if (!UjingAlipayLauncher.isInstalled(context)) {
                    error("未检测到支付宝客户端，请先安装支付宝")
                }
                // 先保留核对标记；即使页面重开，也不会把尚未确认的订单直接呈现为可重复付款。
                persist(saved.copy(paymentReview = UjingPaymentReview(orderId, UjingPaymentConfirmation.UNCONFIRMED)))
                busyMsg = "正在拉起支付宝收银台…"
                val (code, _) = UjingAlipayLauncher.pay(activity, orderStr)
                when (code) {
                    UjingAlipayLauncher.ResultStatus.SUCCESS -> {
                        busyMsg = "正在确认支付结果…"
                        queryUjingStatusOrNull { api.payStatusCommon(orderId, "alipay") }
                        val confirmation = awaitUjingPaymentConfirmation {
                            api.lastPayStatus(orderId).data
                        }
                        showPaymentReview(confirmation)
                    }
                    UjingAlipayLauncher.ResultStatus.USER_CANCELED -> {
                        if (saved.activeOrderId == orderId) {
                            persist(saved.copy(paymentReview = previousReview?.copy(checkedUnpaidOrder = false)))
                            statusTip = "已取消本次支付宝支付。"
                        }
                    }
                    else -> showPaymentReview(UjingPaymentConfirmation.UNCONFIRMED)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                statusTip = if (saved.paymentReview?.orderId == orderId) {
                    UjingPaymentConfirmation.UNCONFIRMED.message
                } else e.message ?: "拉起支付宝失败"
            } finally {
                busyMsg = null
            }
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
            val busy = isBusy()
            UjingHeaderCard(
                mobile = saved.mobile,
                counts = summarizeWasherStatuses(saved.washers),
                refreshEnabled = !busy,
                logoutEnabled = busyMsg == null,
                onRefreshAll = ::refreshAllWashersIdle,
                onLogout = {
                    if (busyMsg == null) {
                        sessionRevision++
                        washerRefreshJob?.cancel()
                        washerRefreshJob = null
                        activeOrder = null
                        countdownSec = 0
                        orderSheet = null
                        renamingWasher = null
                        showManualQr = false
                        statusTip = null
                        LiveCapsuleNotifier.cancelWasherCapsule(context.applicationContext)
                        persist(UjingSavedState())
                    }
                },
            )

            // 当前进行中/待付款订单卡
            val currentOrder = activeOrder?.takeIf {
                it.orderId == saved.activeOrderId && it.status !in UjingWasherStatus.TERMINAL
            }
            if (currentOrder != null) {
                ActiveWasherOrderCard(
                    order = currentOrder,
                    title = saved.activeWasherTitle.ifBlank { currentOrder.deviceNo ?: "U净洗衣机" },
                    moduleType = saved.activeModuleType,
                    countdownSec = countdownSec,
                    busy = busy,
                    paymentReview = saved.paymentReview?.takeIf { it.orderId == currentOrder.orderId },
                    onPay = { payOrderWithAlipay(currentOrder.orderId) },
                    onStartBle = { startActiveWasherBle("startWash") },
                    onSelfCleanBle = { startActiveWasherBle("selfClean") },
                    onSyncBle = ::syncWasherDisplayBle,
                    onRefresh = { refreshActiveOrder(silent = false) },
                    onCancel = {
                        if (!isBusy() && saved.activeOrderId == currentOrder.orderId) {
                            busyMsg = "正在取消订单…"
                            scope.launch {
                                runCatching { api.cancelOrder(currentOrder.orderId) }
                                    .onSuccess {
                                        activeOrder = null
                                        LiveCapsuleNotifier.cancelWasherCapsule(context.applicationContext)
                                        persist(saved.copy(activeOrderId = ""))
                                        Toast.makeText(context, "订单已取消", Toast.LENGTH_SHORT).show()
                                    }
                                    .onFailure { statusTip = it.message ?: "取消失败" }
                                busyMsg = null
                            }
                        }
                    },
                )
            } else {
                saved.paymentReview?.let { review ->
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 6.dp)) {
                        Text(review.confirmation.message, style = TextBodySmall, color = InkPrimary)
                        OutlinedButton(
                            onClick = { refreshActiveOrder(silent = false) },
                            enabled = !busy,
                            modifier = Modifier.sizeIn(minHeight = 48.dp),
                        ) {
                            Text("刷新订单状态", style = TextCaption)
                        }
                    }
                }
            }

            val workMessage = busyMsg ?: if (washerRefreshJob != null) "正在查询洗衣机状态…" else null
            if (workMessage != null) {
                UjingBusyStrip(workMessage)
            }

            // 快捷操作行
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                UjingPillBtn("扫码识机/下单", primary = true, enabled = !busy, modifier = Modifier.weight(1.1f)) {
                    if (!isBusy()) qrLauncher.launch(LifePermissions.createQrScanOptions("对准 U净 洗衣机机身二维码"))
                }
                UjingPillBtn("刷空闲状态", primary = false, enabled = !busy, modifier = Modifier.weight(0.95f)) {
                    refreshAllWashersIdle()
                }
                UjingPillBtn("输二维码", primary = false, enabled = !busy, modifier = Modifier.weight(0.8f)) {
                    if (!isBusy()) showManualQr = true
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
                        busy = busy,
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
                    saved.washers.firstOrNull { it.deviceId == w.deviceId }?.let { current ->
                        persist(saved.copy(washers = saved.washers.map {
                            if (it.deviceId == current.deviceId) it.copy(alias = alias.trim()) else it
                        }))
                    }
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
    counts: WasherStatusCounts,
    refreshEnabled: Boolean,
    logoutEnabled: Boolean,
    onRefreshAll: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .shadow(4.dp, RoundedCornerShape(22.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Text("U净校园洗衣 · ${mobile.take(3)}****${mobile.takeLast(4)}", style = TextCaption, color = HeroOnBg)
        Spacer(Modifier.height(4.dp))
        Column(Modifier.semantics(mergeDescendants = true) { liveRegion = LiveRegionMode.Polite }) {
            Text(
                text = if (counts.total == 0) "扫码收藏本楼洗衣机" else "已知空闲 ${counts.available} / ${counts.total} 台",
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = HeroOnBg,
            )
            if (counts.failed > 0) {
                Text("${counts.failed} 台状态刷新失败", style = TextCaption, color = HeroOnBg)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            val colors = ButtonDefaults.textButtonColors(
                contentColor = HeroOnBg,
                disabledContentColor = HeroOnBg.copy(alpha = 0.60f),
            )
            TextButton(onClick = onRefreshAll, enabled = refreshEnabled, colors = colors, modifier = Modifier.sizeIn(minHeight = 48.dp)) {
                Text("一键查空闲", style = TextCaption.copy(fontWeight = FontWeight.Bold))
            }
            TextButton(onClick = onLogout, enabled = logoutEnabled, colors = colors, modifier = Modifier.sizeIn(minHeight = 48.dp)) {
                Text("退出登录", style = TextCaption)
            }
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
    paymentReview: UjingPaymentReview?,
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
    val visiblePaymentReview = paymentReview?.takeUnless { isPaidReady || isRunning }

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
                    text = "当前洗衣订单 · " + when {
                        visiblePaymentReview?.confirmation == UjingPaymentConfirmation.CONFIRMED -> "付款已确认"
                        visiblePaymentReview != null -> "付款待核对"
                        else -> UjingWasherStatus.displayName(order.status)
                    },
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
        if (visiblePaymentReview != null) {
            Text(visiblePaymentReview.confirmation.message, style = TextBodySmall, color = InkPrimary)
            OutlinedButton(
                onClick = onRefresh,
                enabled = !busy,
                modifier = Modifier.fillMaxWidth().sizeIn(minHeight = 48.dp),
            ) {
                Text("刷新订单状态", style = TextItem)
            }
            if (visiblePaymentReview.mayOfferRetry(order.status)) {
                TextButton(onClick = onPay, enabled = !busy, modifier = Modifier.sizeIn(minHeight = 48.dp)) {
                    Text("核对账单未扣款后付款", style = TextCaption)
                }
                TextButton(onClick = onCancel, enabled = !busy, modifier = Modifier.sizeIn(minHeight = 48.dp)) {
                    Text("取消订单", style = TextCaption)
                }
            }
        } else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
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
private fun UjingPillBtn(label: String, primary: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (primary && enabled) SemanticBlue else Surface)
            .border(1.dp, if (primary && enabled) SemanticBlue else DividerLine, RoundedCornerShape(12.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .sizeIn(minHeight = 48.dp)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = if (!enabled) InkTertiary else if (primary) Color.White else InkPrimary,
            textAlign = TextAlign.Center,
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
        Text(text, style = TextCaption, color = SemanticBlue, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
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
