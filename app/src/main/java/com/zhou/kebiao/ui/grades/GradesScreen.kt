package com.zhou.kebiao.ui.grades

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface as M3Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zhou.kebiao.data.CreditPlanConfig
import com.zhou.kebiao.data.GpaSummary
import com.zhou.kebiao.data.GradeItem
import com.zhou.kebiao.data.SemesterGrades
import com.zhou.kebiao.data.SimulatedCourse
import com.zhou.kebiao.data.computeCreditAudit
import com.zhou.kebiao.data.computeGpaSummary
import com.zhou.kebiao.data.effectiveGradePoint
import com.zhou.kebiao.data.groupGradesBySemester
import com.zhou.kebiao.data.isPassed
import com.zhou.kebiao.data.isRetakeOrMakeup
import com.zhou.kebiao.data.simulateGpa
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
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.RowLine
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
import java.util.UUID
import kotlin.math.roundToInt

@Composable
fun GradesScreen(
    state: AppState,
    onRequestSync: () -> Unit,
) {
    val gradeBook = state.gradeBook
    val includeElectives = state.includeElectivesInGpa
    val includeRetake = state.includeRetakeInGpa

    val allGroups = remember(gradeBook.items, includeElectives, includeRetake) {
        groupGradesBySemester(gradeBook.items, includeElectives, includeRetake)
    }

    var selectedSemester by remember(allGroups) { mutableStateOf<String?>(null) }
    var detailItem by remember { mutableStateOf<GradeItem?>(null) }
    var showGpaSim by remember { mutableStateOf(false) }
    var showCreditAudit by remember { mutableStateOf(false) }

    val displayedGroups = remember(allGroups, selectedSemester) {
        if (selectedSemester == null) allGroups
        else allGroups.filter { it.semester == selectedSemester }
    }

    val summary = remember(gradeBook.items, selectedSemester, includeElectives, includeRetake) {
        val source = if (selectedSemester == null) {
            gradeBook.items
        } else {
            gradeBook.items.filter { it.semester == selectedSemester }
        }
        computeGpaSummary(source, includeElectives, includeRetake)
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Canvas)
            .verticalScroll(rememberScrollState())
    ) {
        GradesHeader(
            updatedAt = gradeBook.updatedAt,
            onSync = onRequestSync,
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GradesToolActionCard(
                badge = "预测",
                title = "GPA 模拟计算器",
                subtitle = "预测期末分数对总绩点的影响",
                modifier = Modifier.weight(1f),
                onClick = { showGpaSim = true },
            )
            GradesToolActionCard(
                badge = "学分",
                title = "培养方案学分缺口",
                subtitle = "必修/选修/通识/实践完成度",
                modifier = Modifier.weight(1f),
                onClick = { showCreditAudit = true },
            )
        }

        if (gradeBook.items.isEmpty()) {
            EmptyGradesState(onSync = onRequestSync)
        } else {
            GpaHeroCard(
                scopeTitle = selectedSemester ?: "全部学期统计",
                summary = summary,
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterPill(
                    label = "含选修/公选",
                    active = includeElectives,
                    onClick = { state.updateIncludeElectivesInGpa(!includeElectives) },
                )
                FilterPill(
                    label = "含补考/重修",
                    active = includeRetake,
                    onClick = { state.updateIncludeRetakeInGpa(!includeRetake) },
                )
            }

            if (allGroups.size > 1) {
                SemesterFilterRow(
                    semesters = allGroups.map { it.semester },
                    selected = selectedSemester,
                    onSelect = { selectedSemester = it },
                )
            }

            if (displayedGroups.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(28.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("当前筛选条件下暂无成绩记录", style = TextBodySmall, color = InkTertiary)
                }
            } else {
                displayedGroups.forEach { group ->
                    SemesterGradeSection(
                        group = group,
                        onItemClick = { detailItem = it },
                    )
                }
            }
        }
        Spacer(Modifier.height(LocalBottomBarClearance.current + 16.dp))
    }

    detailItem?.let { item ->
        GradeDetailDialog(item = item, onDismiss = { detailItem = null })
    }

    if (showGpaSim) {
        GpaSimulatorDialog(
            state = state,
            includeElectives = includeElectives,
            includeRetake = includeRetake,
            onDismiss = { showGpaSim = false },
        )
    }

    if (showCreditAudit) {
        CreditAuditDialog(
            state = state,
            onDismiss = { showCreditAudit = false },
        )
    }
}

