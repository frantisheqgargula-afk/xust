package com.zhou.kebiao.ui.academic

import android.annotation.SuppressLint
import android.content.pm.ApplicationInfo
import android.graphics.Bitmap
import android.net.Uri
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.CoralDeep
import com.zhou.kebiao.ui.theme.CoralSoft
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextPageTitle
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.theme.UrgentFill
import com.zhou.kebiao.ui.theme.UrgentText
import com.zhou.kebiao.web.CampusOption
import com.zhou.kebiao.web.EmptyRoomCache
import com.zhou.kebiao.web.EmptyRoomItem
import com.zhou.kebiao.web.EmptyRoomParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.UUID

private data class PeriodBlock(val label: String, val periods: List<Int>)

private val PERIOD_BLOCKS = listOf(
    PeriodBlock("1-2节", listOf(1, 2)),
    PeriodBlock("3-4节", listOf(3, 4)),
    PeriodBlock("5-6节", listOf(5, 6)),
    PeriodBlock("7-8节", listOf(7, 8)),
    PeriodBlock("9-11节", listOf(9, 10, 11)),
)

private val WEEKDAYS_LABEL = listOf("一", "二", "三", "四", "五", "六", "日")

private fun defaultPeriodBlockIndex(now: LocalTime = LocalTime.now()): Int {
    val min = now.hour * 60 + now.minute
    return when {
        min < 10 * 60 -> 0
        min < 12 * 60 -> 1
        min < 16 * 60 -> 2
        min < 18 * 60 + 30 -> 3
        else -> 4
    }
}

/**
 * 空教室自习查询：
 * 复用已登录的正方教务 / WebVPN Cookie，支持临潼/雁塔校区筛选、教学楼聚合与本地缓存。
 */
