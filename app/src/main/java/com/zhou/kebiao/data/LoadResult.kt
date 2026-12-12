package com.zhou.kebiao.data

import java.io.File

/**
 * 持久化加载结果。
 *
 * ## 为什么需要这个
 * 旧实现 `runCatching { ... }.getOrNull()` 把「文件不存在」和「文件损坏」都变成 `null`，
 * 调用方一律当成首次启动 → 回退默认值。
 *
 * 后果是校园工具最致命的事故：**JSON 一旦损坏，一学期课表突然"消失"**，
 * 用户以为数据没了，且没有任何提示或备份。
 *
 * 现在把三种情况分开：
 *  - [Missing]：文件不存在，正常首启
 *  - [Loaded]：解析成功
 *  - [Corrupted]：文件存在但解析失败 —— **保留现场**并让 UI 提示用户
 */
sealed interface LoadResult<out T> {
    /** 文件不存在（首次启动或已删除） */
    data object Missing : LoadResult<Nothing>

    /** 解析成功 */
    data class Loaded<T>(val value: T) : LoadResult<T>

    /**
     * 解析失败。
     *
     * @param backup  损坏文件的备份路径（已从原位置移走，避免下次再次踩到）
     * @param reason  可读的失败原因
     */
    data class Corrupted(
        val backup: File?,
        val reason: String,
    ) : LoadResult<Nothing> {
        val hasBackup: Boolean get() = backup != null && backup.exists()
    }
}

/**
 * 把损坏的文件改名保留，而不是直接覆盖或删除。
 *
 * 命名形如 `timetable.corrupted-20261212-143000.json`，
 * 便于用户在文件管理器里找到并手动恢复。
 */
internal fun quarantineCorruptedFile(file: File): File? = runCatching {
    if (!file.exists()) return null
    val stamp = java.time.LocalDateTime.now()
        .format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss"))
    val name = file.name.removeSuffix(".json")
    val backup = File(file.parentFile, "$name.corrupted-$stamp.json")
    if (file.renameTo(backup)) backup else null
}.getOrNull()