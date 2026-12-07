package com.zhou.kebiao.notify

import com.zhou.kebiao.data.Course
import com.zhou.kebiao.data.MuteAction
import com.zhou.kebiao.data.PeriodTime
import com.zhou.kebiao.data.Timetable
import com.zhou.kebiao.data.WeekType
import com.zhou.kebiao.data.isCurrentlyInClass
import com.zhou.kebiao.data.upcomingAutoMuteEvents
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class AutoMuteAndCapsuleTest {

    private val zone = ZoneId.of("Asia/Shanghai")

    private val periods = listOf(
        PeriodTime(1, "08:00", "08:45"),
        PeriodTime(2, "08:55", "09:40"),
        PeriodTime(3, "10:00", "10:45"),
        PeriodTime(4, "10:55", "11:40"),
        PeriodTime(5, "14:00", "14:45"),
        PeriodTime(6, "14:55", "15:40"),
    )

    private fun sampleTimetable(): Timetable {
        // 第1周周一是 2026-08-31；2026-12-05 是周六，2026-12-07 是第15周周一
        val courses = listOf(
            // 周一 1-2 节 (08:00-09:40) 与 3-4 节 (10:00-11:40)：课间 20 分钟 (>10分)，应分开排期
            Course("高等数学", 14, 15, WeekType.EVERY, 1, 1, 2, "教A-101", "张老师"),
            Course("线性代数", 14, 15, WeekType.EVERY, 1, 3, 4, "教B-202", "李老师"),
            // 周二连堂测试：1-2节(08:00-09:40) + 3-4节(10:00-11:40) 若 mergeGapMinutes=25 则合并
            Course("程序设计", 15, 15, WeekType.EVERY, 2, 1, 2, "实验楼", "王老师"),
            Course("数据结构", 15, 15, WeekType.EVERY, 2, 3, 4, "实验楼", "王老师"),
        )
        return Timetable("2026-2027-1", "2026-08-31", 18, periods, courses, emptyList())
    }

    @Test
    fun autoMute_mergesBackToBackClassesWithinGapAndDetectsInClass() {
        val tt = sampleTimetable()
        // 第15周周二（2026-12-08）07:30，开启 25 分钟课间合并
        val tueMorning = ZonedDateTime.of(2026, 12, 8, 7, 30, 0, 0, zone)
        val events = upcomingAutoMuteEvents(tt, tueMorning, leadMinutes = 2, mergeGapMinutes = 25)
        // 周二两门连堂应合并为一个区间：07:58 ENTER，11:40 LEAVE
        assertEquals(2, events.size)
        assertEquals(MuteAction.ENTER_CLASS, events[0].action)
        assertEquals(ZonedDateTime.of(2026, 12, 8, 7, 58, 0, 0, zone), events[0].triggerAt)
        assertEquals(MuteAction.LEAVE_CLASS, events[1].action)
        assertEquals(ZonedDateTime.of(2026, 12, 8, 11, 40, 0, 0, zone), events[1].triggerAt)

        // 07:58（开课前2分钟）已判定为上课静音时段，07:57 则未开始
        assertFalse(isCurrentlyInClass(tt, ZonedDateTime.of(2026, 12, 8, 7, 57, 0, 0, zone), leadMinutes = 2))
        assertTrue(isCurrentlyInClass(tt, ZonedDateTime.of(2026, 12, 8, 7, 58, 0, 0, zone), leadMinutes = 2))
        assertTrue(isCurrentlyInClass(tt, ZonedDateTime.of(2026, 12, 8, 9, 50, 0, 0, zone), leadMinutes = 2, mergeGapMinutes = 25))
    }

    @Test
    fun liveCapsule_computesUpcomingOngoingAndIdleStates() {
        val tt = sampleTimetable()
        // 第15周周一 07:15（距 08:00 高等数学 45 分钟，处于 90 分钟窗口内）
        val upcomingNow = ZonedDateTime.of(2026, 12, 7, 7, 15, 0, 0, zone)
        val st1 = computeClassLiveState(tt, upcomingNow, upcomingWindowMinutes = 90)
        assertTrue(st1 is ClassLiveState.Upcoming)
        st1 as ClassLiveState.Upcoming
        assertEquals("高等数学", st1.courseName)
        assertEquals(45, st1.minutesUntil)

        // 08:50（08:00-09:40 高等数学进行到一半 50/100 分钟 = 50%）
        val ongoingNow = ZonedDateTime.of(2026, 12, 7, 8, 50, 0, 0, zone)
        val st2 = computeClassLiveState(tt, ongoingNow, upcomingWindowMinutes = 90)
        assertTrue(st2 is ClassLiveState.Ongoing)
        st2 as ClassLiveState.Ongoing
        assertEquals("高等数学", st2.courseName)
        assertEquals(50, st2.progressPercent)
        assertEquals(50, st2.remainMinutes)

        // 晚上 20:00 无课 -> Idle
        val idleNow = ZonedDateTime.of(2026, 12, 7, 20, 0, 0, 0, zone)
        assertEquals(ClassLiveState.Idle, computeClassLiveState(tt, idleNow))
        assertNotNull(nextClassLiveTransitionEpochMs(tt, idleNow))
    }

    @Test
    fun liveCapsule_preventsNegativeCountdownAndHandlesEarlyAlarmBoundary() {
        val tt = sampleTimetable()
        // 开课前 2 秒（09:59:58，课表 10:00 开始）：应直接切换为 Ongoing，防止闹钟提前触发卡死在 Upcoming
        val twoSecBeforeStart = ZonedDateTime.of(2026, 12, 7, 9, 59, 58, 0, zone)
        val boundaryState = computeClassLiveState(tt, twoSecBeforeStart, upcomingWindowMinutes = 90)
        assertTrue(boundaryState is ClassLiveState.Ongoing)
        boundaryState as ClassLiveState.Ongoing
        assertEquals("线性代数", boundaryState.courseName)
        assertEquals(0, boundaryState.progressPercent)

        // 课前 10 分钟时，下一次刷新应安排在开课后 2 秒（10:00:02），而不是正好 10:00:00
        val tenMinBefore = ZonedDateTime.of(2026, 12, 7, 9, 50, 0, 0, zone)
        val nextAt = nextClassLiveTransitionEpochMs(tt, tenMinBefore, upcomingWindowMinutes = 90)
        val expectedStartPlus2 = ZonedDateTime.of(2026, 12, 7, 10, 0, 2, 0, zone).toInstant().toEpochMilli()
        assertEquals(expectedStartPlus2, nextAt)

        // 倒计时超时保护：未来时刻精确等于剩余毫秒，已过时刻保底 1000ms（绝不负数）
        assertEquals(60_000L, countdownTimeoutMs(1_060_000L, 1_000_000L))
        assertEquals(1_000L, countdownTimeoutMs(900_000L, 1_000_000L))

        // Android 16/17 实况胶囊短文本长度规范（<= 7 字符，最小 1 分钟）
        assertEquals("剩35分", LiveCapsuleNotifier.formatShortChipText("剩", 35))
        assertEquals("1分后", LiveCapsuleNotifier.formatShortChipText("", 0, "分后"))
        assertTrue(LiveCapsuleNotifier.formatShortChipText("超长前缀测试", 123, "分钟后").length <= 7)
    }
}
