package com.zhou.kebiao.web

import com.zhou.kebiao.data.CreditBucketKind
import com.zhou.kebiao.data.CreditPlanConfig
import com.zhou.kebiao.data.GradeItem
import com.zhou.kebiao.data.SimulatedCourse
import com.zhou.kebiao.data.classifyCourseBucket
import com.zhou.kebiao.data.computeCreditAudit
import com.zhou.kebiao.data.simulateGpa
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AcademicV2Test {

    @Test
    fun emptyRoomParser_buildsBitmasksAndParsesResponse() {
        assertEquals(1L, EmptyRoomParser.weekMask(1))
        assertEquals(8192L, EmptyRoomParser.weekMask(14))
        // 第1、2、3、4节 -> 1 + 2 + 4 + 8 = 15
        assertEquals(15L, EmptyRoomParser.periodMask(listOf(1, 2, 3, 4, 2)))

        val raw = """
            {
              "items": [
                {"cdmc": "临潼教B-203", "jxlmc": "临潼教学楼B区", "xqmc": "临潼校区", "zws": "120", "cdlbmc": "多媒体"},
                {"cdmc": "雁塔主楼-401", "lh": "雁塔主楼", "xqmc": "雁塔校区", "zws": 64, "cdlbmc": "普通教室"}
              ]
            }
        """.trimIndent()
        val list = EmptyRoomParser.parseRooms(raw)
        assertEquals(2, list.size)
        assertEquals("临潼教B-203", list[0].name)
        assertEquals(120, list[0].seats)
        assertEquals("雁塔主楼", list[1].building)
    }

    @Test
    fun creditAudit_classifiesBucketsAndComputesDeficits() {
        val grades = listOf(
            GradeItem("高等数学", "M001", "2025-1", "2025", 1, 5.0, "90", 90.0, 4.0, courseType = "必修课"),
            GradeItem("数据结构实验", "C002", "2025-1", "2025", 1, 1.5, "85", 85.0, 3.5, courseType = "实践环节"),
            GradeItem("音乐鉴赏", "G003", "2025-1", "2025", 1, 2.0, "92", 92.0, 4.2, courseType = "通识选修"),
            GradeItem("算法设计与分析", "E004", "2025-2", "2025", 2, 3.0, "88", 88.0, 3.8, courseType = "专业选修"),
            // 不及格不应计入已修学分
            GradeItem("大学物理", "P005", "2025-2", "2025", 2, 4.0, "52", 52.0, 0.0, courseType = "必修课"),
            // 重修通过同课程号 M001 不重复累加学分
            GradeItem("高等数学", "M001", "2025-2", "2025", 2, 5.0, "95", 95.0, 4.5, courseType = "必修课", examType = "重修"),
        )
        assertEquals(CreditBucketKind.PRACTICE, classifyCourseBucket(grades[1]))
        assertEquals(CreditBucketKind.GENERAL, classifyCourseBucket(grades[2]))
        assertEquals(CreditBucketKind.ELECTIVE, classifyCourseBucket(grades[3]))
        assertEquals(CreditBucketKind.REQUIRED, classifyCourseBucket(grades[0]))

        val plan = CreditPlanConfig(totalTarget = 160.0, requiredTarget = 100.0, electiveTarget = 20.0, generalTarget = 10.0, practiceTarget = 30.0)
        val audit = computeCreditAudit(grades, plan)
        assertEquals(11.5, audit.totalEarned, 0.001)
        assertEquals(148.5, audit.totalDeficit, 0.001)
        assertEquals(4, audit.passedCourseCount)
        assertEquals(5.0, audit.buckets[0].earned, 0.001)
        assertEquals(3.0, audit.buckets[1].earned, 0.001)
        assertEquals(2.0, audit.buckets[2].earned, 0.001)
        assertEquals(1.5, audit.buckets[3].earned, 0.001)
    }

    @Test
    fun gpaSimulator_updatesGpaAndDeltaAccurately() {
        val real = listOf(
            GradeItem("高数", "M1", "2025-1", "2025", 1, 4.0, "80", 80.0, 3.0, courseType = "必修"),
        )
        val sim = listOf(
            SimulatedCourse("s1", "线代", credit = 4.0, score = 90.0), // 估 4.0 绩点
        )
        val res = simulateGpa(real, sim)
        assertEquals(3.0, res.before.gpa!!, 0.001)
        assertEquals(3.5, res.after.gpa!!, 0.001)
        assertEquals(0.5, res.gpaDelta, 0.001)
        assertEquals(4.0, res.addedCredits, 0.001)
    }
}
