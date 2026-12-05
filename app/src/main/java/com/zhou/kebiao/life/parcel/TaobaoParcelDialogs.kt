package com.zhou.kebiao.life.parcel

import android.annotation.SuppressLint
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * 淘宝扫码登录弹窗：
 * - 生成官方登录二维码并支持「一键拉起淘宝确认」「保存二维码到相册（扫码选相册）」；
 * - 若扫码受阻可一键切换内置 WebView 短信登录；
 * - Cookie 仅保留在本机私有存储中，确认后自动遍历 asyncUrls 集齐跨域 Cookie。
 */
@Composable
fun TaobaoQrLoginDialog(
    client: CainiaoMtopClient,
    onLoginSuccess: (CainiaoSession) -> Unit,
    onSwitchToWebLogin: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var refreshKey by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var qrSession by remember { mutableStateOf<TaobaoQrSession?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var statusText by remember { mutableStateOf("正在获取淘宝登录二维码…") }
    var statusError by remember { mutableStateOf(false) }

    DisposableEffect(qrBitmap) {
        val bmp = qrBitmap
        onDispose {
            if (bmp != null && !bmp.isRecycled) bmp.recycle()
        }
    }

    LaunchedEffect(refreshKey) {
        loading = true
        statusError = false
        statusText = "正在获取淘宝登录二维码…"
        qrSession = null
        qrBitmap = null

        val gen = client.generateQrCode()
        val session = gen.getOrNull()
        if (session == null) {
            loading = false
            statusError = true
            statusText = gen.exceptionOrNull()?.message ?: "二维码获取失败，建议改用网页短信登录"
            return@LaunchedEffect
        }

        qrSession = session
        qrBitmap = CainiaoMtopClient.renderQrBitmap(session.codeContent)
        loading = false
        statusText = "等待扫码（可用「拉起淘宝」或保存图片后扫一扫）"

        while (isActive) {
            delay(2500L)
            val poll = client.pollQrCode(session)
            when (poll.status) {
                QrPollStatus.CONFIRMED -> {
                    statusError = false
                    statusText = "登录成功，正在同步待取快递…"
                    poll.session?.let { onLoginSuccess(it) }
                    return@LaunchedEffect
                }
                QrPollStatus.SCANNED -> {
                    statusError = false
                    statusText = "✓ 已扫码，请在淘宝手机端点击「确认登录」"
                }
                QrPollStatus.EXPIRED, QrPollStatus.CANCELED -> {
                    statusError = true
                    statusText = poll.message
                    return@LaunchedEffect
                }
                QrPollStatus.ERROR -> {
                    statusText = poll.message
                }
                QrPollStatus.WAITING -> Unit
            }
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(RadiusPanel),
            color = Surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 20.dp, vertical = 18.dp)
                    .verticalScroll(rememberScrollState()),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("连接淘宝 / 菜鸟查件", style = TextTitle, color = InkPrimary)
                Spacer(Modifier.height(4.dp))
                Text(
                    "登录后直接拉取待取件码、驿站营业时间与滞留天数",
                    style = TextCaption,
                    color = InkTertiary,
                )

                Spacer(Modifier.height(14.dp))
                Box(
                    modifier = Modifier
                        .size(210.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White)
                        .padding(10.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    val bmp = qrBitmap
                    when {
                        loading -> CircularProgressIndicator(color = SemanticBlue, strokeWidth = 3.dp)
                        bmp != null -> Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "淘宝登录二维码",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize(),
                        )
                        else -> Text("暂无二维码", style = TextBodySmall, color = InkTertiary)
                    }
                }

                Spacer(Modifier.height(10.dp))
                Text(
                    text = statusText,
                    style = TextBodySmall.copy(fontWeight = FontWeight.Medium),
                    color = if (statusError) ErrorRed else SemanticBlue,
                )

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        enabled = qrSession != null,
                        onClick = {
                            val current = qrSession ?: return@Button
                            val ok = CainiaoMtopClient.openTaobaoQrConfirm(context, current.codeContent)
                            if (!ok) {
                                Toast.makeText(
                                    context,
                                    "未能直接调起淘宝，可点「保存二维码」或用「网页登录」",
                                    Toast.LENGTH_LONG,
                                ).show()
                            }
                        },
                        modifier = Modifier.weight(1.1f),
                    ) {
                        Text("拉起淘宝确认", style = TextCaption)
                    }
                    OutlinedButton(
                        enabled = qrBitmap != null,
                        onClick = {
                            val bmp = qrBitmap ?: return@OutlinedButton
                            val ok = CainiaoMtopClient.saveQrBitmapToGallery(context, bmp)
                            Toast.makeText(
                                context,
                                if (ok) "已保存到相册 Pictures/XustHelper，可在淘宝扫一扫选相册" else "保存失败",
                                Toast.LENGTH_LONG,
                            ).show()
                        },
                        modifier = Modifier.weight(0.95f),
                    ) {
                        Text("保存二维码", style = TextCaption)
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { refreshKey++ }) {
                        Text("刷新二维码", style = TextBodySmall, color = InkSecondary)
                    }
                    TextButton(onClick = onSwitchToWebLogin) {
                        Text("改用网页短信登录", style = TextBodySmall, color = SemanticBlue)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("取消", style = TextBodySmall, color = InkTertiary)
                    }
                }
            }
        }
    }
}

