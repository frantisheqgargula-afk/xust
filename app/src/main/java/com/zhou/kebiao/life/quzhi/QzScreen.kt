package com.zhou.kebiao.life.quzhi

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.zhou.kebiao.life.LifePermissions
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.Canvas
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
import com.zhou.kebiao.ui.theme.RowLine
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
import java.time.YearMonth

private data class ActiveWaterSession(
    val device: QzDevice,
    val viaBle: Boolean,
    val cloudOrderNo: String = "",
    val bleSession: QzBleOpenSession? = null,
    val startedAtMs: Long = System.currentTimeMillis(),
)

/**
 * 趣智校园喝水 / 热水全功能界面（基于 MIT 项目 yehu-imei/linyu 协议）。
 */
@Composable
fun QzPanel() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = remember { QzStore(File(context.applicationContext.filesDir, "quzhi_state.json")) }
    val api = remember { QzApi() }
    val ble = remember { QzBleController(context.applicationContext) }

    var saved by remember { mutableStateOf(store.load()) }
    var bills by remember { mutableStateOf<List<QzBill>>(emptyList()) }
    var nearby by remember { mutableStateOf<List<QzNearbyDevice>>(emptyList()) }
    var activeUse by remember { mutableStateOf<ActiveWaterSession?>(null) }

    var busyMsg by remember { mutableStateOf<String?>(null) }
    var statusTip by remember { mutableStateOf<String?>(null) }
    var showManualDialog by remember { mutableStateOf(false) }
    var pendingBleAction by remember { mutableStateOf<(() -> Unit)?>(null) }

    fun persist(next: QzSavedState) {
        store.save(next)
        saved = next
    }

    fun saveDevice(device: QzDevice) {
        val list = saved.devices.filterNot { it.snCode.equals(device.snCode, ignoreCase = true) }
        persist(saved.copy(devices = listOf(device) + list))
    }

    fun refreshAccount() {
        val sess = saved.session
        if (!sess.isLoggedIn) return
        scope.launch {
            busyMsg = "正在刷新余额与账单…"
            val w = api.getWallet(sess)
            if (w.success && w.data != null) {
                persist(saved.copy(wallet = w.data))
            }
            val ym = YearMonth.now().toString()
            val b = api.getBills(sess, ym)
            if (b.success && b.data != null) {
                bills = b.data.take(15)
            }
            busyMsg = null
        }
    }

    fun resolveAndBind(rawCode: String) {
        val sn = parseQzQrSnCode(rawCode)
        if (sn == null) {
            statusTip = "未识别到 12 位趣智设备码，请对准设备二维码重试或手动输入"
            return
        }
        scope.launch {
            busyMsg = "正在查询设备 $sn…"
            val res = api.lookupDeviceByMac(saved.session, sn)
            busyMsg = null
            if (res.success && res.data != null) {
                saveDevice(res.data)
                Toast.makeText(context, "已添加：${res.data.displayName}", Toast.LENGTH_SHORT).show()
            } else {
                statusTip = res.message.ifBlank { "未查到该设备（$sn）" }
            }
        }
    }

    val qrLauncher = rememberLauncherForActivityResult(ScanContract()) { result ->
        result.contents?.let(::resolveAndBind)
    }

    val blePermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val ok = grants.values.all { it }
        val action = pendingBleAction
        pendingBleAction = null
        if (ok) {
            action?.invoke()
        } else {
            statusTip = "需要蓝牙权限才能扫描和控制蓝牙水表"
        }
    }

    fun runWithBlePermission(block: () -> Unit) {
        if (LifePermissions.hasBlePermissions(context)) {
            block()
        } else {
            pendingBleAction = block
            blePermLauncher.launch(LifePermissions.requiredBlePermissions())
        }
    }

    fun startNearbyScan() = runWithBlePermission {
        if (!ble.isBluetoothEnabled()) {
            statusTip = "请先在手机下拉栏开启蓝牙后再扫描附近设备"
            return@runWithBlePermission
        }
        scope.launch {
            busyMsg = "正在扫描附近趣智水控设备（5秒）…"
            val found = ble.scanNearby(5_000L)
            if (found.isEmpty()) {
                busyMsg = null
                nearby = emptyList()
                statusTip = "附近未发现 KLCXKJ-Water 蓝牙水控设备，可尝试直接扫机身二维码"
                return@launch
            }
            busyMsg = "已发现 ${found.size} 台设备，正在查询名称…"
            val enriched = found.map { item ->
                val res = api.lookupDeviceByMac(saved.session, item.mac)
                item.copy(resolved = res.data)
            }
            nearby = enriched
            busyMsg = null
        }
    }

    fun startWater(device: QzDevice) {
        if (activeUse != null) {
            statusTip = "当前已有正在使用的设备，请先结束并结算"
            return
        }
        if (device.useBle) {
            runWithBlePermission {
                if (!ble.isBluetoothEnabled()) {
                    statusTip = "请先开启手机蓝牙"
                    return@runWithBlePermission
                }
                scope.launch {
                    busyMsg = "蓝牙直连开阀中（请靠近设备）…"
                    when (val out = ble.openBleValve(api, saved.session, device)) {
                        is QzBleOpenOutcome.Opened -> {
                            activeUse = ActiveWaterSession(
                                device = device,
                                viaBle = true,
                                bleSession = out.session,
                            )
                            Toast.makeText(context, "蓝牙开阀成功，正在出水", Toast.LENGTH_SHORT).show()
                        }
                        is QzBleOpenOutcome.Recovered -> statusTip = out.message
                        is QzBleOpenOutcome.Failed -> statusTip = out.message
                    }
                    busyMsg = null
                }
            }
        } else {
            scope.launch {
                busyMsg = "正在通过云端开启设备…"
                val res = api.cloudOpenValve(saved.session, device)
                busyMsg = null
                if (res.success) {
                    activeUse = ActiveWaterSession(
                        device = device,
                        viaBle = false,
                        cloudOrderNo = res.data.orEmpty(),
                    )
                    Toast.makeText(context, res.message.ifBlank { "已开启出水" }, Toast.LENGTH_SHORT).show()
                } else if (res.errorCode == 306) {
                    // 306 = 设备不在线，通常说明这是纯蓝牙款水表，提示一键切换为蓝牙直连
                    val bleDev = device.copy(forceBle = true)
                    saveDevice(bleDev)
                    statusTip = "服务端提示设备不在线（306），该设备可能是纯蓝牙水表，已自动切为「蓝牙直连」模式，请靠近设备再点一次开启。"
                } else {
                    statusTip = res.message.ifBlank { "开启失败" }
                }
            }
        }
    }

    fun stopWater() {
        val cur = activeUse ?: return
        scope.launch {
            busyMsg = if (cur.viaBle) "正在蓝牙关阀并上传结算…" else "正在关闭并结算…"
            if (cur.viaBle && cur.bleSession != null) {
                val (ok, msg) = ble.closeAndSettleBleValve(api, saved.session, cur.bleSession)
                busyMsg = null
                if (ok) {
                    activeUse = null
                    Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                    refreshAccount()
                } else {
                    statusTip = msg
                }
            } else {
                val res = api.cloudCloseValve(saved.session, cur.device, cur.cloudOrderNo)
                busyMsg = null
                if (res.success) {
                    activeUse = null
                    Toast.makeText(context, res.message.ifBlank { "已结束用水" }, Toast.LENGTH_LONG).show()
                    refreshAccount()
                } else {
                    statusTip = res.message
                }
            }
        }
    }

    LaunchedEffect(saved.session.isLoggedIn) {
        if (saved.session.isLoggedIn) refreshAccount()
    }

    DisposableEffect(Unit) {
        onDispose { ble.disconnect() }
    }

    Column(Modifier.fillMaxWidth()) {
        if (!saved.session.isLoggedIn) {
            QzLoginCard(
                api = api,
                onLoginSuccess = { session ->
                    persist(saved.copy(session = session))
                    Toast.makeText(context, "趣智校园登录成功", Toast.LENGTH_SHORT).show()
                },
                onError = { statusTip = it },
            )
        } else {
            QzWalletHeroCard(
                session = saved.session,
                wallet = saved.wallet,
                onRefresh = ::refreshAccount,
                onLogout = {
                    ble.disconnect()
                    activeUse = null
                    bills = emptyList()
                    nearby = emptyList()
                    persist(QzSavedState())
                },
            )

            activeUse?.let { cur ->
                ActiveWaterBanner(
                    session = cur,
                    busy = busyMsg != null,
                    onStop = ::stopWater,
                )
            }

            if (busyMsg != null) {
                BusyStrip(busyMsg!!)
            }

            // 快捷操作栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ActionPillButton("扫码绑设备", primary = true, modifier = Modifier.weight(1f)) {
                    qrLauncher.launch(LifePermissions.createQrScanOptions("对准趣智校园饮水机/热水器二维码"))
                }
                ActionPillButton("扫附近蓝牙", primary = false, modifier = Modifier.weight(1f)) {
                    startNearbyScan()
                }
                ActionPillButton("输设备码", primary = false, modifier = Modifier.weight(0.85f)) {
                    showManualDialog = true
                }
            }

            // 附近扫描结果
            if (nearby.isNotEmpty()) {
                SectionLabel("附近扫描到的水控设备 (${nearby.size})")
                nearby.forEach { item ->
                    val resolved = item.resolved
                    NearbyWaterCard(
                        item = item,
                        onAddAndUse = {
                            val dev = resolved ?: QzDevice(
                                deviceName = item.name,
                                snCode = QzMacFormat.normalize(item.mac) ?: item.mac,
                                macAddress = item.mac,
                                realMac = item.mac,
                                forceBle = true,
                            )
                            saveDevice(dev)
                            Toast.makeText(context, "已收藏 ${dev.displayName}", Toast.LENGTH_SHORT).show()
                        },
                    )
                }
            }

            // 已收藏 / 常用设备
            SectionLabel("我的饮水 / 热水设备 (${saved.devices.size})")
            if (saved.devices.isEmpty()) {
                EmptyCard("还没有绑定趣智设备", "点击上方「扫码绑设备」扫饮水机贴纸二维码，或点「扫附近蓝牙」发现身边的设备。")
            } else {
                saved.devices.forEach { dev ->
                    QzDeviceCard(
                        device = dev,
                        disabled = busyMsg != null || activeUse != null,
                        onStart = { startWater(dev) },
                        onToggleChannel = {
                            saveDevice(dev.copy(forceBle = !dev.useBle))
                        },
                        onRemove = {
                            persist(saved.copy(devices = saved.devices.filterNot { it.snCode == dev.snCode }))
                        },
                    )
                }
            }

            // 本月消费账单
            if (bills.isNotEmpty()) {
                SectionLabel("本月用水账单")
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp)
                        .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
                        .clip(RoundedCornerShape(RadiusCard))
                        .background(Surface),
                ) {
                    bills.forEachIndexed { i, bill ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    text = bill.description.ifBlank { bill.deviceTypeName.ifBlank { "用水消费" } },
                                    style = TextItem,
                                    color = InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(bill.consumeDate, style = TextCaption, color = InkTertiary)
                            }
                            Text(
                                text = "-¥${bill.consumeMoney.ifBlank { "0.00" }}",
                                style = TextTitle,
                                color = SemanticBlue,
                            )
                        }
                        if (i < bills.lastIndex) {
                            HorizontalDivider(color = RowLine, modifier = Modifier.padding(start = 14.dp))
                        }
                    }
                }
            }
        }
    }

    statusTip?.let { msg ->
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { statusTip = null },
            title = { Text("趣智校园提示", style = TextTitle) },
            text = { Text(msg, style = TextBodySmall) },
            confirmButton = {
                TextButton(onClick = { statusTip = null }) {
                    Text("知道了", style = TextItem, color = SemanticBlue)
                }
            },
        )
    }

    if (showManualDialog) {
        var input by remember { mutableStateOf("") }
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { showManualDialog = false },
            title = { Text("手动绑定趣智设备", style = TextTitle) },
            text = {
                Column {
                    OutlinedTextField(
                        value = input,
                        onValueChange = { input = it },
                        singleLine = true,
                        placeholder = { Text("输入 12 位设备码 / MAC 或二维码全文", style = TextCaption) },
                        textStyle = TextBodySmall,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("设备码印在饮水机/热水器二维码贴纸下方（如 C47F0EDDD7C0）。", style = TextCaption, color = InkTertiary)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val v = input
                    showManualDialog = false
                    resolveAndBind(v)
                }) {
                    Text("查询并添加", style = TextItem, color = SemanticBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { showManualDialog = false }) {
                    Text("取消", style = TextBodySmall, color = InkTertiary)
                }
            },
        )
    }
}

