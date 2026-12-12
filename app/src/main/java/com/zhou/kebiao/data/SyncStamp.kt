package com.zhou.kebiao.data

import android.content.Context
import java.time.Duration
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/**
 * 同步时间记录（E）。
 *
 * ## 为什么需要
 * 各页面本来没有"上次同步：MM-dd HH:mm"这类信息。用户无法判断
 * 屏幕上的成绩/考试数据是刚拉的还是三天前的 —— 对依赖时效的功能
 * （空教室、物流）尤其成问题。
 *
 * ## 存储
 * 记在 `ui_prefs` 里（SharedPreferences），与各业务 JSON 分开，
 * 避免污染数据结构、也不影响备份格式。
 *
 * ## 阈值建议（用于变黄提醒）
 * - 课表：7 天（学期中课表基本不变）
 * - 成绩 / 考试：1 天
 * - 物流 / 空教室：1 小时（时效性最强）
 */
object SyncStamp {

    private const val PREFS = "ui_prefs"
    private val FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    /** 键名（按数据类型） */
    const val KEY_TIMETABLE = "sync_at_timetable"
    const val KEY_GRADES = "sync_at_grades"
    const val KEY_EXAMS = "sync_at_exams"
    const val KEY_CHAOXING = "sync_at_chaoxing"
    const val KEY_PARCEL = "sync_at_parcel"
    const val KEY_EMPTY_ROOM = "sync_at_emptyroom"

    fun mark(context: Context, key: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(key, LocalDateTime.now().format(FMT))
            .apply()
    }

    fun markAll(context: Context, keys: Collection<String>) {
        val editor = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        val now = LocalDateTime.now().format(FMT)
        keys.forEach { editor.putString(it, now) }
        editor.apply()
    }

    /** 返回"上次同步：x"的可读文本；从未同步返回空串 */
    fun label(context: Context, key: String): String {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, "").orEmpty()
        if (raw.isBlank()) return ""
        return "上次同步 $raw"
    }

    /** 距离上次同步的天数；从未同步返回 Long.MAX_VALUE */
    fun daysSince(context: Context, key: String): Long {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, "").orEmpty()
        if (raw.isBlank()) return Long.MAX_VALUE
        val at = runCatching { LocalDateTime.parse(raw, FMT) }.getOrNull() ?: return Long.MAX_VALUE
        return ChronoUnit.DAYS.between(at, LocalDateTime.now())
    }

    /** 距离上次同步的小时数；从未同步返回 Long.MAX_VALUE */
    fun hoursSince(context: Context, key: String): Long {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(key, "").orEmpty()
        if (raw.isBlank()) return Long.MAX_VALUE
        val at = runCatching { LocalDateTime.parse(raw, FMT) }.getOrNull() ?: return Long.MAX_VALUE
        return Duration.between(at, LocalDateTime.now()).toHours()
    }

    /**
     * 数据是否已"陈旧"，需要提醒用户刷新。
     *
     * @param maxDays 允许的最大天数（如课表 7 天、成绩 1 天）
     */
    fun isStale(context: Context, key: String, maxDays: Long): Boolean {
        val d = daysSince(context, key)
        return d != Long.MAX_VALUE && d >= maxDays
    }
}