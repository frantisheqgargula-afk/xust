package com.zhou.kebiao.ui.web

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
import com.zhou.kebiao.data.SyncStamp
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.RadiusCard
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zhou.kebiao.parser.ParseResult
import com.zhou.kebiao.parser.PdfHeader
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.CoralDeep
import com.zhou.kebiao.ui.theme.CoralSoft
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Surface as SurfaceColor
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.web.ExamJsonParser
import com.zhou.kebiao.web.ExamParseResult
import com.zhou.kebiao.web.GradeJsonParser
import com.zhou.kebiao.web.GradeParseResult
import com.zhou.kebiao.web.KbJsonParser
import com.zhou.kebiao.web.KbParseResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.io.File
import java.util.UUID

enum class SyncTarget(val label: String) {
    TIMETABLE("课表"),
    GRADES("成绩"),
    EXAMS("考试"),
}

private fun buildDirectStartUrl(): String {
    val state = UUID.randomUUID().toString().replace("-", "")
    return "http://jwsso.xust.edu.cn/auth/oauth/authorize" +
        "?scope=default%2Cuser_advance%2Cuser_dept%2Cuser_group" +
        "&redirect_uri=http%3A%2F%2Fjwsso.xust.edu.cn%2Fapp.php%2Fportal_v3%2Fhome%2F" +
        "&state=$state" +
        "&response_type=code&approval_prompt=auto" +
        "&client_id=fdf12e7e-5f8a-4c66-bbe4-ed86b98ef9ca"
}

private const val AUTH_URL = "http://59.74.174.150/jwglxt/auth/auth_casAuthLogin.html"
private const val TIMETABLE_URL =
    "http://59.74.174.150/jwglxt/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=N2151&layout=default"
private const val JW_HOST = "59.74.174.150"
private const val SSO_HOST = "jwsso.xust.edu.cn"
private const val BRIDGE_NAME = "KebiaoBridge"
private const val SYNC_TIMEOUT_MS = 25_000L

class KebiaoBridge(
    private val onSyncJson: (String) -> Unit,
    private val onError: (String) -> Unit,
) {
    @JavascriptInterface
    fun onSyncResult(json: String) = onSyncJson(json)

    @JavascriptInterface
    fun onSyncError(message: String) = onError(message)
}

