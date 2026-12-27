package com.zhou.kebiao.ui.today

import com.zhou.kebiao.chaoxing.ChaoxingHomework
import com.zhou.kebiao.data.ExamItem
import com.zhou.kebiao.data.examDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

internal enum class TodayReminder { EXAM, HOMEWORK, PARCEL }

/** 已知的近期时间优先；未定时间、已截止的作业和无截止时间的取件随后展示。 */
internal fun orderTodayReminders(
    exam: ExamItem?,
    homework: ChaoxingHomework?,
    hasParcels: Boolean,
    now: LocalDateTime,
): List<TodayReminder> = buildList {
    val examAt = exam?.let { item ->
        item.examDate()?.let { date ->
            val start = runCatching { LocalTime.parse(item.startTime) }.getOrNull()
            // 正在考试时不把已经到点的提醒排到最后。
            maxOf(date.atTime(start ?: LocalTime.MAX), now)
        }
    }
    val homeworkAt = homework?.deadlineDateTime()?.takeIf { it >= now }
    examAt?.let { add(TodayReminder.EXAM to it) }
    homeworkAt?.let { add(TodayReminder.HOMEWORK to it) }
}.sortedWith(compareBy<Pair<TodayReminder, LocalDateTime>> { it.second }.thenBy { it.first.ordinal })
    .map { it.first }
    .toMutableList()
    .apply {
        if (exam != null && TodayReminder.EXAM !in this) add(TodayReminder.EXAM)
        if (homework != null && TodayReminder.HOMEWORK !in this) add(TodayReminder.HOMEWORK)
        if (hasParcels) add(TodayReminder.PARCEL)
    }

private val reminderTimePattern = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val localDataTimePattern = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** 服务原本就可能返回已格式化时间；没有记录时不暗示刚刷新过。 */
internal fun reminderUpdatedLabel(updatedAt: String): String? =
    updatedAt.trim().takeIf { it.isNotEmpty() }?.let { raw ->
        val time = runCatching { LocalDateTime.parse(raw) }.getOrNull()
            ?: runCatching { LocalDateTime.parse(raw, localDataTimePattern) }.getOrNull()
        val timestamp = time?.format(reminderTimePattern) ?: raw
        "数据更新：$timestamp"
    }
