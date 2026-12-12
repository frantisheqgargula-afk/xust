package com.zhou.kebiao.ui.today

import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.border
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
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.zhou.kebiao.chaoxing.ChaoxingHomework
import com.zhou.kebiao.chaoxing.ChaoxingParser
import com.zhou.kebiao.data.Course
import com.zhou.kebiao.life.parcel.ParcelItem
import com.zhou.kebiao.data.ExamItem
import com.zhou.kebiao.data.PeriodTime
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.daysUntil
import com.zhou.kebiao.data.endOf
import com.zhou.kebiao.data.isActiveIn
import com.zhou.kebiao.data.partitionExams
import com.zhou.kebiao.data.startOf
import com.zhou.kebiao.notify.ClassLiveState
import com.zhou.kebiao.notify.computeClassLiveState
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.components.riseIn
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.ElevationCard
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
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.theme.UrgentFill
import com.zhou.kebiao.ui.theme.UrgentText
import com.zhou.kebiao.ui.theme.courseTone
import com.zhou.kebiao.ui.week.CourseEditHost
import com.zhou.kebiao.ui.week.EditRequest
import com.zhou.kebiao.ui.week.buildSlots
import com.zhou.kebiao.ui.week.hhmm
import com.zhou.kebiao.ui.week.weekdayFull
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZonedDateTime

@Composable
fun TodayScreen(
    state: AppState,
    onRequestSync: () -> Unit = {},
    onOpenExams: () -> Unit = {},
    onOpenHomework: () -> Unit = {},
    onOpenParcels: () -> Unit = {},
) {
    val timetable = state.timetable
    val today = LocalDate.now()
    val todayWeek = state.todayWeek
    var edit by remember { mutableStateOf<EditRequest?>(null) }

    var now by remember { mutableStateOf(LocalTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            now = LocalTime.now()
        }
    }

    val slots = remember(timetable.courses, todayWeek) {
        buildSlots(timetable.courses, todayWeek)
    }
    val todayCourses = remember(timetable.courses, todayWeek, today) {
        timetable.courses
            .withIndex()
            .filter { (_, course) ->
                course.dayOfWeek == today.dayOfWeek.value && course.isActiveIn(todayWeek)
            }
            .sortedBy { (_, course) -> course.startPeriod }
    }

    val nextIndex = todayCourses.indexOfFirst { (_, course) ->
        val end = timetable.periods.endOf(course.endPeriod)
        end == null || end > now
    }
    val remainingCount = if (nextIndex == -1) 0 else todayCourses.size - nextIndex

    val nearestExam = remember(state.examSchedule.items, today) {
        partitionExams(state.examSchedule.items, LocalDateTime.now()).first.firstOrNull()
    }
    val pendingHomeworks = remember(state.chaoxingState.homeworks, today) {
        ChaoxingParser.sortHomeworksByUrgency(state.chaoxingState.pendingHomeworks, LocalDateTime.now())
    }
    val pendingParcels = remember(state.parcelState.items) {
        state.parcelState.pendingItems
    }
    val liveClassState = remember(timetable, now, today) {
        computeClassLiveState(timetable, ZonedDateTime.now())
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(Canvas)
            .verticalScroll(rememberScrollState())
    ) {
        TodayHeroCard(
            timetable = timetable,
            todayWeek = todayWeek,
            today = today,
            totalToday = todayCourses.size,
            remainingCount = remainingCount,
        )

        if (liveClassState !is ClassLiveState.Idle) {
            TodayLiveCapsuleCard(liveClassState)
            Spacer(Modifier.height(6.dp))
        }

        if (pendingParcels.isNotEmpty()) {
            UpcomingParcelStrip(
                pending = pendingParcels,
                onClick = onOpenParcels,
            )
            Spacer(Modifier.height(6.dp))
        }

        if (pendingHomeworks.isNotEmpty()) {
            UpcomingHomeworkStrip(
                pending = pendingHomeworks,
                now = LocalDateTime.now(),
                onClick = onOpenHomework,
            )
            Spacer(Modifier.height(6.dp))
        }

        nearestExam?.let { exam ->
            UpcomingExamStrip(exam = exam, today = today, onClick = onOpenExams)
        }

        when {
            timetable.courses.isEmpty() ->
                EmptyTodayCard(onSync = onRequestSync)

            todayWeek == 0 ->
                StatusCard("新学期尚未开始", "开学第一周周一是 ${timetable.firstMonday}，可在设置页调整。")

            todayWeek > timetable.totalWeeks ->
                StatusCard("本学期已结课", "共 ${timetable.totalWeeks} 周课程已结束，享受假期吧。")

            todayCourses.isEmpty() ->
                StatusCard("今天没有课", "自由安排学习与休息时间。")

            else -> {
                Spacer(Modifier.height(6.dp))
                todayCourses.forEachIndexed { index, (_, course) ->
                    val start = timetable.periods.startOf(course.startPeriod)
                    val end = timetable.periods.endOf(course.endPeriod)
                    val isNext = index == nextIndex
                    val isOngoing = isNext && start != null && end != null && !now.isBefore(start) && now.isBefore(end)

                    TodayRow(
                        course = course,
                        periods = timetable.periods,
                        ended = nextIndex == -1 || index < nextIndex,
                        isNext = isNext,
                        isOngoing = isOngoing,
                        onClick = {
                            slots[course.dayOfWeek to course.startPeriod]?.let {
                                edit = EditRequest.SlotPick(it)
                            }
                        },
                    )
                }
            }
        }
        Spacer(Modifier.height(LocalBottomBarClearance.current + 12.dp))
    }

    CourseEditHost(
        state = state,
        request = edit,
        onRequestChange = { edit = it },
        week = todayWeek.coerceIn(1, timetable.totalWeeks),
    )
}