/**
 * 教务一键同步页：
 * 支持常规直连（统一认证 + 正方 CAS）与校外 WebVPN 模式；
 * 一次登录可同时同步课表、全部成绩与绩点、当前学期考试安排。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebImportScreen(
    state: AppState,
    initialTargets: Set<SyncTarget> = setOf(SyncTarget.TIMETABLE, SyncTarget.GRADES, SyncTarget.EXAMS),
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var useWebVpn by remember { mutableStateOf(state.webVpnEnabled) }
    var selectedTargets by remember { mutableStateOf(initialTargets.ifEmpty { SyncTarget.entries.toSet() }) }
    var pageUrl by remember { mutableStateOf("") }
    var pageLoading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var busyLabel by remember { mutableStateOf("正在同步教务数据…") }
    var error by remember { mutableStateOf<String?>(null) }
    var extractToken by remember { mutableIntStateOf(0) }
    /*
     * E：发起同步时的 token 快照。
     *
     * JS 桥闭包会被 remember 长期持有，不能直接依赖外层重组后的新状态；
     * 用一个稳定引用的容器记录"最近一次发起"的 token，
     * 回调时与 extractToken 比对即可判断是否已被取消。
     */
    val currentTokenHolder = remember { intArrayOf(0) }
    var showSwitchDialog by remember { mutableStateOf(false) }
    var pendingJwJump by remember { mutableStateOf(false) }

    val customVpnHost = remember(state.webVpnUrl) {
        runCatching { Uri.parse(state.webVpnUrl).host }.getOrNull().orEmpty()
    }
    val inJwglxt = remember(pageUrl) {
        pageUrl.contains("/jwglxt", ignoreCase = true) &&
            !pageUrl.contains("login_slogin", ignoreCase = true) &&
            !pageUrl.contains("auth_casAuthLogin", ignoreCase = true)
    }

    fun startUrlFor(vpn: Boolean): String =
        if (vpn) state.webVpnUrl else buildDirectStartUrl()

    val webView = remember {
        WebView(context).apply {
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
            )
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
            settings.loadWithOverviewMode = true
            settings.useWideViewPort = true
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            if (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE != 0) {
                WebView.setWebContentsDebuggingEnabled(true)
            }
        }
    }

    fun runSync() {
        if (busy) return
        if (selectedTargets.isEmpty()) {
            error = "请至少选择一项要同步的内容（课表 / 成绩 / 考试）"
            return
        }
        if (!inJwglxt) {
            error = if (useWebVpn) {
                "请先在 WebVPN 中登录并点进「教务系统」页面，再点一键同步"
            } else {
                "请先完成统一认证登录并点「进入教务」，等教务页面打开后再点一键同步"
            }
            return
        }
        error = null
        busy = true
        busyLabel = "正在同步 ${selectedTargets.joinToString(" / ") { it.label }}…"
        val token = ++extractToken
        /*
         * E：把"本次同步的 token"存到 rememberUpdatedState 里。
         *
         * onSyncJson 这个桥是在 remember(customVpnHost) 里创建的，
         * 不会随 extractToken 变化重建，因此不能直接读 extractToken 的当前值 ——
         * 那样永远是 0。这里用一个可更新的持有者传递"发起时"的 token 快照。
         */
        currentTokenHolder[0] = token
        val wantKb = SyncTarget.TIMETABLE in selectedTargets
        val wantCj = SyncTarget.GRADES in selectedTargets
        val wantKs = SyncTarget.EXAMS in selectedTargets
        webView.evaluateJavascript(buildSyncJs(wantKb, wantCj, wantKs), null)
        scope.launch {
            delay(SYNC_TIMEOUT_MS)
            if (token == extractToken && busy) {
                busy = false
                error = "教务系统响应超时，请确认页面未掉线后重试"
            }
        }
    }

    val bridge = remember(customVpnHost) {
        KebiaoBridge(
            onSyncJson = { raw ->
                webView.post {
                    if (!isAllowedSchoolHost(webView.url, customVpnHost)) return@post
                    /*
                     * E：取消后丢弃结果。
                     *
                     * 用户点「取消」时 extractToken 已自增。这里比对发起时记下的 token：
                     * 不一致说明这次回调属于已被取消的请求 —— 直接丢弃，
                     * 不解析、不写入本地（否则会出现"点了取消但课表仍被覆盖"）。
                     */
                    val tokenAtDispatch = currentTokenHolder[0]
                    scope.launch {
                        val outcome = withContext(Dispatchers.IO) {
                            processSyncBundle(raw)
                        }
                        if (tokenAtDispatch != extractToken) return@launch
                        busy = false
                        val summaryParts = mutableListOf<String>()
                        val warningParts = mutableListOf<String>()

                        outcome.timetableResult?.let { kbRes ->
                            when (kbRes) {
                                is KbParseResult.Success -> {
                                    val reject = state.importParsed(
                                        ParseResult.Success(
                                            PdfHeader("", "", ""),
                                            kbRes.courses,
                                            kbRes.otherCourses,
                                        )
                                    )
                                    if (reject == null) {
                                        summaryParts += "课表 ${kbRes.courses.size} 门"
                                        // E：记录同步时间，供各页显示"上次同步"
                                        SyncStamp.mark(context, SyncStamp.KEY_TIMETABLE)
                                    } else {
                                        warningParts += "课表：$reject"
                                    }
                                }
                                is KbParseResult.Failure -> warningParts += "课表：${kbRes.reason}"
                            }
                        }

                        outcome.gradesResult?.let { cjRes ->
                            when (cjRes) {
                                is GradeParseResult.Success -> {
                                    state.replaceGrades(cjRes.items)
                                    summaryParts += "成绩 ${cjRes.items.size} 条"
            SyncStamp.mark(context, SyncStamp.KEY_GRADES)
                                }
                                is GradeParseResult.Failure -> warningParts += "成绩：${cjRes.reason}"
                            }
                        }

                        outcome.examsResult?.let { ksRes ->
                            when (ksRes) {
                                is ExamParseResult.Success -> {
                                    state.replaceSyncedExams(ksRes.items)
                                    summaryParts += "考试 ${ksRes.items.size} 场"
            SyncStamp.mark(context, SyncStamp.KEY_EXAMS)
                                }
                                is ExamParseResult.Failure -> warningParts += "考试：${ksRes.reason}"
                            }
                        }

                        warningParts += outcome.jsWarnings

                        if (summaryParts.isNotEmpty()) {
                            val msg = buildString {
                                append("同步完成：").append(summaryParts.joinToString(" · "))
                                if (warningParts.isNotEmpty()) {
                                    append("\n部分未获取到：").append(warningParts.joinToString("；"))
                                }
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            if (warningParts.isEmpty()) {
                                onClose()
                            } else {
                                error = msg
                            }
                        } else {
                            runCatching {
                                File(context.filesDir, "sync_debug.json").writeText(raw)
                            }
                            error = warningParts.joinToString("\n")
                                .ifBlank { "没有获取到有效数据，请先确认已在教务页面登录" }
                        }
                    }
                }
            },
            onError = { message ->
                webView.post {
                    busy = false
                    error = message
                }
            },
        )
    }

    val client = remember(customVpnHost) {
        object : WebViewClient() {
            override fun shouldOverrideUrlLoading(
                view: WebView,
                request: WebResourceRequest,
            ): Boolean = !isAllowedSchoolHost(request.url.toString(), customVpnHost)

            override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
                val current = url ?: return
                pageUrl = current
                pageLoading = true
                if (pendingJwJump) {
                    when {
                        current.contains("kbcx") -> pendingJwJump = false
                        current.contains(JW_HOST) &&
                            !current.contains("login_slogin") &&
                            !current.contains("auth_casAuthLogin") -> {
                            pendingJwJump = false
                            view.loadUrl("$TIMETABLE_URL&_t=${System.currentTimeMillis()}")
                        }
                    }
                }
            }

            override fun onPageFinished(view: WebView, url: String?) {
                val current = url ?: return
                pageUrl = current
                pageLoading = false
                // 门户 / WebVPN 常用 window.open 开新窗口，统一转为当前页打开
                view.evaluateJavascript(PORTAL_NAV_JS, null)
                if (isSsoHost(current) && current.contains("/auth/")) {
                    view.evaluateJavascript(SSO_ACCOUNT_JS, null)
                }
            }

            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                errorDesc: WebResourceError,
            ) {
                if (request.isForMainFrame) {
                    pageLoading = false
                    error = "网页打不开：${errorDesc.description}\n如果在校外无法直连，可点右上角切换到「WebVPN」模式。"
                }
            }
        }
    }

    DisposableEffect(Unit) {
        webView.webViewClient = client
        webView.addJavascriptInterface(bridge, BRIDGE_NAME)
        onDispose {
            webView.removeJavascriptInterface(BRIDGE_NAME)
            CookieManager.getInstance().flush()
            webView.destroy()
        }
    }

    LaunchedEffect(Unit) {
        webView.loadUrl(startUrlFor(useWebVpn))
    }

    BackHandler {
        if (webView.canGoBack()) webView.goBack() else onClose()
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Canvas)
            .windowInsetsPadding(WindowInsets.safeDrawing)
    ) {
        SyncTopBar(
            loading = pageLoading,
            useWebVpn = useWebVpn,
            onClose = onClose,
            onToggleMode = {
                val next = !useWebVpn
                useWebVpn = next
                state.updateWebVpnEnabled(next)
                pendingJwJump = false
                error = null
                webView.loadUrl(startUrlFor(next))
            },
            onSwitchAccount = { showSwitchDialog = true },
        )

        Box(Modifier.weight(1f)) {
            AndroidView(factory = { webView }, modifier = Modifier.fillMaxSize())

            if (busy) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Canvas.copy(alpha = 0.78f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = SemanticBlue)
                        Spacer(Modifier.height(10.dp))
                        Text(busyLabel, style = TextItem, color = InkSecondary)
                        Spacer(Modifier.height(12.dp))
                        /*
                         * E：同步取消。
                         *
                         * 底层请求是由 WebView 里 JS 发起的，无法真正中止。
                         * 但可以做到"作废结果"：让 extractToken 失效，
                         * JS 回调回来时判定 token 不匹配 → 丢弃数据，不写入本地。
                         *
                         * 这对用户是有意义的：他点取消后不会看到数据被覆盖，
                         * 也不需要等满 25 秒超时。
                         */
                        Box(
                            Modifier
                                .clip(RoundedCornerShape(RadiusCard))
                                .background(SurfaceMuted)
                                .bouncyClick {
                                    extractToken++
                                    busy = false
                                    error = "已取消同步（后台请求可能仍在进行，结果不会写入本机）"
                                }
                                .padding(horizontal = 18.dp, vertical = 8.dp),
                        ) {
                            Text("取消", style = TextItem, color = InkSecondary)
                        }
                    }
                }
            }
        }

        SyncBottomBar(
            busy = busy,
            loading = pageLoading,
            useWebVpn = useWebVpn,
            inJwglxt = inJwglxt,
            selectedTargets = selectedTargets,
            onToggleTarget = { target ->
                selectedTargets = if (target in selectedTargets) {
                    selectedTargets - target
                } else {
                    selectedTargets + target
                }
            },
            onEnterJw = {
                error = null
                if (useWebVpn) {
                    webView.loadUrl(state.webVpnUrl)
                } else {
                    pendingJwJump = true
                    webView.loadUrl(AUTH_URL)
                }
            },
            onSync = { runSync() },
        )
    }

    if (error != null && !busy) {
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { error = null },
            title = { Text("同步提示", style = TextTitle) },
            text = { Text(error.orEmpty(), style = TextItem) },
            confirmButton = {
                TextButton(onClick = { error = null }) {
                    Text("知道了", style = TextItem, color = SemanticBlue)
                }
            },
        )
    }

    if (showSwitchDialog) {
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { showSwitchDialog = false },
            title = { Text("切换账号", style = TextTitle) },
            text = {
                Text(
                    "会退出统一认证和教务系统的当前登录态，需要重新登录一次。",
                    style = TextItem,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSwitchDialog = false
                    CookieManager.getInstance().removeAllCookies {
                        CookieManager.getInstance().flush()
                        webView.post {
                            webView.clearCache(true)
                            webView.clearHistory()
                            pendingJwJump = false
                            pageUrl = ""
                            webView.loadUrl(startUrlFor(useWebVpn))
                        }
                    }
                }) {
                    Text("退出并切换", style = TextItem, color = SemanticBlue)
                }
            },
            dismissButton = {
                TextButton(onClick = { showSwitchDialog = false }) {
                    Text("取消", style = TextItem, color = InkTertiary)
                }
            },
        )
    }
}

