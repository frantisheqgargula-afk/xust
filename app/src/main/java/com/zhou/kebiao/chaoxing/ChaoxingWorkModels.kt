package com.zhou.kebiao.chaoxing

import kotlinx.serialization.Serializable

/**
 * 学习通作业 / 章节测验的答题数据模型（第一步：Models）。
 *
 * 设计要点（对照实现规格并修正）：
 * 1. [WorkOption.data] 是页面上 `data="X"` 的"真实答案字母"，[WorkOption.display] 是用户在卷面看到的
 *    显示字母（A/B/C/D 或 对/错）。`randomOptions=true` 时两者乱序，**提交必须用 data**。
 * 2. 判断题两个选项的 data 是 "true"/"false"，提交也填这两个值。
 * 3. [WorkQuestion.answerTypeRaw] 保留每题 hidden `answertype{qid}` 的原值；提交时优先用它，
 *    避免规格里"从 session.form 取 answertype"永远取空、退化成 typeCode 的问题。
 */
@Serializable
data class WorkOption(
    val display: String,          // 页面显示字母 A/B/C/D（判断题可能是"对/错"）
    val data: String,             // 真实答案字母（乱序后提交以此为准；判断题 true/false）
    val text: String = "",        // 选项文字（已去 HTML 标签）
    val imageUrl: String = "",    // 选项内图片（若有）
)

@Serializable
data class WorkQuestion(
    val qid: String,
    val typeName: String,         // 单选题/多选题/判断题/填空题/简答题
    val typeCode: Int,            // 0单选 1多选 2填空 3判断 4简答
    val stemImages: List<String> = emptyList(),
    val stemText: String = "",
    val options: List<WorkOption> = emptyList(),
    val answerTypeRaw: String = "",   // hidden answertype{qid} 原值，提交时优先使用
)

data class WorkSession(
    val courseId: String,
    val classId: String,
    val cpi: String,
    val workId: String,
    val answerId: String,
    val taskUrl: String,                      // 原始 detailUrl
    val title: String = "",
    val fullScore: String = "",
    val questions: List<WorkQuestion> = emptyList(),
    val form: Map<String, String> = emptyMap(),   // 全部 hidden input（已剔除 answer*/answertype*）
) {
    /** 交卷时补全 answertype 用：优先页面原值，回退题型编码 */
    fun answerTypeFor(q: WorkQuestion): String =
        q.answerTypeRaw.ifBlank { q.typeCode.toString() }
}

/**
 * 把 UI 的 `qid -> Set<data 值>` 作答态编译成提交值（纯函数，可单测）。
 *
 * 三条提交规则（错一条就整题判错）：
 * 1. 用 [WorkOption.data] 而非用户看到的 display 字母（randomOptions 时两者乱序）。
 * 2. 判断题 data 是 "true"/"false"，直接提交原值。
 * 3. 多选按 data 升序拼接，如 "ACD"。
 *
 * 未作答的题不返回键，由提交层补空字符串。
 */
fun compileWorkAnswers(
    questions: List<WorkQuestion>,
    picks: Map<String, Set<String>>,
): Map<String, String> = questions.mapNotNull { q ->
    val sel = picks[q.qid].orEmpty().filter { it.isNotBlank() }
    if (sel.isEmpty()) return@mapNotNull null
    q.qid to when (q.typeCode) {
        1 -> sel.sorted().joinToString("")
        // 单选/判断本应唯一；若误存多值，按排序取首个以保证确定性（不依赖 Set 遍历顺序）
        else -> sel.sorted().first()
    }
}.toMap()

// ===================== 第八步：AI 自动答题 =====================

/** 模型对单题的作答结果。 */
data class AiAnswer(
    /** 单选 = "C"；多选 = "ACD"；判断 = "true"/"false"；空 = 放弃 */
    val letters: String = "",
    val confidence: Float = 0f,
)

/**
 * AI 作答的关键映射层（纯函数，可单测）。
 *
 * 为什么必须按 data 排序而不是按 display：
 * `randomOptions=true` 时卷面显示 A/B/C/D 与实际提交字母是乱序的。
 * 把选项**按 data 升序**排好后喂给模型，模型返回的序号 i 就等价于第 i 个 data 字母，
 * 这样模型看到的"0 号选项"和提交的字母是同一回事。
 */
/**
 * 把选项**按 data 升序**排好后喂给模型，模型返回的序号 i 就等价于第 i 个 data 字母，
 * 这样模型看到的"0 号选项"和提交的字母是同一回事。
 *
 * 判断题例外：按约定固定为 **0=对(true)、1=错(false)**，与 prompt 里的说明一致。
 * 若按字母序排，`false` 会排到 `true` 前面，与 prompt 冲突 —— 这是必须单独处理的分支。
 */