@Composable
private fun TodayHeroCard(
    timetable: Timetable,
    todayWeek: Int,
    today: LocalDate,
    totalToday: Int,
    remainingCount: Int,
) {
    val weekLabel = when {
        todayWeek <= 0 -> "学期未开始"
        todayWeek > timetable.totalWeeks -> "学期已结束"
        else -> "第 $todayWeek 周 · ${weekdayFull(today.dayOfWeek.value)}"
    }
    val statusLine = when {
        timetable.courses.isEmpty() -> "尚未同步课表"
        totalToday == 0 -> "今日无课"
        remainingCount == 0 -> "今日 $totalToday 节课已全部上完"
        else -> "今日共 $totalToday 节 · 剩余 $remainingCount 节"
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .shadow(4.dp, RoundedCornerShape(22.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(horizontal = 18.dp, vertical = 18.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = weekLabel,
                    style = TextCaption.copy(fontWeight = FontWeight.Medium),
                    color = HeroOnBg.copy(alpha = 0.88f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.18f))
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "${today.monthValue} 月 ${today.dayOfMonth} 日",
                    fontSize = 26.sp,
                    lineHeight = 32.sp,
                    fontWeight = FontWeight.Bold,
                    color = HeroOnBg,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = statusLine,
                    style = TextBodySmall,
                    color = HeroOnBg.copy(alpha = 0.90f),
                )
            }

            if (totalToday > 0) {
                Column(
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.16f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "$remainingCount",
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        color = HeroOnBg,
                    )
                    Text(
                        text = "待上课程",
                        style = TextCaption,
                        color = HeroOnBg.copy(alpha = 0.88f),
                    )
                }
            }
        }
    }
}