@Composable
private fun GradesHeader(
    updatedAt: String,
    onSync: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("成绩与绩点", style = TextPageTitle, color = InkPrimary)
            Text(
                text = if (updatedAt.isNotBlank()) "上次同步：$updatedAt" else "登录后自动拉取历年成绩与 GPA",
                style = TextCaption,
                color = InkTertiary,
            )
        }
        Text(
            text = "同步成绩",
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
private fun EmptyGradesState(onSync: () -> Unit) {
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
        Text("还没有成绩记录", style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "登录后可一键拉取西科大教务系统历年成绩，自动统计总 GPA、学期绩点、加权均分与已修学分。",
            style = TextBodySmall,
            color = InkSecondary,
        )
        Spacer(Modifier.height(16.dp))
        Button(onClick = onSync) {
            Text("登录教务同步成绩", style = TextItem)
        }
    }
}

@Composable
private fun GpaHeroCard(
    scopeTitle: String,
    summary: GpaSummary,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .shadow(4.dp, RoundedCornerShape(22.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = scopeTitle,
                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                color = HeroOnBg.copy(alpha = 0.90f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "共 ${summary.courseCount} 门" +
                    if (summary.failedCount > 0) " · ${summary.failedCount} 未过" else "",
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.90f),
            )
        }

        Spacer(Modifier.height(12.dp))

        Row(verticalAlignment = Alignment.Bottom) {
            Text(
                text = summary.gpa?.let { "%.2f".format(it) } ?: "—",
                fontSize = 38.sp,
                lineHeight = 42.sp,
                fontWeight = FontWeight.Bold,
                color = HeroOnBg,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "加权平均绩点 (GPA)",
                style = TextBodySmall,
                color = HeroOnBg.copy(alpha = 0.85f),
                modifier = Modifier.padding(bottom = 6.dp),
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HeroStatTile(
                value = summary.weightedAverage?.let { "%.1f".format(it) } ?: "—",
                label = "加权均分",
                modifier = Modifier.weight(1f),
            )
            HeroStatTile(
                value = formatCredit(summary.earnedCredits),
                label = "已修学分",
                modifier = Modifier.weight(1f),
            )
            HeroStatTile(
                value = "${summary.passedCount}/${summary.courseCount}",
                label = "通过门数",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun HeroStatTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = HeroOnBg,
        )
        Text(
            text = label,
            style = TextCaption,
            color = HeroOnBg.copy(alpha = 0.85f),
        )
    }
}

@Composable
private fun FilterPill(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (active) NextCourseFill else Surface, tween(160), label = "fp_bg")
    val border by animateColorAsState(if (active) SemanticBlue.copy(alpha = 0.55f) else DividerLine, tween(160), label = "fp_bd")
    val fg by animateColorAsState(if (active) SemanticBlue else InkSecondary, tween(160), label = "fp_fg")
    Box(
        modifier = Modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = border,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = (if (active) "✓ " else "") + label,
            style = TextCaption.copy(
                fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = fg,
        )
    }
}

@Composable
private fun SemesterFilterRow(
    semesters: List<String>,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        SemesterChip(label = "全部学期", selected = selected == null) { onSelect(null) }
        semesters.forEach { sem ->
            SemesterChip(label = sem, selected = selected == sem) { onSelect(sem) }
        }
    }
}

@Composable
private fun SemesterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val bg by animateColorAsState(if (selected) SemanticBlue else Surface, tween(160), label = "sem_bg")
    val border by animateColorAsState(if (selected) SemanticBlue else DividerLine, tween(160), label = "sem_bd")
    val fg by animateColorAsState(if (selected) Color.White else InkSecondary, tween(160), label = "sem_fg")
    Box(
        modifier = Modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = border,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = TextCaption.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            ),
            color = fg,
        )
    }
}

@Composable
private fun SemesterGradeSection(
    group: SemesterGrades,
    onItemClick: (GradeItem) -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 4.dp, end = 4.dp, top = 14.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = 3.5.dp, height = 12.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Coral)
            )
            Spacer(Modifier.width(7.dp))
            Text(
                group.semester,
                style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = InkPrimary,
            )
            Spacer(Modifier.weight(1f))
            val gpaStr = group.summary.gpa?.let { "GPA %.2f".format(it) } ?: "GPA —"
            Text(
                text = "$gpaStr · ${formatCredit(group.summary.earnedCredits)}学分",
                style = TextCaption,
                color = InkTertiary,
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
                .clip(RoundedCornerShape(RadiusCard))
                .background(Surface),
        ) {
            group.items.forEachIndexed { idx, item ->
                GradeRow(
                    item = item,
                    last = idx == group.items.lastIndex,
                    onClick = { onItemClick(item) },
                )
            }
        }
    }
}