@Composable
private fun SyncTopBar(
    loading: Boolean,
    useWebVpn: Boolean,
    onClose: () -> Unit,
    onToggleMode: () -> Unit,
    onSwitchAccount: () -> Unit,
) {
    Column(Modifier.background(SurfaceColor)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "✕",
                style = TextTitle,
                color = InkSecondary,
                modifier = Modifier
                    .clickable(onClick = onClose)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            )
            Text(
                text = "同步西科大教务",
                style = TextTitle,
                color = InkPrimary,
                modifier = Modifier.padding(start = 4.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (useWebVpn) "WebVPN中" else "切WebVPN",
                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                color = if (useWebVpn) CoralDeep else SemanticBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (useWebVpn) CoralSoft else NextCourseFill)
                    .clickable(onClick = onToggleMode)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = "切换账号",
                style = TextCaption,
                color = InkSecondary,
                modifier = Modifier
                    .clickable(onClick = onSwitchAccount)
                    .padding(horizontal = 6.dp, vertical = 6.dp),
            )
        }
        if (loading) {
            LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth().height(2.dp),
                color = SemanticBlue,
                trackColor = DividerLine,
            )
        } else {
            HorizontalDivider(color = DividerLine, thickness = 1.dp)
        }
    }
}

@Composable
private fun SyncBottomBar(
    busy: Boolean,
    loading: Boolean,
    useWebVpn: Boolean,
    inJwglxt: Boolean,
    selectedTargets: Set<SyncTarget>,
    onToggleTarget: (SyncTarget) -> Unit,
    onEnterJw: () -> Unit,
    onSync: () -> Unit,
) {
    Column(Modifier.background(SurfaceColor)) {
        HorizontalDivider(color = DividerLine, thickness = 1.dp)

        // 同步项多选胶囊
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("同步项：", style = TextCaption, color = InkTertiary)
            SyncTarget.entries.forEach { target ->
                val checked = target in selectedTargets
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (checked) NextCourseFill else Canvas)
                        .border(
                            width = 1.dp,
                            color = if (checked) SemanticBlue else DividerLine,
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable(enabled = !busy) { onToggleTarget(target) }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = (if (checked) "✓ " else "") + target.label,
                        style = TextCaption.copy(
                            fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal,
                        ),
                        color = if (checked) SemanticBlue else InkSecondary,
                    )
                }
            }
        }

        // 操作指引条
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 6.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(if (inJwglxt) NextCourseFill else Canvas)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        ) {
            Row(modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
                Box(
                    Modifier
                        .width(3.dp)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(2.dp))
                        .background(if (inJwglxt) SemanticBlue else CoralDeep)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = when {
                        inJwglxt -> "已进入正方教务系统，直接点右侧「一键同步」即可自动拉取所选数据"
                        useWebVpn -> "WebVPN 模式：登录后在门户里点进「教务系统」，看到教务界面后点「一键同步」"
                        else -> "1. 账号密码或企业微信扫码登录 → 2. 点「进入教务」→ 3. 点「一键同步」"
                    },
                    style = TextCaption,
                    color = InkSecondary,
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 10.dp, end = 10.dp, top = 8.dp, bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = onEnterJw,
                enabled = !busy && !loading,
                modifier = Modifier.weight(1f),
            ) {
                Text(if (useWebVpn) "回到 WebVPN" else "进入教务", style = TextItem)
            }
            Button(
                onClick = onSync,
                enabled = !busy && !loading && selectedTargets.isNotEmpty(),
                modifier = Modifier.weight(1.2f),
            ) {
                Text("一键同步", style = TextItem)
            }
        }
    }
}

