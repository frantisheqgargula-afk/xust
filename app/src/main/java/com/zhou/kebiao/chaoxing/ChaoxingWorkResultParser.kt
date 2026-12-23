package com.zhou.kebiao.chaoxing

/**
 * 交卷响应 / 得分页解析（第四步）。
 *
 * ⚠️ 重要：学习通不同版本、不同题型（作业 / 章节测验 / 单元检测）的得分页结构差异较大。
 * 本解析器刻意做成**多模式容错**，而不是写死单一选择器：
 *   1. JSON 响应（部分接口交卷后直接回 JSON）；
 *   2. HTML 结果页里的总分/得分标记；
 *   3. 逐题对错标记（对/错、√/× 等）。
 * 拿不到真实得分页 HTML 时它不会崩，只会返回 hasScore=false 的空结果，UI 降级为"已交卷"。
 *
 * 真实 HTML 到手后，把模式串补进下面的常量并在 ChaoxingWorkResultParserTest 里加断言。
 * 纯函数、无 Android 依赖，可直接 JVM 单测。
 * 注：所有正则统一用普通字符串 + 显式转义，避免 raw string 以引号结尾产生的解析歧义。
 */
object ChaoxingWorkResultParser {

    // ---- 总分 / 得分 ----
    private val SCORE_PATTERNS = listOf(
        Regex("得分[:：\\s]*([0-9]+(?:\\.[0-9]+)?)"),
        Regex("(?:成绩|分数|本次成绩)[:：\\s]*([0-9]+(?:\\.[0-9]+)?)"),
        Regex("共得\\s*([0-9]+(?:\\.[0-9]+)?)"),
        Regex("\"score\"\\s*:\\s*\"?([0-9]+(?:\\.[0-9]+)?)"),
        Regex("\"myScore\"\\s*:\\s*\"?([0-9]+(?:\\.[0-9]+)?)"),
    )

    private val FULL_SCORE_PATTERNS = listOf(
        Regex("满分[:：\\s]*([0-9]+(?:\\.[0-9]+)?)"),
        Regex("\"fullScore\"\\s*:\\s*\"?([0-9]+(?:\\.[0-9]+)?)"),
        Regex("总分[:：\\s]*([0-9]+(?:\\.[0-9]+)?)"),
    )

    // ---- 每题块 ----
    private val QBLOCK = listOf(
        Regex("<div class=\"padBom50 questionLi[\\s\\S]*?(?=<div class=\"padBom50 questionLi|<div class=\"ZyBottom|</form>|$)"),
        Regex("<div[^>]+class=\"[^\"]*questionLi[^\"]*\"[\\s\\S]*?(?=<div[^>]+class=\"[^\"]*questionLi|$)"),
    )
    private val QID = listOf(
        Regex("id=\"question(\\d+)\""),
        Regex("questionId[\"'\\s:=]+(\\d+)"),
        Regex("data-qid=\"(\\d+)\""),
    )
    private val TYPE = Regex("typeName=\"([^\"]+)\"")

    // 对错判定：优先明确的对错图标/专用 class；
    // 兜底用"独占一个标签"的对/错文字（避免把"我的答案：对"这类正文误判）
    private val MARK_RIGHT = listOf(
        Regex("class=\"[^\"]*(?:dui|cright|right|correct)[^\"]*\""),
        Regex(">\\s*√\\s*<"),
        Regex(">\\s*✓\\s*<"),
        Regex(">\\s*对\\s*<"),
    )
    private val MARK_WRONG = listOf(
        Regex("class=\"[^\"]*(?:cuo|cwrong|wrong|error)[^\"]*\""),
        Regex(">\\s*×\\s*<"),
        Regex(">\\s*✗\\s*<"),
        Regex(">\\s*错\\s*<"),
    )

    private val MY_ANSWER = listOf(
        Regex("我的答案[:：]?\\s*([A-Za-z,，\\s对错正确无误√×✓✗]+)"),
        Regex("你的答案[:：]?\\s*([A-Za-z,，\\s对错正确无误√×✓✗]+)"),
        Regex("\"myAnswer\"\\s*:\\s*\"([^\"]*)\""),
        Regex("userAnswer[\"'\\s:=]+\"?([^\"<,]*)"),
    )
    private val RIGHT_ANSWER = listOf(
        Regex("正确答案[:：]?\\s*([A-Za-z,，\\s对错正确无误√×✓✗]+)"),
        Regex("标准答案[:：]?\\s*([A-Za-z,，\\s对错正确无误√×✓✗]+)"),
        Regex("\"rightAnswer\"\\s*:\\s*\"([^\"]*)\""),
        Regex("answerKey[\"'\\s:=]+\"?([^\"<,]*)"),
    )
    private val QSCORE = listOf(
        Regex("本题得分[:：]?\\s*([0-9]+(?:\\.[0-9]+)?)"),
        Regex("得分[:：]?\\s*([0-9]+(?:\\.[0-9]+)?)"),
        Regex("\"questionScore\"\\s*:\\s*\"?([0-9]+(?:\\.[0-9]+)?)"),
    )

