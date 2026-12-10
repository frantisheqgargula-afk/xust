package com.zhou.kebiao.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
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
import androidx.compose.material3.TextButton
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
 * 全自动答题进度页（第八步）。
 *
 * 与「人做题」的区别：这里不需要点选项，只展示逐题求解进度与作答内容，
 * 底部是「开始自动答题」与「交卷」。求解完成后可展开每题的来源（缓存/AI/兜底）与置信度。
 */
data class AutoSolveUi(
    val running: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val current: ChaoxingAutoSolve.QuestionSolve? = null,
    val solved: List<ChaoxingAutoSolve.QuestionSolve> = emptyList(),
    val result: ChaoxingAutoSolve.SolveResult? = null,
    val error: String? = null,
    val submitted: Boolean = false,
)

@Composable
fun ChaoxingAutoSolveScreen(
    session: WorkSession,
    ui: AutoSolveUi,
    onStart: () -> Unit,
    onSubmit: () -> Unit,
    onClose: () -> Unit,
) {
    val total = if (ui.total > 0) ui.total else session.questions.size
    val progress = if (total == 0) 0f else ui.done.toFloat() / total

    Column(Modifier.fillMaxSize().background(SurfaceMuted)) {
        // ---- 顶栏 ----
        Column(Modifier.fillMaxWidth().background(Surface).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "‹ 返回", style = TextItem, color = SemanticBlue,
                    modifier = Modifier.clickable(onClick = onClose),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        session.title.ifBlank { "作业" },
                        style = TextTitle, color = InkPrimary,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row {
                        Text("共 $total 题", style = TextCaption, color = InkTertiary)
                        if (session.fullScore.isNotBlank()) {
                            Spacer(Modifier.width(10.dp))
                            Text("满分 ${session.fullScore}", style = TextCaption, color = InkTertiary)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text("已解 ${ui.done}", style = TextCaption, color = SemanticBlue)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = SemanticBlue,
                trackColor = DividerLine,
            )
        }

        // ---- 结果摘要 ----
        ui.result?.let { r -> ResultSummary(r) }

        // ---- 进度 / 题目列表 ----
        val list = if (ui.solved.isNotEmpty()) ui.solved else ui.current?.let { listOf(it) }.orEmpty()
        if (list.isEmpty() && !ui.running) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("尚未开始", style = TextBody, color = InkTertiary)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "将按顺序自动求解 ${session.questions.size} 题，命中本地答案库的题不消耗额度",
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
                items(list, key = { it.qid }) { s -> SolveRow(s, session) }
            }
        }

        ui.error?.let { err ->
            Box(Modifier.fillMaxWidth().background(Coral.copy(alpha = 0.12f)).padding(14.dp)) {
                Text(err, style = TextBodySmall, color = Coral)
            }
        }

        // ---- 底部操作 ----
        Row(
            Modifier.fillMaxWidth().background(Surface).padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!ui.submitted) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(RadiusCard))
                        .background(if (ui.running) DividerLine else SemanticBlue)
                        .bouncyClick(enabled = !ui.running, onClick = onStart)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (ui.running) {
                            CircularProgressIndicator(
                                Modifier.size(14.dp), color = Color.White, strokeWidth = 2.dp,
                            )
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            if (ui.running) "求解中…" else if (ui.done > 0) "重新求解" else "开始自动答题",
                            style = TextItem, color = Color.White,
                        )
                    }
                }
                Spacer(Modifier.width(10.dp))
                Box(
                    Modifier
                        .weight(0.6f)
                        .clip(RoundedCornerShape(RadiusCard))
                        .background(if (ui.solved.isEmpty() || ui.running) DividerLine else NextCourseFill)
                        .bouncyClick(enabled = ui.solved.isNotEmpty() && !ui.running, onClick = onSubmit)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("确认交卷", style = TextItem, color = if (ui.solved.isEmpty()) InkTertiary else SemanticBlue)
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(RadiusCard))
                        .background(SurfaceMuted)
                        .bouncyClick(onClick = onClose)
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("返回作业列表", style = TextItem, color = InkSecondary)
                }
            }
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
            if (r.redoRounds > 0) add("已重做 ${r.redoRounds} 轮")
            if (r.lowConfidence.isNotEmpty()) add("低置信 ${r.lowConfidence.size} 题")
            if (r.failedCount > 0) add("兜底 ${r.failedCount} 题")
        }
        Text(bits.joinToString(" · "), style = TextCaption, color = InkSecondary)
    }
}

@Composable
private fun SolveRow(s: ChaoxingAutoSolve.QuestionSolve, session: WorkSession) {
    val q = session.questions.firstOrNull { it.qid == s.qid }
    val (label, color) = when {
        s.wrong -> "错" to Coral
        s.source == ChaoxingAutoSolve.Source.CACHE -> "缓存" to SemanticBlue
        s.source == ChaoxingAutoSolve.Source.AI -> "AI" to SemanticBlue
        s.source == ChaoxingAutoSolve.Source.FALLBACK -> "兜底" to InkTertiary
        else -> "?" to InkTertiary
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${s.order}", style = TextCaption.copy(fontWeight = FontWeight.SemiBold), color = InkTertiary)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            val stem = q?.stemText?.takeIf { it.isNotBlank() }
            Text(
                stem ?: if (q?.stemImages?.isNotEmpty() == true) "（图片题干）" else "—",
                style = TextBodySmall,
                color = InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (s.answer.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "作答：${s.answer}" +
                        if (s.source == ChaoxingAutoSolve.Source.AI) "  (${(s.confidence * 100).toInt()}%)" else "",
                    style = TextCaption,
                    color = InkTertiary,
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
}