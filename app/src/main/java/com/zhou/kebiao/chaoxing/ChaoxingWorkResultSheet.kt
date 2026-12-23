package com.zhou.kebiao.chaoxing

import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
 * 交卷结果面板（第四步）。
 *
 * 设计原则：**解析不到就不编**。`WorkResult.hasScore` 为 false 时只显示"已交卷"，
 * 逐题对错为 null 的题不列为"错题"，避免误导。
 */
@Composable
fun WorkResultSheet(
    session: WorkSession,
    result: WorkResult,
    busy: Boolean,
    onRedo: () -> Unit,
    onShowWrong: () -> Unit,
    onClose: () -> Unit,
) {
    val right = result.rightCount
    val wrong = result.wrongCount
    val graded = result.gradedCount

    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(18.dp),
    ) {
        Text("交卷结果", style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(12.dp))

        // ---- 分数区 ----
        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = result.totalScore.ifBlank { "—" },
                style = TextTitle.copy(fontSize = 40.sp, fontWeight = FontWeight.Bold),
                color = if (result.hasScore) SemanticBlue else InkTertiary,
            )
            if (result.fullScore.isNotBlank()) {
                Spacer(Modifier.width(4.dp))
                Text(
                    text = "/ ${result.fullScore}",
                    style = TextBodySmall,
                    color = InkTertiary,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
        }
        if (!result.hasScore) {
            Spacer(Modifier.height(4.dp))
            Text(
                "未能解析到分数（可能需在网页端查看）",
                style = TextCaption,
                color = InkTertiary,
            )
        }

        Spacer(Modifier.height(14.dp))

        // ---- 对错统计 ----
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatPill("共 ${session.questions.size} 题", SurfaceMuted, InkSecondary)
            if (graded > 0) {
                StatPill("对 $right", NextCourseFill, SemanticBlue)
                StatPill("错 $wrong", Coral.copy(alpha = 0.12f), Coral)
            }
        }

        if (wrong > 0) {
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(SurfaceMuted)
                    .bouncyClick(pressedScale = 0.98f, onClick = onShowWrong)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("查看 $wrong 道错题", style = TextItem, color = InkPrimary)
                    Spacer(Modifier.weight(1f))
                    Text("›", style = TextTitle, color = InkTertiary)
                }
            }
        }

        Spacer(Modifier.height(18.dp))

        // ---- 操作 ----
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(RadiusCard))
                    .background(SurfaceMuted)
                    .bouncyClick(enabled = !busy, onClick = onClose)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text("返回列表", style = TextItem, color = InkSecondary)
            }
            Box(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(RadiusCard))
                    .background(if (busy) DividerLine else SemanticBlue)
                    .bouncyClick(enabled = !busy, onClick = onRedo)
                    .padding(vertical = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (busy) "重做中…" else "重做刷分", style = TextItem, color = Color.White)
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            "重做后选项会重新乱序，需按新选项重新作答。",
            style = TextCaption,
            color = InkTertiary,
        )
    }
}

@Composable
private fun StatPill(label: String, bg: Color, fg: Color) {
    Box(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 5.dp),
    ) {
        Text(label, style = TextCaption.copy(fontWeight = FontWeight.SemiBold), color = fg)
    }
}

/**
 * 错题列表弹窗。只展示页面明确标错的题，并给出题干摘要与我的/正确作答。
 */
@Composable
fun WorkWrongListDialog(
    session: WorkSession,
    result: WorkResult,
    onDismiss: () -> Unit,
    /** 用于加载题干图片（带登录态） */
    cookies: Map<String, String> = emptyMap(),
) {
    val wrong = result.wrongQuestions

    AlertDialog(
        onDismissRequest = onDismiss,
        shape = RoundedCornerShape(RadiusCard + 6.dp),
        title = { Text("错题 · ${wrong.size} 题", style = TextTitle) },
        text = {
            if (wrong.isEmpty()) {
                Text("没有明确标记为错的题目。", style = TextBody, color = InkTertiary)
            } else {
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(wrong, key = { it.qid }) { r ->
                        val q = session.questions.firstOrNull { it.qid == r.qid }
                        val no = session.questions.indexOfFirst { it.qid == r.qid } + 1
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceMuted)
                                .padding(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    "第 $no 题",
                                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                                    color = Coral,
                                )
                                if (r.typeName.isNotBlank()) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(r.typeName, style = TextCaption, color = InkTertiary)
                                }
                            }
                            val stem = q?.stemText?.takeIf { it.isNotBlank() }
                            if (stem != null) {
                                Spacer(Modifier.height(4.dp))
                                Text(stem, style = TextBodySmall, color = InkPrimary)
                            }
                            if (q != null && q.stemImages.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                q.stemImages.take(2).forEach { url ->
                                    WorkImage(url, cookies, Modifier.padding(vertical = 2.dp))
                                }
                            }
                            if (r.myAnswer.isNotBlank()) {
                                Spacer(Modifier.height(6.dp))
                                Text("我的答案：${r.myAnswer}", style = TextBodySmall, color = Coral)
                            }
                            if (r.rightAnswer.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text("正确答案：${r.rightAnswer}", style = TextBodySmall, color = SemanticBlue)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("关闭", style = TextItem, color = SemanticBlue) }
        },
    )
}
