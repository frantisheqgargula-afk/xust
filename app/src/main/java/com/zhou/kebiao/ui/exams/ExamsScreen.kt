package com.zhou.kebiao.ui.exams

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zhou.kebiao.data.ExamItem
import com.zhou.kebiao.data.daysUntil
import com.zhou.kebiao.data.partitionExams
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.HeroEnd
import com.zhou.kebiao.ui.theme.HeroOnBg
import com.zhou.kebiao.ui.theme.HeroStart
import com.zhou.kebiao.ui.theme.InkDisabled
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.PastCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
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
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.UUID

@Composable
fun ExamsScreen(
    state: AppState,
    onRequestSync: () -> Unit,
) {
    val schedule = state.examSchedule
    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    val (upcoming, finished) = remember(schedule.items, today) {
        partitionExams(schedule.items, now)
    }

    var editingExam by remember { mutableStateOf<ExamItem?>(null) }
    var creatingNew by remember { mutableStateOf(false) }
    var viewingExam by remember { mutableStateOf<ExamItem?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .background(Canvas)
            .verticalScroll(rememberScrollState())
    ) {
        ExamsHeader(
            updatedAt = schedule.updatedAt,
            onAddManual = { creatingNew = true },
            onSync = onRequestSync,
        )

        if (schedule.items.isEmpty()) {
            EmptyExamsState(
                onSync = onRequestSync,
                onAddManual = { creatingNew = true },
            )
        } else {
            if (upcoming.isNotEmpty()) {
                NextExamHeroCard(
                    exam = upcoming.first(),
                    today = today,
                    onClick = { viewingExam = upcoming.first() },
                )

                SectionTitle("待考科目 · ${upcoming.size} 场")
                upcoming.forEach { exam ->
                    ExamCard(
                        exam = exam,
                        today = today,
                        finished = false,
                        onClick = { viewingExam = exam },
                    )
                }
            } else {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 18.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("当前没有待考科目，考完好好放松一下吧", style = TextBodySmall, color = InkTertiary)
                }
            }

            if (finished.isNotEmpty()) {
                SectionTitle("已结束 · ${finished.size} 场")
                finished.forEach { exam ->
                    ExamCard(
                        exam = exam,
                        today = today,
                        finished = true,
                        onClick = { viewingExam = exam },
                    )
                }
            }
        }
        Spacer(Modifier.height(LocalBottomBarClearance.current + 16.dp))
    }

    viewingExam?.let { exam ->
        ExamDetailDialog(
            exam = exam,
            onDismiss = { viewingExam = null },
            onEdit = {
                viewingExam = null
                editingExam = exam
            },
            onDelete = {
                state.removeExam(exam.id)
                viewingExam = null
            },
        )
    }

    if (creatingNew) {
        ExamFormDialog(
            initial = null,
            onDismiss = { creatingNew = false },
            onSave = { item ->
                state.addOrUpdateExam(item)
                creatingNew = false
            },
        )
    }

    editingExam?.let { exam ->
        ExamFormDialog(
            initial = exam,
            onDismiss = { editingExam = null },
            onSave = { updated ->
                state.addOrUpdateExam(updated)
                editingExam = null
            },
        )
    }
}

@Composable
private fun ExamsHeader(
    updatedAt: String,
    onAddManual: () -> Unit,
    onSync: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("考试安排", style = TextPageTitle, color = InkPrimary)
            Text(
                text = if (updatedAt.isNotBlank()) "上次更新：$updatedAt" else "支持教务同步与手动添加考试",
                style = TextCaption,
                color = InkTertiary,
            )
        }
        Text(
            text = "＋ 添加",
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = InkSecondary,
            modifier = Modifier
                .bouncyClick(pressedScale = 0.94f, onClick = onAddManual)
                .clip(RoundedCornerShape(12.dp))
                .background(SurfaceMuted)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = "同步考试",
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = SemanticBlue,
            modifier = Modifier
                .bouncyClick(pressedScale = 0.94f, onClick = onSync)
                .clip(RoundedCornerShape(12.dp))
                .background(NextCourseFill)
                .padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}

@Composable
private fun EmptyExamsState(
    onSync: () -> Unit,
    onAddManual: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 20.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("还没有考试安排", style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "期末排考公布后可直接从教务系统拉取，自动计算倒计时并在桌面小组件显示。",
            style = TextBodySmall,
            color = InkSecondary,
        )
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = onAddManual) {
                Text("手动添加", style = TextItem)
            }
            Button(onClick = onSync) {
                Text("同步教务考试", style = TextItem)
            }
        }
    }
}

