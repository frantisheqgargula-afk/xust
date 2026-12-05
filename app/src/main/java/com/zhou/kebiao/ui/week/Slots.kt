package com.zhou.kebiao.ui.week

import com.zhou.kebiao.data.Course
import com.zhou.kebiao.data.isActiveIn
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/**
 * 网格上的一块卡片。同一个「星期 + 起始节」可能压着多门课。
 */
data class Slot(
    val dayOfWeek: Int,
    val startPeriod: Int,
    val endPeriod: Int,
    val courseIndexes: List<Int>,
    val representative: Int,
)

/**
 * 把课程按「星期 + 起始节」归并。键 = (星期, 起始节)。
 * 当 [hideInactive] 为 true 时，只保留在 [week] 周要上的课程，彻底隐藏灰色的「非本周」格子。
 */
fun buildSlots(
    courses: List<Course>,
    week: Int,
    hideInactive: Boolean = false,
): Map<Pair<Int, Int>, Slot> {
    val indices = if (hideInactive) {
        courses.indices.filter { courses[it].isActiveIn(week) }
    } else {
        courses.indices.toList()
    }
    return indices
        .groupBy { courses[it].dayOfWeek to courses[it].startPeriod }
        .mapValues { (key, indexes) ->
            Slot(
                dayOfWeek = key.first,
                startPeriod = key.second,
                endPeriod = indexes.maxOf { courses[it].endPeriod },
                courseIndexes = indexes,
                representative = indexes.firstOrNull { courses[it].isActiveIn(week) }
                    ?: indexes.first(),
            )
        }
}

private const val TYPE_SYMBOLS = "★☆◆■〇"

fun splitTypeSymbol(name: String): Pair<String, String> =
    if (name.isNotEmpty() && name.last() in TYPE_SYMBOLS) {
        name.dropLast(1) to name.last().toString()
    } else {
        name to ""
    }

val WEEKDAY_SHORT = listOf("一", "二", "三", "四", "五", "六", "日")

fun weekdayFull(day: Int): String = "周" + WEEKDAY_SHORT[(day - 1).coerceIn(0, WEEKDAY_SHORT.lastIndex)]

private val HHMM = DateTimeFormatter.ofPattern("HH:mm")

fun hhmm(time: LocalTime): String = time.format(HHMM)
