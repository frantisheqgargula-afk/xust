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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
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
import com.zhou.kebiao.data.firstMondayDate
import com.zhou.kebiao.data.isActiveIn
import com.zhou.kebiao.data.partitionExams
import com.zhou.kebiao.data.startOf
import com.zhou.kebiao.data.weekOf
import com.zhou.kebiao.notify.ClassLiveState
import com.zhou.kebiao.notify.computeClassLiveState
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.components.riseIn
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.CardPadding
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.HeroEnd
import com.zhou.kebiao.ui.theme.HeroOnBg
import com.zhou.kebiao.ui.theme.HeroStart
import com.zhou.kebiao.ui.theme.IconSizeSmall
import com.zhou.kebiao.ui.theme.InkDisabled
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.PagePaddingH
import com.zhou.kebiao.ui.theme.PastCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPill
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Space2
import com.zhou.kebiao.ui.theme.Space4
import com.zhou.kebiao.ui.theme.Space6
import com.zhou.kebiao.ui.theme.Space8
import com.zhou.kebiao.ui.theme.Space12
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.theme.TouchTargetMin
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
    var edit by remember { mutableStateOf<EditRequest?>(null) }

    var clock by remember { mutableStateOf(ZonedDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            clock = ZonedDateTime.now()
        }
    }
    val today = clock.toLocalDate()
    val now = clock.toLocalTime()
    val nowDateTime = clock.toLocalDateTime()
    val todayWeek = weekOf(timetable.firstMondayDate(), today)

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

    val exams = state.examSchedule
    val homeworkState = state.chaoxingState
    val parcels = state.parcelState
    val nearestExam = remember(exams.items, nowDateTime) {
        partitionExams(exams.items, nowDateTime).first.firstOrNull()
    }
    val pendingHomeworks = remember(homeworkState.homeworks, nowDateTime) {
        ChaoxingParser.sortHomeworksByUrgency(homeworkState.pendingHomeworks, nowDateTime)
    }
    val pendingParcels = remember(parcels.items) {
        parcels.pendingItems
    }
    val liveClassState = remember(timetable, clock) {
        computeClassLiveState(timetable, clock)
    }
    val reminderOrder = remember(nearestExam, pendingHomeworks, pendingParcels, nowDateTime) {
        orderTodayReminders(nearestExam, pendingHomeworks.firstOrNull(), pendingParcels.isNotEmpty(), nowDateTime)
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
            loading = !state.hydrated,
        )

        if (state.hydrated && liveClassState !is ClassLiveState.Idle) {
            TodayLiveCapsuleCard(liveClassState)
            Spacer(Modifier.height(Space6))
        }

        if (reminderOrder.isNotEmpty()) {
            Text(
                "近期提醒",
                modifier = Modifier.padding(horizontal = PagePaddingH, vertical = Space8),
                style = TextTitle,
                color = InkPrimary,
            )
            Column(verticalArrangement = Arrangement.spacedBy(Space8)) {
                reminderOrder.forEach { reminder ->
                    when (reminder) {
                        TodayReminder.PARCEL -> UpcomingParcelStrip(pendingParcels, onOpenParcels)
                        TodayReminder.HOMEWORK -> UpcomingHomeworkStrip(
                            pending = pendingHomeworks,
                            now = nowDateTime,
                            updatedAt = homeworkState.updatedAt,
                            onClick = onOpenHomework,
                        )
                        TodayReminder.EXAM -> nearestExam?.let { exam ->
                            UpcomingExamStrip(exam, today, exams.updatedAt, onOpenExams)
                        }
                    }
                }
            }
        }

        when {
            !state.hydrated ->
                StatusCard("正在载入课表", "稍等片刻，马上显示已保存的课程。")

            timetable.courses.isEmpty() ->
                EmptyTodayCard(onSync = onRequestSync)

            todayWeek == 0 ->
                StatusCard("新学期尚未开始", "开学第一周周一是 ${timetable.firstMonday}，可在设置页调整。")

            todayWeek > timetable.totalWeeks ->
                StatusCard("本学期已结课", "共 ${timetable.totalWeeks} 周课程已结束，享受假期吧。")

            todayCourses.isEmpty() ->
                StatusCard("今天没有课", "自由安排学习与休息时间。")

            else -> {
                Spacer(Modifier.height(Space6))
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
        if (state.hydrated && reminderOrder.isEmpty() && timetable.courses.isNotEmpty()) {
            Text(
                "暂无考试、作业或取件提醒",
                modifier = Modifier.padding(horizontal = PagePaddingH, vertical = Space8),
                style = TextCaption,
                color = InkSecondary,
            )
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
    loading: Boolean,
) {
    val weekLabel = when {
        loading -> "今日课表"
        todayWeek <= 0 -> "学期未开始"
        todayWeek > timetable.totalWeeks -> "学期已结束"
        else -> "第 $todayWeek 周 · ${weekdayFull(today.dayOfWeek.value)}"
    }
    val statusLine = when {
        loading -> "正在载入"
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

    TodayReminderCard(
        title = "取件码 · $codePreview",
        badge = "待取 ${pending.size} 件",
        detail = first.station,
        timestamp = first.formattedTime().takeIf { it.isNotBlank() }?.let { "最近到件：$it" },
        onClick = onClick,
    )
}

@Composable
private fun UpcomingHomeworkStrip(
    pending: List<ChaoxingHomework>,
    now: LocalDateTime,
    updatedAt: String,
    onClick: () -> Unit,
) {
    val first = pending.first()
    val detail = listOfNotNull(
        first.courseName.takeIf { it.isNotBlank() },
        first.deadlineText.takeIf { it.isNotBlank() }?.let { "截止 $it" },
    ).joinToString(" · ")
    TodayReminderCard(
        title = "待交作业（${pending.size}） · ${first.title}",
        badge = if (first.deadlineDateTime() == null) "待交" else first.countdownBadge(now),
        detail = detail,
        timestamp = reminderUpdatedLabel(updatedAt),
        urgent = first.isOverdue(now) || first.isUrgent(now),
        onClick = onClick,
    )
}

@Composable
private fun UpcomingExamStrip(
    exam: ExamItem,
    today: LocalDate,
    updatedAt: String,
    onClick: () -> Unit,
) {
    val days = exam.daysUntil(today)
    val badge = when {
        days == null -> "待考"
        days <= 0L -> "今天考试"
        days == 1L -> "明天考试"
        else -> "剩 $days 天"
    }
    val time = listOf(exam.dateIso, exam.startTime).filter { it.isNotBlank() }.joinToString(" ")
    TodayReminderCard(
        title = "最近考试 · ${exam.courseName}",
        badge = badge,
        detail = listOf(time, exam.location).filter { it.isNotBlank() }.joinToString(" · "),
        timestamp = reminderUpdatedLabel(updatedAt),
        urgent = days != null && days <= 3L,
        onClick = onClick,
    )
}

@Composable
private fun TodayReminderCard(
    title: String,
    badge: String,
    detail: String,
    timestamp: String?,
    urgent: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(RadiusCard)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = PagePaddingH)
            .shadow(ElevationCard, shape, ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(shape)
            .background(Surface)
            .heightIn(min = TouchTargetMin)
            .semantics { role = Role.Button }
            .bouncyClick(pressedScale = 0.975f, onClick = onClick)
            .padding(horizontal = CardPadding, vertical = Space12),
        verticalArrangement = Arrangement.spacedBy(Space4),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = TextItem, color = InkPrimary)
            Spacer(Modifier.width(Space8))
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                modifier = Modifier.size(IconSizeSmall),
                tint = InkSecondary,
            )
        }
        Text(
            text = badge,
            style = TextCaption.copy(fontWeight = FontWeight.Bold),
            color = if (urgent) UrgentText else SemanticBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(RadiusPill))
                .background(if (urgent) UrgentFill else NextCourseFill)
                .padding(horizontal = Space8, vertical = Space2),
        )
        if (detail.isNotBlank()) Text(detail, style = TextCaption, color = InkSecondary)
        timestamp?.let {
            Text(it, style = TextCaption, color = InkSecondary)
        }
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
                        text = "${state.minutesUntil} 分钟后开始",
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
