package com.zhou.kebiao.update

import android.content.Intent
import android.net.Uri
import android.widget.Toast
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhou.kebiao.ui.theme.Coral
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.size
import androidx.compose.animation.animateContentSize
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBody
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.io.File

/**
 * 应用内更新弹窗：
 * - 展示新版本号、体积与更新说明；
 * - 支持切换「国内加速优先 / GitHub 直连」（下载失败自动回退另一线路）；
 * - 实时下载进度条 + APK 魔数与 SHA-256 校验；
 * - 兼容 Android 8.0+「允许安装未知应用」权限引导，点一次即原地覆盖升级。
 */
@Composable
fun AppUpdateDialog(
    info: AppReleaseInfo,
    onIgnoreVersion: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember { AppUpdater.installedVersionName(context) }

    var preferMirror by remember { mutableStateOf(true) }
    var downloading by remember { mutableStateOf(false) }
    var downloadedBytes by remember { mutableLongStateOf(0L) }
    var totalBytes by remember { mutableLongStateOf(info.apkSizeBytes) }
    var progress by remember { mutableFloatStateOf(0f) }
    var readyApk by remember { mutableStateOf<File?>(null) }
    var needInstallPermission by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    fun tryInstall(file: File) {
        if (!AppUpdater.canInstallPackages(context)) {
            needInstallPermission = true
            AppUpdater.openUnknownSourcesSettings(context)
            Toast.makeText(
                context,
                "请先开启「允许来自此来源的应用」，返回后再点「立即安装」",
                Toast.LENGTH_LONG,
            ).show()
            return
        }
        needInstallPermission = false
        val launched = AppUpdater.launchApkInstaller(context, file)
        if (!launched) {
            errorMsg = "未能调起系统安装器，请尝试「浏览器下载」手动安装"
        }
    }

    fun startDownload() {
        if (downloading) return
        errorMsg = null
        needInstallPermission = false
        downloadedBytes = 0L
        totalBytes = info.apkSizeBytes
        progress = 0f
        readyApk = null

        downloadJob = scope.launch {
            downloading = true
            val res = AppUpdater.downloadApk(
                context = context,
                info = info,
                preferMirror = preferMirror,
                onProgress = { got, total ->
                    downloadedBytes = got
                    if (total > 0L) {
                        totalBytes = total
                        progress = (got.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    }
                },
            )
            downloading = false
            res.onSuccess { file ->
                readyApk = file
                progress = 1f
                tryInstall(file)
            }.onFailure { err ->
                errorMsg = err.message ?: "下载失败，可切换线路或点击「浏览器下载」"
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!downloading) onDismiss() },
        properties = DialogProperties(dismissOnBackPress = !downloading, dismissOnClickOutside = !downloading),
    ) {
        Surface(
            shape = RoundedCornerShape(RadiusPanel),
            color = Surface,
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 18.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "发现新版本 v${info.versionName}",
                        style = TextTitle,
                        color = InkPrimary,
                        modifier = Modifier.weight(1f),
                    )
                    val sizeText = AppUpdater.formatBytes(info.apkSizeBytes)
                    if (sizeText.isNotBlank()) {
                        Text(
                            text = sizeText,
                            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                            color = SemanticBlue,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(NextCourseFill)
                                .padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                }

                Spacer(Modifier.height(4.dp))
                Text(
                    text = "当前版本 v$currentVersion · 来源 GitHub (${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO})",
                    style = TextCaption,
                    color = InkTertiary,
                )

                Spacer(Modifier.height(12.dp))
                // 结构化展示：分类标签 + 摘要优先 + 详情可展开
                ReleaseNotesView(
                    raw = info.changelog,
                    maxCollapsedHeight = 260.dp,
                )

                Spacer(Modifier.height(12.dp))
                // 下载线路切换（国内校园网推荐加速优先，失败也会自动回退直连）
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    RouteChoicePill(
                        label = "国内加速优先",
                        selected = preferMirror,
                        enabled = !downloading,
                        modifier = Modifier.weight(1f),
                        onClick = { preferMirror = true },
                    )
                    RouteChoicePill(
                        label = "GitHub 直连",
                        selected = !preferMirror,
                        enabled = !downloading,
                        modifier = Modifier.weight(1f),
                        onClick = { preferMirror = false },
                    )
                }

                if (downloading) {
                    Spacer(Modifier.height(12.dp))
                    if (totalBytes > 0L) {
                        LinearProgressIndicator(
                            progress = { progress },
                            color = SemanticBlue,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                        )
                    } else {
                        LinearProgressIndicator(
                            color = SemanticBlue,
                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(4.dp)),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    val pct = (progress * 100f).toInt()
                    val statusLine = if (totalBytes > 0L) {
                        "正在下载：${AppUpdater.formatBytes(downloadedBytes)} / ${AppUpdater.formatBytes(totalBytes)} ($pct%)"
                    } else {
                        "正在下载：${AppUpdater.formatBytes(downloadedBytes)}"
                    }
                    Text(statusLine, style = TextCaption, color = SemanticBlue)
                }

                if (readyApk != null && !downloading) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        text = if (needInstallPermission) {
                            "安装包已校验就绪：请先在系统设置开启允许安装，返回后点「立即安装」"
                        } else {
                            "✓ 安装包已下载并校验通过，可直接覆盖升级（保留全部数据）"
                        },
                        style = TextCaption.copy(fontWeight = FontWeight.Medium),
                        color = if (needInstallPermission) SemanticBlue else Color(0xFF059669),
                    )
                }

                errorMsg?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(err, style = TextCaption, color = ErrorRed)
                }

                Spacer(Modifier.height(14.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val file = readyApk
                    when {
                        downloading -> {
                            OutlinedButton(
                                onClick = {
                                    downloadJob?.cancel()
                                    downloading = false
                                    errorMsg = "已取消下载"
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("取消下载", style = TextItem, color = InkSecondary)
                            }
                        }
                        file != null && file.exists() -> {
                            Button(
                                onClick = { tryInstall(file) },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text("立即安装更新", style = TextItem)
                            }
                        }
                        else -> {
                            OutlinedButton(
                                onClick = {
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(info.htmlUrl))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        )
                                    }
                                },
                                modifier = Modifier.weight(0.9f),
                            ) {
                                Text("浏览器下载", style = TextBodySmall)
                            }
                            Button(
                                onClick = ::startDownload,
                                modifier = Modifier.weight(1.1f),
                            ) {
                                Text("立即更新", style = TextItem)
                            }
                        }
                    }
                }

                if (!downloading) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        TextButton(onClick = onIgnoreVersion) {
                            Text("暂不提醒此版本", style = TextCaption, color = InkTertiary)
                        }
                        TextButton(onClick = onDismiss) {
                            Text("稍后再说", style = TextBodySmall, color = InkSecondary)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RouteChoicePill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) NextCourseFill else SurfaceMuted)
            .border(
                width = 1.dp,
                color = if (selected) SemanticBlue.copy(alpha = 0.6f) else DividerLine,
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = if (selected) SemanticBlue else InkSecondary,
        )
    }
}

