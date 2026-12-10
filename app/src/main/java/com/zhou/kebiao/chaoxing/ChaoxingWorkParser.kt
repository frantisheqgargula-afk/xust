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

        // 题干区提取：不依赖单一 class 名。
        // 真机事故复盘：初版硬编码 "class=\"stem_answer\""，真实学习通页面用的是别的容器，
        // 结果 stemIdx=-1 → 题干文字与图片全空 → 模型只看到选项文字 → 只能瞎编
        // （表现为所有题"作答 ABD / false"，界面题干列显示"—"）。
        // 现在多候选回退，并把选项区作为切割边界。
        val optionsStart = firstOptionsIndex(block)
        val stemHead = if (optionsStart >= 0) block.substring(0, optionsStart) else block

        // 候选容器，按优先级尝试；命中哪一个就从它后面开始算题干
        val stemContainers = listOf(
            "class=\"stem_answer\"",
            "class=\"stemAnswer\"",
            "class=\"questionStem\"",
            "class=\"stem\"",
            "class=\"Zy_questionStem\"",
            "class=\"mark_content\"",
        )
        var candidateArea = ""
        for (marker in stemContainers) {
            val i = stemHead.indexOf(marker)
            if (i >= 0) {
                val close = stemHead.indexOf('>', i)
                if (close >= 0) {
                    candidateArea = stemHead.substring(close + 1)
                    break
                }
            }
        }
        // 容器全都没命中：直接拿题头（去掉 <h3> 题号/题型那一行）当题干区
        if (candidateArea.isBlank()) {
            candidateArea = stripQuestionHeading(stemHead)
        }

        val stemImages = IMG.findAll(candidateArea).map { it.groupValues[1] }.toList()
        val stemText = cleanText(candidateArea)

        // 选项：按已知分隔符切；都切不出来时退化为"块内所有 option span"
        val chunks = when {
            block.contains("clearfix answerBg") -> block.split("clearfix answerBg").drop(1)
            block.contains("answerBg") -> block.split("answerBg").drop(1)
            else -> emptyList()
        }
        val rawOptions = if (chunks.isNotEmpty()) {
            chunks.mapNotNull { chunk ->
                val span = OPT_SPAN.find(chunk) ?: return@mapNotNull null
                WorkOption(
                    display = span.groupValues[2].trim(),
                    data = span.groupValues[1],
                    text = OPT_TEXT.find(chunk)?.groupValues?.get(1)?.let { cleanText(it) } ?: "",
                    imageUrl = IMG.find(chunk)?.groupValues?.get(1).orEmpty(),
                )
            }
        } else {
            // 退化：在整块里按每个 option span 往后截一段
            OPT_SPAN.findAll(block).map { m ->
                val tail = block.substring(m.range.last + 1)
                WorkOption(
                    display = m.groupValues[2].trim(),
                    data = m.groupValues[1],
                    text = OPT_TEXT.find(tail)?.groupValues?.get(1)?.let { cleanText(it) } ?: "",
                    imageUrl = IMG.find(tail)?.groupValues?.get(1).orEmpty(),
                )
            }.toList()
        }

        return WorkQuestion(
            qid = qid,
            typeName = typeName,
            typeCode = typeCode,
            stemImages = stemImages,
            stemText = stemText,
            options = rawOptions,
            answerTypeRaw = answerTypeRaw,
        )
    }

    /** 第一个选项块在题块中的起始下标（用于把"题头"和"选项区"切开） */
    private fun firstOptionsIndex(block: String): Int {
        val markers = listOf("clearfix answerBg", "answerBg", "class=\"answer_p\"")
        var best = -1
        for (m in markers) {
            val i = block.indexOf(m)
            if (i >= 0 && (best < 0 || i < best)) best = i
        }
        if (best < 0) return -1
        // 回退到该分隔符所属标签的 '<'，避免把标签名切一半
        val lt = block.lastIndexOf('<', best)
        return if (lt >= 0) lt else best
    }

    /** 去掉题头里的 <h3>题号+题型</h3> 与隐藏 input，剩下当题干 */
    private fun stripQuestionHeading(head: String): String {
        val noInputs = HIDDEN_INPUT.replace(head, " ")
        // 去掉第一个 <h3>...</h3>（题号 + 题型标签）
        return Regex("<h3[\\s\\S]*?</h3>", RegexOption.IGNORE_CASE).replace(noInputs, " ")
    }

    private fun cleanText(raw: String): String {
        val stripped = TAG.replace(raw, " ")
        return ChaoxingParser.htmlUnescape(stripped).replace(WS, " ").trim()
    }
}
