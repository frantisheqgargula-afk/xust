package com.zhou.kebiao.data

import java.time.ZonedDateTime

enum class MuteAction { ENTER_CLASS, LEAVE_CLASS }

data class MuteEvent(
    val triggerAt: ZonedDateTime,
    val action: MuteAction,
    val courseName: String,
)

private data class ClassMuteInterval(
    val start: ZonedDateTime,
    val end: ZonedDateTime,
    val courseName: String,
)

const val AUTO_MUTE_DEFAULT_LEAD_MINUTES = 2
const val AUTO_MUTE_DEFAULT_MERGE_GAP_MINUTES = 10

/**
 * 计算未来上课自动静音 / 下课恢复的事件序列：
 * - 上课前 [leadMinutes] 分钟进入静音/震动；
 * - 间隔不超过 [mergeGapMinutes] 分钟的连堂课自动合并为同一静音区间，避免课间反复切换。
 */
fun upcomingAutoMuteEvents(
    timetable: Timetable,
    now: ZonedDateTime,
    leadMinutes: Int = AUTO_MUTE_DEFAULT_LEAD_MINUTES,
    mergeGapMinutes: Int = AUTO_MUTE_DEFAULT_MERGE_GAP_MINUTES,
): List<MuteEvent> {
    val merged = mergedClassIntervals(timetable, now, leadMinutes, mergeGapMinutes)
    val events = ArrayList<MuteEvent>(merged.size * 2)
    for (interval in merged) {
        if (interval.start.isAfter(now)) {
            events += MuteEvent(interval.start, MuteAction.ENTER_CLASS, interval.courseName)
        }
        if (interval.end.isAfter(now)) {
            events += MuteEvent(interval.end, MuteAction.LEAVE_CLASS, interval.courseName)
        }
    }
    return events.sortedWith(compareBy<MuteEvent> { it.triggerAt }.thenBy { it.action.ordinal })
}

/** 当前时刻是否处于某节正在进行的课（含课前提前 [leadMinutes] 缓冲）内。 */
fun isCurrentlyInClass(
    timetable: Timetable,
    now: ZonedDateTime,
    leadMinutes: Int = AUTO_MUTE_DEFAULT_LEAD_MINUTES,
    mergeGapMinutes: Int = AUTO_MUTE_DEFAULT_MERGE_GAP_MINUTES,
): Boolean {
    val merged = mergedClassIntervals(timetable, now, leadMinutes, mergeGapMinutes)
    return merged.any { !now.isBefore(it.start) && now.isBefore(it.end) }
}

private fun mergedClassIntervals(
    timetable: Timetable,
    now: ZonedDateTime,
    leadMinutes: Int,
    mergeGapMinutes: Int,
): List<ClassMuteInterval> {
    val firstMonday = timetable.firstMondayDate()
    val cutoffDate = now.toLocalDate().minusDays(1)
    val raw = mutableListOf<ClassMuteInterval>()

    for (course in timetable.courses) {
        if (course.dayOfWeek !in 1..7) continue
        val startTime = timetable.periods.startOf(course.startPeriod) ?: continue
        val endTime = timetable.periods.endOf(course.endPeriod) ?: continue
        if (!endTime.isAfter(startTime)) continue

        val lastWeek = minOf(course.endWeek, timetable.totalWeeks)
        for (week in maxOf(course.startWeek, 1)..lastWeek) {
            if (!course.isActiveIn(week)) continue
            val date = firstMonday.plusDays(((week - 1) * 7 + (course.dayOfWeek - 1)).toLong())
            if (date.isBefore(cutoffDate)) continue

            val enterAt = date.atTime(startTime).atZone(now.zone).minusMinutes(leadMinutes.toLong())
            val leaveAt = date.atTime(endTime).atZone(now.zone)
            raw += ClassMuteInterval(enterAt, leaveAt, course.name.ifBlank { "课程" })
        }
    }
    if (raw.isEmpty()) return emptyList()

    raw.sortWith(compareBy<ClassMuteInterval> { it.start }.thenBy { it.end })
    val merged = mutableListOf(raw.first())
    for (i in 1 until raw.size) {
        val next = raw[i]
        val prev = merged.last()
        if (!next.start.isAfter(prev.end.plusMinutes(mergeGapMinutes.toLong()))) {
            val combinedEnd = if (next.end.isAfter(prev.end)) next.end else prev.end
            val combinedName = if (next.start.isAfter(prev.end)) prev.courseName else next.courseName
            merged[merged.lastIndex] = prev.copy(end = combinedEnd, courseName = combinedName)
        } else {
            merged += next
        }
    }
    return merged.filter { it.end.isAfter(now) }
}
