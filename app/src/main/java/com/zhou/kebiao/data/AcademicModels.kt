package com.zhou.kebiao.data

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.ChronoUnit

/**
 * 单条成绩记录。
 * 兼容正方新教务（jwglxt）标准成绩接口返回的百分制与五级制成绩。
 */
@Serializable
data class GradeItem(
    val courseName: String,
    val courseCode: String = "",
    val semester: String,
    val yearName: String = "",
    val termNumber: Int = 1,
    val credit: Double,
    val scoreText: String,
    val numericScore: Double? = null,
    val gradePoint: Double? = null,
    val gradePointEstimated: Boolean = false,
    val courseType: String = "",
    val examType: String = "",
    val teacher: String = "",
    val invalid: Boolean = false,
)

@Serializable
data class GradeBook(
    val items: List<GradeItem> = emptyList(),
    val updatedAt: String = "",
)

/**
 * 绩点与均分统计汇总。
 */
data class GpaSummary(
    val gpa: Double?,
    val weightedAverage: Double?,
    val totalCredits: Double,
    val earnedCredits: Double,
    val courseCount: Int,
    val passedCount: Int,
    val failedCount: Int,
)

data class SemesterGrades(
    val semester: String,
    val yearName: String,
    val termNumber: Int,
    val items: List<GradeItem>,
    val summary: GpaSummary,
)

/**
 * 单条考试安排。
 * [manual] 为 true 时由用户手动添加，教务一键同步时会自动保留，不会被覆盖。
 */
@Serializable
data class ExamItem(
    val id: String,
    val courseName: String,
    val courseCode: String = "",
    val semester: String = "",
    val examName: String = "",
    val timeText: String = "",
    val dateIso: String = "",
    val startTime: String = "",
    val endTime: String = "",
    val location: String = "",
    val campus: String = "",
    val seatNumber: String = "",
    val credit: String = "",
    val examForm: String = "",
    val manual: Boolean = false,
)

@Serializable
data class ExamSchedule(
    val items: List<ExamItem> = emptyList(),
    val updatedAt: String = "",
)

// ---------- 成绩与绩点纯函数 ----------

fun GradeItem.isElective(): Boolean {
    val t = courseType
    return t.contains("选修") || t.contains("公选") || t.contains("任选") || t.contains("通识")
}

fun GradeItem.isRetakeOrMakeup(): Boolean {
    val t = examType
    return t.contains("补考") || t.contains("重修") || t.contains("缓考")
}

fun GradeItem.isPassed(): Boolean {
    if (invalid) return false
    val raw = scoreText.trim()
    if (raw.contains("不及格") || raw.contains("不合格") || raw.contains("未通过") ||
        raw.contains("缺考") || raw.contains("作弊") || raw.contains("违纪") || raw.contains("取消")
    ) {
        return false
    }
    numericScore?.let { return it >= 60.0 }
    if (raw.contains("及格") || raw.contains("合格") || raw.contains("通过") ||
        raw.contains("优秀") || raw.contains("良好") || raw.contains("中等") || raw.contains("免修")
    ) {
        return true
    }
    return (gradePoint ?: 0.0) > 0.0
}

/**
 * 百分制分数按 5.0 制标准公式换算绩点：60 分 = 1.0，每增 1 分 +0.1，不及格 = 0.0。
 * 仅在教务系统未直接返回 `jd` 字段时作为估算兜底。
 */
fun estimateGradePointFromScore(score: Double): Double =
    if (score < 60.0) 0.0 else ((score - 50.0) / 10.0).coerceIn(0.0, 5.0)

/** 五级制 / 文字成绩映射为参考百分制分数。 */
fun textScoreToNumeric(scoreText: String): Double? {
    val clean = scoreText.trim()
    clean.toDoubleOrNull()?.let { return it }
    return when {
        clean.contains("不及格") || clean.contains("不合格") || clean.contains("未通过") -> 50.0
        clean.contains("优秀") || clean.equals("A", ignoreCase = true) -> 95.0
        clean.contains("良好") || clean.equals("B", ignoreCase = true) -> 85.0
        clean.contains("中等") || clean.equals("C", ignoreCase = true) -> 75.0
        clean.contains("及格") || clean.contains("合格") || clean.contains("通过") ||
            clean.equals("D", ignoreCase = true) -> 65.0
        clean.equals("F", ignoreCase = true) -> 50.0
        else -> null
    }
}

fun GradeItem.effectiveGradePoint(): Double? {
    if (gradePoint != null) return gradePoint
    return numericScore?.let(::estimateGradePointFromScore)
}

fun filterGrades(
    items: List<GradeItem>,
    includeElectives: Boolean = true,
    includeRetake: Boolean = true,
): List<GradeItem> = items.filter { item ->
    !item.invalid &&
        (includeElectives || !item.isElective()) &&
        (includeRetake || !item.isRetakeOrMakeup())
}