@Composable
private fun UpcomingParcelStrip(
    pending: List<ParcelItem>,
    onClick: () -> Unit,
) {
    val first = pending.first()
    val codePreview = pending.take(2).joinToString(" · ") { it.code } +
        if (pending.size > 2) " 等" else ""

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .bouncyClick(pressedScale = 0.975f, onClick = onClick)
            .shadow(ElevationCard, RoundedCornerShape(16.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = "待取 ${pending.size} 件",
            style = TextCaption.copy(fontWeight = FontWeight.Bold),
            color = SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(NextCourseFill)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "取件码 · $codePreview",
                style = TextItem,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${first.station} · 点此查看并一键亮身份码",
                style = TextCaption,
                color = InkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("›", style = TextTitle, color = InkTertiary)
    }
}

@Composable
private fun UpcomingHomeworkStrip(
    pending: List<ChaoxingHomework>,
    now: LocalDateTime,
    onClick: () -> Unit,
) {
    val first = pending.first()
    val urgent = first.isOverdue(now) || first.isUrgent(now)
    val badge = first.countdownBadge(now)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .bouncyClick(pressedScale = 0.975f, onClick = onClick)
            .shadow(ElevationCard, RoundedCornerShape(16.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = badge,
            style = TextCaption.copy(fontWeight = FontWeight.Bold),
            color = if (urgent) UrgentText else SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (urgent) UrgentFill else NextCourseFill)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "待交作业 (${pending.size}) · ${first.title}",
                style = TextItem,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = buildString {
                    append(first.courseName)
                    if (first.deadlineText.isNotBlank()) append(" · 截止 ").append(first.deadlineText)
                },
                style = TextCaption,
                color = InkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("›", style = TextTitle, color = InkTertiary)
    }
}

@Composable
private fun UpcomingExamStrip(
    exam: ExamItem,
    today: LocalDate,
    onClick: () -> Unit,
) {
    val days = exam.daysUntil(today)
    val badge = when {
        days == null -> "待考"
        days <= 0L -> "今天考试"
        days == 1L -> "明天考试"
        else -> "剩 $days 天"
    }
    val urgent = days != null && days <= 3L

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .bouncyClick(pressedScale = 0.975f, onClick = onClick)
            .shadow(ElevationCard, RoundedCornerShape(16.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(16.dp))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = badge,
            style = TextCaption.copy(fontWeight = FontWeight.Bold),
            color = if (urgent) UrgentText else SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (urgent) UrgentFill else NextCourseFill)
                .padding(horizontal = 8.dp, vertical = 3.dp),
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = "最近考试 · ${exam.courseName}",
                style = TextItem,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (exam.location.isNotBlank() || exam.dateIso.isNotBlank()) {
                Text(
                    text = buildString {
                        if (exam.dateIso.isNotBlank()) append(exam.dateIso)
                        if (exam.startTime.isNotBlank()) append(" ").append(exam.startTime)
                        if (exam.location.isNotBlank()) {
                            if (isNotEmpty()) append(" · ")
                            append(exam.location)
                        }
                    },
                    style = TextCaption,
                    color = InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Text("›", style = TextTitle, color = InkTertiary)
    }
}

@Composable
private fun TodayLiveCapsuleCard(state: ClassLiveState) {
    when (state) {
        is ClassLiveState.Ongoing -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp)
                    .shadow(ElevationCard, RoundedCornerShape(16.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
                    .clip(RoundedCornerShape(16.dp))
                    .background(NextCourseFill)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "● 正在上课",
                        style = TextCaption.copy(fontWeight = FontWeight.Bold),
                        color = Color.White,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(SemanticBlue)
                            .padding(horizontal = 8.dp, vertical = 3.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "${state.courseName} · @${state.location}",
                        style = TextItem,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "剩 ${state.remainMinutes}m",
                        style = TextCaption.copy(fontWeight = FontWeight.Bold),
                        color = SemanticBlue,
                    )
                }
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { state.progressPercent / 100f },
                    modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(4.dp)),
                    color = SemanticBlue,
                    trackColor = Surface,
                )
            }
        }
        is ClassLiveState.Upcoming -> {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 2.dp)
                    .shadow(ElevationCard, RoundedCornerShape(16.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
                    .clip(RoundedCornerShape(16.dp))
                    .background(NextCourseFill)
                    .padding(horizontal = 14.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "即将上课",
                    style = TextCaption.copy(fontWeight = FontWeight.Bold),
                    color = SemanticBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Surface)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        text = "${state.courseName} · @${state.location}",
                        style = TextItem,
                        color = InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${state.minutesUntil} 分钟后开始（锁屏实况窗已同步）",
                        style = TextCaption,
                        color = InkSecondary,
                    )
                }
            }
        }
        ClassLiveState.Idle -> Unit
    }
}

@Composable
private fun EmptyTodayCard(onSync: () -> Unit) {
    /*
     * F-2：新用户三步引导。
     *
     * 原来只有一个"欢迎使用 + 同步按钮"，用户不知道后面还要做什么
     * （开启提醒、加桌面小组件）。这里把关键路径摊开成 3 步并打勾，
     * 让首次使用有明确的方向感。
     */
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp)
            // 动效：引导卡片上浮进入
            .riseIn()
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(22.dp),
    ) {
        Text("欢迎使用西科助手", style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(4.dp))
        Text(
            text = "三步就能用起来",
            style = TextBodySmall,
            color = InkSecondary,
        )

        Spacer(Modifier.height(16.dp))

        // 第 1 步：同步（当前可做）
        GuideStep(
            index = 1,
            title = "同步教务课表",
            detail = "登录统一认证，一键拉取本学期课表、历年成绩与考试",
            done = false,
            actionLabel = "开始同步",
            onAction = onSync,
        )
        Spacer(Modifier.height(12.dp))
        // 第 2 步：提醒（同步后才可做）
        GuideStep(
            index = 2,
            title = "开启上课提醒",
            detail = "上课前 2 分钟自动静音/震动，下课自动恢复",
            done = false,
            actionLabel = "",
            onAction = null,
        )
        Spacer(Modifier.height(12.dp))
        // 第 3 步：桌面小组件
        GuideStep(
            index = 3,
            title = "添加桌面小组件",
            detail = "在桌面长按空白处 → 小组件 → 西科助手，可选今日课程/倒计时",
            done = false,
            actionLabel = "",
            onAction = null,
        )
    }
}