private data class SyncBundleOutcome(
    val timetableResult: KbParseResult? = null,
    val gradesResult: GradeParseResult? = null,
    val examsResult: ExamParseResult? = null,
    val jsWarnings: List<String> = emptyList(),
)

private fun processSyncBundle(raw: String): SyncBundleOutcome {
    val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull()
        ?: return SyncBundleOutcome(jsWarnings = listOf("同步返回格式异常"))

    val warnings = mutableListOf<String>()
    fun str(key: String): String? =
        (root[key] as? JsonPrimitive)?.content?.takeIf { it.isNotBlank() && it != "null" }

    str("kbError")?.let { warnings += "课表：$it" }
    str("cjError")?.let { warnings += "成绩：$it" }
    str("ksError")?.let { warnings += "考试：$it" }

    val kbRes = str("kbRaw")?.let { KbJsonParser.parse(it) }
    val cjRes = str("cjRaw")?.let { GradeJsonParser.parse(it) }
    val ksRes = str("ksRaw")?.let { ExamJsonParser.parse(it) }

    return SyncBundleOutcome(
        timetableResult = kbRes,
        gradesResult = cjRes,
        examsResult = ksRes,
        jsWarnings = warnings,
    )
}

private fun isAllowedSchoolHost(url: String?, customVpnHost: String): Boolean {
    val host = url?.let { runCatching { Uri.parse(it).host }.getOrNull() } ?: return false
    return host == JW_HOST ||
        host == "xust.edu.cn" ||
        host.endsWith(".xust.edu.cn") ||
        (customVpnHost.isNotBlank() && host.equals(customVpnHost, ignoreCase = true))
}

