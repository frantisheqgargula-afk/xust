package com.zhou.kebiao.widget

import com.zhou.kebiao.chaoxing.ChaoxingParser
import com.zhou.kebiao.chaoxing.ChaoxingSavedState
import com.zhou.kebiao.data.Course
import com.zhou.kebiao.life.parcel.ParcelSavedState
import com.zhou.kebiao.data.ExamItem
import com.zhou.kebiao.data.ExamSchedule
import com.zhou.kebiao.data.PeriodTime
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.daysUntil
import com.zhou.kebiao.data.endOf
import com.zhou.kebiao.data.firstMondayDate
import com.zhou.kebiao.data.isActiveIn
import com.zhou.kebiao.data.partitionExams
import com.zhou.kebiao.data.startOf
import com.zhou.kebiao.data.weekOf
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class WidgetCourseRow(
    val name: String,
    val timeRange: String,
    val location: String,
    val isOngoing: Boolean,
    val isNext: Boolean,
    val isEnded: Boolean,
)

data class TodayWidgetSnapshot(
    val headerDate: String,
    val weekBadge: String,
    val courses: List<WidgetCourseRow>,
    val emptyMessage: String?,
)

data class CountdownWidgetSnapshot(
    val courseBadge: String,
    val courseTitle: String,
    val courseDetail: String,
    val examBadge: String,
    val examTitle: String,
    val examDetail: String,
    val hasUpcomingExam: Boolean,
)

data class WidgetHomeworkRow(
    val title: String,
    val courseAndDeadline: String,
    val badge: String,
    val isUrgent: Boolean,
    val isOverdue: Boolean,
)

data class HomeworkWidgetSnapshot(
    val subtitle: String,
    val countBadge: String,
    val hasUrgent: Boolean,
    val rows: List<WidgetHomeworkRow>,
    val emptyMessage: String?,
)

data class WidgetParcelRow(
    val code: String,
    val stationAndMeta: String,
    val platformHint: String,
)

data class ParcelWidgetSnapshot(
    val subtitle: String,
    val countBadge: String,
    val hasPending: Boolean,
    val rows: List<WidgetParcelRow>,
    val emptyMessage: String?,
)

/**
 * 桌面小组件展示数据的纯函数构建器（无 Android 依赖，可直接 JVM 单测）。
 */
object WidgetSnapshotBuilder {

    private val WEEKDAY_CN = listOf("周一", "周二", "周三", "周四", "周五", "周六", "周日")
    private val HHMM: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun buildToday(
        timetable: Timetable,
        now: LocalDateTime = LocalDateTime.now(),
    ): TodayWidgetSnapshot {
        val today = now.toLocalDate()
        val nowTime = now.toLocalTime()
        val week = weekOf(timetable.firstMondayDate(), today)
        val headerDate = "${today.monthValue}月${today.dayOfMonth}日 ${WEEKDAY_CN[today.dayOfWeek.value - 1]}"
        val weekBadge = when {
            week <= 0 -> "未开学"
            week > timetable.totalWeeks -> "已结课"
            else -> "第${week}周"
        }

        if (timetable.courses.isEmpty()) {
            return TodayWidgetSnapshot(
                headerDate = headerDate,
                weekBadge = weekBadge,
                courses = emptyList(),
                emptyMessage = "还没有课表，点此同步教务系统",
            )
        }
        if (week <= 0) {
            return TodayWidgetSnapshot(
                headerDate = headerDate,
                weekBadge = weekBadge,
                courses = emptyList(),
                emptyMessage = "新学期尚未开始（${timetable.firstMonday}）",
            )
        }
        if (week > timetable.totalWeeks) {
            return TodayWidgetSnapshot(
                headerDate = headerDate,
                weekBadge = weekBadge,
                courses = emptyList(),
                emptyMessage = "本学期课程已结束",
            )
        }

        val todayCourses = activeCoursesOn(timetable, today, week)
        if (todayCourses.isEmpty()) {
            return TodayWidgetSnapshot(
                headerDate = headerDate,
                weekBadge = weekBadge,
                courses = emptyList(),
                emptyMessage = "今天没课，自由安排时间",
            )
        }

        val nextIndex = todayCourses.indexOfFirst { course ->
            val end = timetable.periods.endOf(course.endPeriod)
            end == null || end > nowTime
        }

        val rows = todayCourses.mapIndexed { index, course ->
            val start = timetable.periods.startOf(course.startPeriod)
            val end = timetable.periods.endOf(course.endPeriod)
            val ended = nextIndex == -1 || index < nextIndex
            val isNext = index == nextIndex
            val isOngoing = isNext && start != null && end != null && !nowTime.isBefore(start) && nowTime.isBefore(end)
            val timeRange = formatTimeRange(start, end, course)
            WidgetCourseRow(
                name = course.name,
                timeRange = timeRange,
                location = course.location.ifBlank { "未排教室" },
                isOngoing = isOngoing,
                isNext = isNext,
                isEnded = ended,
            )
        }

        return TodayWidgetSnapshot(
            headerDate = headerDate,
            weekBadge = weekBadge,
            courses = rows,
            emptyMessage = null,
        )
    }