/**
 * 更新说明的结构化展示。
 *
 * 设计目标（用户反馈驱动）：
 *  1. **突出重点**：按「新增 / 修复 / 改进 / 提示」分类，用彩色标签区分，
 *     不再把一整段 Markdown 糊在文本框里。
 *  2. **控制篇幅**：默认只展示每类的前若干条并限制高度，超出部分点「展开全部」。
 *  3. **去噪**：表格、分隔线、徽章图片、行内代码标记在解析阶段已剔除。
 */
@Composable
private fun ReleaseNotesView(
    raw: String,
    maxCollapsedHeight: androidx.compose.ui.unit.Dp,
) {
    val parsed = remember(raw) { ReleaseNotesParser.parse(raw) }
    var expanded by remember(raw) { mutableStateOf(false) }

    if (parsed.isEmpty) {
        // 解析不出结构时也不要甩原始 Markdown：退到净化后的纯文本
        val plain = remember(raw) { ReleaseNotesParser.fallbackPlainText(raw) }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(RadiusCard))
                .background(SurfaceMuted)
                .padding(12.dp),
        ) {
            Text(
                text = plain.ifBlank { "包含功能增强与体验优化" },
                style = TextBodySmall,
                color = InkSecondary,
            )
        }
        return
    }

    // 分类汇总：只列出本次真正出现过的类别，避免空标签占位
    val stats = remember(parsed) {
        ReleaseNotesParser.Kind.entries.mapNotNull { k ->
            val n = parsed.sections.sumOf { s -> s.items.count { it.kind == k } }
            if (n > 0) k to n else null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RadiusCard))
            .background(SurfaceMuted)
            .padding(12.dp),
    ) {
        // ---- 顶部摘要标签 ----
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            stats.forEach { (kind, count) -> KindPill(kind, count) }
        }

        if (parsed.intro.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = parsed.intro,
                style = TextBodySmall,
                color = InkSecondary,
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(Modifier.height(10.dp))

        // ---- 分段列表 ----
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (expanded) Modifier
                    else Modifier.heightIn(max = maxCollapsedHeight)
                )
                .verticalScroll(rememberScrollState())
                .animateContentSize(),
        ) {
            parsed.sections.forEachIndexed { index, section ->
                if (index > 0) Spacer(Modifier.height(10.dp))
                Text(
                    text = section.title,
                    style = TextItem.copy(fontSize = 13.sp),
                    color = InkPrimary,
                )
                Spacer(Modifier.height(4.dp))
                section.items.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Box(
                            Modifier
                                .padding(top = 6.dp)
                                .size(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(kindColor(item.kind)),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = item.text,
                            style = TextCaption.copy(fontSize = 12.sp, lineHeight = 17.sp),
                            color = InkSecondary,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }

        // ---- 展开/收起 ----
        val needsToggle = parsed.itemCount > 4 || parsed.sections.size > 1
        if (needsToggle) {
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (expanded) "收起" else "展开全部（共 ${parsed.itemCount} 条）",
                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                color = SemanticBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun KindPill(kind: ReleaseNotesParser.Kind, count: Int) {
    val color = kindColor(kind)
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(color.copy(alpha = 0.14f))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    ) {
        Text(
            text = "${kindLabel(kind)} $count",
            style = TextCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.SemiBold),
            color = color,
        )
    }
}

private fun kindLabel(kind: ReleaseNotesParser.Kind): String = when (kind) {
    ReleaseNotesParser.Kind.ADDED -> "新增"
    ReleaseNotesParser.Kind.FIXED -> "修复"
    ReleaseNotesParser.Kind.IMPROVED -> "改进"
    ReleaseNotesParser.Kind.NOTICE -> "提示"
    ReleaseNotesParser.Kind.OTHER -> "其它"
}

private fun kindColor(kind: ReleaseNotesParser.Kind): Color = when (kind) {
    ReleaseNotesParser.Kind.ADDED -> SemanticBlue
    ReleaseNotesParser.Kind.FIXED -> Coral
    ReleaseNotesParser.Kind.IMPROVED -> Color(0xFF0D9488)
    ReleaseNotesParser.Kind.NOTICE -> Color(0xFFB45309)
    ReleaseNotesParser.Kind.OTHER -> InkTertiary
}
