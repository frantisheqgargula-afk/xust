package com.zhou.kebiao.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
data class CreditPlanConfig(
    val totalTarget: Double = 170.0,
    val requiredTarget: Double = 120.0,
    val electiveTarget: Double = 28.0,
    val generalTarget: Double = 12.0,
    val practiceTarget: Double = 10.0,
)

class CreditPlanStore(private val file: File) {
    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun load(): CreditPlanConfig {
        if (!file.exists()) return CreditPlanConfig()
        return runCatching { json.decodeFromString<CreditPlanConfig>(file.readText()) }
            .getOrDefault(CreditPlanConfig())
    }

    fun save(plan: CreditPlanConfig) {
        file.parentFile?.mkdirs()
        file.writeText(json.encodeToString(plan))
    }
}

data class CreditBucketStatus(
    val label: String,
    val earned: Double,
    val target: Double,
) {
    val deficit: Double get() = (target - earned).coerceAtLeast(0.0)
    val progress: Float
        get() = if (target <= 0.0) 1f else (earned / target).toFloat().coerceIn(0f, 1f)
}

data class CreditAuditResult(
    val totalEarned: Double,
    val totalTarget: Double,
    val totalDeficit: Double,
    val buckets: List<CreditBucketStatus>,
    val passedCourseCount: Int,
) {
    val totalProgress: Float
        get() = if (totalTarget <= 0.0) 1f else (totalEarned / totalTarget).toFloat().coerceIn(0f, 1f)
}

enum class CreditBucketKind { REQUIRED, ELECTIVE, GENERAL, PRACTICE }

fun classifyCourseBucket(item: GradeItem): CreditBucketKind {
    val type = item.courseType
    val name = item.courseName
    val isPractice = type.contains("实践") || type.contains("实验") || type.contains("实训") ||
        type.contains("实习") || name.contains("实验") || name.contains("实训") ||
        name.contains("课程设计") || name.contains("毕业设计") || name.contains("毕业论文") ||
        name.contains("军训") || name.contains("社会实践")
    if (isPractice) return CreditBucketKind.PRACTICE

    val isGeneral = type.contains("公选") || type.contains("通识") || type.contains("任选") ||
        type.contains("素质") || type.contains("公共选修")
    if (isGeneral) return CreditBucketKind.GENERAL

    if (type.contains("选修") || type.contains("限选")) return CreditBucketKind.ELECTIVE
    return CreditBucketKind.REQUIRED
}

/** 统计培养方案学分完成度与各类别缺口（按课程去重、仅计通过课程）。 */
fun computeCreditAudit(items: List<GradeItem>, plan: CreditPlanConfig): CreditAuditResult {
    val passed = items
        .filter { !it.invalid && it.isPassed() && it.credit > 0.0 }
        .distinctBy { it.courseCode.ifBlank { it.courseName } }

    var req = 0.0
    var elec = 0.0
    var gen = 0.0
    var prac = 0.0
    for (item in passed) {
        when (classifyCourseBucket(item)) {
            CreditBucketKind.REQUIRED -> req += item.credit
            CreditBucketKind.ELECTIVE -> elec += item.credit
            CreditBucketKind.GENERAL -> gen += item.credit
            CreditBucketKind.PRACTICE -> prac += item.credit
        }
    }
    val total = req + elec + gen + prac
    val buckets = listOf(
        CreditBucketStatus("必修核心", req, plan.requiredTarget),
        CreditBucketStatus("专业选修", elec, plan.electiveTarget),
        CreditBucketStatus("通识公选", gen, plan.generalTarget),
        CreditBucketStatus("实践实验", prac, plan.practiceTarget),
    )
    return CreditAuditResult(
        totalEarned = total,
        totalTarget = plan.totalTarget,
        totalDeficit = (plan.totalTarget - total).coerceAtLeast(0.0),
        buckets = buckets,
        passedCourseCount = passed.size,
    )
}

data class SimulatedCourse(
    val id: String,
    val name: String,
    val credit: Double,
    val score: Double = 85.0,
    val directGpa: Double? = null,
) {
    val effectiveGpa: Double get() = directGpa ?: estimateGradePointFromScore(score)
}

data class GpaSimulationResult(
    val before: GpaSummary,
    val after: GpaSummary,
    val gpaDelta: Double,
    val avgDelta: Double,
    val addedCredits: Double,
)

/** 纯本地 GPA 模拟计算：将待考/预期课程并入真实成绩列表并计算对比。 */
fun simulateGpa(
    realItems: List<GradeItem>,
    simulated: List<SimulatedCourse>,
    includeElectives: Boolean = true,
    includeRetake: Boolean = true,
): GpaSimulationResult {
    val before = computeGpaSummary(realItems, includeElectives, includeRetake)
    val synthetic = simulated.filter { it.credit > 0.0 }.map { s ->
        val gp = s.effectiveGpa
        val passedScore = if (s.directGpa != null) {
            if (gp <= 0.0) 50.0 else (50.0 + gp * 10.0).coerceIn(60.0, 100.0)
        } else {
            s.score
        }
        GradeItem(
            courseName = s.name.ifBlank { "模拟课程" },
            semester = "模拟预测",
            credit = s.credit,
            scoreText = "%.0f".format(passedScore),
            numericScore = passedScore,
            gradePoint = gp,
            courseType = "模拟",
        )
    }
    val after = computeGpaSummary(realItems + synthetic, includeElectives, includeRetake)
    val bGpa = before.gpa ?: 0.0
    val aGpa = after.gpa ?: 0.0
    val bAvg = before.weightedAverage ?: 0.0
    val aAvg = after.weightedAverage ?: 0.0
    return GpaSimulationResult(
        before = before,
        after = after,
        gpaDelta = if (before.gpa != null && after.gpa != null) aGpa - bGpa else 0.0,
        avgDelta = if (before.weightedAverage != null && after.weightedAverage != null) aAvg - bAvg else 0.0,
        addedCredits = simulated.sumOf { it.credit.coerceAtLeast(0.0) },
    )
}
