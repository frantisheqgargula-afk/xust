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
