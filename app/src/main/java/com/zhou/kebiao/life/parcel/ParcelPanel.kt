package com.zhou.kebiao.life.parcel

import android.Manifest
import android.content.BroadcastReceiver
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.zhou.kebiao.life.LifePermissions
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.components.describeError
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * 校园快递取件码 & 身份码面板（参考 MIT 项目 shareven/parcel）：
 * - 纯本机离线解析短信/通知/剪贴板提取取件码，按驿站分组，支持一键划掉已取；
 * - 淘宝校园驿站 / 拼多多 / 微信驿收发快递管家（顺丰）/ 支付宝菜鸟 一键亮码，同时顶栏自动置顶取件码；
 * - 支持导入固定驿站身份码并同屏高亮展示（自动调亮屏幕）。
 */
@Composable
fun ParcelPanel(state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saved = state.parcelState
    val pending = remember(saved.items) { saved.pendingItems }
    val picked = remember(saved.items) { saved.pickedItems }
    val groupedPending = remember(pending) { pending.groupBy { it.station } }

    var showPickedHistory by rememberSaveable { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }
    var showRulesDialog by remember { mutableStateOf(false) }
    var showQrViewer by remember { mutableStateOf(false) }
    var viewingItem by remember { mutableStateOf<ParcelItem?>(null) }
    var qrVersion by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }

    val sessionStore = remember {
        CainiaoSessionStore(File(context.applicationContext.filesDir, "cainiao_session.json"))
    }
    val mtopClient = remember { CainiaoMtopClient(sessionStore) }
    var cainiaoSession by remember { mutableStateOf(sessionStore.load()) }
    var syncingCainiao by remember { mutableStateOf(false) }
    var showQrLogin by remember { mutableStateOf(false) }
    var webLoginUrl by remember { mutableStateOf<String?>(null) }
    var captchaMode by remember { mutableStateOf(false) }
    var trackMailNoInitial by remember { mutableStateOf<String?>(null) }

    val hasCustomQr = remember(qrVersion) { ParcelSystemBridge.customQrFile(context).exists() }
    val notifyListenerOn = remember(saved.lastScanAt, qrVersion) {
        ParcelSystemBridge.isNotificationListenerEnabled(context)
    }

    fun runCainiaoSync(silent: Boolean) {
        if (syncingCainiao) return
        scope.launch {
            syncingCainiao = true
            val res = mtopClient.fetchPendingPackages()
            syncingCainiao = false
            cainiaoSession = mtopClient.currentSession()
            res.onSuccess { fetched ->
                val nowMs = System.currentTimeMillis()
                val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                val summary = ParcelParser.mergeCainiaoSyncResult(state.parcelState.items, fetched, nowMs)
                val next = state.parcelState.copy(
                    items = summary.items,
                    lastScanAt = stamp,
                    lastCainiaoSyncMs = nowMs,
                    lastCainiaoSyncAt = stamp,
                )
                state.updateParcelState(next)
                if (!silent) {
                    val tip = buildString {
                        append("菜鸟同步完成：待取 ${next.pendingItems.size} 件")
                        if (summary.addedCount > 0) append("，新增 ${summary.addedCount} 件")
                        if (summary.autoPickedCount > 0) append("，自动核销 ${summary.autoPickedCount} 件")
                    }
                    Toast.makeText(context, tip, Toast.LENGTH_LONG).show()
                }
            }.onFailure { err ->
                when (err) {
                    is MtopNeedLoginException -> {
                        if (!silent) {
                            Toast.makeText(context, "淘宝登录态已失效，请重新扫码或网页登录", Toast.LENGTH_LONG).show()
                            showQrLogin = true
                        }
                    }
                    is MtopNeedCaptchaException -> {
                        if (!silent) {
                            Toast.makeText(context, "触发淘宝人机验证，请滑块验证后继续", Toast.LENGTH_LONG).show()
                            captchaMode = true
                            webLoginUrl = err.verifyUrl
                        }
                    }
                    else -> {
                        if (!silent) {
                            // C：不再把 err.message 原样丢给用户（会出现 SocketTimeoutException 这类文案）
                            Toast.makeText(context, describeError(err), Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
        }
    }

    // 进入快递页且距上次菜鸟同步 >= 10 分钟时，静默防抖刷新一次
    LaunchedEffect(Unit) {
        if (cainiaoSession.isLoggedIn) {
            val elapsed = System.currentTimeMillis() - state.parcelState.lastCainiaoSyncMs
            if (elapsed >= 10L * 60L * 1000L) {
                runCainiaoSync(silent = true)
            }
        }
    }

    // 监听后台收到新短信/通知后的本地更新广播
    DisposableEffect(Unit) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                state.reloadParcelState()
            }
        }
        val filter = IntentFilter(ParcelSystemBridge.ACTION_PARCEL_UPDATED)
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        onDispose {
            runCatching { context.unregisterReceiver(receiver) }
        }
    }

    fun runSmsScan() {
        scope.launch {
            scanning = true
            val found = withContext(Dispatchers.IO) {
                ParcelSystemBridge.scanInboxSms(context, saved.scanDays, saved.rules)
            }
            val merged = ParcelParser.mergeParcels(state.parcelState.items, found)
            val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
            val next = state.parcelState.copy(items = merged, lastScanAt = stamp)
            state.updateParcelState(next)
            scanning = false
            val pendCount = next.pendingItems.size
            Toast.makeText(
                context,
                "已扫描近 ${saved.scanDays} 天短信：识别 ${found.size} 条，当前待取 $pendCount 件",
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val smsPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val granted = grants[Manifest.permission.READ_SMS] == true || ParcelSystemBridge.hasSmsPermission(context)
        if (granted) {
            runSmsScan()
        } else {
            Toast.makeText(
                context,
                "未授予短信读取权限（小米/OPPO 等机型需同时开启「通知类短信」），也可使用通知监听或剪贴板导入",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    val qrPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = withContext(Dispatchers.IO) {
                    ParcelSystemBridge.saveCustomQrImage(context, uri)
                }
                if (ok) {
                    qrVersion++
                    showQrViewer = true
                    Toast.makeText(context, "固定身份码已保存到本机", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "读取图片失败，请换一张二维码图片试试", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun pasteFromClipboard() {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val raw = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
        if (raw.isBlank()) {
            Toast.makeText(context, "剪贴板是空的，先复制一条取件通知再来点我", Toast.LENGTH_SHORT).show()
            return
        }
        val parsed = ParcelParser.parseMessage(raw, saved.rules)
        if (parsed.isEmpty()) {
            Toast.makeText(context, "未识别到取件码，可点「+ 手动」录入或添加自定义关键词", Toast.LENGTH_LONG).show()
            return
        }
        val nowMs = System.currentTimeMillis()
        val incoming = parsed.mapIndexed { idx, entry ->
            ParcelItem(
                id = "clip:$nowMs:$idx:${entry.code}",
                station = entry.station,
                code = entry.code,
                carrier = entry.carrier,
                lockerNumber = entry.lockerNumber,
                compartmentNumber = entry.compartmentNumber,
                rawBody = raw,
                receivedAtMs = nowMs,
                source = "剪贴板",
            )
        }
        val merged = ParcelParser.mergeParcels(state.parcelState.items, incoming, nowMs)
        state.updateParcelState(state.parcelState.copy(items = merged))
        Toast.makeText(context, "已导入 ${incoming.size} 条取件码", Toast.LENGTH_SHORT).show()
    }

    fun markPicked(ids: Set<String>, pickedUp: Boolean) {
        val nowMs = System.currentTimeMillis()
        val nextItems = state.parcelState.items.map { item ->
            if (item.id in ids) item.copy(pickedUp = pickedUp, pickedUpAtMs = if (pickedUp) nowMs else 0L)
            else item
        }
        val next = state.parcelState.copy(items = nextItems)
        state.updateParcelState(next)
        if (next.pendingItems.isEmpty()) {
            ParcelSystemBridge.dismissPinnedNotification(context)
        }
    }

    Column(Modifier.fillMaxWidth()) {
        // 顶部概览卡
        ParcelHeroCard(
            pendingCount = pending.size,
            stationCount = groupedPending.size,
            lastScanAt = saved.lastScanAt,
            cainiaoLoggedIn = cainiaoSession.isLoggedIn,
            syncingCainiao = syncingCainiao,
            scanningSms = scanning,
            onPrimaryCainiao = {
                if (cainiaoSession.isLoggedIn) {
                    runCainiaoSync(silent = false)
                } else {
                    showQrLogin = true
                }
            },
            onTrackMailNo = { trackMailNoInitial = "" },
            onScanSms = {
                if (ParcelSystemBridge.hasSmsPermission(context)) {
                    runSmsScan()
                } else {
                    smsPermissionLauncher.launch(
                        arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                    )
                }
            },
            onAddManual = { showManualDialog = true },
        )

        // 淘宝 / 菜鸟 MTOP 连接状态条
        TaobaoSyncStatusBar(
            session = cainiaoSession,
            lastSyncAt = saved.lastCainiaoSyncAt,
            onLoginOrRelogin = { showQrLogin = true },
            onLogout = {
                mtopClient.logout(context)
                cainiaoSession = mtopClient.currentSession()
                Toast.makeText(context, "已清除淘宝本地登录态", Toast.LENGTH_SHORT).show()
            },
        )

        // 一键亮身份码（顶栏自动置顶全部取件码，免来回切软件）
        IdentityCodeSection(
            pendingCount = pending.size,
            hasCustomQr = hasCustomQr,
            onTaobao = { ParcelSystemBridge.openTaobaoIdentity(context, pending) },
            onPdd = { ParcelSystemBridge.openPddIdentity(context, pending) },
            onWeChatYishoufa = { ParcelSystemBridge.openWeChatYishoufa(context, pending) },
            onAlipayCainiao = { ParcelSystemBridge.openAlipayCainiao(context, pending) },
            onOpenStaticQr = {
                if (hasCustomQr) showQrViewer = true else qrPicker.launch(arrayOf("image/*"))
            },
            onPinTop = {
                if (pending.isEmpty()) {
                    Toast.makeText(context, "当前没有待取快递可置顶", Toast.LENGTH_SHORT).show()
                } else {
                    ParcelSystemBridge.pinPendingCodesNotification(context, pending, "快捷查看")
                    Toast.makeText(context, "已把 ${pending.size} 条取件码置顶到系统通知栏", Toast.LENGTH_SHORT).show()
                }
            },
        )

        // 自动抓码、剪贴板与自定义规则快捷条
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TinySettingChip(
                label = "剪贴板识别",
                active = false,
                modifier = Modifier.weight(0.92f),
                onClick = ::pasteFromClipboard,
            )
            TinySettingChip(
                label = if (notifyListenerOn) "✓ 通知抓码已开" else "通知抓码",
                active = notifyListenerOn,
                modifier = Modifier.weight(1.1f),
            ) {
                ParcelSystemBridge.openNotificationListenerSettings(context)
            }
            TinySettingChip(
                label = "解析规则",
                active = false,
                modifier = Modifier.weight(0.78f),
            ) {
                showRulesDialog = true
            }
        }

        // 待取快递按驿站分组展示
        SectionTitleRow("待取快递 (${pending.size})")
        if (groupedPending.isEmpty()) {
            EmptyParcelCard(
                onScanSms = {
                    if (ParcelSystemBridge.hasSmsPermission(context)) {
                        runSmsScan()
                    } else {
                        smsPermissionLauncher.launch(
                            arrayOf(Manifest.permission.READ_SMS, Manifest.permission.RECEIVE_SMS)
                        )
                    }
                },
            )
        } else {
            groupedPending.forEach { (station, list) ->
                StationParcelCard(
                    station = station,
                    items = list,
                    onMarkOne = { item -> markPicked(setOf(item.id), true) },
                    onMarkAllStation = {
                        markPicked(list.map { it.id }.toSet(), true)
                        Toast.makeText(context, "已将「$station」${list.size} 件标为已取", Toast.LENGTH_SHORT).show()
                    },
                    onOpenItem = { viewingItem = it },
                )
            }
        }

        // 已取件历史折叠区
        if (picked.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (showPickedHistory) "收起已取件 (${picked.size}) ▲" else "查看已取件 (${picked.size}) ▼",
                    style = TextCaption.copy(fontWeight = FontWeight.Medium),
                    color = InkSecondary,
                    modifier = Modifier
                        .weight(1f)
                        .clickable { showPickedHistory = !showPickedHistory }
                        .padding(vertical = 4.dp),
                )
                if (showPickedHistory) {
                    Text(
                        text = "清空已取",
                        style = TextCaption,
                        color = ErrorRed,
                        modifier = Modifier
                            .clickable {
                                state.updateParcelState(
                                    state.parcelState.copy(items = state.parcelState.pendingItems)
                                )
                            }
                            .padding(vertical = 4.dp),
                    )
                }
            }
            if (showPickedHistory) {
                picked.take(20).forEach { item ->
                    PickedParcelRow(
                        item = item,
                        onRestore = { markPicked(setOf(item.id), false) },
                        onClick = { viewingItem = item },
                    )
                }
            }
        }
    }

    // 单个包裹详情弹窗
    viewingItem?.let { item ->
        ParcelDetailDialog(
            item = item,
            onCopyCode = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("取件码", item.code))
                Toast.makeText(context, "已复制取件码 ${item.code}", Toast.LENGTH_SHORT).show()
            },
            onLaunchSuggested = {
                viewingItem = null
                when (item.suggestedPlatform()) {
                    "顺丰·驿收发" -> ParcelSystemBridge.openWeChatYishoufa(context, pending)
                    "拼多多" -> ParcelSystemBridge.openPddIdentity(context, pending)
                    else -> ParcelSystemBridge.openTaobaoIdentity(context, pending)
                }
            },
            onTrackMailNo = {
                val no = item.mailNo
                viewingItem = null
                trackMailNoInitial = no
            },
            onTogglePicked = {
                markPicked(setOf(item.id), !item.pickedUp)
                viewingItem = null
            },
            onSaveNote = { newNote ->
                val next = state.parcelState.items.map {
                    if (it.id == item.id) it.copy(note = newNote) else it
                }
                state.updateParcelState(state.parcelState.copy(items = next))
                viewingItem = null
            },
            onDelete = {
                val next = state.parcelState.items.filterNot { it.id == item.id }
                state.updateParcelState(state.parcelState.copy(items = next))
                viewingItem = null
            },
            onDismiss = { viewingItem = null },
        )
    }

    // 手动添加取件码弹窗
    if (showManualDialog) {
        AddParcelDialog(
            onSave = { station, code, note ->
                val nowMs = System.currentTimeMillis()
                val item = ParcelItem(
                    id = "manual:${UUID.randomUUID()}",
                    station = station.ifBlank { "校园快递点" },
                    code = code,
                    receivedAtMs = nowMs,
                    source = "手动",
                    note = note,
                )
                val merged = ParcelParser.mergeParcels(state.parcelState.items, listOf(item), nowMs)
                state.updateParcelState(state.parcelState.copy(items = merged))
                showManualDialog = false
            },
            onDismiss = { showManualDialog = false },
        )
    }

    // 自定义解析规则弹窗
    if (showRulesDialog) {
        ParcelRulesDialog(
            initial = saved.rules,
            onSave = { rules ->
                state.updateParcelState(state.parcelState.copy(rules = rules))
                showRulesDialog = false
                Toast.makeText(context, "已保存自定义解析规则，重新扫描短信生效", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showRulesDialog = false },
        )
    }

    // 固定驿站身份码同屏亮码弹窗（自动拉满屏幕亮度，下面直接显示所有待取件码）
    if (showQrViewer) {
        StaticQrBrightDialog(
            pendingItems = pending,
            onReplaceImage = { qrPicker.launch(arrayOf("image/*")) },
            onDeleteImage = {
                ParcelSystemBridge.clearCustomQrImage(context)
                qrVersion++
                showQrViewer = false
                Toast.makeText(context, "已清除固定身份码图片", Toast.LENGTH_SHORT).show()
            },
            onDismiss = { showQrViewer = false },
        )
    }

    // 淘宝扫码登录弹窗（支持一键拉起淘宝 / 保存二维码 / 切换网页登录）
    if (showQrLogin) {
        TaobaoQrLoginDialog(
            client = mtopClient,
            onLoginSuccess = { session ->
                cainiaoSession = session
                showQrLogin = false
                runCainiaoSync(silent = false)
            },
            onSwitchToWebLogin = {
                showQrLogin = false
                captchaMode = false
                webLoginUrl = "https://login.m.taobao.com/login.htm"
            },
            onDismiss = { showQrLogin = false },
        )
    }

    // 淘宝网页登录 / RGV587 人机验证恢复弹窗
    webLoginUrl?.let { targetUrl ->
        val wasCaptcha = captchaMode
        TaobaoWebLoginDialog(
            initialUrl = targetUrl,
            isCaptchaMode = wasCaptcha,
            onCookiesCaptured = { cookies ->
                val savedSession = mtopClient.saveWebViewCookies(cookies)
                cainiaoSession = savedSession
                webLoginUrl = null
                captchaMode = false
                if (wasCaptcha || savedSession.isLoggedIn) {
                    runCainiaoSync(silent = false)
                } else {
                    Toast.makeText(context, "未捕获到淘宝登录态，请确认已成功登录", Toast.LENGTH_LONG).show()
                }
            },
            onDismiss = {
                webLoginUrl = null
                captchaMode = false
            },
        )
    }

    // 免登录单号查物流轨迹弹窗
    trackMailNoInitial?.let { initNo ->
        MailNoTrackDialog(
            initialMailNo = initNo,
            client = mtopClient,
            onNeedCaptcha = { verifyUrl ->
                trackMailNoInitial = null
                captchaMode = true
                webLoginUrl = verifyUrl
            },
            onDismiss = { trackMailNoInitial = null },
        )
    }
}

@Composable
private fun ParcelHeroCard(
    pendingCount: Int,
    stationCount: Int,
    lastScanAt: String,
    cainiaoLoggedIn: Boolean,
    syncingCainiao: Boolean,
    scanningSms: Boolean,
    onPrimaryCainiao: () -> Unit,
    onTrackMailNo: () -> Unit,
    onScanSms: () -> Unit,
    onAddManual: () -> Unit,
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
                text = "快递取件 · 菜鸟直连 + 本地抓码",
                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                color = HeroOnBg.copy(alpha = 0.90f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            if (lastScanAt.isNotBlank()) {
                Text("同步于 $lastScanAt", style = TextCaption, color = HeroOnBg.copy(alpha = 0.85f))
            }
        }

        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = "$pendingCount",
                fontSize = 36.sp,
                fontWeight = FontWeight.Bold,
                color = HeroOnBg,
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (pendingCount > 0) "件待取包裹 · 分布在 $stationCount 个驿站" else "暂无待取包裹",
                style = TextBodySmall,
                color = HeroOnBg.copy(alpha = 0.90f),
                modifier = Modifier.padding(bottom = 5.dp),
            )
        }

        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            HeroPillBtn(
                label = when {
                    !cainiaoLoggedIn -> "登录淘宝查件"
                    syncingCainiao -> "同步中…"
                    else -> "同步菜鸟"
                },
                solid = true,
                modifier = Modifier.weight(1.2f),
                onClick = onPrimaryCainiao,
            )
            HeroPillBtn("查单号", solid = false, modifier = Modifier.weight(0.82f), onClick = onTrackMailNo)
            HeroPillBtn(
                label = if (scanningSms) "扫描中" else "扫短信",
                solid = false,
                modifier = Modifier.weight(0.82f),
                onClick = onScanSms,
            )
            HeroPillBtn("＋手动", solid = false, modifier = Modifier.weight(0.76f), onClick = onAddManual)
        }
    }
}

