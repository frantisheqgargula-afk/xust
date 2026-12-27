package com.zhou.kebiao.ui.today

import com.zhou.kebiao.chaoxing.ChaoxingHomework
import com.zhou.kebiao.data.ExamItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDateTime

class TodayReminderOrderTest {
    private val now = LocalDateTime.parse("2026-12-26T09:00:00")
    private val exam = ExamItem("exam", "模拟考试", dateIso = "2026-12-26", startTime = "10:00")
    private val homework = ChaoxingHomework("hw", "course", "课程", "作业", deadlineIso = "2026-12-26T09:30:00")

    @Test
    fun `有明确时间的提醒按先后排列`() {
        assertEquals(listOf(TodayReminder.HOMEWORK, TodayReminder.EXAM, TodayReminder.PARCEL),
            orderTodayReminders(exam, homework, true, now))
        assertEquals(listOf(TodayReminder.EXAM, TodayReminder.HOMEWORK),
            orderTodayReminders(exam.copy(startTime = "09:15"), homework, false, now))
    }

    @Test
    fun `未定时间与已截止事项不抢占近期提醒`() {
        assertEquals(listOf(TodayReminder.HOMEWORK, TodayReminder.EXAM),
            orderTodayReminders(exam.copy(startTime = "另行通知"), homework, false, now))
        assertEquals(listOf(TodayReminder.EXAM, TodayReminder.HOMEWORK, TodayReminder.PARCEL),
            orderTodayReminders(exam, homework.copy(deadlineIso = "2026-12-25T09:30:00"), true, now))
    }

    @Test
    fun `没有待办或更新时间时不生成内容`() {
        assertEquals(emptyList<TodayReminder>(), orderTodayReminders(null, null, false, now))
        assertNull(reminderUpdatedLabel("  "))
        assertEquals("数据更新：12-26 09:00", reminderUpdatedLabel("2026-12-26T09:00:00"))
        assertEquals("数据更新：12-26 09:00", reminderUpdatedLabel("2026-12-26 09:00"))
        assertEquals("数据更新：12-26 09:00", reminderUpdatedLabel("12-26 09:00"))
    }
}