@Composable
private fun NextExamHeroCard(
    exam: ExamItem,
    today: LocalDate,
    onClick: () -> Unit,
) {
    val days = exam.daysUntil(today)
    val (big, unit) = when {
        days == null -> "待定" to "时间"
        days <= 0L -> "今天" to "开考"
        days == 1L -> "明天" to "开考"
        else -> "$days" to "天后"
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .bouncyClick(pressedScale = 0.975f, onClick = onClick)
            .shadow(4.dp, RoundedCornerShape(22.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = "最近一场考试",
                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                color = HeroOnBg.copy(alpha = 0.88f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = exam.courseName,
                fontSize = 20.sp,
                lineHeight = 26.sp,
                fontWeight = FontWeight.Bold,
                color = HeroOnBg,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatExamMeta(exam),
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.90f),
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(
            modifier = Modifier
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.18f))
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = big,
                fontSize = if (days != null && days > 1) 26.sp else 18.sp,
                fontWeight = FontWeight.Bold,
                color = HeroOnBg,
            )
            Text(unit, style = TextCaption, color = HeroOnBg.copy(alpha = 0.88f))
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Row(
        modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.5.dp, height = 12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Coral)
        )
        Spacer(Modifier.width(7.dp))
        Text(title, style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold), color = InkPrimary)
    }
}

@Composable
private fun ExamCard(
    exam: ExamItem,
    today: LocalDate,
    finished: Boolean,
    onClick: () -> Unit,
) {
    val days = exam.daysUntil(today)
    val urgent = !finished && days != null && days <= 3L

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .height(IntrinsicSize.Min)
            .alpha(if (finished) 0.55f else 1f)
            .bouncyClick(pressedScale = 0.975f, onClick = onClick)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(if (finished) PastCourseFill else Surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(
                    when {
                        finished -> InkDisabled
                        urgent -> UrgentText
                        else -> SemanticBlue
                    }
                )
        )
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = exam.courseName,
                    style = TextItem,
                    color = InkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (exam.manual) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "手动",
                        style = TextCaption.copy(fontSize = 11.sp),
                        color = InkSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .background(SurfaceMuted)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = formatExamTimeLine(exam),
                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                color = if (finished) InkTertiary else SemanticBlue,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = buildString {
                    if (exam.campus.isNotBlank()) append(exam.campus).append(" · ")
                    append(exam.location.ifBlank { "考场待定" })
                    if (exam.seatNumber.isNotBlank()) append(" · ${exam.seatNumber}座")
                },
                style = TextCaption,
                color = InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Column(
            modifier = Modifier
                .padding(end = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(
                    when {
                        finished -> SurfaceMuted
                        urgent -> UrgentFill
                        else -> NextCourseFill
                    }
                )
                .padding(horizontal = 10.dp, vertical = 7.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val (big, small) = when {
                finished -> "已结束" to ""
                days == null -> "待定" to ""
                days <= 0L -> "今天" to "加油"
                days == 1L -> "明天" to "1天"
                else -> "$days" to "天后"
            }
            Text(
                text = big,
                fontSize = if (days != null && days > 1 && !finished) 18.sp else 13.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    finished -> InkTertiary
                    urgent -> UrgentText
                    else -> SemanticBlue
                },
            )
            if (small.isNotBlank()) {
                Text(small, style = TextCaption.copy(fontSize = 10.sp), color = InkSecondary)
            }
        }
    }
}

@Composable
private fun ExamDetailDialog(
    exam: ExamItem,
    onDismiss: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text(exam.courseName, style = TextTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ExamInfoLine("考试时间", formatExamTimeLine(exam))
                if (exam.campus.isNotBlank()) ExamInfoLine("校区", exam.campus)
                ExamInfoLine("考场", exam.location.ifBlank { "待公布" })
                if (exam.seatNumber.isNotBlank()) ExamInfoLine("座位号", "${exam.seatNumber} 座")
                if (exam.examName.isNotBlank()) ExamInfoLine("考试名称", exam.examName)
                if (exam.examForm.isNotBlank()) ExamInfoLine("考试方式", exam.examForm)
                if (exam.credit.isNotBlank()) ExamInfoLine("学分", exam.credit)
                if (exam.semester.isNotBlank()) ExamInfoLine("学期", exam.semester)
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = onEdit) {
                    Text("编辑", style = TextItem, color = SemanticBlue)
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭", style = TextItem, color = InkPrimary)
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDelete) {
                Text("删除", style = TextBodySmall, color = ErrorRed)
            }
        },
    )
}

@Composable
private fun ExamInfoLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = TextBodySmall, color = InkTertiary, modifier = Modifier.width(72.dp))
        Text(value, style = TextBodySmall, color = InkPrimary)
    }
}