@Composable
private fun QzLoginCard(
    api: QzApi,
    onLoginSuccess: (QzSession) -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var useSms by remember { mutableStateOf(true) }
    var phone by remember { mutableStateOf("") }
    var codeOrPwd by remember { mutableStateOf("") }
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
        Text("登录趣智校园", style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(4.dp))
        Text("无广告纯净控制直饮水机/热水器，账号与余额全部走趣智官方服务端。", style = TextCaption, color = InkTertiary)

        Spacer(Modifier.height(12.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(SurfaceMuted)
                .padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ModeTab("短信验证码", useSms, Modifier.weight(1f)) { useSms = true; codeOrPwd = "" }
            ModeTab("账号密码", !useSms, Modifier.weight(1f)) { useSms = false; codeOrPwd = "" }
        }

        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it.filter(Char::isDigit).take(11) },
            label = { Text("手机号", style = TextCaption) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SemanticBlue, unfocusedBorderColor = DividerLine),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = codeOrPwd,
                onValueChange = { codeOrPwd = it },
                label = { Text(if (useSms) "短信验证码" else "登录密码", style = TextCaption) },
                singleLine = true,
                visualTransformation = if (useSms) androidx.compose.ui.text.input.VisualTransformation.None else PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = if (useSms) KeyboardType.Number else KeyboardType.Password),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SemanticBlue, unfocusedBorderColor = DividerLine),
                modifier = Modifier.weight(1f),
            )
            if (useSms) {
                OutlinedButton(
                    enabled = phone.length == 11 && countdown == 0 && !loading,
                    onClick = {
                        scope.launch {
                            loading = true
                            val res = api.sendSmsCode(phone)
                            loading = false
                            if (res.success) countdown = 60
                            else onError(res.message.ifBlank { "验证码发送失败" })
                        }
                    },
                ) {
                    Text(if (countdown > 0) "${countdown}s" else "发验证码", style = TextCaption)
                }
            }
        }

        Spacer(Modifier.height(14.dp))
        Button(
            enabled = phone.length == 11 && codeOrPwd.isNotBlank() && !loading,
            onClick = {
                scope.launch {
                    loading = true
                    val res = if (useSms) api.loginBySms(phone, codeOrPwd.trim())
                    else api.loginByPassword(phone, codeOrPwd)
                    loading = false
                    if (res.success && res.data != null) onLoginSuccess(res.data)
                    else onError(res.message.ifBlank { "登录失败" })
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (loading) "登录中…" else "登录趣智校园", style = TextItem)
        }
    }
}