private fun isSsoHost(url: String?): Boolean =
    url?.let { runCatching { Uri.parse(it).host }.getOrNull() } == SSO_HOST

private val PORTAL_NAV_JS = """
    (function(){
      if(window.__kebiaoNav) return;
      window.__kebiaoNav = true;
      var orig = window.open;
      window.open = function(url){
        if(url){ window.location.href = url; return window; }
        return orig ? orig.apply(window, arguments) : null;
      };
      document.addEventListener('click', function(e){
        var a = e.target && e.target.closest ? e.target.closest('a[target="_blank"]') : null;
        if(a && a.href){ e.preventDefault(); window.location.href = a.href; }
      }, true);
    })()
""".trimIndent()

private val SSO_ACCOUNT_JS = """
    (function(){
      if(window.__kebiaoSsoAccount) return;
      window.__kebiaoSsoAccount = true;
      var tries = 0;
      var timer = setInterval(function(){
        if(document.getElementById('username')){ clearInterval(timer); return; }
        var link = document.querySelector('a[href*="login_type=normal"]');
        if(link && link.offsetParent !== null){
          try{ link.click(); }catch(e){}
          clearInterval(timer);
        } else if(++tries > 20){
          clearInterval(timer);
        }
      }, 300);
    })()
""".trimIndent()