/**
 * 淘宝 / 菜鸟内置 WebView 登录与 RGV587 官方滑块验证恢复弹窗。
 * 复用系统 CookieManager 提取登录态与 x5sec 验证凭证。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun TaobaoWebLoginDialog(
    initialUrl: String = "https://login.m.taobao.com/login.htm",
    isCaptchaMode: Boolean = false,
    onCookiesCaptured: (Map<String, String>) -> Unit,
    onDismiss: () -> Unit,
) {
    var progress by remember { mutableIntStateOf(0) }
    var tip by remember {
        mutableStateOf(
            if (isCaptchaMode) {
                "请完成下方的淘宝人机验证，完成后点击右上角「验证完成，同步」"
            } else {
                "请用手机号验证码或淘宝账号登录，完成后将自动提取登录态"
            }
        )
    }
    var delivered by remember { mutableStateOf(false) }

    fun harvestTaobaoCookies(): Map<String, String> {
        val cm = CookieManager.getInstance()
        cm.flush()
        val merged = linkedMapOf<String, String>()
        for (domain in CainiaoMtopClient.COOKIE_DOMAINS) {
            val raw = cm.getCookie(domain).orEmpty()
            if (raw.isBlank()) continue
            raw.split(';').forEach { pair ->
                val idx = pair.indexOf('=')
                if (idx > 0) {
                    val k = pair.substring(0, idx).trim()
                    val v = pair.substring(idx + 1).trim()
                    if (k.isNotEmpty() && v.isNotEmpty()) merged[k] = v
                }
            }
        }
        return merged
    }

    fun tryDeliver(manual: Boolean, currentUrl: String = "") {
        if (delivered) return
        val cookies = harvestTaobaoCookies()
        val hasLoginAuth = !cookies["cookie2"].isNullOrBlank() ||
            !cookies["unb"].isNullOrBlank() ||
            !cookies["sgcookie"].isNullOrBlank()
        val leftLoginPage = currentUrl.isNotBlank() &&
            !currentUrl.contains("login.m.taobao.com", ignoreCase = true) &&
            !currentUrl.contains("login.taobao.com", ignoreCase = true)
        val hasCaptchaClear = isCaptchaMode &&
            !cookies["x5sec"].isNullOrBlank() &&
            !currentUrl.contains("punish", ignoreCase = true) &&
            !currentUrl.contains("_____tmd_____", ignoreCase = true)

        if ((!isCaptchaMode && hasLoginAuth && (leftLoginPage || manual)) ||
            hasCaptchaClear ||
            (manual && (cookies.isNotEmpty() || isCaptchaMode))
        ) {
            delivered = true
            onCookiesCaptured(cookies)
        } else if (manual) {
            tip = "尚未检测到有效登录态，请先完成页面操作后再点右侧按钮"
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            color = Canvas,
        ) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Surface)
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "← 返回",
                        style = TextItem,
                        color = InkSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = if (isCaptchaMode) "淘宝人机验证" else "淘宝网页登录",
                        style = TextTitle,
                        color = InkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (isCaptchaMode) "验证完成，重连" else "已登录，同步",
                        style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                        color = SemanticBlue,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(NextCourseFill)
                            .clickable { tryDeliver(manual = true) }
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                    )
                }

                if (progress in 1..99) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        color = SemanticBlue,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                Text(
                    text = tip,
                    style = TextCaption,
                    color = InkSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(SurfaceMuted)
                        .padding(horizontal = 14.dp, vertical = 6.dp),
                )
                HorizontalDivider(color = DividerLine)

                AndroidView(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    factory = { ctx ->
                        WebView(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT,
                            )
                            CookieManager.getInstance().setAcceptCookie(true)
                            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.useWideViewPort = true
                            settings.loadWithOverviewMode = true
                            settings.userAgentString = CainiaoMtopClient.MOBILE_UA

                            webChromeClient = object : WebChromeClient() {
                                override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                    progress = newProgress
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?,
                                ): Boolean {
                                    val url = request?.url?.toString().orEmpty()
                                    if (!url.startsWith("http://") && !url.startsWith("https://")) {
                                        // 拦截自定义 scheme，避免 ERR_UNKNOWN_URL_SCHEME 白屏
                                        return true
                                    }
                                    return false
                                }

                                override fun onPageFinished(view: WebView?, url: String?) {
                                    super.onPageFinished(view, url)
                                    val u = url.orEmpty()
                                    tryDeliver(manual = false, currentUrl = u)
                                }
                            }
                            loadUrl(initialUrl)
                        }
                    },
                )
            }
        }
    }
}

/**
 * 免登录单号查物流轨迹弹窗：
 * 调用 `mtop.cainiao.logisticsdetail.packages.pid.orderCode.mailNo.get` 实时查询。
 */