@Composable
private fun ExamFormDialog(
    initial: ExamItem?,
    onDismiss: () -> Unit,
    onSave: (ExamItem) -> Unit,
) {
    val defaultDate = remember { LocalDate.now().plusDays(7).toString() }
    var name by remember { mutableStateOf(initial?.courseName.orEmpty()) }
    var dateIso by remember { mutableStateOf(initial?.dateIso?.ifBlank { defaultDate } ?: defaultDate) }
    var startTime by remember { mutableStateOf(initial?.startTime?.ifBlank { "09:00" } ?: "09:00") }
    var endTime by remember { mutableStateOf(initial?.endTime?.ifBlank { "11:00" } ?: "11:00") }
    var location by remember { mutableStateOf(initial?.location.orEmpty()) }
    var seat by remember { mutableStateOf(initial?.seatNumber.orEmpty()) }
    var examName by remember { mutableStateOf(initial?.examName.orEmpty()) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text(if (initial == null) "添加考试" else "编辑考试", style = TextTitle) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FormField("科目名称 *", name, "例如：数据结构 / 英语六级") { name = it }
                FormField("考试日期 (yyyy-MM-dd) *", dateIso, "例如：2026-12-20") { dateIso = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        FormField("开始时间", startTime, "09:00") { startTime = it }
                    }
                    Box(Modifier.weight(1f)) {
                        FormField("结束时间", endTime, "11:00") { endTime = it }
                    }
                }
                FormField("考场地点", location, "例如：临潼教学楼B-203") { location = it }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        FormField("座位号", seat, "可选") { seat = it }
                    }
                    Box(Modifier.weight(1f)) {
                        FormField("考试备注", examName, "期末/闭卷等") { examName = it }
                    }
                }
                if (error != null) {
                    Text(error!!, style = TextCaption, color = ErrorRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val cleanName = name.trim()
                val cleanDate = dateIso.trim()
                val cleanStart = startTime.trim()
                val cleanEnd = endTime.trim()
                when {
                    cleanName.isBlank() -> error = "请填写科目名称"
                    runCatching { LocalDate.parse(cleanDate) }.isFailure ->
                        error = "日期格式需为 yyyy-MM-dd"
                    cleanStart.isNotBlank() && runCatching { LocalTime.parse(cleanStart) }.isFailure ->
                        error = "开始时间格式需为 HH:mm"
                    cleanEnd.isNotBlank() && runCatching { LocalTime.parse(cleanEnd) }.isFailure ->
                        error = "结束时间格式需为 HH:mm"
                    else -> {
                        val timeText = buildString {
                            append(cleanDate)
                            if (cleanStart.isNotBlank()) {
                                append("(").append(cleanStart)
                                if (cleanEnd.isNotBlank()) append("-").append(cleanEnd)
                                append(")")
                            }
                        }
                        onSave(
                            ExamItem(
                                id = initial?.id ?: "manual:${UUID.randomUUID()}",
                                courseName = cleanName,
                                courseCode = initial?.courseCode.orEmpty(),
                                semester = initial?.semester.orEmpty(),
                                examName = examName.trim(),
                                timeText = timeText,
                                dateIso = cleanDate,
                                startTime = cleanStart,
                                endTime = cleanEnd,
                                location = location.trim(),
                                campus = initial?.campus.orEmpty(),
                                seatNumber = seat.trim(),
                                credit = initial?.credit.orEmpty(),
                                examForm = initial?.examForm.orEmpty(),
                                manual = true,
                            )
                        )
                    }
                }
            }) {
                Text("保存", style = TextItem, color = SemanticBlue)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("取消", style = TextBodySmall, color = InkTertiary)
            }
        },
    )
}

@Composable
private fun FormField(
    label: String,
    value: String,
    placeholder: String,
    onValueChange: (String) -> Unit,
) {
    Column {
        Text(label, style = TextCaption, color = InkSecondary)
        Spacer(Modifier.height(2.dp))
        OutlinedTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            placeholder = { Text(placeholder, style = TextCaption, color = InkDisabled) },
            textStyle = TextBodySmall,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = SemanticBlue,
                unfocusedBorderColor = DividerLine,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

private fun formatExamTimeLine(exam: ExamItem): String = when {
    exam.dateIso.isNotBlank() && exam.startTime.isNotBlank() && exam.endTime.isNotBlank() ->
        "${exam.dateIso}  ${exam.startTime}-${exam.endTime}"
    exam.dateIso.isNotBlank() && exam.startTime.isNotBlank() ->
        "${exam.dateIso}  ${exam.startTime}"
    exam.timeText.isNotBlank() -> exam.timeText
    else -> "时间待教务处公布"
}

private fun formatExamMeta(exam: ExamItem): String = buildString {
    append(formatExamTimeLine(exam))
    if (exam.location.isNotBlank()) append(" · ").append(exam.location)
    if (exam.seatNumber.isNotBlank()) append(" · ${exam.seatNumber}座")
}