@Composable
private fun GradeRow(
    item: GradeItem,
    last: Boolean,
    onClick: () -> Unit,
) {
    val passed = item.isPassed()
    val gp = item.effectiveGradePoint()
    val barColor = when {
        !passed -> ErrorRed
        (gp ?: 0.0) >= 4.0 -> SemanticBlue
        (gp ?: 0.0) >= 3.0 -> Color(0xFF0D9488)
        else -> Color(0xFFD97706)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.5.dp)
                .fillMaxHeight()
                .clip(RoundedCornerShape(2.dp))
                .background(barColor)
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.courseName,
                style = TextItem,
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = buildString {
                    append("${formatCredit(item.credit)} 学分")
                    if (item.courseType.isNotBlank()) append(" · ").append(item.courseType)
                    if (item.isRetakeOrMakeup()) append(" · ").append(item.examType)
                },
                style = TextCaption,
                color = InkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = item.scoreText,
                style = TextTitle,
                color = if (passed) InkPrimary else UrgentText,
                modifier = if (!passed) {
                    Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(UrgentFill)
                        .padding(horizontal = 7.dp, vertical = 1.dp)
                } else {
                    Modifier
                },
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = gp?.let {
                    "绩点 %.2f".format(it) + if (item.gradePointEstimated) "(估)" else ""
                } ?: "无绩点",
                style = TextCaption,
                color = if (passed) SemanticBlue else ErrorRed,
            )
        }
    }
    if (!last) {
        HorizontalDivider(
            color = RowLine,
            thickness = 1.dp,
            modifier = Modifier.padding(start = 28.dp),
        )
    }
}

@Composable
private fun GradeDetailDialog(item: GradeItem, onDismiss: () -> Unit) {
    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text(item.courseName, style = TextTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                DetailLine("学期", item.semester)
                if (item.courseCode.isNotBlank()) DetailLine("课程代码", item.courseCode)
                DetailLine("成绩", item.scoreText)
                item.numericScore?.let { DetailLine("百分制折算", "%.1f".format(it)) }
                DetailLine(
                    "绩点",
                    item.effectiveGradePoint()?.let {
                        "%.2f".format(it) + if (item.gradePointEstimated) "（按分数估算）" else ""
                    } ?: "—",
                )
                DetailLine("学分", formatCredit(item.credit))
                if (item.courseType.isNotBlank()) DetailLine("课程性质", item.courseType)
                if (item.examType.isNotBlank()) DetailLine("考试性质", item.examType)
                if (item.teacher.isNotBlank()) DetailLine("任课教师", item.teacher)
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("关闭", style = TextItem, color = SemanticBlue)
            }
        },
    )
}

@Composable
private fun DetailLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = TextBodySmall, color = InkTertiary, modifier = Modifier.width(80.dp))
        Text(value, style = TextBodySmall, color = InkPrimary)
    }
}

private fun formatCredit(value: Double): String =
    if (value == value.toLong().toDouble()) value.toLong().toString() else "%.1f".format(value)

