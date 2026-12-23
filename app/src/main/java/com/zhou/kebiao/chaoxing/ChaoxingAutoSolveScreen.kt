package com.zhou.kebiao.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBody
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle

/**
 * 自动答题进度页（第八步 v2）。
 *
 * 相对初版的纠错：
 * - 初版在"求解"阶段就自动交卷，「确认交卷」按钮是假的。现在必须由用户点确认。
 * - 初版把失败统一显示成「兜底」，看不出原因。现在逐题显示失败原因。
 * - 未解出的题不再被编造成 A，而是留空并在顶部醒目提示。
 */
data class AutoSolveUi(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val current: ChaoxingAutoSolve.QuestionSolve? = null,
    val solved: List<ChaoxingAutoSolve.QuestionSolve> = emptyList(),
    val result: ChaoxingAutoSolve.SolveResult? = null,
    val error: String? = null,
    /** 求解已完成、等待用户确认交卷 */
    val solvedReady: Boolean = false,
    val submitting: Boolean = false,
    val submitted: Boolean = false,
) {
    val answeredCount: Int get() = solved.count { it.answered }
    val unansweredCount: Int get() = solved.count { !it.answered }
}

@Composable
fun ChaoxingAutoSolveScreen(
    session: WorkSession,
    ui: AutoSolveUi,
    onSolve: () -> Unit,
    onSubmit: () -> Unit,
    onRedo: () -> Unit,
    onClose: () -> Unit,
    onOpenAiSettings: () -> Unit,
    onClearBank: () -> Unit = {},
    /** 用于加载题干图片（带登录态） */
    cookies: Map<String, String> = emptyMap(),
) {
    val total = if (ui.total > 0) ui.total else session.questions.size
    val progress = if (total == 0) 0f else ui.done.toFloat() / total

    Column(Modifier.fillMaxSize().background(SurfaceMuted)) {
        // ---------- 顶栏 ----------
        Column(Modifier.fillMaxWidth().background(Surface).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .bouncyClick(onClick = onClose)
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                ) {
                    Text("‹ 返回", style = TextItem, color = SemanticBlue)
                }
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        session.title.ifBlank { "作业" },
                        style = TextTitle, color = InkPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("共 $total 题", style = TextCaption, color = InkTertiary)
                Spacer(Modifier.width(10.dp))
                // 计数口径：running 时 done 是"已处理进度"；结束后必须用 solved 的
                // answeredCount 才与下方「失败 N」对得上（否则 10 题会显示成 10+1）。
                if (ui.running) {
                    Text("进行中 ${ui.done}/$total", style = TextCaption, color = SemanticBlue)
                } else {
                    Text("已解 ${ui.answeredCount}", style = TextCaption, color = SemanticBlue)
                    if (ui.unansweredCount > 0) {
                        Spacer(Modifier.width(10.dp))
                        Text("失败 ${ui.unansweredCount}", style = TextCaption, color = Coral)
                    }
                }
                Spacer(Modifier.weight(1f))
                // 版本号直接显示在界面上：避免"装了新包但看起来没变化"的排查黑洞
                Text(
                    "v${com.zhou.kebiao.BuildConfig.VERSION_NAME}",
                    style = TextCaption.copy(fontSize = 10.sp),
                    color = InkTertiary,
                )
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = SemanticBlue,
                trackColor = DividerLine,
            )
        }

        // ---------- 结果摘要 ----------
        ui.result?.takeIf { ui.submitted }?.let { r -> ResultSummary(r) }

        // ---------- 预演核对提示（求解完成、未提交）----------
        if (ui.solvedReady && !ui.submitted) {
            val usable = ui.answeredCount
            val ratio = if (ui.total == 0) 0f else usable.toFloat() / ui.total
            val blocked = ratio < ChaoxingAutoSolve.SolveResult.MIN_SUCCESS_RATIO
            Box(
                Modifier
                    .fillMaxWidth()
                    .background(if (blocked) Coral.copy(alpha = 0.14f) else NextCourseFill)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Column {
                    Text(
                        if (blocked) {
                            "求解成功率 ${(ratio * 100).toInt()}%，低于 50%，已禁止交卷"
                        } else {
                            "求解完成：${usable}/${ui.total} 题有答案，请核对后再交卷"
                        },
                        style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                        color = if (blocked) Coral else SemanticBlue,
                    )
                    if (blocked) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "向下滑看每题的红字原因（多为取图失败/模型不支持图片/Key 错误）。" +
                                "修好后点「重新求解」。",
                            style = TextCaption,
                            color = Coral,
                        )
                    }
                }
            }
        }

        // ---------- 题目列表 ----------
        val list = ui.solved
        if (list.isEmpty() && !ui.running) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("尚未开始", style = TextBody, color = InkTertiary)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "将自动求解 ${session.questions.size} 题，命中本地答案库的题不消耗额度",
                        style = TextCaption, color = InkTertiary,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "求解完成后需要你点「确认交卷」才会提交",
                        style = TextCaption, color = InkTertiary,
                    )
                }
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(list, key = { it.qid }) { s -> SolveRow(s, session, cookies) }
            }
        }

        ui.error?.let { err ->
            Box(Modifier.fillMaxWidth().background(Coral.copy(alpha = 0.12f)).padding(14.dp)) {
                Text(err, style = TextBodySmall, color = Coral)
            }
        }

        // ---------- 底部操作 ----------
        /*
         * 缓存提示必须独占一行放在按钮行「上面」。
         * 之前它和两个按钮挤在同一个 Row 里，被 `weight(1f)` 的按钮挤成窄条，
         * 文字竖排到屏幕边缘（真机截图右侧那一列竖字就是它）。
         */
        Column(
            Modifier.fillMaxWidth().background(Surface).padding(horizontal = 12.dp, vertical = 10.dp),
        ) {
        if (ui.cacheCount > 0 && !ui.running) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "本次有 ${ui.cacheCount} 题来自本地缓存。若怀疑缓存已被污染，可清空后重解。",
                    style = TextCaption,
                    color = InkTertiary,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    "清空并重解",
                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                    color = Coral,
                    modifier = Modifier
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                        .clickable(onClick = onClearBank),
                )
            }
            Spacer(Modifier.height(8.dp))
        }
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            when {
                ui.submitted -> {
                    ActionButton("重做刷分", enabled = !ui.running, weight = 0.5f, onClick = onRedo)
                    ActionButton("返回", enabled = true, weight = 0.5f, filled = false, onClick = onClose)
                }
                ui.solvedReady -> {
                    val ratio = if (ui.total == 0) 0f else ui.answeredCount.toFloat() / ui.total
                    val blocked = ratio < ChaoxingAutoSolve.SolveResult.MIN_SUCCESS_RATIO
                    // 必须显式确认，绝不再自动提交；成功率不足时按钮直接禁用
                    ActionButton(
                        when {
                            ui.submitting -> "提交中…"
                            blocked -> "成功率过低，禁止交卷"
                            else -> "确认交卷（${ui.answeredCount}/${ui.total}）"
                        },
                        enabled = !ui.submitting && !blocked, weight = 1f, onClick = onSubmit,
                    )
                    ActionButton("重新求解", enabled = !ui.submitting, weight = 0.55f, filled = false, onClick = onSolve)
                }
                else -> {
                    ActionButton(
                        if (ui.running) "求解中…" else "开始自动答题",
                        enabled = !ui.running, weight = 1f, onClick = onSolve, showSpinner = ui.running,
                    )
                    ActionButton("AI 设置", enabled = !ui.running, weight = 0.5f, filled = false, onClick = onOpenAiSettings)
                }
            }
        }
        }
    }
}