    private val TAG = Regex("<[^>]+>")
    private val WS = Regex("\\s+")

    private fun firstMatch(text: String, patterns: List<Regex>): String? =
        patterns.firstNotNullOfOrNull { p -> p.find(text)?.groupValues?.get(1)?.trim() }

    /**
     * 交卷接口的直接响应（可能是 JSON，也可能是 HTML）。
     *
     * 失败时把原始响应一并带出（截断 400 字）：服务端的 msg 往往只有一句
     * "作业提交失败！"，真正原因（errorCode / 校验细节）只在原文里。
     */
    fun parseSubmitResponse(body: String, httpCode: Int = 0): WorkSubmitOutcome {
        val ok = body.contains("\"status\":true") || body.contains("\"status\": true")
        val msg = firstMatch(body, listOf(
            Regex("\"msg\"\\s*:\\s*\"([^\"]*)\""),
            Regex("\"message\"\\s*:\\s*\"([^\"]*)\""),
        )).orEmpty()
        val resultUrl = firstMatch(body, listOf(
            Regex("\"url\"\\s*:\\s*\"([^\"]*)\""),
            Regex("\"redirectUrl\"\\s*:\\s*\"([^\"]*)\""),
        )).orEmpty()
        val score = firstMatch(body, SCORE_PATTERNS).orEmpty()
        return WorkSubmitOutcome(
            ok = ok,
            message = msg,
            resultUrl = resultUrl,
            score = score,
            raw = body.take(400),
            httpCode = httpCode,
        )
    }

    /**
     * 解析得分页 HTML。
     * 解析不到的字段留空；[WorkResult.hasScore] 为 false 时 UI 应降级显示"已交卷"。
     */
    fun parseResultPage(html: String): WorkResult {
        val total = firstMatch(html, SCORE_PATTERNS).orEmpty()
        val full = firstMatch(html, FULL_SCORE_PATTERNS).orEmpty()

        val blocks = QBLOCK.firstNotNullOfOrNull { p ->
            p.findAll(html).map { it.value }.toList().takeIf { it.isNotEmpty() }
        }.orEmpty()

        val questions = blocks.mapNotNull { block ->
            val qid = firstMatch(block, QID) ?: return@mapNotNull null
            val typeName = TYPE.find(block)?.groupValues?.get(1).orEmpty()
            val text = plain(block)

            val markedRight = MARK_RIGHT.any { it.containsMatchIn(block) }
            val markedWrong = MARK_WRONG.any { it.containsMatchIn(block) }
            val myAns = firstMatch(block, MY_ANSWER).orEmpty()
            val rightAns = firstMatch(block, RIGHT_ANSWER).orEmpty()
            /*
             * 对错判定要**优先比对「我的答案」与「正确答案」**，而不是靠图标/文字标记。
             *
             * 真机事故：页面里"错"字也会出现在题干/选项（判断题的选项就叫"错"），
             * 旧逻辑 `markedWrong` 一命中就判错 → 全对却显示有错题。
             * 只有答案缺失时才退回到标记判定。
             */
            val correct: Boolean? = if (myAns.isNotBlank() && rightAns.isNotBlank()) {
                normalizeAnswer(myAns) == normalizeAnswer(rightAns)
            } else {
                when {
                    markedWrong -> false
                    markedRight -> true
                    else -> null   // 未标注：不猜，交给 UI 显示为中立
                }
            }

            WorkQuestionResult(
                qid = qid,
                correct = correct,
                myAnswer = firstMatch(block, MY_ANSWER).orEmpty(),
                rightAnswer = firstMatch(block, RIGHT_ANSWER).orEmpty(),
                score = firstMatch(block, QSCORE).orEmpty(),
                typeName = typeName.ifBlank {
                    when {
                        text.contains("多选题") -> "多选题"
                        text.contains("判断题") -> "判断题"
                        text.contains("填空题") -> "填空题"
                        text.contains("简答题") -> "简答题"
                        text.contains("单选题") -> "单选题"
                        else -> ""
                    }
                },
            )
        }

        return WorkResult(totalScore = total, fullScore = full, questions = questions)
    }

    private fun plain(raw: String): String =
        ChaoxingParser.htmlUnescape(TAG.replace(raw, " ")).replace(WS, " ").trim()

    /**
     * 归一化答案文本，便于比较：
     *  - 大小写、空白、标点忽略
     *  - 多选按字母排序（"ABD" == "DBA"）
     *  - 判断题的中英文写法统一（对/正确/√/true ↔ true，错/错误/×/false ↔ false）
     */
    internal fun normalizeAnswer(raw: String): String {
        val t = raw.trim().lowercase().replace(Regex("\\s+"), "")
        if (t.isEmpty()) return ""
        return when (t) {
            "true", "对", "正确", "√", "✓", "是", "t" -> "true"
            "false", "错", "错误", "×", "✗", "否", "f" -> "false"
            else -> t.filter { it in 'a'..'z' || it in '0'..'9' }
                .toCharArray().sorted().joinToString("")
        }
    }
}
