package com.zhou.kebiao.web

import com.zhou.kebiao.data.GradeItem
import com.zhou.kebiao.data.estimateGradePointFromScore
import com.zhou.kebiao.data.textScoreToNumeric
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive

sealed interface GradeParseResult {
    data class Success(val items: List<GradeItem>) : GradeParseResult
    data class Failure(val reason: String) : GradeParseResult
}

/**
 * 正方新教务成绩接口（cjcx_cxXsgrcj.html / cjcx_cxDgXscj.html）JSON 解析器。
 */
object GradeJsonParser {

    fun parse(raw: String): GradeParseResult {
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
            ?: return GradeParseResult.Failure("教务系统返回的不是成绩数据")

        val list = findItemsArray(root)
            ?: return GradeParseResult.Failure("未找到成绩列表，可能登录已过期")

        val grades = mutableListOf<GradeItem>()
        for (element in list) {
            val obj = element as? JsonObject ?: continue
            val courseName = obj.str("kcmc", "kcname", "courseName")
            if (courseName.isBlank()) continue

            val courseCode = obj.str("kch", "kch_id", "courseCode")
            val yearName = normalizeYearName(obj.str("xnmmc", "xnm", "xn"))
            val termNumber = normalizeTermNumber(obj.str("xqmmc", "xqm", "xq"))
            val semester = if (yearName.isNotBlank()) {
                "$yearName 第${termNumber}学期"
            } else {
                "未知学期"
            }

            val credit = obj.str("xf", "credit").toDoubleOrNull() ?: 0.0
            val scoreText = obj.str("cj", "score", "bfzcj")
            val bfzcj = obj.str("bfzcj").toDoubleOrNull()
            val numericScore = bfzcj ?: textScoreToNumeric(scoreText)

            val rawJd = obj.str("jd", "gpa").toDoubleOrNull()
            val (gradePoint, estimated) = when {
                rawJd != null -> rawJd to false
                numericScore != null -> estimateGradePointFromScore(numericScore) to true
                else -> null to false
            }

            val invalidRaw = obj.str("sfcjzf", "cjzf")
            val invalid = invalidRaw == "是" || invalidRaw == "1" || invalidRaw.equals("true", ignoreCase = true)

            grades += GradeItem(
                courseName = courseName,
                courseCode = courseCode,
                semester = semester,
                yearName = yearName,
                termNumber = termNumber,
                credit = credit,
                scoreText = scoreText.ifBlank { "—" },
                numericScore = numericScore,
                gradePoint = gradePoint,
                gradePointEstimated = estimated,
                courseType = obj.str("kcxzmc", "kclbmc", "kcgsmc"),
                examType = obj.str("ksxz", "ksxzmc"),
                teacher = obj.str("jsxm", "xm", "teacher"),
                invalid = invalid,
            )
        }

        if (grades.isEmpty()) {
            return GradeParseResult.Success(emptyList())
        }
        return GradeParseResult.Success(grades.distinct())
    }

    private fun findItemsArray(root: JsonElement): List<JsonElement>? {
        if (root is JsonArray) return root
        val obj = root as? JsonObject ?: return null
        val candidates = listOfNotNull(
            obj,
            obj["data"] as? JsonObject,
        )
        for (container in candidates) {
            for (key in listOf("items", "rows", "list", "cjList")) {
                asArray(container[key])?.let { return it }
            }
        }
        return null
    }

    private fun asArray(element: JsonElement?): List<JsonElement>? = when (element) {
        is JsonArray -> element
        is JsonPrimitive -> runCatching {
            Json.parseToJsonElement(element.content) as? JsonArray
        }.getOrNull()
        else -> null
    }

    private fun JsonObject.str(vararg keys: String): String =
        keys.firstNotNullOfOrNull { key ->
            (this[key] as? JsonPrimitive)?.content?.trim()?.takeIf { it.isNotEmpty() && it != "null" }
        }.orEmpty()

    /** 正方 xnm 常为起始年如 "2025"，xnmmc 为 "2025-2026"。 */
    internal fun normalizeYearName(raw: String): String {
        val text = raw.trim()
        if (text.isBlank()) return ""
        if (text.contains("-")) return text
        val year = text.toIntOrNull()
        return if (year != null && year in 2000..2100) "$year-${year + 1}" else text
    }

    /** 正方 xqm 代码：3=第1学期，12=第2学期，16=第3学期；xqmmc 直接是 1/2/3。 */
    internal fun normalizeTermNumber(raw: String): Int {
        return when (raw.trim()) {
            "1", "3", "第一学期", "秋" -> 1
            "2", "12", "第二学期", "春" -> 2
            "16", "第三学期", "夏", "短" -> 3
            else -> Regex("""\d+""").find(raw)?.value?.toIntOrNull()?.let {
                when (it) {
                    3 -> 1
                    12 -> 2
                    16 -> 3
                    in 1..3 -> it
                    else -> 1
                }
            } ?: 1
        }
    }
}
