package com.zhou.kebiao.data

import android.content.Context
import android.net.Uri
import kotlinx.serialization.Serializable
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Serializable
data class AppBackupBundle(
    val formatVersion: Int = 2,
    val exportedAt: String = "",
    val files: Map<String, String> = emptyMap(),
    val prefBooleans: Map<String, Boolean> = emptyMap(),
    val prefInts: Map<String, Int> = emptyMap(),
    val prefStrings: Map<String, String> = emptyMap(),
)

data class BackupImportSummary(
    val restoredFiles: Int,
    val restoredPrefs: Int,
    val exportedAt: String,
)

/**
 * 全量本地数据一键导出与恢复：
 * 打包课表、成绩、考试、培养方案学分设置、学习通、趣智喝水、U净洗衣、快递取件与界面偏好，
 * 便于从旧版 Debug 签名无缝迁移至正式 Release 签名或新手机。
 */
object AppBackupManager {

    private val DATA_FILES = listOf(
        "timetable.json",
        "grades.json",
        "exams.json",
        "chaoxing_state.json",
        "parcel_state.json",
        "ujing_state.json",
        "qz_state.json",
        "credit_plan.json",
        "empty_rooms.json",
    )

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    /**
     * 收集当前全部数据为备份包（不写文件）。
     *
     * 抽出来供 [AutoBackup] 复用：自动快照与手动导出用同一套收集逻辑，
     * 保证两种备份的格式与内容完全一致。
     */
    fun buildBundle(context: Context): AppBackupBundle {
        val fileMap = LinkedHashMap<String, String>()
        for (name in DATA_FILES) {
            val f = File(context.filesDir, name)
            if (f.exists() && f.isFile) {
                fileMap[name] = f.readText(Charsets.UTF_8)
            }
        }

        val prefs = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE).all
        val bools = LinkedHashMap<String, Boolean>()
        val ints = LinkedHashMap<String, Int>()
        val strings = LinkedHashMap<String, String>()
        prefs.forEach { (k, v) ->
            when (v) {
                is Boolean -> bools[k] = v
                is Int -> ints[k] = v
                is String -> strings[k] = v
            }
        }

        return AppBackupBundle(
            formatVersion = 2,
            exportedAt = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")),
            files = fileMap,
            prefBooleans = bools,
            prefInts = ints,
            prefStrings = strings,
        )
    }

    /**
     * 把备份包写回本机数据（覆盖）。
     *
     * 抽出来供 [AutoBackup.restore] 复用。
     */
    fun applyBundle(context: Context, bundle: AppBackupBundle): BackupImportSummary {
        val allowed = DATA_FILES.toSet()
        var restoredFiles = 0
        for ((name, content) in bundle.files) {
            if (name !in allowed) continue
            val target = File(context.filesDir, name)
            target.parentFile?.mkdirs()
            // 原子写入，避免恢复中途失败留下半个文件
            val tmp = File(target.parentFile, "${target.name}.tmp")
            tmp.writeText(content, Charsets.UTF_8)
            if (!tmp.renameTo(target)) {
                target.writeText(content, Charsets.UTF_8)
                tmp.delete()
            }
            restoredFiles++
        }

        val editor = context.getSharedPreferences("ui_prefs", Context.MODE_PRIVATE).edit()
        var restoredPrefs = 0
        bundle.prefBooleans.forEach { (k, v) -> editor.putBoolean(k, v); restoredPrefs++ }
        bundle.prefInts.forEach { (k, v) -> editor.putInt(k, v); restoredPrefs++ }
        bundle.prefStrings.forEach { (k, v) -> editor.putString(k, v); restoredPrefs++ }
        editor.apply()

        if (restoredFiles == 0 && restoredPrefs == 0) {
            error("备份文件中未包含有效的西科助手数据")
        }
        return BackupImportSummary(
            restoredFiles = restoredFiles,
            restoredPrefs = restoredPrefs,
            exportedAt = bundle.exportedAt,
        )
    }

    fun exportToUri(context: Context, uri: Uri): Result<AppBackupBundle> = runCatching {
        val bundle = buildBundle(context)
        val encoded = json.encodeToString(bundle)
        context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(encoded.toByteArray(Charsets.UTF_8))
        } ?: error("无法写入所选文件")
        bundle
    }

    fun importFromUri(context: Context, uri: Uri): Result<BackupImportSummary> = runCatching {
        val raw = context.contentResolver.openInputStream(uri)?.use { input ->
            input.readBytes().toString(Charsets.UTF_8)
        } ?: error("无法读取备份文件")

        val bundle = json.decodeFromString<AppBackupBundle>(raw)
        applyBundle(context, bundle)
    }
}