    fun buildCountdown(
        timetable: Timetable,
        examSchedule: ExamSchedule,
        now: LocalDateTime = LocalDateTime.now(),
    ): CountdownWidgetSnapshot {
        val today = now.toLocalDate()
        val nowTime = now.toLocalTime()
        val todayWeek = weekOf(timetable.firstMondayDate(), today)

        val (courseBadge, courseTitle, courseDetail) = resolveNextCourse(timetable, today, nowTime, todayWeek)

        val (upcomingExams, _) = partitionExams(examSchedule.items, now)
        val nextExam = upcomingExams.firstOrNull()
        val (examBadge, examTitle, examDetail, hasUpcoming) = if (nextExam == null) {
            ExamSummary("考试", "暂无待考科目", "点击同步或手动添加考试安排", false)
        } else {
            val days = nextExam.daysUntil(today)
            val badge = when {
                days == null -> "待考"
                days <= 0L -> "今天"
                days == 1L -> "明天"
                else -> "剩${days}天"
            }
            val detail = buildString {
                if (nextExam.dateIso.isNotBlank()) {
                    append(nextExam.dateIso.removePrefix("${today.year}-"))
                    if (nextExam.startTime.isNotBlank()) {
                        append(" ").append(nextExam.startTime)
                        if (nextExam.endTime.isNotBlank()) append("-").append(nextExam.endTime)
                    }
                } else if (nextExam.timeText.isNotBlank()) {
                    append(nextExam.timeText)
                }
                if (nextExam.location.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(nextExam.location)
                }
                if (nextExam.seatNumber.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append("${nextExam.seatNumber}座")
                }
            }.ifBlank { "时间地点待公布" }
            ExamSummary(badge, nextExam.courseName, detail, true)
        }

        return CountdownWidgetSnapshot(
            courseBadge = courseBadge,
            courseTitle = courseTitle,
            courseDetail = courseDetail,
            examBadge = examBadge,
            examTitle = examTitle,
            examDetail = examDetail,
            hasUpcomingExam = hasUpcoming,
        )
    }

    fun buildHomework(
        state: ChaoxingSavedState,
        now: LocalDateTime = LocalDateTime.now(),
    ): HomeworkWidgetSnapshot {
        if (!state.isLoggedIn) {
            return HomeworkWidgetSnapshot(
                subtitle = "未登录",
                countBadge = "去登录",
                hasUrgent = false,
                rows = emptyList(),
                emptyMessage = "点此登录超星学习通同步作业与 DDL",
            )
        }

        val pending = ChaoxingParser.sortHomeworksByUrgency(state.pendingHomeworks, now)
        val taskRemain = state.totalPendingTaskPoints
        val sub = buildString {
            if (state.updatedAt.isNotBlank()) append("更新 ${state.updatedAt}")
            if (taskRemain > 0) {
                if (isNotEmpty()) append(" · ")
                append("任务点剩 $taskRemain")
            }
        }.ifBlank { "学习通已连接" }

        if (pending.isEmpty()) {
            return HomeworkWidgetSnapshot(
                subtitle = sub,
                countBadge = "待交 0",
                hasUrgent = false,
                rows = emptyList(),
                emptyMessage = if (taskRemain > 0) {
                    "暂无待交作业，还有 $taskRemain 个章节任务点待完成"
                } else {
                    "所有监控课程暂无待交作业"
                },
            )
        }

        val rows = pending.map { hw ->
            val overdue = hw.isOverdue(now)
            val urgent = overdue || hw.isUrgent(now)
            val meta = buildString {
                append(hw.courseName)
                if (hw.deadlineText.isNotBlank()) append(" · 截止 ").append(hw.deadlineText)
            }
            WidgetHomeworkRow(
                title = hw.title,
                courseAndDeadline = meta,
                badge = hw.countdownBadge(now),
                isUrgent = urgent,
                isOverdue = overdue,
            )
        }

        return HomeworkWidgetSnapshot(
            subtitle = sub,
            countBadge = "待交 ${pending.size}",
            hasUrgent = rows.any { it.isUrgent },
            rows = rows,
            emptyMessage = null,
        )
    }