fun WorkQuestion.sortedOptionsByData(): List<WorkOption> {
    if (typeCode == 3) {
        val yes = options.firstOrNull { it.data.equals("true", ignoreCase = true) }
        val no = options.firstOrNull { it.data.equals("false", ignoreCase = true) }
        if (yes != null && no != null) return listOf(yes, no)
    }
    return options.sortedBy { it.data }
}

/** 把模型返回的序号列表（0-based，对应 sortedOptionsByData 下标）映射回提交值。 */
fun WorkQuestion.picksToAnswer(indices: Collection<Int>): String {
    val sorted = sortedOptionsByData()
    val picked = indices.asSequence()
        .filter { it in sorted.indices }
        .distinct()
        .sorted()
        .map { sorted[it].data }
        .toList()
    if (picked.isEmpty()) return ""
    return if (typeCode == 1) picked.joinToString("") else picked.first()
}

/**
 * 题干指纹：用于本地答案库命中。
 *
 * ## 事故修复（v2）
 * 初版只用题干，导致两个严重后果：
 *  1. 题干解析失败时指纹为空/雷同 → **所有题共用同一个缓存键**，
 *     一道题的答案被套用到整张卷子（真机表现为 Q3-Q7 全是 BCD/B）。
 *  2. 只看题干不看选项，同题干不同选项的题会错误命中。
 *
 * 现在把**选项文本也纳入指纹**：题干 + 全部选项文字一起哈希。
 * 这样即使题干为空，也不会与其它题撞键；选项变了也不会误命中。
 * 判断题这类选项固定为「对/错」的题，仍然只有题干参与区分。
 */
fun WorkQuestion.stemFingerprint(): String {
    val stemPart = stemImages.firstOrNull()?.takeIf { it.isNotBlank() }
        ?: stemText.trim()
    // 选项文本（按 data 排序，避免顺序差异影响指纹；但同一题的选项集合是稳定的）
    val optPart = sortedOptionsByData()
        .joinToString("|") { "${it.data}:${it.text.trim()}" }
    if (stemPart.isBlank() && optPart.isBlank()) return ""
    // 用题型 + 题干 + 选项一起做键，杜绝跨题撞键
    val raw = "t$typeCode||$stemPart||$optPart"
    return sha256Hex(raw)
}

internal fun sha256Hex(input: String): String {
    val constHex = "0123456789abcdef"
    val digest = java.security.MessageDigest.getInstance("SHA-256")
    val bytes = digest.digest(input.toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(bytes.size * 2)
    for (b in bytes) {
        val v = b.toInt() and 0xFF
        sb.append(constHex[v ushr 4]).append(constHex[v and 0x0F])
    }
    return sb.toString()
}

/** 交卷返回：是否成功、服务端消息、是否可直接拿到结果页地址。 */
data class WorkSubmitOutcome(
    val ok: Boolean,
    val message: String = "",
    /** 服务端在响应里直接给出的结果/分析页地址（若有） */
    val resultUrl: String = "",
    /** 部分测验交卷即返回分数 */
    val score: String = "",
    /**
     * 服务端原始响应（截断）。交卷失败时用来定位：光有 msg（如"作业提交失败！"）
     * 说明不了任何问题，原文里通常带 errorCode / 具体校验信息。
     */
    val raw: String = "",
    /** HTTP 状态码，0 表示请求根本没发出去 */
    val httpCode: Int = 0,
)

/** 单题的判分结果（得分页解析而来）。 */
data class WorkQuestionResult(
    val qid: String,
    /** true=对，false=错，null=页面未标注（如填空/简答待人工判） */
    val correct: Boolean? = null,
    val myAnswer: String = "",
    val rightAnswer: String = "",
    val score: String = "",
    val typeName: String = "",
)

/** 整张作业的得分页结果。 */
data class WorkResult(
    val totalScore: String = "",
    val fullScore: String = "",
    val questions: List<WorkQuestionResult> = emptyList(),
) {
    val wrongQuestions: List<WorkQuestionResult> get() = questions.filter { it.correct == false }
    val rightCount: Int get() = questions.count { it.correct == true }
    val wrongCount: Int get() = questions.count { it.correct == false }
    val gradedCount: Int get() = questions.count { it.correct != null }

    /** 得分是否解析成功（用于 UI 决定是否值得展示） */
    val hasScore: Boolean get() = totalScore.isNotBlank()

    fun summary(): String = buildString {
        if (hasScore) {
            append("得分 $totalScore")
            if (fullScore.isNotBlank()) append(" / $fullScore")
        } else {
            append("已交卷")
        }
        if (gradedCount > 0) {
            append(" · 对 $rightCount 错 $wrongCount")
        }
    }
}