@Composable
private fun TaobaoSyncStatusBar(
    session: CainiaoSession,
    lastSyncAt: String,
    onLoginOrRelogin: () -> Unit,
    onLogout: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Surface)
            .border(1.dp, DividerLine, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = if (session.isLoggedIn) {
                buildString {
                    append("✓ 淘宝已连接 · ${session.displayNick()}")
                    if (lastSyncAt.isNotBlank()) append("（$lastSyncAt）")
                }
            } else {
                "连接淘宝/菜鸟：主动拉取待取件码与滞留天数"
            },
            style = TextCaption.copy(fontWeight = if (session.isLoggedIn) FontWeight.SemiBold else FontWeight.Normal),
            color = if (session.isLoggedIn) Color(0xFF059669) else InkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (session.isLoggedIn) "重登" else "扫码/网页登录",
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(NextCourseFill)
                .clickable(onClick = onLoginOrRelogin)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
        if (session.isLoggedIn) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = "退出",
                style = TextCaption,
                color = ErrorRed,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onLogout)
                    .padding(horizontal = 6.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun HeroPillBtn(
    label: String,
    solid: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(if (solid) Color.White else Color.White.copy(alpha = 0.18f))
            .padding(vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = if (solid) SemanticBlue else HeroOnBg,
        )
    }
}