@Composable
fun EmptyRoomScreen(state: AppState) {
    val context = LocalContext.current
    val totalWeeks = state.timetable.totalWeeks.coerceAtLeast(1)
    val defaultWeek = state.todayWeek.coerceIn(1, totalWeeks)

    var week by remember(defaultWeek) { mutableIntStateOf(defaultWeek) }
    var dayOfWeek by remember { mutableIntStateOf(LocalDate.now().dayOfWeek.value) }
    var selectedBlocks by remember { mutableStateOf(setOf(defaultPeriodBlockIndex())) }
    var selectedCampus by remember { mutableStateOf<String?>(null) }
    var searchText by remember { mutableStateOf("") }
    var showQueryDialog by remember { mutableStateOf(false) }

    val cache = state.emptyRoomCache
    val campusNames = remember(cache) {
        (cache.campuses.map { it.name } + cache.items.map { it.campus })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }
    val filteredItems = remember(cache.items, selectedCampus, searchText) {
        val kw = searchText.trim().lowercase()
        cache.items.filter { room ->
            (selectedCampus == null || room.campus == selectedCampus) &&
                (kw.isEmpty() ||
                    room.name.lowercase().contains(kw) ||
                    room.building.lowercase().contains(kw) ||
                    room.campus.lowercase().contains(kw))
        }
    }
    val grouped = remember(filteredItems) {
        filteredItems.groupBy { it.building.ifBlank { "教学楼" } }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas)
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("空教室自习查询", style = TextPageTitle, color = InkPrimary)
                Text(
                    text = if (cache.updatedAt.isNotBlank()) {
                        "${cache.querySummary} · ${cache.updatedAt}查询"
                    } else {
                        "复用正方教务 / WebVPN 会话查询各教学楼空闲教室"
                    },
                    style = TextCaption,
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // 查询条件卡片
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp)
                .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
                .clip(RoundedCornerShape(RadiusCard))
                .background(Surface)
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("教学周：", style = TextBodySmall, color = InkSecondary)
                RoomMiniChip("−", selected = false) {
                    week = (week - 1).coerceAtLeast(1)
                }
                Spacer(Modifier.width(8.dp))
                Text("第 $week 周", style = TextTitle, color = InkPrimary)
                Spacer(Modifier.width(8.dp))
                RoomMiniChip("＋", selected = false) {
                    week = (week + 1).coerceAtMost(totalWeeks)
                }
                if (week != defaultWeek) {
                    Spacer(Modifier.width(8.dp))
                    RoomMiniChip("本周", selected = true) { week = defaultWeek }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (d in 1..7) {
                    RoomMiniChip(
                        label = "周${WEEKDAYS_LABEL[d - 1]}",
                        selected = dayOfWeek == d,
                    ) { dayOfWeek = d }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                PERIOD_BLOCKS.forEachIndexed { idx, block ->
                    val active = idx in selectedBlocks
                    RoomMiniChip(
                        label = block.label,
                        selected = active,
                    ) {
                        selectedBlocks = if (active && selectedBlocks.size > 1) {
                            selectedBlocks - idx
                        } else {
                            selectedBlocks + idx
                        }
                    }
                }
            }

            Button(
                onClick = { showQueryDialog = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                val blocksLabel = selectedBlocks.sorted().joinToString("/") { PERIOD_BLOCKS[it].label }
                Text("查询 第${week}周 周${WEEKDAYS_LABEL[dayOfWeek - 1]} ($blocksLabel) 空教室", style = TextItem)
            }
        }

        if (cache.items.isNotEmpty()) {
            // 校区过滤与楼栋搜索
            if (campusNames.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RoomMiniChip("全部校区", selected = selectedCampus == null) { selectedCampus = null }
                    campusNames.forEach { campus ->
                        RoomMiniChip(campus, selected = selectedCampus == campus) { selectedCampus = campus }
                    }
                }
            }

            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                singleLine = true,
                placeholder = { Text("按楼栋或教室筛选（如 临潼、教B、203）", style = TextCaption) },
                textStyle = TextBodySmall,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SemanticBlue,
                    unfocusedBorderColor = DividerLine,
                    focusedContainerColor = Surface,
                    unfocusedContainerColor = Surface,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
            )

            if (grouped.isEmpty()) {
                EmptyRoomStatusCard("没有匹配的空闲教室", "尝试清空搜索词或切换其他节次再查询。")
            } else {
                grouped.forEach { (building, rooms) ->
                    BuildingRoomsCard(building = building, rooms = rooms)
                }
            }
        } else {
            EmptyRoomStatusCard(
                title = "点击上方按钮查询实时空教室",
                subtitle = "支持临潼、雁塔校区，自动复用正方教务或 WebVPN 登录态；查完一次会缓存在本机方便随时翻看。",
            )
        }

        Spacer(Modifier.height(LocalBottomBarClearance.current + 16.dp))
    }

    if (showQueryDialog) {
        val periods = selectedBlocks.sorted().flatMap { PERIOD_BLOCKS[it].periods }
        val summary = "第${week}周 周${WEEKDAYS_LABEL[dayOfWeek - 1]} ${selectedBlocks.sorted().joinToString("/") { PERIOD_BLOCKS[it].label }}"
        EmptyRoomWebDialog(
            state = state,
            zcdMask = EmptyRoomParser.weekMask(week),
            dayOfWeek = dayOfWeek,
            jcdMask = EmptyRoomParser.periodMask(periods),
            querySummary = summary,
            onResult = { nextCache ->
                state.updateEmptyRoomCache(nextCache)
                showQueryDialog = false
                Toast.makeText(context, "已查到 ${nextCache.items.size} 间空闲教室", Toast.LENGTH_SHORT).show()
            },
            onClose = { showQueryDialog = false },
        )
    }
}

@Composable
private fun BuildingRoomsCard(building: String, rooms: List<EmptyRoomItem>) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(
            modifier = Modifier.padding(start = 4.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(width = 3.5.dp, height = 12.dp).clip(RoundedCornerShape(2.dp)).background(Coral))
            Spacer(Modifier.width(7.dp))
            Text(
                text = "$building · ${rooms.size} 间空闲",
                style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = InkPrimary,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
                .clip(RoundedCornerShape(RadiusCard))
                .background(Surface),
        ) {
            rooms.forEachIndexed { idx, room ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(room.name, style = TextItem, color = InkPrimary)
                        val meta = listOfNotNull(
                            room.campus.takeIf { it.isNotBlank() },
                            room.roomType.takeIf { it.isNotBlank() },
                        ).joinToString(" · ")
                        if (meta.isNotBlank()) {
                            Text(meta, style = TextCaption, color = InkTertiary)
                        }
                    }
                    if (room.seats > 0) {
                        Text(
                            text = "${room.seats} 座",
                            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                            color = SemanticBlue,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(NextCourseFill)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }
                if (idx != rooms.lastIndex) {
                    HorizontalDivider(color = RowLine, thickness = 1.dp, modifier = Modifier.padding(start = 14.dp))
                }
            }
        }
    }
}