/** 缓存命中题数，供 UI 显示提示 */
private val AutoSolveUi.cacheCount: Int
    get() = solved.count { it.source == ChaoxingAutoSolve.Source.CACHE }

@Composable
private fun RowScope.ActionButton(
    label: String,
    enabled: Boolean,
    weight: Float,
    filled: Boolean = true,
    showSpinner: Boolean = false,
    onClick: () -> Unit,
) {
    val bg = when {
        !enabled -> DividerLine
        filled -> SemanticBlue
        else -> SurfaceMuted
    }
    val fg = when {
        !enabled -> InkTertiary
        filled -> Color.White
        else -> InkPrimary
    }
    Box(
        Modifier
            .weight(weight)
            .clip(RoundedCornerShape(RadiusCard))
            .background(bg)
            .bouncyClick(enabled = enabled, onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (showSpinner) {
                CircularProgressIndicator(Modifier.size(13.dp), color = fg, strokeWidth = 2.dp)
                Spacer(Modifier.width(6.dp))
            }
            Text(label, style = TextItem, color = fg, maxLines = 1)
        }
    }
}

@Composable
private fun ResultSummary(r: ChaoxingAutoSolve.SolveResult) {
    Column(Modifier.fillMaxWidth().background(NextCourseFill).padding(horizontal = 16.dp, vertical = 12.dp)) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                r.score.ifBlank { "—" },
                style = TextTitle.copy(fontSize = 30.sp, fontWeight = FontWeight.Bold),
                color = SemanticBlue,
            )
            if (r.fullScore.isNotBlank()) {
                Spacer(Modifier.width(3.dp))
                Text("/ ${r.fullScore}", style = TextCaption, color = InkTertiary)
            }
            Spacer(Modifier.width(12.dp))
            Text(r.message, style = TextCaption, color = InkTertiary)
        }
        Spacer(Modifier.height(4.dp))
        val bits = buildList {
            add("共 ${r.totalCount} 题")
            add("错 ${r.wrongCount}")
            if (r.cacheCount > 0) add("缓存 ${r.cacheCount}")
            if (r.aiCount > 0) add("AI ${r.aiCount}")
            if (r.unansweredCount > 0) add("未答 ${r.unansweredCount}")
            if (r.redoRounds > 0) add("已重做 ${r.redoRounds} 轮")
            if (r.lowConfidence.isNotEmpty()) add("低置信 ${r.lowConfidence.size}")
        }
        Text(bits.joinToString(" · "), style = TextCaption, color = InkSecondary)
    }
}