@Composable
private fun IdentityCodeSection(
    pendingCount: Int,
    hasCustomQr: Boolean,
    onTaobao: () -> Unit,
    onPdd: () -> Unit,
    onWeChatYishoufa: () -> Unit,
    onAlipayCainiao: () -> Unit,
    onOpenStaticQr: () -> Unit,
    onPinTop: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(
            modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 3.5.dp, height = 12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Coral)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "一键亮身份码" + if (pendingCount > 0) "（自动顶栏置顶取件码）" else "",
                style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = InkPrimary,
            )
        }

        // 三大高频身份码卡片（淘宝 / 拼多多 / 微信驿收发顺丰）
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            IdentityTile(
                badge = "淘宝",
                title = "淘宝身份码",
                sub = "菜鸟校园驿站",
                accent = Color(0xFFEA580C),
                bgTint = Color(0xFFFFEDD5),
                modifier = Modifier.weight(1f),
                onClick = onTaobao,
            )
            IdentityTile(
                badge = "拼多多",
                title = "拼多多码",
                sub = "我的包裹/驿站",
                accent = Color(0xFFE11D48),
                bgTint = Color(0xFFFFE4E6),
                modifier = Modifier.weight(1f),
                onClick = onPdd,
            )
            IdentityTile(
                badge = "顺丰",
                title = "驿收发管家",
                sub = "微信直达亮码",
                accent = Color(0xFF059669),
                bgTint = Color(0xFFD1FAE5),
                modifier = Modifier.weight(1f),
                onClick = onWeChatYishoufa,
            )
        }

        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            TinySettingChip("支付宝菜鸟", active = false, modifier = Modifier.weight(1f), onClick = onAlipayCainiao)
            TinySettingChip(
                label = if (hasCustomQr) "亮固定驿站码" else "导入固定码",
                active = hasCustomQr,
                modifier = Modifier.weight(1f),
                onClick = onOpenStaticQr,
            )
            TinySettingChip("置顶取件码", active = pendingCount > 0, modifier = Modifier.weight(0.95f), onClick = onPinTop)
        }
    }
}