@Composable
private fun RoomMiniChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (selected) NextCourseFill else SurfaceMuted, tween(150), label = "rc_bg")
    val border by animateColorAsState(if (selected) SemanticBlue else DividerLine, tween(150), label = "rc_bd")
    val fg by animateColorAsState(if (selected) SemanticBlue else InkSecondary, tween(150), label = "rc_fg")
    Box(
        modifier = Modifier
            .bouncyClick(pressedScale = 0.93f, onClick = onClick)
            .clip(RoundedCornerShape(10.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = fg,
        )
    }
}

@Composable
private fun EmptyRoomStatusCard(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = TextBodySmall, color = InkSecondary)
    }
}

private class EmptyRoomBridge(
    private val onResultJson: (String) -> Unit,
    private val onError: (String) -> Unit,
) {
    @JavascriptInterface
    fun onRoomResult(json: String) = onResultJson(json)

    @JavascriptInterface
    fun onRoomError(msg: String) = onError(msg)
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun EmptyRoomWebDialog(
    state: AppState,
    zcdMask: Long,
    dayOfWeek: Int,
    jcdMask: Long,
    querySummary: String,
    onResult: (EmptyRoomCache) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var useWebVpn by remember { mutableStateOf(state.webVpnEnabled) }
    var pageUrl by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var querying by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var autoTriggered by remember { mutableStateOf(false) }

    fun startUrl(vpn: Boolean): String = if (vpn) {
        state.webVpnUrl
    } else {
        "http://jwsso.xust.edu.cn/auth/oauth/authorize" +
            "?scope=default%2Cuser_advance%2Cuser_dept%2Cuser_group" +
            "&redirect_uri=http%3A%2F%2Fjwsso.xust.edu.cn%2Fapp.php%2Fportal_v3%2Fhome%2F" +
            "&state=${UUID.randomUUID().toString().replace("-", "")}" +
            "&response_type=code&approval_prompt=auto" +
            "&client_id=fdf12e7e-5f8a-4c66-bbe4-ed86b98ef9ca"
    }

    val inJw = pageUrl.contains("/jwglxt", ignoreCase = true) &&
        !pageUrl.contains("login_slogin", ignoreCase = true) &&
        !pageUrl.contains("auth_casAuthLogin", ignoreCase = true)

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                WebView.setWebContentsDebuggingEnabled(true)
            }
        }
    }

    fun triggerQuery() {
        if (querying) return
        if (!inJw) {
            errorMsg = "请先登录统一认证并进入「教务系统」，再点查询"
            return
        }
        querying = true
        errorMsg = null
        webView.evaluateJavascript(buildEmptyRoomJs(zcdMask, dayOfWeek, jcdMask), null)
        scope.launch {
            delay(20_000)
            if (querying) {
                querying = false
                errorMsg = "查询超时，请确认教务页面未掉线后重试"
            }
        }
    }

    val bridge = remember {
        EmptyRoomBridge(
            onResultJson = { raw ->
                webView.post {
                    scope.launch {
                        val parsed = withContext(Dispatchers.IO) {
                            parseEmptyRoomBundle(raw, querySummary)
                        }
                        querying = false
                        if (parsed.second != null) {
                            errorMsg = parsed.second
                        } else {
                            onResult(parsed.first)
                        }
                    }
                }
            },
            onError = { msg ->
                webView.post {
                    querying = false
                    errorMsg = msg
                }
            },
        )
    }

    val customVpnHost = remember(state.webVpnUrl) {
        runCatching { Uri.parse(state.webVpnUrl).host }.getOrNull().orEmpty()
    }

    val client = remember(customVpnHost) {
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                val host = request.url.host.orEmpty()
                val ok = host == "59.74.174.150" ||
                    host == "xust.edu.cn" ||
                    host.endsWith(".xust.edu.cn") ||
                    (customVpnHost.isNotBlank() && host.equals(customVpnHost, ignoreCase = true))
                return !ok
            }

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                if (url != null) pageUrl = url
                loading = true
            }

            override fun onPageFinished(view: WebView, url: String?) {
                if (url != null) pageUrl = url
                loading = false
            }

            override fun onReceivedError(view: WebView, req: WebResourceRequest, desc: WebResourceError) {
                if (req.isForMainFrame) {
                    loading = false
                    errorMsg = "页面加载失败：${desc.description}"
                }
            }
        }
    }

    LaunchedEffect(inJw) {
        if (inJw && !autoTriggered) {
            autoTriggered = true
            triggerQuery()
        }
    }

    DisposableEffect(Unit) {
        webView.webViewClient = client
        webView.addJavascriptInterface(bridge, "RoomBridge")
        onDispose {
            webView.removeJavascriptInterface("RoomBridge")
            CookieManager.getInstance().flush()
            webView.destroy()
        }
    }

    LaunchedEffect(Unit) {
        webView.loadUrl(startUrl(useWebVpn))
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Canvas)
                .windowInsetsPadding(WindowInsets.safeDrawing),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Surface)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "✕",
                    style = TextTitle,
                    color = InkSecondary,
                    modifier = Modifier.clickable(onClick = onClose).padding(horizontal = 8.dp, vertical = 4.dp),
                )
                Text("教务空教室查询", style = TextTitle, color = InkPrimary, modifier = Modifier.weight(1f))
                Text(
                    text = if (useWebVpn) "WebVPN中" else "切WebVPN",
                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                    color = if (useWebVpn) CoralDeep else SemanticBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (useWebVpn) CoralSoft else NextCourseFill)
                        .clickable {
                            useWebVpn = !useWebVpn
                            state.updateWebVpnEnabled(useWebVpn)
                            autoTriggered = false
                            errorMsg = null
                            webView.loadUrl(startUrl(useWebVpn))
                        }
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                )
            }
            if (loading) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(2.dp), color = SemanticBlue)
            }
            errorMsg?.let { msg ->
                Text(
                    text = msg,
                    style = TextCaption,
                    color = UrgentText,
                    modifier = Modifier.fillMaxWidth().background(UrgentFill).padding(10.dp),
                )
            }

            Box(Modifier.weight(1f)) {
                AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())
                if (querying) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(Canvas.copy(alpha = 0.78f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            CircularProgressIndicator(color = SemanticBlue)
                            Spacer(Modifier.height(10.dp))
                            Text("正在查询空教室：$querySummary…", style = TextItem, color = InkSecondary)
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(Surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        webView.loadUrl(
                            if (useWebVpn) state.webVpnUrl
                            else "http://59.74.174.150/jwglxt/auth/auth_casAuthLogin.html"
                        )
                    },
                    enabled = !querying,
                    modifier = Modifier.weight(0.9f),
                ) {
                    Text(if (useWebVpn) "回 WebVPN" else "进教务首页", style = TextBodySmall)
                }
                Button(
                    onClick = { triggerQuery() },
                    enabled = !querying,
                    modifier = Modifier.weight(1.3f),
                ) {
                    Text(if (inJw) "立即查询空教室" else "登录后点此查询", style = TextItem)
                }
            }
        }
    }
}