    fun buildParcel(state: ParcelSavedState): ParcelWidgetSnapshot {
        val pending = state.pendingItems
        val stationCount = pending.map { it.station }.distinct().size
        val sub = when {
            pending.isNotEmpty() -> "$stationCount 个驿站 · 点此亮身份码"
            state.lastScanAt.isNotBlank() -> "扫描于 ${state.lastScanAt}"
            else -> "点此扫描取件短信"
        }
        if (pending.isEmpty()) {
            return ParcelWidgetSnapshot(
                subtitle = sub,
                countBadge = "待取 0",
                hasPending = false,
                rows = emptyList(),
                emptyMessage = "暂无待取快递，点此扫描短信或亮身份码",
            )
        }
        val rows = pending.map { item ->
            val meta = buildList {
                add(item.station)
                if (item.carrier.isNotBlank() && !item.station.contains(item.carrier)) add(item.carrier)
                if (item.note.isNotBlank()) add(item.note)
            }.joinToString(" · ")
            WidgetParcelRow(
                code = item.code,
                stationAndMeta = meta,
                platformHint = item.suggestedPlatform(),
            )
        }
        return ParcelWidgetSnapshot(
            subtitle = sub,
            countBadge = "待取 ${pending.size}",
            hasPending = true,
            rows = rows,
            emptyMessage = null,
        )
    }

    /**
     * 计算下一次需要自动刷新小组件的时刻：取「今天剩余课程的开始/结束时间」与「明日 00:01」的最小值。
     */
    fun nextRefreshTime(
        timetable: Timetable,
        now: LocalDateTime = LocalDateTime.now(),
    ): LocalDateTime {
        val today = now.toLocalDate()
        val tomorrowStart = today.plusDays(1).atTime(0, 1)
        val week = weekOf(timetable.firstMondayDate(), today)
        if (week !in 1..timetable.totalWeeks) return tomorrowStart

        val candidates = mutableListOf(tomorrowStart)
        for (course in activeCoursesOn(timetable, today, week)) {
            timetable.periods.startOf(course.startPeriod)?.let { start ->
                val dt = LocalDateTime.of(today, start)
                if (dt.isAfter(now)) candidates += dt
            }
            timetable.periods.endOf(course.endPeriod)?.let { end ->
                val dt = LocalDateTime.of(today, end).plusMinutes(1)
                if (dt.isAfter(now)) candidates += dt
            }
        }
        return candidates.minOrNull() ?: tomorrowStart
    }

    private data class ExamSummary(
        val badge: String,
        val title: String,
        val detail: String,
        val hasUpcoming: Boolean,
    )

    private fun resolveNextCourse(
        timetable: Timetable,
        today: LocalDate,
        nowTime: LocalTime,
        todayWeek: Int,
    ): Triple<String, String, String> {
        if (timetable.courses.isEmpty()) {
            return Triple("课表", "尚未导入课表", "点此登录西科大教务同步")
        }
        if (todayWeek in 1..timetable.totalWeeks) {
            val todayCourses = activeCoursesOn(timetable, today, todayWeek)
            val next = todayCourses.firstOrNull { course ->
                val end = timetable.periods.endOf(course.endPeriod)
                end == null || end > nowTime
            }
            if (next != null) {
                val start = timetable.periods.startOf(next.startPeriod)
                val end = timetable.periods.endOf(next.endPeriod)
                val ongoing = start != null && end != null && !nowTime.isBefore(start) && nowTime.isBefore(end)
                val badge = if (ongoing) "上课中" else "下一节"
                val detail = buildString {
                    append(formatTimeRange(start, end, next))
                    if (next.location.isNotBlank()) append(" · @").append(next.location)
                }
                return Triple(badge, next.name, detail)
            }
        }

        // 今天没有剩余课程时，自动预告明天的第一节课
        val tomorrow = today.plusDays(1)
        val tomorrowWeek = weekOf(timetable.firstMondayDate(), tomorrow)
        if (tomorrowWeek in 1..timetable.totalWeeks) {
            val firstTomorrow = activeCoursesOn(timetable, tomorrow, tomorrowWeek).firstOrNull()
            if (firstTomorrow != null) {
                val start = timetable.periods.startOf(firstTomorrow.startPeriod)
                val end = timetable.periods.endOf(firstTomorrow.endPeriod)
                val detail = buildString {
                    append("明天 ").append(formatTimeRange(start, end, firstTomorrow))
                    if (firstTomorrow.location.isNotBlank()) append(" · @").append(firstTomorrow.location)
                }
                return Triple("明日首节", firstTomorrow.name, detail)
            }
        }

        return Triple("空闲", "今明两天均无课", "点此查看本周课表")
    }

    private fun activeCoursesOn(timetable: Timetable, date: LocalDate, week: Int): List<Course> =
        timetable.courses
            .filter { it.dayOfWeek == date.dayOfWeek.value && it.isActiveIn(week) }
            .sortedBy { it.startPeriod }

    private fun formatTimeRange(start: LocalTime?, end: LocalTime?, course: Course): String =
        if (start != null && end != null) {
            "${start.format(HHMM)}-${end.format(HHMM)}"
        } else {
            "第${course.startPeriod}-${course.endPeriod}节"
        }
}