@Composable
private fun IdentityTile(
    badge: String,
    title: String,
    sub: String,
    accent: Color,
    bgTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .bouncyClick(pressedScale = 0.95f, onClick = onClick)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(horizontal = 10.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = badge,
            style = TextCaption.copy(fontWeight = FontWeight.Bold, fontSize = 11.sp),
            color = accent,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(bgTint)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            style = TextBodySmall.copy(fontWeight = FontWeight.Bold),
            color = InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = sub,
            style = TextCaption.copy(fontSize = 10.sp),
            color = InkTertiary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun TinySettingChip(
    label: String,
    active: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(if (active) NextCourseFill else Surface)
            .border(
                width = 1.dp,
                color = if (active) SemanticBlue.copy(alpha = 0.5f) else DividerLine,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 8.dp, vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal),
            color = if (active) SemanticBlue else InkSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun SectionTitleRow(title: String) {
    Row(
        modifier = Modifier.padding(start = 18.dp, top = 12.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.5.dp, height = 12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Coral)
        )
        Spacer(Modifier.width(7.dp))
        Text(title, style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold), color = InkPrimary)
    }
}

@Composable
private fun EmptyParcelCard(onScanSms: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("还没有待取快递", style = TextItem, color = InkPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "点上方「扫描短信」即可纯离线识别近 14 天取件码；开启「通知自动抓码」还能自动捕获拼多多、微信驿收发与淘宝推送。",
            style = TextBodySmall,
            color = InkTertiary,
        )
        Spacer(Modifier.height(14.dp))
        Button(onClick = onScanSms) {
            Text("立即扫描取件短信", style = TextItem)
        }
    }
}

