package com.zhou.kebiao.data

import android.content.Context
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 自动备份（B-2）。
 *
 * ## 为什么需要
 * 现有 [AppBackupManager] 只有**手动**导出/恢复。但数据风险主要发生在：
 *  - 教务同步覆盖（把课表/成绩整体替换）
 *  - 恢复备份（用另一份数据覆盖当前）
 *  - 导入 PDF/在线课表
 *
 * 这些操作一旦出问题，用户没有"回到操作前"的退路。
 * 这里在**覆盖类操作执行前**自动快照，保留最近 [MAX_SNAPSHOTS] 份。
 *
 * ## 存储
 * `filesDir/autobackup/<时间戳>.json`，内容格式与手动备份一致（`AppBackupBundle`），
 * 因此可以直接用同一套恢复逻辑。
 *
 * ## 为什么不无限保留
 * 每次快照约几十 KB。保留 3 份足够覆盖"刚做错、想回退"的场景，
 * 又不会让磁盘悄悄变大。更久的历史让用户用「手动导出」保存。
 */
class AutoBackup(private val context: Context) {

    companion object {
        /** 保留份数：3 份约覆盖最近三次覆盖类操作 */
        const val MAX_SNAPSHOTS = 3

        private const val DIR = "autobackup"
        private const val SUFFIX = ".json"
        private val STAMP = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
    }

    private val json = Json {
        prettyPrint = false
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    private val dir: File get() = File(context.filesDir, DIR).apply { mkdirs() }

    /**
     * 执行一次快照。
     *
     * @param reason 触发原因（"同步前" / "导入前" / "恢复前"），写进文件名便于用户辨认
     * @return 快照文件；失败返回 null（备份失败不应阻断主流程）
     */
    fun snapshot(reason: String): File? = runCatching {
        val bundle = AppBackupManager.buildBundle(context)
        val safeReason = reason.replace(Regex("[^\\w\\u4e00-\\u9fa5]"), "").take(8)
        val name = "${LocalDateTime.now().format(STAMP)}-${safeReason.ifBlank { "auto" }}$SUFFIX"
        val target = File(dir, name)
        target.writeText(json.encodeToString(AppBackupBundle.serializer(), bundle), Charsets.UTF_8)
        prune()
        target
    }.getOrNull()

    /** 列出已有快照，新的在前 */
    fun list(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(SUFFIX) }
            ?.sortedByDescending { it.name }
            .orEmpty()

    /** 恢复某份快照（覆盖当前数据）。 */
    fun restore(file: File): Result<BackupImportSummary> = runCatching {
        val bundle = json.decodeFromString(AppBackupBundle.serializer(), file.readText(Charsets.UTF_8))
        AppBackupManager.applyBundle(context, bundle)
    }

    /** 只保留最新 [MAX_SNAPSHOTS] 份，其余删除 */
    private fun prune() {
        val all = list()
        if (all.size <= MAX_SNAPSHOTS) return
        all.drop(MAX_SNAPSHOTS).forEach { it.delete() }
    }

    /** 清空全部快照（设置页「清除自动备份」用） */
    fun clear() {
        list().forEach { it.delete() }
    }
}