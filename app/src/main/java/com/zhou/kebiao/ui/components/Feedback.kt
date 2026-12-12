package com.zhou.kebiao.ui.components

import androidx.compose.foundation.background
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Space12
import com.zhou.kebiao.ui.theme.Space16
import com.zhou.kebiao.ui.theme.Space8
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBody
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem

/**
 * 统一反馈组件（C）。
 *
 * ## 为什么需要
 * 全项目原有 **61 处 `Toast.makeText`**：
 *  - 一闪而过、无法重试
 *  - 会挡住底部悬浮玻璃栏
 *  - 失败时直接把 `it.message` 丢给用户，出现 "HTTP 500" / "java.net.SocketTimeoutException"
 *
 * 这里提供三件套：加载态、错误态、空态。
 * 统一插在各列表页，让"数据在干什么"始终可见且可操作。
 */

/**
 * 错误分类：把异常翻译成人话。
 *
 * 分界线是"用户能不能自己解决"：
 *  - 断网/超时 → 让用户检查网络
 *  - 登录失效 → 让用户重新登录
 *  - 服务端错误 → 让用户稍后重试
 *  - 解析失败 → 说明数据格式问题，不要暴露堆栈
 */
fun describeError(t: Throwable): String {
    val msg = t.message.orEmpty()
    val name = t::class.simpleName.orEmpty()
    return when {
        msg.contains("timeout", true) || msg.contains("timed out", true) || name.contains("Timeout") ->
            "网络超时，请检查网络后重试"
        msg.contains("UnknownHost", true) || msg.contains("Unable to resolve", true) ->
            "无法连接到服务器，请检查网络"
        msg.contains("SSL", true) || msg.contains("certificate", true) ->
            "安全连接失败，请检查系统时间或网络环境"
        msg.contains("401") || msg.contains("未登录", true) || msg.contains("登录已", true) ->
            "登录状态已失效，请重新登录"
        msg.contains("403") -> "没有访问权限，请重新登录后再试"
        msg.contains("404") -> "请求的内容不存在"
        msg.contains("429") -> "操作过于频繁，请稍后再试"
        msg.contains("HTTP 5") || msg.contains("服务器", true) ->
            "服务器暂时不可用，请稍后再试"
        msg.contains("JSON", true) || msg.contains("parse", true) || msg.contains("解析", true) ->
            "数据格式异常，可能来自对方接口变更"
        msg.isBlank() -> "操作失败，请稍后重试"
        // 兜底也不直接甩原始异常文案：截断并加引导
        else -> msg.take(80)
    }
}

/**
 * 错误态：图标 + 一句人话 + 可选重试。
 *
 * 用在列表/页面的主体位置（不是浮层），让错误占据"内容位"而不是一闪而过。
 */
@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    retryLabel: String = "重试",
    onRetry: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .size(44.dp)
                .clip(CircleShape)
                .background(Coral.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Text("!", style = TextItem.copy(fontSize = 20.sp), color = Coral)
        }
        Spacer(Modifier.height(Space12))
        Text(
            text = message,
            style = TextBodySmall,
            color = InkSecondary,
            textAlign = TextAlign.Center,
        )
        if (onRetry != null) {
            Spacer(Modifier.height(Space12))
            Box(
                Modifier
                    .clip(RoundedCornerShape(RadiusCard))
                    .background(SemanticBlue)
                    .bouncyClick(onClick = onRetry)
                    .padding(horizontal = 20.dp, vertical = 9.dp),
            ) {
                Text(retryLabel, style = TextItem, color = Color.White)
            }
        }
    }
}

/**
 * 空态：图标位 + 标题 + 引导文案 + 可选操作。
 *
 * 替代散落各处的"暂无 / 没有 / 空"——统一语气与间距。
 */
@Composable
fun EmptyState(
    title: String,
    modifier: Modifier = Modifier,
    hint: String = "",
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Space16),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = TextItem, color = InkPrimary)
        if (hint.isNotBlank()) {
            Spacer(Modifier.height(Space8))
            Text(
                text = hint,
                style = TextCaption,
                color = InkTertiary,
                textAlign = TextAlign.Center,
            )
        }
        if (onAction != null && actionLabel.isNotBlank()) {
            Spacer(Modifier.height(Space12))
            Box(
                Modifier
                    .clip(RoundedCornerShape(RadiusCard))
                    .background(SurfaceMuted)
                    .bouncyClick(onClick = onAction)
                    .padding(horizontal = 18.dp, vertical = 9.dp),
            ) {
                Text(actionLabel, style = TextItem, color = SemanticBlue)
            }
        }
    }
}

/**
 * 加载态：骨架条 + 一句说明。
 *
 * 用骨架而不是转圈：骨架能暗示"将要出现什么"，
 * 转圈只说明"在等"，且快速返回时会闪一下。
 */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    message: String = "正在加载…",
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(Space16),
        verticalArrangement = Arrangement.spacedBy(Space8),
    ) {
        repeat(3) { i ->
            Box(
                Modifier
                    .fillMaxWidth(if (i == 2) 0.6f else 1f)
                    .height(14.dp)
                    .clip(RoundedCornerShape(7.dp))
                    .background(SurfaceMuted),
            )
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(
                Modifier.size(13.dp),
                color = SemanticBlue,
                strokeWidth = 1.6.dp,
            )
            Spacer(Modifier.width(6.dp))
            Text(message, style = TextCaption, color = InkTertiary)
        }
    }
}

/**
 * 页面级提示条（不是 Toast）：用于"当前无网络"这类持久状态。
 *
 * 与 Toast 的区别：它是**持续性**的，用户随时能看到；Toast 会自己消失。
 */
@Composable
fun InlineNotice(
    text: String,
    modifier: Modifier = Modifier,
    tone: NoticeTone = NoticeTone.Warning,
    actionLabel: String = "",
    onAction: (() -> Unit)? = null,
) {
    val bg = when (tone) {
        NoticeTone.Warning -> Coral.copy(alpha = 0.10f)
        NoticeTone.Info -> SemanticBlue.copy(alpha = 0.10f)
    }
    val fg = when (tone) {
        NoticeTone.Warning -> Coral
        NoticeTone.Info -> SemanticBlue
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(bg)
            .padding(horizontal = Space12, vertical = Space8),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text, style = TextCaption, color = fg, modifier = Modifier.weight(1f))
        if (onAction != null && actionLabel.isNotBlank()) {
            Text(
                text = actionLabel,
                style = TextCaption.copy(fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                color = fg,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .bouncyClick(onClick = onAction)
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
        }
    }
}

enum class NoticeTone { Warning, Info }