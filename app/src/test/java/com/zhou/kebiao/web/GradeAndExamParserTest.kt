package com.zhou.kebiao.web

import com.zhou.kebiao.data.ExamItem
import com.zhou.kebiao.data.computeGpaSummary
import com.zhou.kebiao.data.groupGradesBySemester
import com.zhou.kebiao.data.mergeSyncedExams
import com.zhou.kebiao.data.partitionExams
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

class GradeAndExamParserTest {

    @Test
    fun parseStandardZfsoftGradesAndComputeGpa() {
        val raw = """
            {
              "items": [
                {
                  "kcmc": "高等数学A(1)",
                  "kch": "MATH101",
                  "xnmmc": "2025-2026",
                  "xqmmc": "1",
                  "xf": "5.0",
                  "cj": "90",
                  "bfzcj": "90",
                  "jd": "4.0",
                  "kcxzmc": "必修课",
                  "ksxz": "正常考试",
                  "jsxm": "张老师"
                },
                {
                  "kcmc": "大学英语(1)",
                  "kch": "ENG101",
                  "xnm": "2025",
                  "xqm": "3",
                  "xf": "3.0",
                  "cj": "良好",
                  "kcxzmc": "必修课",
                  "ksxz": "正常考试",
                  "jsxm": "李老师"
                },
                {
                  "kcmc": "音乐鉴赏",
                  "kch": "ART001",
                  "xnmmc": "2025-2026",
                  "xqmmc": "2",
                  "xf": "2.0",
                  "cj": "80",
                  "jd": "3.0",
                  "kcxzmc": "公共选修课",
                  "ksxz": "正常考试"
                },
                {
                  "kcmc": "线性代数",
                  "kch": "MATH102",
                  "xnmmc": "2025-2026",
                  "xqmmc": "2",
                  "xf": "3.0",
                  "cj": "55",
                  "jd": "0.0",
                  "kcxzmc": "必修课",
                  "ksxz": "正常考试"
                },
                {
                  "kcmc": "线性代数",
                  "kch": "MATH102",
                  "xnmmc": "2025-2026",
                  "xqmmc": "2",
                  "xf": "3.0",
                  "cj": "68",
                  "jd": "1.8",
                  "kcxzmc": "必修课",
                  "ksxz": "补考"
                },
                {
                  "kcmc": "作废课程",
                  "kch": "VOID1",
                  "xnmmc": "2025-2026",
                  "xqmmc": "1",
                  "xf": "2.0",
                  "cj": "100",
                  "jd": "5.0",
                  "sfcjzf": "是"
                }
              ]
            }
        """.trimIndent()

        val result = GradeJsonParser.parse(raw)
        assertTrue(result is GradeParseResult.Success)
        val items = (result as GradeParseResult.Success).items
        assertEquals(6, items.size)

        // Check normalized year/term & five-level mapping
        val eng = items.first { it.courseCode == "ENG101" }
        assertEquals("2025-2026 第1学期", eng.semester)
        assertEquals(85.0, eng.numericScore!!, 0.001)
        assertEquals(3.5, eng.gradePoint!!, 0.001)
        assertTrue(eng.gradePointEstimated)

        // Summary including all valid courses (5 valid, 1 invalid ignored)
        val allSummary = computeGpaSummary(items, includeElectives = true, includeRetake = true)
        assertEquals(5, allSummary.courseCount)
        assertEquals(4, allSummary.passedCount)
        assertEquals(1, allSummary.failedCount)
        assertEquals(16.0, allSummary.totalCredits, 0.001)
        assertEquals(13.0, allSummary.earnedCredits, 0.001)
        // GPA = (5*4.0 + 3*3.5 + 2*3.0 + 3*0.0 + 3*1.8) / 16 = (20 + 10.5 + 6 + 0 + 5.4) / 16 = 41.9 / 16 = 2.61875
        assertEquals(41.9 / 16.0, allSummary.gpa!!, 0.001)

        // Summary excluding electives and retakes
        val coreSummary = computeGpaSummary(items, includeElectives = false, includeRetake = false)
        assertEquals(3, coreSummary.courseCount)
        assertEquals(11.0, coreSummary.totalCredits, 0.001)

        // Semester grouping sorted newest first
        val groups = groupGradesBySemester(items)
        assertEquals(2, groups.size)
        assertEquals("2025-2026 第2学期", groups[0].semester)
        assertEquals("2025-2026 第1学期", groups[1].semester)
    }

    @Test
    fun parseExamTimeVariantsAndPartition() {
        val t1 = ExamJsonParser.parseExamTime("2026-12-28(09:00-11:00)")
        assertEquals("2026-12-28", t1.dateIso)
        assertEquals("09:00", t1.startTime)
        assertEquals("11:00", t1.endTime)

        val t2 = ExamJsonParser.parseExamTime("2026年12月5日（8:30～10:30）")
        assertEquals("2026-12-05", t2.dateIso)
        assertEquals("08:30", t2.startTime)
        assertEquals("10:30", t2.endTime)

        val raw = """
            {
              "items": [
                {
                  "kcmc": "数据结构",
                  "kch": "CS201",
                  "kssj": "2026-12-20(14:30-16:30)",
                  "cdmc": "临潼教学楼B-203",
                  "cdxqmc": "临潼校区",
                  "zwh": "18",
                  "ksmc": "期末考试",
                  "xf": "4.0",
                  "ksfs": "闭卷",
                  "xnm": "2026",
                  "xqm": "3"
                },
                {
                  "kcmc": "计算机组成原理",
                  "kch": "CS202",
                  "kssj": "2026-12-10(09:00-11:00)",
                  "cdmc": "临潼教学楼A-101",
                  "zwh": "05",
                  "ksmc": "期末考试"
                },
                {
                  "kcmc": "工程训练",
                  "kch": "ENG200",
                  "kssj": "2026-11-20(09:00-11:00)",
                  "cdmc": "实训中心"
                }
              ]
            }
        """.trimIndent()

        val result = ExamJsonParser.parse(raw)
        assertTrue(result is ExamParseResult.Success)
        val exams = (result as ExamParseResult.Success).items
        assertEquals(3, exams.size)

        val now = LocalDateTime.of(2026, 12, 2, 22, 0)
        val (upcoming, finished) = partitionExams(exams, now)
        assertEquals(2, upcoming.size)
        assertEquals("计算机组成原理", upcoming[0].courseName)
        assertEquals("数据结构", upcoming[1].courseName)
        assertEquals(1, finished.size)
        assertEquals("工程训练", finished[0].courseName)

        // Manual exams survive sync merge
        val manualExam = ExamItem(
            id = "manual:1",
            courseName = "英语六级",
            dateIso = "2026-12-12",
            startTime = "15:00",
            endTime = "17:25",
            location = "15号楼302",
            manual = true,
        )
        val merged = mergeSyncedExams(existing = listOf(manualExam, exams[0]), synced = listOf(exams[1]))
        assertEquals(2, merged.size)
        assertNotNull(merged.find { it.id == "manual:1" })
        assertFalse(merged.any { it.courseName == "数据结构" })
    }
}