@Composable
private fun QzWalletHeroCard(
    session: QzSession,
    wallet: QzWallet,
    onRefresh: () -> Unit,
    onLogout: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 8.dp)
            .shadow(4.dp, RoundedCornerShape(22.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = session.projectName.ifBlank { "趣智校园" },
                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                color = HeroOnBg.copy(alpha = 0.9f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.18f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "刷新",
                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                color = HeroOnBg,
                modifier = Modifier.clickable(onClick = onRefresh).padding(horizontal = 6.dp, vertical = 4.dp),
            )
            Text(
                text = "退出",
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.8f),
                modifier = Modifier.clickable(onClick = onLogout).padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("¥", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = HeroOnBg, modifier = Modifier.padding(bottom = 5.dp))
            Spacer(Modifier.width(3.dp))
            Text(wallet.displayMoney, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.Bold, color = HeroOnBg)
            Spacer(Modifier.width(10.dp))
            Text(
                text = buildString {
                    append("账户余额")
                    if (wallet.givenMoney > 0) append("（含赠 ¥${"%.2f".format(wallet.givenMoney)}）")
                },
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.85f),
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }
        if (wallet.campusBalance.isNotBlank()) {
            Spacer(Modifier.height(6.dp))
            Text("校园卡余额：¥${wallet.campusBalance}", style = TextCaption, color = HeroOnBg.copy(alpha = 0.9f))
        }
    }
}