@Composable
private fun GradesToolActionCard(
    badge: String,
    title: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .bouncyClick(pressedScale = 0.96f, onClick = onClick)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(
            text = badge,
            style = TextCaption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
            color = SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(6.dp))
                .background(NextCourseFill)
                .padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Spacer(Modifier.height(5.dp))
        Text(title, style = TextItem.copy(fontSize = 14.sp), color = InkPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(subtitle, style = TextCaption.copy(fontSize = 11.sp), color = InkTertiary, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun GpaSimulatorDialog(
    state: AppState,
    includeElectives: Boolean,
    includeRetake: Boolean,
    onDismiss: () -> Unit,
) {
    var simulated by remember {
        mutableStateOf(
            listOf(
                SimulatedCourse(
                    id = UUID.randomUUID().toString(),
                    name = "本学期预计课程 1",
                    credit = 3.0,
                    score = 88.0,
                )
            )
        )
    }
    var customName by remember { mutableStateOf("") }
    var customCredit by remember { mutableDoubleStateOf(3.0) }

    val result = remember(state.gradeBook.items, simulated, includeElectives, includeRetake) {
        simulateGpa(state.gradeBook.items, simulated, includeElectives, includeRetake)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        M3Surface(
            modifier = Modifier
                .fillMaxWidth(0.93f)
                .heightIn(max = 620.dp),
            shape = RoundedCornerShape(RadiusPanel),
            color = Surface,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("GPA 模拟计算器", style = TextTitle, color = InkPrimary)
                Text("拖滑预期分数，实时预览对总绩点与均分的影响（纯本地推演）", style = TextCaption, color = InkTertiary)

                Spacer(Modifier.height(10.dp))

                // 顶部实时结果对比条
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("现有 GPA", style = TextCaption, color = HeroOnBg.copy(alpha = 0.85f))
                        Text(
                            text = result.before.gpa?.let { "%.3f".format(it) } ?: "—",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            color = HeroOnBg,
                        )
                    }
                    Text("→", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = HeroOnBg)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("模拟后 GPA", style = TextCaption, color = HeroOnBg.copy(alpha = 0.85f))
                        Text(
                            text = result.after.gpa?.let { "%.3f".format(it) } ?: "—",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            color = HeroOnBg,
                        )
                    }
                    val sign = if (result.gpaDelta >= 0) "+" else ""
                    Text(
                        text = "$sign%.3f".format(result.gpaDelta),
                        style = TextBodySmall.copy(fontWeight = FontWeight.Bold),
                        color = SemanticBlue,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White)
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }

                Spacer(Modifier.height(10.dp))

                // 快捷操作行：一键导入本学期课表课程
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            val fromTimetable = state.timetable.courses
                                .map { it.name.trim() }
                                .filter { it.isNotBlank() }
                                .distinct()
                                .take(8)
                                .map { n ->
                                    SimulatedCourse(UUID.randomUUID().toString(), n, credit = 2.0, score = 85.0)
                                }
                            if (fromTimetable.isNotEmpty()) simulated = fromTimetable
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("从课表导入本学期课程", style = TextCaption.copy(fontWeight = FontWeight.SemiBold))
                    }
                    OutlinedButton(
                        onClick = {
                            simulated = simulated + SimulatedCourse(
                                id = UUID.randomUUID().toString(),
                                name = customName.trim().ifBlank { "模拟课程 ${simulated.size + 1}" },
                                credit = customCredit,
                                score = 85.0,
                            )
                            customName = ""
                        },
                    ) {
                        Text("＋ 加一门", style = TextCaption.copy(fontWeight = FontWeight.SemiBold))
                    }
                }

                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    OutlinedTextField(
                        value = customName,
                        onValueChange = { customName = it },
                        singleLine = true,
                        placeholder = { Text("输入课程名后点「＋ 加一门」", style = TextCaption) },
                        textStyle = TextCaption,
                        modifier = Modifier.weight(1f),
                    )
                    listOf(1.0, 2.0, 3.0, 4.0).forEach { cr ->
                        val active = customCredit == cr
                        Box(
                            modifier = Modifier
                                .bouncyClick(pressedScale = 0.92f) { customCredit = cr }
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) NextCourseFill else SurfaceMuted)
                                .padding(horizontal = 7.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "${cr.toInt()}分",
                                style = TextCaption.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Normal),
                                color = if (active) SemanticBlue else InkSecondary,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    simulated.forEach { course ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceMuted)
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    text = "${course.name} · ${formatCredit(course.credit)}学分",
                                    style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                                    color = InkPrimary,
                                    modifier = Modifier.weight(1f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${course.score.toInt()}分 (绩点 ${"%.1f".format(course.effectiveGpa)})",
                                    style = TextCaption.copy(fontWeight = FontWeight.Bold),
                                    color = SemanticBlue,
                                )
                                if (simulated.size > 1) {
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "✕",
                                        style = TextCaption,
                                        color = InkTertiary,
                                        modifier = Modifier.clickable {
                                            simulated = simulated.filterNot { it.id == course.id }
                                        },
                                    )
                                }
                            }
                            Slider(
                                value = course.score.toFloat(),
                                onValueChange = { nextScore ->
                                    val snapped = nextScore.roundToInt().toDouble()
                                    simulated = simulated.map {
                                        if (it.id == course.id) it.copy(score = snapped) else it
                                    }
                                },
                                valueRange = 50f..100f,
                                colors = SliderDefaults.colors(
                                    thumbColor = SemanticBlue,
                                    activeTrackColor = SemanticBlue,
                                ),
                            )
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TextButton(onClick = onDismiss) {
                        Text("完成", style = TextItem, color = SemanticBlue)
                    }
                }
            }
        }
    }
}

