package com.zhou.kebiao.chaoxing

import android.annotation.SuppressLint
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem

/**
 * 学习通内置网页登录（支持手机号、短信验证码、单位机构账号、扫码及滑块验证；不存明文密码）。
 * 登录成功跳转至 i.chaoxing.com 后自动提取会话 Cookie 返回给原生 HTTP 客户端长期复用。
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ChaoxingWebLoginScreen(
    onCookiesCaptured: (Map<String, String>) -> Unit,
    onClose: () -> Unit,
) {
    var progress by remember { mutableIntStateOf(0) }
    var tip by remember { mutableStateOf("请用手机号/密码、短信或机构账号登录，完成后将自动同步") }
    var delivered by remember { mutableStateOf(false) }

    fun harvestCookies(): Map<String, String> {
        val cm = CookieManager.getInstance()
        cm.flush()
        val merged = linkedMapOf<String, String>()
        for (domain in ChaoxingApi.COOKIE_DOMAINS) {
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
        return ChaoxingApi.filterPersistableCookies(merged)
    }

    fun tryDeliver(manual: Boolean) {
        if (delivered) return
        val cookies = harvestCookies()
        val hasAuth = cookies.containsKey("UID") ||
            cookies.containsKey("_uid") ||
            cookies.containsKey("uf") ||
            cookies.containsKey("vc3")
        if (hasAuth || (manual && cookies.isNotEmpty())) {
            delivered = true
            onCookiesCaptured(cookies)
        } else if (manual) {
            tip = "还没检测到登录成功，请先在下方完成学习通登录再点「已登录，提取」"
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "关闭",
                style = TextBodySmall,
                color = InkSecondary,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .clickable(onClick = onClose)
                    .padding(horizontal = 8.dp, vertical = 5.dp),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "登录超星学习通",
                style = TextItem.copy(fontWeight = FontWeight.Bold),
                color = InkPrimary,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "已登录，提取",
                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                color = SemanticBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(NextCourseFill)
                    .clickable { tryDeliver(manual = true) }
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }

        if (progress in 1..99) {
            LinearProgressIndicator(
                progress = { progress / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = SemanticBlue,
            )
        }

        Text(
            text = tip,
            style = TextCaption,
            color = InkTertiary,
            modifier = Modifier
                .fillMaxWidth()
                .background(Surface)
                .padding(horizontal = 16.dp, vertical = 6.dp),
        )
        HorizontalDivider(color = DividerLine, thickness = 0.6.dp)

        AndroidView(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            factory = { ctx ->
                CookieManager.getInstance().setAcceptCookie(true)
                WebView(ctx).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.useWideViewPort = true
                    settings.loadWithOverviewMode = true
                    settings.setSupportZoom(true)
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    // 去掉 "; wv" 标记，确保超星登录页和滑块验证正常渲染
                    settings.userAgentString = settings.userAgentString.replace("; wv", "")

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
                            return !(url.startsWith("http://") || url.startsWith("https://"))
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            super.onPageFinished(view, url)
                            val u = url.orEmpty()
                            if (u.contains("i.chaoxing.com") && !u.contains("passport2.chaoxing.com/login")) {
                                tip = "已检测到登录成功，正在提取学习通会话…"
                                tryDeliver(manual = false)
                            }
                        }
                    }
                    loadUrl(ChaoxingApi.URL_LOGIN_PAGE)
                }
            },
        )
    }
}
