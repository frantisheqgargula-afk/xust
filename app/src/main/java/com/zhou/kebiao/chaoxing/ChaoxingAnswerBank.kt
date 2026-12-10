package com.zhou.kebiao.chaoxing

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File

/**
 * 本地答案库（第八步）。
 *
 * 键 = 题干指纹（[WorkQuestion.stemFingerprint]：首张题干图 URL 或题干文本的 sha256），
 * 不含选项顺序，所以重做导致选项重排后依然命中；同一门课的重复题（补考 / 下一届）基本 0 成本。
 *
 * 存储：`filesDir/chaoxing_answers.json`，与 [ChaoxingStore] 同风格（临时文件 + rename 原子替换）。
 * 该文件**不在** AppBackupManager.DATA_FILES 白名单内，导出备份不会带走。
 */
@Serializable
data class AnswerBankEntry(
    val answer: String,
    /** 命中次数：越高的条目越可信，也用于淘汰 */
    val hits: Int = 0,
    /** 该条答案的得分率（满分=1.0），用于淘汰错误缓存 */
    val scoreRatio: Float = 1.0f,
)

class ChaoxingAnswerBank(
    private val file: File,
    private val maxEntries: Int = 3000,
) {
    private val map: LinkedHashMap<String, AnswerBankEntry> = load()

    val size: Int get() = map.size

    fun keyOf(q: WorkQuestion): String = q.stemFingerprint()

    /** 指纹为空（题干都没有的题）时返回 null，避免空键互相覆盖。 */
    fun get(q: WorkQuestion): AiAnswer? {
        val k = keyOf(q)
        if (k.isBlank()) return null
        val e = map[k] ?: return null
        if (e.answer.isBlank()) return null
        // 记一次命中，用于后续淘汰；不立即落盘，由 save() 统一写
        map[k] = e.copy(hits = e.hits + 1)
        return AiAnswer(letters = e.answer, confidence = 1f)
    }

    /**
     * 写入答案。
     *
     * 门槛（事故修复）：题干与选项都为空时不写。
     * 真机事故里，题干解析失败的题被写入缓存，之后所有题命中同一条错误答案，
     * 而缓存命中的 confidence 恒为 1.0，绕过了所有低置信度告警。
     */
    fun put(q: WorkQuestion, letters: String, scoreRatio: Float = 1.0f) {
        if (letters.isBlank()) return
        if (!hasUsableIdentity(q)) return
        val k = keyOf(q)
        if (k.isBlank()) return
        map[k] = AnswerBankEntry(answer = letters, hits = (map[k]?.hits ?: 0) + 1, scoreRatio = scoreRatio)
        trimIfNeeded()
    }

    /**
     * 这道题是否有足够的身份信息去做缓存键。
     * 题干文字/题干图/选项文字至少要有两样，否则不可信。
     */
    private fun hasUsableIdentity(q: WorkQuestion): Boolean {
        var signals = 0
        if (q.stemText.isNotBlank()) signals++
        if (q.stemImages.any { it.isNotBlank() }) signals++
        if (q.options.any { it.text.isNotBlank() }) signals++
        return signals >= 2
    }

    /** 错题自愈：删掉这条错误缓存，下一轮重新问模型。 */
    fun evict(q: WorkQuestion) {
        val k = keyOf(q)
        if (k.isNotBlank()) map.remove(k)
    }

    /** 标记某题答案的实际得分率（用于淘汰与统计，不改变答案内容）。 */
    fun markScoreRatio(q: WorkQuestion, ratio: Float) {
        val k = keyOf(q)
        if (k.isBlank()) return
        val e = map[k] ?: return
        map[k] = e.copy(scoreRatio = ratio.coerceIn(0f, 1f))
    }

    fun save() {
        runCatching {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, "${file.name}.tmp")
            tmp.writeText(ChaoxingJson.encodeToString(LinkedHashMap(map)), Charsets.UTF_8)
            if (!tmp.renameTo(file)) {
                file.writeText(ChaoxingJson.encodeToString(LinkedHashMap(map)), Charsets.UTF_8)
                tmp.delete()
            }
        }
    }

    fun clear() {
        map.clear()
        runCatching { file.delete() }
    }

    private fun load(): LinkedHashMap<String, AnswerBankEntry> = runCatching {
        if (!file.exists()) return LinkedHashMap()
        val decoded = ChaoxingJson.decodeFromString<Map<String, AnswerBankEntry>>(
            file.readText(Charsets.UTF_8),
        )
        LinkedHashMap(decoded)
    }.getOrDefault(LinkedHashMap())

    /**
     * 超限淘汰：优先丢掉"得分率低"的（错误缓存），再丢"命中少"的，最后保留最近写入。
     */
    private fun trimIfNeeded() {
        if (map.size <= maxEntries) return
        val keep = map.entries
            .sortedWith(
                compareByDescending<Map.Entry<String, AnswerBankEntry>> { it.value.scoreRatio }
                    .thenByDescending { it.value.hits },
            )
            .take(maxEntries)
            .toList()
        map.clear()
        keep.forEach { map[it.key] = it.value }
    }
}