/**
 * 引导步骤行：序号圆点 + 标题 + 说明 + 可选操作。
 *
 * 未完成时序号是描边圈，完成后变成实心勾（本版只用于展示，
 * 完成态由调用方按实际状态传入）。
 */
@Composable
private fun GuideStep(
    index: Int,
    title: String,
    detail: String,
    done: Boolean,
    actionLabel: String,
    onAction: (() -> Unit)?,
) {
    Row(verticalAlignment = Alignment.Top) {
        Box(
            Modifier
                .size(20.dp)
                .clip(CircleShape)
                .background(if (done) SemanticBlue else Color.Transparent)
                .border(1.4.dp, if (done) SemanticBlue else InkTertiary, CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = if (done) "✓" else "$index",
                style = TextCaption.copy(
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold,
                ),
                color = if (done) Color.White else InkTertiary,
            )
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = TextItem, color = InkPrimary)
            Spacer(Modifier.height(2.dp))
            Text(detail, style = TextCaption, color = InkTertiary)
            if (onAction != null && actionLabel.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(RadiusCard))
                        .background(SemanticBlue)
                        .bouncyClick(onClick = onAction)
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    Text(actionLabel, style = TextItem, color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun StatusCard(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 14.dp)
            // 动效：卡片首次出现时轻微上浮。只在 graphicsLayer 阶段位移，
            // 不参与测量布局，所以不会影响下方内容的位置计算。
            .riseIn()
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(4.dp))
        Text(subtitle, style = TextBodySmall, color = InkTertiary)
    }
}

@Composable
private fun TodayRow(
    course: Course,
    periods: List<PeriodTime>,
    ended: Boolean,
    isNext: Boolean,
    isOngoing: Boolean,
    onClick: () -> Unit,
) {
    val start = periods.startOf(course.startPeriod)?.let(::hhmm) ?: "—"
    val end = periods.endOf(course.endPeriod)?.let(::hhmm) ?: "—"
    val tone = courseTone(course)
    val bar = when {
        isNext -> SemanticBlue
        ended -> InkDisabled
        else -> tone.bar
    }
    val background = when {
        isNext -> NextCourseFill
        ended -> PastCourseFill
        else -> Surface
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .alpha(if (ended) 0.50f else 1f),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.width(50.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = start,
                style = TextCaption.copy(
                    fontWeight = if (isNext) FontWeight.Bold else FontWeight.Medium,
                ),
                color = if (isNext) SemanticBlue else InkPrimary,
            )
            Text(
                text = end,
                style = TextCaption,
                color = if (isNext) SemanticBlue.copy(alpha = 0.8f) else InkTertiary,
            )
        }

        Spacer(Modifier.width(4.dp))

        Row(
            modifier = Modifier
                .weight(1f)
                .height(IntrinsicSize.Min)
                .bouncyClick(pressedScale = 0.975f, onClick = onClick)
                .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
                .clip(RoundedCornerShape(RadiusCard))
                .background(background),
        ) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(bar))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = course.name,
                        style = TextItem.copy(fontSize = 15.sp),
                        color = InkPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (isNext) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = if (isOngoing) "上课中" else "下一节",
                            style = TextCaption.copy(fontSize = 11.sp, fontWeight = FontWeight.Bold),
                            color = Color.White,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(SemanticBlue)
                                .padding(horizontal = 7.dp, vertical = 2.dp),
                        )
                    }
                }
                Spacer(Modifier.height(4.dp))
                Text(
                    text = buildString {
                        append("第${course.startPeriod}-${course.endPeriod}节")
                        append(" · @").append(course.location.ifBlank { "未排地点" })
                        if (course.teacher.isNotBlank()) append(" · ").append(course.teacher)
                    },
                    style = TextCaption,
                    color = InkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}