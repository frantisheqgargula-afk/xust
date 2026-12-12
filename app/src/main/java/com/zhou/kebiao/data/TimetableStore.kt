package com.zhou.kebiao.data

import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

/**
 * 课表持久化：整个课表存成一个 JSON 文件。
 * 不用 Room —— 数据量只有几十条，JSON 更容易排查问题。
 *
 * ## 可靠性约定
 * 1. **区分"不存在"与"损坏"**（见 [LoadResult]）。损坏时保留 `.corrupted-时间.json` 现场，
 *    绝不静默回退默认值让用户以为数据丢了。
 * 2. **原子写入**：先写 `.tmp` 再 rename 覆盖。避免写一半断电导致文件损坏。
 */
class TimetableStore(private val file: File) {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * 读取课表。
     *
     * @return [LoadResult.Missing] 文件不存在；[LoadResult.Loaded] 成功；
     *         [LoadResult.Corrupted] 存在但解析失败（已保留备份）
     */
    fun loadResult(): LoadResult<Timetable> {
        if (!file.exists()) return LoadResult.Missing
        return runCatching { json.decodeFromString<Timetable>(file.readText()) }
            .fold(
                onSuccess = { LoadResult.Loaded(it) },
                onFailure = { e ->
                    val backup = quarantineCorruptedFile(file)
                    LoadResult.Corrupted(
                        backup = backup,
                        reason = e.message ?: e::class.simpleName ?: "未知解析错误",
                    )
                },
            )
    }

    /** 兼容旧调用点：只要成功值，不存在或损坏都返回 null（会破坏"损坏可见"能力，新代码请用 [loadResult]） */
    fun load(): Timetable? = when (val r = loadResult()) {
        is LoadResult.Loaded -> r.value
        else -> null
    }

    /**
     * 原子保存：写临时文件 → rename 覆盖。
     *
     * 直接 `file.writeText()` 在写一半时断电/被杀进程会留下截断的 JSON，
     * 下次读取就走损坏分支。先写 tmp 再 rename 能让旧文件在失败时保持完整。
     */
    fun save(timetable: Timetable) {
        file.parentFile?.mkdirs()
        val text = json.encodeToString(timetable)
        val tmp = File(file.parentFile, "${file.name}.tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            // rename 失败（跨文件系统等罕见情况）退回直接写
            file.writeText(text)
            tmp.delete()
        }
    }

    fun exists(): Boolean = file.exists()

    fun delete() {
        file.delete()
    }
}