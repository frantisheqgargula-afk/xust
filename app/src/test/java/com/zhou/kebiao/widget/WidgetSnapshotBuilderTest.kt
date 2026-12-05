package com.zhou.kebiao.widget

import com.zhou.kebiao.data.Course
import com.zhou.kebiao.data.ExamItem
import com.zhou.kebiao.data.ExamSchedule
import com.zhou.kebiao.data.WeekType
import com.zhou.kebiao.data.defaultTimetable
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class WidgetSnapshotBuilderTest {

    @Test
    fun todayWidgetHighlightsNextAndOngoingClasses() {
        val timetable = defaultTimetable().copy(
            firstMonday = "2026-08-31",
            courses = listOf(
                Course("高等数学", 1, 16, WeekType.EVERY, dayOfWeek = 1, startPeriod = 1, endPeriod = 2, location = "15-201", teacher = "张"),
                Course("大学物理", 1, 16, WeekType.EVERY, dayOfWeek = 1, startPeriod = 3, endPeriod = 4, location = "15-305", teacher = "李"),
                Course("数据结构", 1, 16, WeekType.EVEN, dayOfWeek = 1, startPeriod = 5, endPeriod = 6, location = "16-101", teacher = "王"),
            ),
        )

        // Week 1 Monday 08:30 -> 高等数学 is ongoing, 数据结构 (EVEN) excluded
        val morning = LocalDateTime.of(2026, 8, 31, 8, 30)
        val snap = WidgetSnapshotBuilder.buildToday(timetable, morning)
        assertEquals("8月31日 周一", snap.headerDate)
        assertEquals("第1周", snap.weekBadge)
        assertNull(snap.emptyMessage)
        assertEquals(2, snap.courses.size)
        assertTrue(snap.courses[0].isOngoing)
        assertTrue(snap.courses[0].isNext)
        assertEquals("08:05-09:50", snap.courses[0].timeRange)

        // Week 1 Monday 10:00 -> 高等数学 ended, 大学物理 is next
        val midMorning = LocalDateTime.of(2026, 8, 31, 10, 0)
        val snap2 = WidgetSnapshotBuilder.buildToday(timetable, midMorning)
        assertTrue(snap2.courses[0].isEnded)
        assertTrue(snap2.courses[1].isNext)
    }

    @Test
    fun countdownWidgetPreviewsTomorrowAndNearestExam() {
        val timetable = defaultTimetable().copy(
            firstMonday = "2026-08-31",
            courses = listOf(
                Course("早八英语", 1, 16, WeekType.EVERY, dayOfWeek = 2, startPeriod = 1, endPeriod = 2, location = "临潼A-102", teacher = ""),
            ),
        )
        val exams = ExamSchedule(
            items = listOf(
                ExamItem(
                    id = "1",
                    courseName = "数据结构",
                    dateIso = "2026-09-05",
                    startTime = "09:00",
                    endTime = "11:00",
                    location = "临潼B-201",
                    seatNumber = "12",
                )
            )
        )

        val mondayEvening = LocalDateTime.of(2026, 8, 31, 20, 0)
        val snap = WidgetSnapshotBuilder.buildCountdown(timetable, exams, mondayEvening)
        assertEquals("明日首节", snap.courseBadge)
        assertEquals("早八英语", snap.courseTitle)
        assertEquals("剩5天", snap.examBadge)
        assertEquals("数据结构", snap.examTitle)
        assertTrue(snap.examDetail.contains("12座"))
    }
}