@Composable
private fun CreditAuditDialog(
    state: AppState,
    onDismiss: () -> Unit,
) {
    val audit = remember(state.gradeBook.items, state.creditPlan) {
        computeCreditAudit(state.gradeBook.items, state.creditPlan)
    }
    var editingPlan by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        M3Surface(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .heightIn(max = 600.dp),
            shape = RoundedCornerShape(RadiusPanel),
            color = Surface,
            tonalElevation = 6.dp,
            shadowElevation = 12.dp,
        ) {
            Column(Modifier.padding(18.dp)) {
                Text("培养方案学分缺口", style = TextTitle, color = InkPrimary)
                Text(
                    "已通过 ${audit.passedCourseCount} 门课程 · 共获 ${formatCredit(audit.totalEarned)} / ${formatCredit(audit.totalTarget)} 学分",
                    style = TextCaption,
                    color = InkTertiary,
                )

                Spacer(Modifier.height(12.dp))

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(NextCourseFill)
                            .padding(14.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("总毕业学分进度", style = TextItem, color = InkPrimary, modifier = Modifier.weight(1f))
                            Text(
                                text = if (audit.totalDeficit <= 0.0) "已达标 ✓" else "还差 ${formatCredit(audit.totalDeficit)} 学分",
                                style = TextCaption.copy(fontWeight = FontWeight.Bold),
                                color = SemanticBlue,
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { audit.totalProgress },
                            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                            color = SemanticBlue,
                            trackColor = Surface,
                        )
                    }

                    audit.buckets.forEach { b ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(SurfaceMuted)
                                .padding(12.dp),
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(b.label, style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold), color = InkPrimary, modifier = Modifier.weight(1f))
                                Text(
                                    text = "${formatCredit(b.earned)} / ${formatCredit(b.target)} 学分" +
                                        if (b.deficit > 0.0) "（差 ${formatCredit(b.deficit)}）" else " ✓",
                                    style = TextCaption.copy(fontWeight = FontWeight.Medium),
                                    color = if (b.deficit > 0.0) SemanticBlue else InkSecondary,
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { b.progress },
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                                color = SemanticBlue,
                                trackColor = Surface,
                            )
                        }
                    }

                    if (editingPlan) {
                        val p = state.creditPlan
                        var totalText by remember(p) { mutableStateOf(formatCredit(p.totalTarget)) }
                        var reqText by remember(p) { mutableStateOf(formatCredit(p.requiredTarget)) }
                        var elecText by remember(p) { mutableStateOf(formatCredit(p.electiveTarget)) }
                        var genText by remember(p) { mutableStateOf(formatCredit(p.generalTarget)) }
                        var pracText by remember(p) { mutableStateOf(formatCredit(p.practiceTarget)) }

                        Text("自定义本专业培养方案学分要求：", style = TextCaption.copy(fontWeight = FontWeight.SemiBold), color = InkSecondary)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PlanField("总学分", totalText, { totalText = it }, Modifier.weight(1f))
                            PlanField("必修", reqText, { reqText = it }, Modifier.weight(1f))
                            PlanField("专选", elecText, { elecText = it }, Modifier.weight(1f))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PlanField("通识", genText, { genText = it }, Modifier.weight(1f))
                            PlanField("实践", pracText, { pracText = it }, Modifier.weight(1f))
                        }
                        Button(
                            onClick = {
                                val next = CreditPlanConfig(
                                    totalTarget = totalText.toDoubleOrNull() ?: p.totalTarget,
                                    requiredTarget = reqText.toDoubleOrNull() ?: p.requiredTarget,
                                    electiveTarget = elecText.toDoubleOrNull() ?: p.electiveTarget,
                                    generalTarget = genText.toDoubleOrNull() ?: p.generalTarget,
                                    practiceTarget = pracText.toDoubleOrNull() ?: p.practiceTarget,
                                )
                                state.updateCreditPlan(next)
                                editingPlan = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("保存培养方案目标", style = TextCaption.copy(fontWeight = FontWeight.Bold))
                        }
                    }
                }

                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = { editingPlan = !editingPlan }) {
                        Text(if (editingPlan) "收起目标设置" else "设置专业目标学分", style = TextBodySmall, color = SemanticBlue)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("关闭", style = TextItem, color = InkTertiary)
                    }
                }
            }
        }
    }
}

@Composable
private fun PlanField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, style = TextCaption) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = TextCaption,
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = SemanticBlue, unfocusedBorderColor = DividerLine),
        modifier = modifier,
    )
}
