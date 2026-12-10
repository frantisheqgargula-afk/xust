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