private fun parseEmptyRoomBundle(raw: String, summary: String): Pair<EmptyRoomCache, String?> {
    val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return EmptyRoomCache() to "教务返回内容无法解析"
    val err = (root["error"] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }
    if (err != null) return EmptyRoomCache() to err

    val campuses = (root["campuses"] as? JsonArray).orEmpty().mapNotNull { el ->
        val o = el as? JsonObject ?: return@mapNotNull null
        val id = (o["id"] as? JsonPrimitive)?.content?.trim().orEmpty()
        val name = (o["name"] as? JsonPrimitive)?.content?.trim().orEmpty()
        if (id.isNotBlank() && name.isNotBlank()) CampusOption(id, name) else null
    }
    val roomsRaw = (root["itemsRaw"] as? JsonPrimitive)?.content.orEmpty()
    val items = EmptyRoomParser.parseRooms(roomsRaw)
    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
    return EmptyRoomCache(
        querySummary = summary,
        updatedAt = stamp,
        campuses = campuses,
        items = items,
    ) to null
}

private fun buildEmptyRoomJs(zcdMask: Long, dayOfWeek: Int, jcdMask: Long): String = """
    (async function(){
      try {
        var m = location.pathname.match(/^(.*?\/jwglxt)/i);
        var base = m ? m[1] : '/jwglxt';
        function getText(path){ return fetch(base + path, { credentials: 'include' }).then(function(r){ return r.text(); }); }
        function postForm(path, body){
          return fetch(base + path, {
            method: 'POST',
            headers: {
              'Content-Type': 'application/x-www-form-urlencoded;charset=utf-8',
              'X-Requested-With': 'XMLHttpRequest'
            },
            body: body,
            credentials: 'include'
          }).then(function(r){ return r.text(); });
        }

        var code = 'N2155';
        try {
          var menuHtml = document.documentElement.innerHTML || '';
          if (menuHtml.indexOf('cdjy_cxKxcd') < 0) {
            menuHtml += '\n' + (await getText('/xtgl/index_initMenu.html').catch(function(){ return ''; }));
          }
          var mk = menuHtml.match(/clickMenu\(['"]([^'"]+)['"],\s*['"][^'"]*cdjy_cxKxcd/i);
          if (mk) code = mk[1];
        } catch(e){}

        var pageHtml = await getText('/cdjy/cdjy_cxKxcdIndex.html?gnmkdm=' + code + '&layout=default');
        if (pageHtml && (pageHtml.indexOf('login_slogin') >= 0 || pageHtml.indexOf('用户登录') >= 0)) {
          RoomBridge.onRoomError('登录已过期，请先重新登录教务系统');
          return;
        }
        var doc = new DOMParser().parseFromString(pageHtml, 'text/html');
        function selVal(id) {
          var sel = doc.getElementById(id) || doc.querySelector('select[name="'+id+'"]');
          if (!sel) return '';
          var opt = sel.querySelector('option[selected]') || sel.options[sel.selectedIndex];
          return opt ? (opt.value || '').trim() : '';
        }
        var xnm = selVal('xnm');
        var xqm = selVal('xqm');
        if (!xnm || !xqm) {
          var d = new Date(), y = d.getFullYear(), mon = d.getMonth() + 1;
          if (!xnm) xnm = String(mon >= 8 ? y : y - 1);
          if (!xqm) xqm = (mon >= 2 && mon <= 7) ? '12' : '3';
        }
        var campuses = [];
        var cSel = doc.getElementById('xqh_id') || doc.querySelector('select[name="xqh_id"]');
        if (cSel) {
          for (var i = 0; i < cSel.options.length; i++) {
            var o = cSel.options[i];
            if (o.value && o.text) campuses.push({ id: o.value, name: o.text.trim() });
          }
        }

        var body = 'fwzt=cx&xqh_id=&xnm=' + encodeURIComponent(xnm) +
          '&xqm=' + encodeURIComponent(xqm) +
          '&cdlb_id=&cdejlb_id=&qszws=&jszws=&cdmc=&lh=&jyfs=0&cdjylx=&sffx=&zcd=$zcdMask' +
          '&xqj=$dayOfWeek&jcd=$jcdMask&_search=false&queryModel.showCount=250&queryModel.currentPage=1&queryModel.sortName=cdbh&queryModel.sortOrder=asc&time=0';
        var paths = [
          '/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=' + code,
          '/cdjy/cdjy_cxKxcdlb.html?doType=query&gnmkdm=N2155'
        ];
        var raw = '';
        for (var pi = 0; pi < paths.length; pi++) {
          var resTxt = await postForm(paths[pi], body);
          try {
            var parsed = JSON.parse(resTxt);
            if (parsed && (parsed.items || parsed.rows || (parsed.data && parsed.data.items))) {
              raw = resTxt;
              break;
            }
          } catch(e){}
        }
        if (!raw) {
          RoomBridge.onRoomError('未获取到空教室列表（可能未开启场地空闲查询或当前节次无数据）');
          return;
        }
        RoomBridge.onRoomResult(JSON.stringify({ xnm: xnm, xqm: xqm, campuses: campuses, itemsRaw: raw }));
      } catch (err) {
        RoomBridge.onRoomError('空教室查询失败：' + (err && err.message ? err.message : String(err)));
      }
    })();
""".trimIndent()