fun computeGpaSummary(
    items: List<GradeItem>,
    includeElectives: Boolean = true,
    includeRetake: Boolean = true,
): GpaSummary {
    val valid = filterGrades(items, includeElectives, includeRetake)
    if (valid.isEmpty()) {
        return GpaSummary(
            gpa = null,
            weightedAverage = null,
            totalCredits = 0.0,
            earnedCredits = 0.0,
            courseCount = 0,
            passedCount = 0,
            failedCount = 0,
        )
    }

    var totalCredits = 0.0
    var earnedCredits = 0.0
    var gpCreditSum = 0.0
    var gpWeightedSum = 0.0
    var scoreCreditSum = 0.0
    var scoreWeightedSum = 0.0
    var passedCount = 0
    var failedCount = 0

    for (item in valid) {
        val credit = item.credit.coerceAtLeast(0.0)
        totalCredits += credit
        val passed = item.isPassed()
        if (passed) {
            passedCount++
            earnedCredits += credit
        } else {
            failedCount++
        }

        if (credit > 0.0) {
            item.effectiveGradePoint()?.let { gp ->
                gpCreditSum += credit
                gpWeightedSum += credit * gp
            }
            item.numericScore?.let { score ->
                scoreCreditSum += credit
                scoreWeightedSum += credit * score
            }
        }
    }

    return GpaSummary(
        gpa = if (gpCreditSum > 0.0) gpWeightedSum / gpCreditSum else null,
        weightedAverage = if (scoreCreditSum > 0.0) scoreWeightedSum / scoreCreditSum else null,
        totalCredits = totalCredits,
        earnedCredits = earnedCredits,
        courseCount = valid.size,
        passedCount = passedCount,
        failedCount = failedCount,
    )
}

fun groupGradesBySemester(
    items: List<GradeItem>,
    includeElectives: Boolean = true,
    includeRetake: Boolean = true,
): List<SemesterGrades> {
    val filtered = filterGrades(items, includeElectives, includeRetake)
    return filtered
        .groupBy { it.semester }
        .map { (semester, group) ->
            val first = group.first()
            SemesterGrades(
                semester = semester,
                yearName = first.yearName,
                termNumber = first.termNumber,
                items = group,
                summary = computeGpaSummary(group, includeElectives = true, includeRetake = true),
            )
        }
        .sortedWith(
            compareByDescending<SemesterGrades> { it.yearName }
                .thenByDescending { it.termNumber }
                .thenByDescending { it.semester }
        )
}

// ---------- 考试安排纯函数 ----------

fun ExamItem.examDate(): LocalDate? =
    dateIso.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

fun ExamItem.examStartDateTime(): LocalDateTime? {
    val date = examDate() ?: return null
    val time = startTime.takeIf { it.isNotBlank() }
        ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        ?: LocalTime.of(0, 0)
    return LocalDateTime.of(date, time)
}

fun ExamItem.examEndDateTime(): LocalDateTime? {
    val date = examDate() ?: return null
    val time = endTime.takeIf { it.isNotBlank() }
        ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        ?: startTime.takeIf { it.isNotBlank() }
            ?.let { runCatching { LocalTime.parse(it) }.getOrNull() }
        ?: LocalTime.of(23, 59)
    return LocalDateTime.of(date, time)
}

fun ExamItem.isFinished(now: LocalDateTime = LocalDateTime.now()): Boolean {
    val end = examEndDateTime() ?: return false
    return end.isBefore(now)
}

fun ExamItem.daysUntil(today: LocalDate = LocalDate.now()): Long? {
    val date = examDate() ?: return null
    return ChronoUnit.DAYS.between(today, date)
}

/**
 * 将考试分成「待考（含未定时间）」与「已结束」两组：
 * - 待考按考试时间升序（最近的一场排最前，未解析出时间的放末尾）
 * - 已结束按考试时间降序（刚考完的排最前）
 */
fun partitionExams(
    items: List<ExamItem>,
    now: LocalDateTime = LocalDateTime.now(),
): Pair<List<ExamItem>, List<ExamItem>> {
    val upcoming = mutableListOf<ExamItem>()
    val finished = mutableListOf<ExamItem>()
    for (item in items) {
        if (item.isFinished(now)) finished += item else upcoming += item
    }
    upcoming.sortWith(
        compareBy<ExamItem> { it.examStartDateTime() == null }
            .thenBy { it.examStartDateTime() }
            .thenBy { it.courseName }
    )
    finished.sortWith(
        compareByDescending<ExamItem> { it.examStartDateTime() }
            .thenBy { it.courseName }
    )
    return upcoming to finished
}

/** 同步教务考试列表时合并：用新同步列表替换旧同步项，同时保留用户手动添加的考试。 */
fun mergeSyncedExams(existing: List<ExamItem>, synced: List<ExamItem>): List<ExamItem> {
    val manuals = existing.filter { it.manual }
    return (synced + manuals).distinctBy { it.id }
}