@Composable
private fun StationParcelCard(
    station: String,
    items: List<ParcelItem>,
    onMarkOne: (ParcelItem) -> Unit,
    onMarkAllStation: () -> Unit,
    onOpenItem: (ParcelItem) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface),
    ) {
        val stationOpenTime = remember(items) { items.firstOrNull { it.openTime.isNotBlank() }?.openTime.orEmpty() }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(SurfaceMuted.copy(alpha = 0.65f))
                .padding(horizontal = 14.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "$station · ${items.size} 件",
                    style = TextBodySmall.copy(fontWeight = FontWeight.Bold),
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (stationOpenTime.isNotBlank()) {
                    Text(
                        text = "营业 $stationOpenTime",
                        style = TextCaption.copy(fontSize = 11.sp),
                        color = InkTertiary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (items.size > 1) {
                Text(
                    text = "全部已取",
                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                    color = SemanticBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onMarkAllStation)
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
        }

        items.forEachIndexed { idx, item ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenItem(item) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = item.code,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = SemanticBlue,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        if (item.stayDays > 0) {
                            Spacer(Modifier.width(8.dp))
                            val urgentStay = item.stayDays >= 3
                            Text(
                                text = "滞留${item.stayDays}天",
                                style = TextCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
                                color = if (urgentStay) UrgentText else SemanticBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (urgentStay) UrgentFill else NextCourseFill)
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    val meta = buildList {
                        if (item.carrier.isNotBlank()) add(item.carrier)
                        if (item.goodsTitle.isNotBlank()) add(item.goodsTitle)
                        if (item.compartmentNumber.isNotBlank()) add("格口 ${item.compartmentNumber}")
                        item.formattedTime().takeIf { it.isNotBlank() }?.let { add(it) }
                        if (item.note.isNotBlank()) add(item.note)
                    }.joinToString(" · ")
                    if (meta.isNotBlank()) {
                        Text(
                            text = meta,
                            style = TextCaption,
                            color = InkTertiary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "已取 ✓",
                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                    color = SemanticBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(NextCourseFill)
                        .clickable { onMarkOne(item) }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
            if (idx < items.lastIndex) {
                HorizontalDivider(
                    color = RowLine,
                    thickness = 1.dp,
                    modifier = Modifier.padding(start = 14.dp),
                )
            }
        }
    }
}

@Composable
private fun PickedParcelRow(
    item: ParcelItem,
    onRestore: () -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(SurfaceMuted.copy(alpha = 0.7f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("${item.code}  ·  ${item.station}", style = TextBodySmall, color = InkSecondary, maxLines = 1)
            Text(
                text = listOf(item.carrier, item.formattedTime(), item.source).filter { it.isNotBlank() }.joinToString(" · "),
                style = TextCaption,
                color = InkTertiary,
            )
        }
        Text(
            text = "恢复待取",
            style = TextCaption,
            color = SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onRestore)
                .padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun ParcelDetailDialog(
    item: ParcelItem,
    onCopyCode: () -> Unit,
    onLaunchSuggested: () -> Unit,
    onTrackMailNo: () -> Unit,
    onTogglePicked: () -> Unit,
    onSaveNote: (String) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    var note by remember(item.id) { mutableStateOf(item.note) }
    val platform = remember(item.id) { item.suggestedPlatform() }

    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text("取件码 ${item.code}", style = TextTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("驿站：${item.station}", style = TextBodySmall, color = InkPrimary)
                if (item.openTime.isNotBlank()) {
                    Text("营业时间：${item.openTime}", style = TextCaption, color = InkSecondary)
                }
                if (item.carrier.isNotBlank()) {
                    Text(
                        text = buildString {
                            append("快递：${item.carrier} · 来源：${item.source}")
                            if (item.stayDays > 0) append(" · 已滞留 ${item.stayDays} 天")
                        },
                        style = TextCaption,
                        color = if (item.stayDays >= 3) UrgentText else InkSecondary,
                    )
                }
                if (item.mailNo.isNotBlank()) {
                    Text("运单号：${item.mailNo}", style = TextCaption, color = InkSecondary)
                }
                if (item.goodsTitle.isNotBlank()) {
                    Text("包裹物品：${item.goodsTitle}", style = TextCaption, color = InkSecondary)
                }
                if (item.rawBody.isNotBlank()) {
                    Text(
                        text = item.rawBody,
                        style = TextCaption,
                        color = InkTertiary,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(SurfaceMuted)
                            .padding(10.dp),
                    )
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("包裹备注（如：耳机 / 书本）", style = TextCaption) },
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SemanticBlue,
                        unfocusedBorderColor = DividerLine,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onCopyCode, modifier = Modifier.weight(1f)) {
                        Text("复制取件码", style = TextCaption)
                    }
                    Button(onClick = onLaunchSuggested, modifier = Modifier.weight(1.25f)) {
                        Text("亮${platform}码", style = TextCaption)
                    }
                }
                if (item.mailNo.isNotBlank()) {
                    OutlinedButton(onClick = onTrackMailNo, modifier = Modifier.fillMaxWidth()) {
                        Text("查看物流轨迹 (${item.mailNo})", style = TextCaption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        },
        confirmButton = {
            Row {
                if (note != item.note) {
                    TextButton(onClick = { onSaveNote(note.trim()) }) {
                        Text("存备注", style = TextBodySmall, color = SemanticBlue)
                    }
                }
                TextButton(onClick = onTogglePicked) {
                    Text(if (item.pickedUp) "标为未取" else "标为已取", style = TextItem, color = SemanticBlue)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete) {
                Text("删除", style = TextBodySmall, color = ErrorRed)
            }
        },
    )
}

@Composable
private fun AddParcelDialog(
    onSave: (station: String, code: String, note: String) -> Unit,
    onDismiss: () -> Unit,
) {
    var station by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text("手动添加取件码", style = TextTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it },
                    label = { Text("取件码 *", style = TextCaption) },
                    placeholder = { Text("例如 12-3-4567 或 5284", style = TextCaption) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = station,
                    onValueChange = { station = it },
                    label = { Text("驿站 / 快递点", style = TextCaption) },
                    placeholder = { Text("例如 西科大菜鸟驿站 / 顺丰驿收发", style = TextCaption) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("备注（可选）", style = TextCaption) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let { Text(it, style = TextCaption, color = ErrorRed) }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val c = code.trim()
                if (c.isBlank()) error = "请填写取件码"
                else onSave(station.trim(), c, note.trim())
            }) {
                Text("添加", style = TextItem, color = SemanticBlue)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", style = TextBodySmall, color = InkTertiary) }
        },
    )
}

@Composable
private fun ParcelRulesDialog(
    initial: ParcelRules,
    onSave: (ParcelRules) -> Unit,
    onDismiss: () -> Unit,
) {
    var codeKeywords by remember { mutableStateOf(initial.customCodeKeywords.joinToString(",")) }
    var stations by remember { mutableStateOf(initial.customStations.joinToString(",")) }
    var ignores by remember { mutableStateOf(initial.ignoreKeywords.joinToString(",")) }

    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text("自定义取件短信规则", style = TextTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("用逗号分隔多个关键词，用于兼容校内特殊格式驿站短信：", style = TextCaption, color = InkTertiary)
                OutlinedTextField(
                    value = stations,
                    onValueChange = { stations = it },
                    label = { Text("自定义驿站名（如 临潼北门驿站,东区快递）", style = TextCaption) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = codeKeywords,
                    onValueChange = { codeKeywords = it },
                    label = { Text("取件码前缀词（如 货架号,取包码）", style = TextCaption) },
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = ignores,
                    onValueChange = { ignores = it },
                    label = { Text("忽略屏蔽词（如 退订,广告）", style = TextCaption) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = {
                fun splitClean(s: String) = s.split(',', '，').map { it.trim() }.filter { it.isNotBlank() }
                onSave(
                    ParcelRules(
                        customCodeKeywords = splitClean(codeKeywords),
                        customStations = splitClean(stations),
                        ignoreKeywords = splitClean(ignores),
                    )
                )
            }) {
                Text("保存", style = TextItem, color = SemanticBlue)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", style = TextBodySmall, color = InkTertiary) }
        },
    )
}

@Composable
private fun StaticQrBrightDialog(
    pendingItems: List<ParcelItem>,
    onReplaceImage: () -> Unit,
    onDeleteImage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val bmp: Bitmap? = remember { ParcelSystemBridge.loadCustomQrBitmap(context) }

    // 亮码期间自动调高屏幕亮度，关闭后恢复原亮度
    DisposableEffect(Unit) {
        val activity = LifePermissions.findActivity(context)
        val window = activity?.window
        val prevBrightness = window?.attributes?.screenBrightness ?: -1f
        if (window != null) {
            val lp = window.attributes
            lp.screenBrightness = 1.0f
            window.attributes = lp
        }
        onDispose {
            if (window != null) {
                val lp = window.attributes
                lp.screenBrightness = prevBrightness
                window.attributes = lp
            }
        }
    }

    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text("固定驿站身份码（已自动提亮）", style = TextTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (bmp != null) {
                    Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = "固定驿站身份码",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 260.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .padding(8.dp),
                    )
                }
                if (pendingItems.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = "当前待取件码（同屏核对）",
                        style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                        color = InkSecondary,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(4.dp))
                    pendingItems.take(8).forEach { item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 3.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(NextCourseFill)
                                .padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = item.code,
                                style = TextItem.copy(fontWeight = FontWeight.Bold),
                                color = SemanticBlue,
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.station,
                                style = TextCaption,
                                color = InkSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onReplaceImage) {
                    Text("更换图片", style = TextBodySmall, color = SemanticBlue)
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭", style = TextItem, color = InkPrimary)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDeleteImage) {
                Text("清除", style = TextBodySmall, color = ErrorRed)
            }
        },
    )
}
