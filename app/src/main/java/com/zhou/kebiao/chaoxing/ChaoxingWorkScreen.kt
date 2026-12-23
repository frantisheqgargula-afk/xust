package com.zhou.kebiao.chaoxing

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
 * 作业答题页（第三步：UI，先只做单选/多选/判断）。
 *
 * 作答值一律存 `qid -> Set<data 字母>`（多选/判断为多值），提交时再按题型拼装：
 * 单选取唯一值、多选按 data 升序拼接、判断取 "true"/"false"。
 */
data class WorkUi(
    val idx: Int = 0,
    val picks: Map<String, Set<String>> = emptyMap(),
    val busy: Boolean = false,
    val error: String? = null,
    val result: String? = null,
    /** 交卷得分页解析结果；非 null 时展示结果面板 */
    val graded: WorkResult? = null,
    val showWrongDialog: Boolean = false,
)

@Composable
fun ChaoxingWorkScreen(
    session: WorkSession,
    cookies: Map<String, String>,
    onClose: () -> Unit,
    onSubmit: (answers: Map<String, String>, onResult: (WorkSubmitOutcome, WorkResult) -> Unit) -> Unit,
    onRedo: (onDone: (Boolean, String) -> Unit) -> Unit = { cb -> cb(false, "未接入重做") },
    onDryRun: (answers: Map<String, String>) -> Unit = {},
) {
    var ui by remember { mutableStateOf(WorkUi()) }
    var showExitConfirm by remember { mutableStateOf(false) }
    var showCard by remember { mutableStateOf(false) }
    var showSubmitConfirm by remember { mutableStateOf(false) }

    val total = session.questions.size
    val answeredCount = session.questions.count { q -> ui.picks[q.qid]?.isNotEmpty() == true }

    fun toggle(q: WorkQuestion, data: String) {
        if (ui.busy) return
        val cur = ui.picks[q.qid]?.toMutableSet() ?: mutableSetOf()
        when (q.typeCode) {
            1 -> if (!cur.add(data)) cur.remove(data)   // 多选：可反选
            else -> { cur.clear(); cur.add(data) }      // 单选/判断：互斥
        }
        ui = ui.copy(picks = ui.picks + (q.qid to cur))
    }

    fun buildAnswers(): Map<String, String> = compileWorkAnswers(session.questions, ui.picks)

    Column(Modifier.fillMaxSize().background(SurfaceMuted)) {
        // ---------- 顶栏 ----------
        Column(Modifier.fillMaxWidth().background(Surface).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "‹ 返回",
                    style = TextItem,
                    color = SemanticBlue,
                    modifier = Modifier.clickable {
                        if (answeredCount > 0 && ui.result == null) showExitConfirm = true else onClose()
                    },
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = session.title.ifBlank { "作业" },
                        style = TextTitle,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row {
                        if (session.fullScore.isNotBlank()) {
                            Text("满分 ${session.fullScore}", style = TextCaption, color = InkTertiary)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text("共 $total 题", style = TextCaption, color = InkTertiary)
                        Spacer(Modifier.width(10.dp))
                        Text("已答 $answeredCount", style = TextCaption, color = SemanticBlue)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            LinearProgressIndicator(
                progress = { if (total == 0) 0f else answeredCount.toFloat() / total },
                modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                color = SemanticBlue,
                trackColor = DividerLine,
            )
        }

        // ---------- 主体：答题 / 结果面板 ----------
        val graded = ui.graded
        if (graded != null) {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(14.dp),
            ) {
                item {
                    WorkResultSheet(
                        session = session,
                        result = graded,
                        busy = ui.busy,
                        onRedo = {
                            ui = ui.copy(busy = true, error = null)
                            onRedo { ok, msg ->
                                ui = ui.copy(busy = false)
                                if (ok) ui = ui.copy(result = "重做成功，请按新选项重新作答")
                                else ui = ui.copy(error = "重做失败：$msg")
                            }
                        },
                        onShowWrong = { ui = ui.copy(showWrongDialog = true) },
                        onClose = onClose,
                    )
                }
            }
        } else if (total == 0) {
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                Text("该作业没有解析到题目", style = TextBody, color = InkTertiary)
            }
        } else {
            val q = session.questions[ui.idx.coerceIn(0, total - 1)]
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(14.dp),
            ) {
                item(key = q.qid) {
                    QuestionCard(
                        index = ui.idx,
                        total = total,
                        question = q,
                        picked = ui.picks[q.qid].orEmpty(),
                        cookies = cookies,
                        onToggle = { data -> toggle(q, data) },
                    )
                }
            }
        }

        ui.result?.let { txt ->
            Box(Modifier.fillMaxWidth().background(NextCourseFill).padding(14.dp)) {
                Text(txt, style = TextBodySmall, color = InkPrimary)
            }
        }
        ui.error?.let { err ->
            Box(Modifier.fillMaxWidth().background(Coral.copy(alpha = 0.12f)).padding(14.dp)) {
                Text(err, style = TextBodySmall, color = Coral)
            }
        }

        // ---------- 底部操作栏（仅答题状态显示）----------
        if (ui.graded == null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(Surface)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BottomAction("上一题", enabled = ui.idx > 0 && !ui.busy) {
                    ui = ui.copy(idx = (ui.idx - 1).coerceAtLeast(0))
                }
                Spacer(Modifier.width(8.dp))
                BottomAction("答题卡", enabled = !ui.busy) { showCard = true }
                Spacer(Modifier.weight(1f))
                BottomAction("下一题", enabled = ui.idx < total - 1 && !ui.busy) {
                    ui = ui.copy(idx = (ui.idx + 1).coerceAtMost(total - 1))
                }
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(RadiusCard))
                        .background(if (answeredCount == 0 || ui.busy) DividerLine else SemanticBlue)
                        .bouncyClick(enabled = answeredCount > 0 && !ui.busy) { showSubmitConfirm = true }
                        .padding(horizontal = 18.dp, vertical = 10.dp),
                ) {
                    if (ui.busy) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        Text("交卷", style = TextItem, color = Color.White)
                    }
                }
            }

            // 调试用：dry-run 打印表单（规格要求"先 dry-run 打印 form"）
            TextButton(onClick = { onDryRun(buildAnswers()) }) {
                Text("预览提交表单（dry-run）", style = TextCaption, color = InkTertiary)
            }
        }
    }

    // ---------- 退出确认 ----------
    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            shape = RoundedCornerShape(RadiusCard + 6.dp),
            title = { Text("放弃本次作答？", style = TextTitle) },
            text = { Text("已作答 $answeredCount 题，退出后不会保存。", style = TextBody) },
            confirmButton = {
                TextButton(onClick = { showExitConfirm = false; onClose() }) {
                    Text("放弃", color = Coral)
                }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) { Text("继续答题") }
            },
        )
    }

    // ---------- 交卷确认 ----------
    if (showSubmitConfirm) {
        AlertDialog(
            onDismissRequest = { showSubmitConfirm = false },
            shape = RoundedCornerShape(RadiusCard + 6.dp),
            title = { Text("确认交卷？", style = TextTitle) },
            text = {
                Text(
                    if (answeredCount < total) "还有 ${total - answeredCount} 题未作答，交卷后不可修改。"
                    else "全部 $total 题已作答，交卷后不可修改。",
                    style = TextBody,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showSubmitConfirm = false
                    ui = ui.copy(busy = true, error = null)
                    onSubmit(buildAnswers()) { outcome, workResult ->
                        ui = ui.copy(busy = false)
                        if (outcome.ok) {
                            ui = ui.copy(graded = workResult)
                        } else {
                            ui = ui.copy(error = "交卷失败：" + outcome.message.ifBlank { "服务端未返回 success" })
                        }
                    }
                }) { Text("交卷") }
            },
            dismissButton = {
                TextButton(onClick = { showSubmitConfirm = false }) { Text("再检查一下") }
            },
        )
    }

    // ---------- 错题列表（第四步）----------
    ui.graded?.takeIf { ui.showWrongDialog }?.let { graded ->
        WorkWrongListDialog(
            session = session,
            result = graded,
            cookies = cookies,
            onDismiss = { ui = ui.copy(showWrongDialog = false) },
        )
    }

    // ---------- 答题卡 ----------
    if (showCard) {
        AlertDialog(
            onDismissRequest = { showCard = false },
            shape = RoundedCornerShape(RadiusCard + 6.dp),
            title = { Text("答题卡 · 已答 $answeredCount/$total", style = TextTitle) },
            text = {
                LazyColumn(Modifier.heightIn(max = 300.dp)) {
                    itemsIndexed(session.questions.chunked(6)) { rowIdx, row ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                            row.forEachIndexed { col, q ->
                                val n = rowIdx * 6 + col + 1
                                val answered = ui.picks[q.qid]?.isNotEmpty() == true
                                Box(
                                    Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(if (answered) SemanticBlue else SurfaceMuted)
                                        .border(1.dp, if (answered) SemanticBlue else DividerLine, CircleShape)
                                        .clickable { ui = ui.copy(idx = n - 1); showCard = false },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(
                                        "$n",
                                        style = TextBodySmall,
                                        color = if (answered) Color.White else InkSecondary,
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCard = false }) { Text("关闭") } },
        )
    }
}

@Composable
private fun BottomAction(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(RadiusCard))
            .background(SurfaceMuted)
            .bouncyClick(enabled = enabled, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Text(label, style = TextItem, color = if (enabled) InkPrimary else InkTertiary)
    }
}

@Composable
private fun QuestionCard(
    index: Int,
    total: Int,
    question: WorkQuestion,
    picked: Set<String>,
    cookies: Map<String, String>,
    onToggle: (String) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("第 ${index + 1} / $total 题", style = TextCaption, color = InkTertiary)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(NextCourseFill)
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            ) {
                Text(question.typeName, style = TextCaption.copy(fontSize = 11.sp), color = SemanticBlue)
            }
        }
        Spacer(Modifier.height(10.dp))

        if (question.stemText.isNotBlank()) {
            Text(question.stemText, style = TextBody.copy(fontSize = 15.sp), color = InkPrimary)
            Spacer(Modifier.height(8.dp))
        }
        question.stemImages.forEach { url ->
            WorkImage(url, cookies, Modifier.padding(vertical = 4.dp))
        }

        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = DividerLine)
        Spacer(Modifier.height(6.dp))

        question.options.forEach { opt ->
            OptionRow(
                option = opt,
                selected = opt.data in picked,
                multi = question.typeCode == 1,
                judge = question.typeCode == 3,
                cookies = cookies,
                onClick = { onToggle(opt.data) },
            )
        }

        if (question.typeCode == 2 || question.typeCode == 4) {
            Spacer(Modifier.height(8.dp))
            Text(
                "填空题/简答题暂未支持自动作答，请在学习通内完成。",
                style = TextCaption,
                color = InkTertiary,
            )
        }
    }
}

