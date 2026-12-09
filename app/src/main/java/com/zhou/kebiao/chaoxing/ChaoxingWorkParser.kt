package com.zhou.kebiao.chaoxing

/**
 * 学习通作业 / 章节测验页面解析器（第一步：Parser）。
 *
 * 与实现规格相比的三处稳健化（防错题）：
 * 1. 选项不再用一条 `data=".."..>([A-Z])</span>` 合并正则，而是先按 `clearfix answerBg` 切块，
 *    再在块内分别抓 `data` 与 span 内显示文本——属性顺序/嵌套变了也不会错位。
 * 2. 保留每题 `answertype{qid}` 原值（[WorkQuestion.answerTypeRaw]），提交时优先使用。
 * 3. 题干文本/选项文本统一走 [ChaoxingParser.htmlUnescape] + 去标签 + 压缩空白。
 *
 * 纯函数、无 Android 依赖，可直接 JVM 单测。
 * 注：正则统一用普通字符串（显式转义），避免 raw string 以引号结尾产生的解析歧义。
 */
object ChaoxingWorkParser {

    /** 每题块：从 `<div class="padBom50 questionLi` 到下一个题块 / ZyBottom / </form> 之前 */
    private val BLOCK = Regex(
        "<div class=\"padBom50 questionLi[\\s\\S]*?(?=<div class=\"padBom50 questionLi|<div class=\"ZyBottom|</form>)"
    )
    private val QID = Regex("id=\"question(\\d+)\"")
    private val TYPE = Regex("typeName=\"([^\"]+)\"")
    private val OPT_SPAN = Regex("<span[^>]*\\bdata=\"([^\"]*)\"[^>]*>([^<]*)</span>")
    private val OPT_TEXT = Regex("class=\"fl answer_p\"[^>]*>([\\s\\S]*?)</div>")
    private val IMG = Regex(
        "<img[^>]+src=\"(https?://[^\"]+?\\.(?:png|jpe?g|gif|webp))\"",
        RegexOption.IGNORE_CASE,
    )
    private val HIDDEN_INPUT = Regex("<input[^>]*type=\"hidden\"[^>]*>")
    private val ATTR_NAME = Regex("name=\"([^\"]*)\"")
    private val ATTR_VALUE = Regex("value=\"([^\"]*)\"")
    private val TAG = Regex("<[^>]+>")
    private val WS = Regex("\\s+")

    /**
     * 解析整张作业页。
     * @param html 作业详情页 HTML（detailUrl 的响应体）
     * @param taskUrl 原始 detailUrl，写入 session 供提交/重做当 Referer
     */
    fun parseSession(html: String, taskUrl: String): WorkSession {
        val form = LinkedHashMap<String, String>()
        HIDDEN_INPUT.findAll(html).forEach { m ->
            val input = m.value
            val name = ATTR_NAME.find(input)?.groupValues?.get(1) ?: return@forEach
            // answer*/answertype* 是每题动态字段，不放进通用 form（避免污染与误用）
            if (name.startsWith("answer") || name.startsWith("answertype")) return@forEach
            form[name] = ATTR_VALUE.find(input)?.groupValues?.get(1) ?: ""
        }
        val questions = BLOCK.findAll(html).mapNotNull { parseBlock(it.value) }.toList()
        return WorkSession(
            courseId = form["courseId"].orEmpty(),
            classId = form["classId"].orEmpty(),
            cpi = form["cpi"].orEmpty(),
            workId = form["workRelationId"].orEmpty(),
            answerId = form["workAnswerId"].orEmpty(),
            taskUrl = taskUrl,
            title = form["workName"].orEmpty(),
            fullScore = form["fullScore"].orEmpty(),
            questions = questions,
            form = form,
        )
    }

    private fun parseBlock(block: String): WorkQuestion? {
        val qid = QID.find(block)?.groupValues?.get(1) ?: return null
        val typeName = TYPE.find(block)?.groupValues?.get(1) ?: "单选题"
        val typeCode = when {
            typeName.contains("多选") -> 1
            typeName.contains("判断") -> 3
            typeName.contains("填空") -> 2
            typeName.contains("简答") -> 4
            else -> 0
        }
        val answerTypeRaw = Regex(
            "name=\"answertype" + Regex.escape(qid) + "\"[^>]*value=\"([^\"]*)\""
        ).find(block)?.groupValues?.get(1).orEmpty()

        // 题干区：stem_answer 开标签的 '>' 之后、第一个选项块(含其 <div 起始)之前
        val stemIdx = block.indexOf("class=\"stem_answer\"")
        val stemArea = if (stemIdx >= 0) {
            val close = block.indexOf('>', stemIdx)
            val from = if (close >= 0) block.substring(close + 1) else ""
            val cut = from.indexOf("answerBg")
            val end = if (cut >= 0) from.lastIndexOf('<', cut) else -1
            if (end >= 0) from.substring(0, end) else from
        } else ""
        val stemImages = IMG.findAll(stemArea).map { it.groupValues[1] }.toList()
        val stemText = cleanText(stemArea)

        val options = block.split("clearfix answerBg").drop(1).mapNotNull { chunk ->
            val span = OPT_SPAN.find(chunk) ?: return@mapNotNull null
            val data = span.groupValues[1]
            val display = span.groupValues[2].trim()
            val text = OPT_TEXT.find(chunk)?.groupValues?.get(1)?.let { cleanText(it) } ?: ""
            val img = IMG.find(chunk)?.groupValues?.get(1).orEmpty()
            WorkOption(display = display, data = data, text = text, imageUrl = img)
        }

        return WorkQuestion(
            qid = qid,
            typeName = typeName,
            typeCode = typeCode,
            stemImages = stemImages,
            stemText = stemText,
            options = options,
            answerTypeRaw = answerTypeRaw,
        )
    }

    private fun cleanText(raw: String): String {
        val stripped = TAG.replace(raw, " ")
        return ChaoxingParser.htmlUnescape(stripped).replace(WS, " ").trim()
    }
}