@Composable
private fun ActiveWaterBanner(
    session: ActiveWaterSession,
    busy: Boolean,
    onStop: () -> Unit,
) {
    var elapsedSec by remember(session.startedAtMs) { mutableLongStateOf(0L) }
    LaunchedEffect(session.startedAtMs) {
        while (true) {
            elapsedSec = ((System.currentTimeMillis() - session.startedAtMs) / 1000L).coerceAtLeast(0L)
            delay(1_000)
        }
    }
    val mm = elapsedSec / 60
    val ss = elapsedSec % 60

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(UrgentFill)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("正在出水 · ${if (session.viaBle) "蓝牙直连" else "云端4G"}", style = TextCaption.copy(fontWeight = FontWeight.Bold), color = UrgentText)
                Text(session.device.displayName, style = TextTitle, color = InkPrimary)
            }
            Text("%02d:%02d".format(mm, ss), fontSize = 24.sp, fontWeight = FontWeight.Bold, color = UrgentText)
        }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onStop,
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = ErrorRed, contentColor = Color.White),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("结束用水并结算", style = TextItem)
        }
    }
}

@Composable
private fun NearbyWaterCard(item: QzNearbyDevice, onAddAndUse: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(item.resolved?.displayName ?: item.name, style = TextItem, color = InkPrimary)
            Text("${item.mac} · 信号 ${item.rssi} dBm", style = TextCaption, color = InkTertiary)
        }
        Text(
            text = "＋ 收藏",
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(NextCourseFill)
                .clickable(onClick = onAddAndUse)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun QzDeviceCard(
    device: QzDevice,
    disabled: Boolean,
    onStart: () -> Unit,
    onToggleChannel: () -> Unit,
    onRemove: () -> Unit,
) {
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
                Text(device.displayName, style = TextItem.copy(fontSize = 15.sp), color = InkPrimary)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "${device.typeBadge} · 通道：${if (device.useBle) "蓝牙直连" else "云端4G"}",
                    style = TextCaption,
                    color = InkSecondary,
                )
            }
            Button(onClick = onStart, enabled = !disabled) {
                Text("开始出水", style = TextCaption.copy(fontWeight = FontWeight.Bold))
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (device.useBle) "切回云端4G" else "切换蓝牙直连",
                style = TextCaption,
                color = SemanticBlue,
                modifier = Modifier.clickable(onClick = onToggleChannel),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "移除",
                style = TextCaption,
                color = InkTertiary,
                modifier = Modifier.clickable(onClick = onRemove),
            )
        }
    }
}

@Composable
private fun ModeTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .bouncyClick(pressedScale = 0.95f, onClick = onClick)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) Surface else Color.Transparent)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = TextCaption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) SemanticBlue else InkSecondary,
        )
    }
}

@Composable
private fun ActionPillButton(label: String, primary: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .bouncyClick(pressedScale = 0.95f, onClick = onClick)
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
private fun SectionLabel(title: String) {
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
private fun BusyStrip(text: String) {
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
private fun EmptyCard(title: String, subtitle: String) {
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