@Composable
private fun OptionRow(
    option: WorkOption,
    selected: Boolean,
    multi: Boolean,
    judge: Boolean,
    cookies: Map<String, String>,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) SemanticBlue.copy(alpha = 0.10f) else Color.Transparent)
            .border(
                1.dp,
                if (selected) SemanticBlue else DividerLine,
                RoundedCornerShape(12.dp),
            )
            .bouncyClick(pressedScale = 0.98f, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 单选圆点 / 多选方块
        Box(
            Modifier
                .size(if (multi) 18.dp else 20.dp)
                .clip(if (multi) RoundedCornerShape(5.dp) else CircleShape)
                .background(if (selected) SemanticBlue else Color.Transparent)
                .border(1.5.dp, if (selected) SemanticBlue else InkTertiary, if (multi) RoundedCornerShape(5.dp) else CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (selected) {
                Text("✓", style = TextCaption.copy(fontSize = 12.sp, fontWeight = FontWeight.Bold), color = Color.White)
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            if (!judge) {
                Text(option.display, style = TextItem, color = if (selected) SemanticBlue else InkSecondary)
            }
            if (option.text.isNotBlank()) {
                Text(
                    text = option.text,
                    style = if (judge) TextItem else TextBody,
                    color = InkPrimary,
                    modifier = Modifier.padding(top = if (judge) 0.dp else 2.dp),
                )
            }
            if (option.imageUrl.isNotBlank()) {
                WorkImage(option.imageUrl, cookies, Modifier.padding(top = 6.dp))
            }
        }
    }
}