@Composable
fun MailNoTrackDialog(
    initialMailNo: String = "",
    client: CainiaoMtopClient,
    onNeedCaptcha: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var mailNo by remember { mutableStateOf(initialMailNo.trim()) }
    var phoneTail by remember { mutableStateOf("") }
    var querying by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var result by remember { mutableStateOf<LogisticsQueryResult?>(null) }

    fun executeQuery() {
        val clean = mailNo.trim()
        if (clean.isBlank()) {
            errorMsg = "请先输入或粘贴快递单号"
            return
        }
        scope.launch {
            querying = true
            errorMsg = null
            val res = client.queryLogisticsByMailNo(clean, phoneTail)
            querying = false
            res.onSuccess {
                result = it
                if (it.traces.isEmpty() && it.statusDesc.isBlank()) {
                    errorMsg = "暂未查到该单号的公开物流轨迹，可填写收件人手机号后 4 位再试"
                }
            }.onFailure { err ->
                when (err) {
                    is MtopNeedCaptchaException -> {
                        errorMsg = "触发人机验证，请完成验证后再试"
                        onNeedCaptcha(err.verifyUrl)
                    }
                    else -> errorMsg = err.message ?: "查询失败，请确认单号是否正确"
                }
            }
        }
    }

    LaunchedEffect(initialMailNo) {
        if (initialMailNo.isNotBlank()) {
            executeQuery()
        }
    }

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(RadiusPanel),
            color = Surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = 18.dp, vertical = 18.dp)
                    .heightIn(max = 600.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "单号查物流（免登录）",
                        style = TextTitle,
                        color = InkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onDismiss) {
                        Text("关闭", style = TextBodySmall, color = InkTertiary)
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = mailNo,
                        onValueChange = { mailNo = it },
                        label = { Text("快递单号", style = TextCaption) },
                        placeholder = { Text("如 SF12345 / YT98765", style = TextCaption) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SemanticBlue,
                            unfocusedBorderColor = DividerLine,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = cm?.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()?.trim().orEmpty()
                            val extracted = Regex("""[A-Za-z0-9]{10,24}""").find(clip)?.value ?: clip
                            if (extracted.isNotBlank()) {
                                mailNo = extracted
                            } else {
                                Toast.makeText(context, "剪贴板为空", Toast.LENGTH_SHORT).show()
                            }
                        },
                    ) {
                        Text("粘贴", style = TextCaption)
                    }
                }

                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = phoneTail,
                        onValueChange = { s -> phoneTail = s.filter { it.isDigit() }.take(4) },
                        label = { Text("手机后4位（顺丰等可选）", style = TextCaption) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = SemanticBlue,
                            unfocusedBorderColor = DividerLine,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        enabled = !querying,
                        onClick = ::executeQuery,
                    ) {
                        Text(if (querying) "查询中…" else "查询", style = TextBodySmall)
                    }
                }

                errorMsg?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(err, style = TextCaption, color = ErrorRed)
                }

                result?.let { res ->
                    Spacer(Modifier.height(12.dp))
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(RadiusCard))
                            .background(NextCourseFill)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = res.cpName,
                                style = TextItem.copy(fontWeight = FontWeight.Bold),
                                color = InkPrimary,
                            )
                            if (res.statusDesc.isNotBlank()) {
                                Text(
                                    text = res.statusDesc,
                                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                                    color = SemanticBlue,
                                )
                            }
                        }
                        if (res.authCode.isNotBlank() || res.stationName.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = buildString {
                                    if (res.authCode.isNotBlank()) append("取件码：${res.authCode}")
                                    if (res.stationName.isNotBlank()) {
                                        if (isNotEmpty()) append(" · ")
                                        append(res.stationName)
                                    }
                                },
                                style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                                color = Color(0xFF059669),
                            )
                        }
                    }

                    if (res.traces.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f, fill = false)
                                .verticalScroll(rememberScrollState()),
                        ) {
                            res.traces.forEachIndexed { idx, node ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.Top,
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .padding(top = 5.dp)
                                            .size(8.dp)
                                            .clip(CircleShape)
                                            .background(if (idx == 0) SemanticBlue else InkTertiary.copy(alpha = 0.45f)),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column(Modifier.weight(1f)) {
                                        if (node.time.isNotBlank()) {
                                            Text(
                                                text = node.time,
                                                style = TextCaption,
                                                color = if (idx == 0) SemanticBlue else InkTertiary,
                                            )
                                        }
                                        Text(
                                            text = node.desc,
                                            style = TextBodySmall,
                                            color = if (idx == 0) InkPrimary else InkSecondary,
                                            maxLines = 4,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                if (idx < res.traces.lastIndex) {
                                    HorizontalDivider(color = RowLine, modifier = Modifier.padding(start = 18.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