/**
 * 在正方 jwglxt 页面（兼容直连与 WebVPN 路径前缀）内一键异步拉取课表、成绩与考试安排。
 */
private fun buildSyncJs(wantKb: Boolean, wantCj: Boolean, wantKs: Boolean): String = """
    (async function(){
      try {
        var m = location.pathname.match(/^(.*?\/jwglxt)/i);
        var base = m ? m[1] : '/jwglxt';

        function postForm(path, body) {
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

        function getText(path) {
          return fetch(base + path, { credentials: 'include' }).then(function(r){ return r.text(); });
        }

        function readDomVal(id) {
          var e = document.getElementById(id)
            || document.querySelector('select[name="'+id+'"]')
            || document.querySelector('input[name="'+id+'"]');
          return e ? (e.value || '').trim() : '';
        }

        function parseSelectedOption(html, id) {
          try {
            var doc = new DOMParser().parseFromString(html, 'text/html');
            var sel = doc.getElementById(id) || doc.querySelector('select[name="'+id+'"]');
            if (!sel) return '';
            var opt = sel.querySelector('option[selected]') || sel.options[sel.selectedIndex];
            return opt ? (opt.value || '').trim() : '';
          } catch(e) { return ''; }
        }

        function fallbackTerm() {
          var d = new Date();
          var y = d.getFullYear(), mon = d.getMonth() + 1;
          if (mon >= 8) return { xnm: String(y), xqm: '3' };
          if (mon < 2) return { xnm: String(y - 1), xqm: '3' };
          return { xnm: String(y - 1), xqm: '12' };
        }

        // 1. 动态探测菜单中的 gnmkdm，避免学校自定义模块号导致权限拒绝
        var kbCode = 'N2151', cjCode = 'N305005', ksCode = 'N358105';
        try {
          var menuHtml = document.documentElement.innerHTML || '';
          if (menuHtml.indexOf('cjcx') < 0 || menuHtml.indexOf('kscx') < 0) {
            menuHtml += '\n' + (await getText('/xtgl/index_initMenu.html').catch(function(){ return ''; }));
          }
          var mKb = menuHtml.match(/clickMenu\(['"]([^'"]+)['"],\s*['"][^'"]*xskbcx/i);
          if (mKb) kbCode = mKb[1];
          var mCj = menuHtml.match(/clickMenu\(['"]([^'"]+)['"],\s*['"][^'"]*cjcx/i);
          if (mCj) cjCode = mCj[1];
          var mKs = menuHtml.match(/clickMenu\(['"]([^'"]+)['"],\s*['"][^'"]*kscx/i);
          if (mKs) ksCode = mKs[1];
        } catch(e) {}

        // 2. 获取学年/学期（优先读当前页面，否则从课表页 HTML 读取默认选中项）
        var xnm = readDomVal('xnm') || (window.xnm || '');
        var xqm = readDomVal('xqm') || (window.xqm || '');
        if (!xnm || !xqm) {
          try {
            var kbPageHtml = await getText('/kbcx/xskbcx_cxXskbcxIndex.html?gnmkdm=' + kbCode + '&layout=default');
            if (!xnm) xnm = parseSelectedOption(kbPageHtml, 'xnm');
            if (!xqm) xqm = parseSelectedOption(kbPageHtml, 'xqm');
          } catch(e) {}
        }
        if (!xnm || !xqm) {
          var fb = fallbackTerm();
          if (!xnm) xnm = fb.xnm;
          if (!xqm) xqm = fb.xqm;
        }

        var result = { xnm: xnm, xqm: xqm };

        function isLoginHtml(text) {
          return text && (text.indexOf('login_slogin') >= 0 || text.indexOf('用户登录') >= 0);
        }

        // 3. 拉取课表
        if ($wantKb) {
          var kbBody = 'xnm=' + encodeURIComponent(xnm) + '&xqm=' + encodeURIComponent(xqm) + '&kzlx=ck&xsdm=';
          var kbPaths = [
            '/kbcx/xskbcx_cxXsgrkb.html?gnmkdm=' + kbCode,
            '/kbcx/xskbcx_cxXskbcx.html?gnmkdm=' + kbCode
          ];
          var kbOk = false;
          for (var i = 0; i < kbPaths.length; i++) {
            try {
              var txt = await postForm(kbPaths[i], kbBody);
              if (isLoginHtml(txt)) { result.kbError = '登录已过期'; break; }
              var obj = JSON.parse(txt);
              if (obj && (obj.kbList || (obj.data && obj.data.kbList))) {
                result.kbRaw = txt;
                kbOk = true;
                break;
              }
            } catch(e) {}
          }
          if (!kbOk && !result.kbError) result.kbError = '未返回课表数据';
        }

        // 4. 拉取全部成绩（优先查历年全部，查不到再按当前学期兜底）
        if ($wantCj) {
          var cjPaths = [
            '/cjcx/cjcx_cxXsgrcj.html?doType=query&gnmkdm=' + cjCode,
            '/cjcx/cjcx_cxDgXscj.html?doType=query&gnmkdm=' + cjCode
          ];
          var cjBodies = [
            'xnm=&xqm=&_search=false&queryModel.showCount=500&queryModel.currentPage=1&queryModel.sortName=&queryModel.sortOrder=asc&time=0',
            'xnm=' + encodeURIComponent(xnm) + '&xqm=' + encodeURIComponent(xqm) + '&_search=false&queryModel.showCount=200&queryModel.currentPage=1&queryModel.sortName=&queryModel.sortOrder=asc&time=0'
          ];
          var cjOk = false;
          for (var pi = 0; pi < cjPaths.length && !cjOk; pi++) {
            for (var bi = 0; bi < cjBodies.length && !cjOk; bi++) {
              try {
                var txt = await postForm(cjPaths[pi], cjBodies[bi]);
                if (isLoginHtml(txt)) { result.cjError = '登录已过期'; cjOk = true; break; }
                var obj = JSON.parse(txt);
                var arr = obj && (obj.items || obj.rows || (obj.data && obj.data.items));
                if (Array.isArray(arr) && (arr.length > 0 || (pi === cjPaths.length - 1 && bi === cjBodies.length - 1))) {
                  result.cjRaw = txt;
                  cjOk = true;
                }
              } catch(e) {}
            }
          }
          if (!cjOk && !result.cjError) result.cjError = '未返回成绩数据';
        }

        // 5. 拉取考试安排（优先当前学期，为空时再查全部学期兜底）
        if ($wantKs) {
          var ksPaths = [
            '/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=' + ksCode,
            '/kwgl/kscx_cxXsksxxIndex.html?doType=query&gnmkdm=N358105'
          ];
          var ksBodies = [
            'xnm=' + encodeURIComponent(xnm) + '&xqm=' + encodeURIComponent(xqm) + '&ksmcdmb_id=&kch=&kc=&ksrq=&_search=false&queryModel.showCount=100&queryModel.currentPage=1&queryModel.sortName=&queryModel.sortOrder=asc&time=0',
            'xnm=&xqm=&ksmcdmb_id=&kch=&kc=&ksrq=&_search=false&queryModel.showCount=100&queryModel.currentPage=1&queryModel.sortName=&queryModel.sortOrder=asc&time=0'
          ];
          var ksOk = false;
          for (var ki = 0; ki < ksPaths.length && !ksOk; ki++) {
            for (var kb = 0; kb < ksBodies.length && !ksOk; kb++) {
              try {
                var txt = await postForm(ksPaths[ki], ksBodies[kb]);
                if (isLoginHtml(txt)) { result.ksError = '登录已过期'; ksOk = true; break; }
                var obj = JSON.parse(txt);
                var arr = obj && (obj.items || obj.rows || (obj.data && obj.data.items));
                if (Array.isArray(arr) && (arr.length > 0 || (ki === ksPaths.length - 1 && kb === ksBodies.length - 1))) {
                  result.ksRaw = txt;
                  ksOk = true;
                }
              } catch(e) {}
            }
          }
          if (!ksOk && !result.ksError) result.ksError = '未返回考试数据';
        }

        KebiaoBridge.onSyncResult(JSON.stringify(result));
      } catch (err) {
        KebiaoBridge.onSyncError('同步脚本执行失败：' + (err && err.message ? err.message : String(err)));
      }
    })();
""".trimIndent()
