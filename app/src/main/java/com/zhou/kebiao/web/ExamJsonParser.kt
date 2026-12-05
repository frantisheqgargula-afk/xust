package com.zhou.kebiao.web

import com.zhou.kebiao.data.ExamItem
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

sealed interface ExamParseResult {
    data class Success(val items: List<ExamItem>) : ExamParseResult
    data class Failure(val reason: String) : ExamParseResult
}

/**
 * 正方新教务考试信息查询接口（kwgl/kscx_cxXsksxxIndex.html?doType=query）JSON 解析器。
 */
object ExamJsonParser {

    data class ParsedExamTime(
        val dateIso: String,
        val startTime: String,
        val endTime: String,
    )

    fun parse(raw: String): ExamParseResult {
        val root = runCatching { Json.parseToJsonElement(raw) }.getOrNull()
            ?: return ExamParseResult.Failure("教务系统返回的不是考试数据")

        val list = findItemsArray(root)
            ?: return ExamParseResult.Failure("未找到考试安排列表，可能登录已过期")

        val exams = mutableListOf<ExamItem>()
        for (element in list) {
            val obj = element as? JsonObject ?: continue
            val courseName = obj.str("kcmc", "kcname", "courseName")
            if (courseName.isBlank()) continue

            val courseCode = obj.str("kch", "kch_id", "courseCode")
            val timeText = obj.str("kssj", "ksrq", "examTime")
            val parsedTime = parseExamTime(timeText)
            val location = obj.str("cdmc", "jsmc", "ksdd", "location")
            val campus = obj.str("cdxqmc", "xqmc", "campus")
            val seatNumber = obj.str("zwh", "kczwh", "seat")
            val examName = obj.str("ksmc", "kslxmc", "examName")
            val credit = obj.str("xf", "credit")
            val examForm = obj.str("ksfs", "ksfsmc", "khfsmc")

            val yearName = GradeJsonParser.normalizeYearName(obj.str("xnmmc", "xnm", "xn"))
            val termNumber = GradeJsonParser.normalizeTermNumber(obj.str("xqmmc", "xqm", "xq"))
            val semester = if (yearName.isNotBlank()) "$yearName 第${termNumber}学期" else ""

            val stableId = "zf:${courseCode.ifBlank { courseName }}|${timeText}|${location}|${examName}"

            exams += ExamItem(
                id = stableId,
                courseName = courseName,
                courseCode = courseCode,
                semester = semester,
                examName = examName,
                timeText = timeText,
                dateIso = parsedTime.dateIso,
                startTime = parsedTime.startTime,
                endTime = parsedTime.endTime,
                location = location,
                campus = campus,
                seatNumber = seatNumber,
                credit = credit,
                examForm = examForm,
                manual = false,
            )
        }

        return ExamParseResult.Success(exams.distinctBy { it.id })
    }

    /**
     * 解析正方常见的考试时间格式：
     * - 2026-12-28(09:00-11:00)
     * - 2026-12-28（9:00-11:00）
     * - 2026/12/28 14:30~16:30
     * - 2026年12月28日 08:30-10:30
     * - 2026-12-28
     */
    fun parseExamTime(raw: String): ParsedExamTime {
        if (raw.isBlank()) return ParsedExamTime("", "", "")
        val normalized = raw
            .replace('（', '(')
            .replace('）', ')')
            .replace('：', ':')
            .replace('～', '-')
            .replace('~', '-')
            .replace('至', '-')
            .replace('—', '-')

        val dateMatch = REGEX_DATE.find(normalized)
        val dateIso = if (dateMatch != null) {
            val y = dateMatch.groupValues[1].toIntOrNull()
            val m = dateMatch.groupValues[2].toIntOrNull()
            val d = dateMatch.groupValues[3].toIntOrNull()
            if (y != null && m != null && d != null) {
                runCatching { LocalDate.of(y, m, d).format(DateTimeFormatter.ISO_LOCAL_DATE) }
                    .getOrDefault("")
            } else {
                ""
            }
        } else {
            ""
        }

        val timeMatches = REGEX_TIME.findAll(normalized).mapNotNull { m ->
            val h = m.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val min = m.groupValues[2].toIntOrNull() ?: return@mapNotNull null
            runCatching { LocalTime.of(h, min) }.getOrNull()?.let {
                "%02d:%02d".format(it.hour, it.minute)
            }
        }.toList()

        val start = timeMatches.getOrElse(0) { "" }
        val end = timeMatches.getOrElse(1) { "" }
        return ParsedExamTime(dateIso = dateIso, startTime = start, endTime = end)
    }

    private fun findItemsArray(root: JsonElement): List<JsonElement>? {
        if (root is JsonArray) return root
        val obj = root as? JsonObject ?: return null
        val candidates = listOfNotNull(
            obj,
            obj["data"] as? JsonObject,
        )
        for (container in candidates) {
            for (key in listOf("items", "rows", "list", "ksList")) {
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

    private val REGEX_DATE = Regex("""(\d{4})\s*[-/年.]\s*(\d{1,2})\s*[-/月.]\s*(\d{1,2})""")
    private val REGEX_TIME = Regex("""(\d{1,2})\s*:\s*(\d{2})""")
}