@Composable
private fun SolveRow(
    s: ChaoxingAutoSolve.QuestionSolve,
    session: WorkSession,
    cookies: Map<String, String> = emptyMap(),
) {
    val q = session.questions.firstOrNull { it.qid == s.qid }
    val (label, color) = when {
        !s.answered -> "未答" to Coral
        s.wrong -> "错" to Coral
        s.source == ChaoxingAutoSolve.Source.CACHE -> "缓存" to SemanticBlue
        else -> "AI" to SemanticBlue
    }
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("${s.order}", style = TextCaption.copy(fontWeight = FontWeight.SemiBold), color = InkTertiary)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                val stem = q?.stemText?.takeIf { it.isNotBlank() }
                val hasImg = q?.stemImages?.isNotEmpty() == true
                if (stem != null) {
                    Text(
                        stem,
                        style = TextBodySmall,
                        color = InkSecondary,
                        maxLines = 4, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (hasImg) {
                    // 图片题干：直接把题目图片显示出来，不再只写一行「（图片题干）」
                    Spacer(Modifier.height(4.dp))
                    q?.stemImages?.take(2)?.forEach { url ->
                        WorkImage(url, cookies, Modifier.padding(vertical = 2.dp))
                    }
                }
                if (stem == null && !hasImg) {
                    Text(
                        "⚠ 未解析到题干（解析器不匹配当前页面结构）",
                        style = TextBodySmall, color = Coral,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (s.answered) {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "作答：${s.answer}" +
                            if (s.source == ChaoxingAutoSolve.Source.AI) "  (${(s.confidence * 100).toInt()}%)" else "",
                        style = TextCaption, color = InkTertiary,
                    )
                }
            }
            Box(
                Modifier
                    .clip(CircleShape)
                    .background(color.copy(alpha = 0.12f))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(label, style = TextCaption.copy(fontSize = 11.sp), color = color)
            }
        }
        // 失败原因必须可见——初版这里只会写「兜底」，用户无从判断
        if (!s.answered && s.error.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(s.error, style = TextCaption, color = Coral, maxLines = 4)
        }
    }
}
