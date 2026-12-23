package com.zhou.kebiao.chaoxing

/**
 * 学习通作业 / 章节测验页面解析器。
 *
 * ## 第三版：依据真实开源实现重写
 *
 * 前两版失败的根因是我照着**自己编的 fixture** 写解析器，测试自然通过，但真实页面完全不同。
 * 本次结构依据两个真实在用的开源实现核对：
 *  - TextlineX/chaoxing-ai-assistant（作业 AI 助手油猴脚本）
 *  - 学习通 AI 助教 / 超星题目提取器（scriptcat 上架）
 *
 * ### 真实 DOM 事实（与旧实现的差异）
 * | 元素 | 真实结构 | 旧实现（错） |
 * |---|---|---|
 * | 题目容器 | `.questionLi`，id=`question{id}` 或 `data="{id}"` | 依赖 `class="padBom50 questionLi"` |
 * | 题干 | **`h3` 的 innerText**（去掉题号与 `(单选题)`） | 依赖 `class="stem_answer"` 容器 |
 * | 题型 | `typename` 属性，或 `.colorShallow` 里 `(单选题)` | 依赖 `typeName="..."` 属性 |
 * | 选项容器 | `.answerBg` / `.answer_item` / `.options li` | 依赖 `clearfix answerBg` |
 * | 选项字母 | **`.num_option` 的 innerText** | 依赖 `span[data="X"]`（真实页面无此属性） |
 *
 * 纯函数、无 Android 依赖，可直接 JVM 单测。
 * 注：正则统一用普通字符串 + 显式转义，避免 raw string 以引号结尾产生歧义。
 */
object ChaoxingWorkParser {

    /** 题目块：从 questionLi 到下一个 questionLi / ZyBottom / form 结束 */
    private val BLOCK = Regex(
        "<div[^>]*class=\"[^\"]*questionLi[^\"]*\"[\\s\\S]*?(?=<div[^>]*class=\"[^\"]*questionLi|<div[^>]*class=\"[^\"]*ZyBottom|</form>)"
    )

    /** questionId：优先 id="question123"，其次 data="123"，再次 data-qid */
    private val QID_ATTRS = listOf(
        Regex("id=\"question(\\d+)\""),
        Regex("\\bdata=\"(\\d+)\""),
        Regex("data-qid=\"(\\d+)\""),
        Regex("questionId[\"'\\s:=]+(\\d+)"),
    )

    /** 题型：typename 属性，或 .colorShallow 里的括号内容 */
    private val TYPE_ATTR = listOf(
        Regex("typename=\"([^\"]+)\"", RegexOption.IGNORE_CASE),
        Regex("typeName=\"([^\"]+)\""),
    )
    private val TYPE_IN_SHALLOW = Regex(
        "class=\"[^\"]*colorShallow[^\"]*\"[^>]*>([^<]*)<"
    )
    private val TYPE_IN_TEXT = Regex("[（(](单选题|多选题|判断题|填空题|简答题|不定项选择题)[）)]")

    /** 题干：h3 整体内容 */
    private val H3 = Regex("<h3[^>]*>([\\s\\S]*?)</h3>", RegexOption.IGNORE_CASE)

    /** 选项区起点标记（用于把 h3 之后到第一个选项之间作为题干补充） */
    private val OPTION_START = listOf(
        Regex("class=\"[^\"]*answerBg"),
        Regex("class=\"[^\"]*answer_item"),
        Regex("<li[^>]*class=\"[^\"]*option"),
    )

    /** 单个选项块 */
    private val OPTION_BLOCK = Regex(
        "<div[^>]*class=\"[^\"]*(?:answerBg|answer_item)[^\"]*\"[\\s\\S]*?(?=<div[^>]*class=\"[^\"]*(?:answerBg|answer_item)|<li[^>]*class=\"[^\"]*option|$)"
    )
    /** `.options li` 形式的选项 */
    private val LI_OPTION = Regex("<li[^>]*>([\\s\\S]*?)</li>")

    /** 选项字母：.num_option / .num_option_dx / b 的文本，或 data 属性 */
    private val OPT_LETTER_TEXT = Regex(
        "class=\"[^\"]*(?:num_option|num_option_dx)[^\"]*\"[^>]*>([^<]*)<"
    )
    // 允许 true/false：判断题的选项是 <span class="num_option" data="true">…</span>，
    // 旧正则只认单字母，导致判断题的 data 永远取不到、提交值退化成 A/B。
    private val OPT_LETTER_DATA = Regex("\\bdata=\"([A-Za-z]+)\"")
    /** 选项正文：去掉字母后的剩余文本 */
    private val OPT_TEXT_CLASS = Regex("class=\"[^\"]*answer_p[^\"]*\"[^>]*>([\\s\\S]*?)</div>")

    /**
     * 图片 src 提取：必须容忍超星页面的三种真实写法。
     *  - 绝对地址：https://p.ananas.chaoxing.com/...
     *  - 协议相对：//p.ananas.chaoxing.com/...      ← 旧正则会漏
     *  - 站内相对：/star3/origin/...                ← 旧正则会漏
     *  - 单引号属性：src='...'
     */
    private val IMG_SRC = Regex(
        "<img[^>]*\\bsrc\\s*=\\s*[\"']([^\"']+)[\"']",
        RegexOption.IGNORE_CASE,
    )
    /** 超星图片常见域名，用于把相对地址补全 */
    private val IMG_BASE = "https://p.ananas.chaoxing.com"

    /** 提取并规范化图片地址 */
    private fun extractImageUrls(html: String): List<String> =
        IMG_SRC.findAll(html).mapNotNull { m ->
            normalizeImageUrl(m.groupValues[1])
        }.filter { it.isNotBlank() }.distinct().toList()

    /**
     * 规范化图片地址。
     *
     * ## 事故修复（v2）：强制 https
     * 学习通部分页面的图片是裸 `http://p.ananas.chaoxing.com/...`。
     * 本项目 `network_security_config.xml` 的 base-config 是
     * `cleartextTrafficPermitted="false"`，只对 xust.edu.cn 与教务 IP 放行，
     * 所以 chaoxing.com 的明文图片请求会被 **Android 系统层直接拦掉**，
     * 异常根本到不了 OkHttp，表现只能是"取图失败"这种没有错误码的空话。
     *
     * 实测（用户提供）：同一批图片把 http 改成 https 后 5/5 全部 200。
     * 因此这里统一升级为 https，从根上绕开 cleartext 拦截，不改任何系统配置。
     */
    private fun normalizeImageUrl(raw: String): String {
        val s = htmlUnescapeAttr(raw.trim())
        if (s.isBlank()) return ""
        // 内联 base64 不是网络图片
        if (s.startsWith("data:")) return ""
        val upgraded = when {
            // 已经是 https：原样
            s.startsWith("https://") -> s
            // 裸 http：强制升级，避开 cleartext 拦截
            s.startsWith("http://") -> "https://" + s.substring(7)
            // 协议相对：//host/path
            s.startsWith("//") -> "https:" + s
            // 站内相对：/star3/origin/... → 补超星图片域名
            s.startsWith("/") -> IMG_BASE + s
            else -> ""
        }
        // 注意：/star3/ 会被服务端重写成 /star4/，不要自己拼 CDN 路径，
        // 这里只补主机名，路径保持 HTML 里的原样。
        return upgraded
    }

    /** HTML 属性里的 &amp; 等实体需要还原，否则 URL 带 &amp; 会 404 */
    private fun htmlUnescapeAttr(s: String): String =
        s.replace("&amp;", "&")
            .replace("&#38;", "&")
            .replace("&quot;", "\"")
    private val HIDDEN_INPUT = Regex("<input[^>]*type=\"hidden\"[^>]*>")
    private val ATTR_NAME = Regex("name=\"([^\"]*)\"")
    private val ATTR_VALUE = Regex("value=\"([^\"]*)\"")
    private val TAG = Regex("<[^>]+>")
    private val WS = Regex("\\s+")
    private val LEADING_NUM = Regex("^\\s*\\d+\\s*[.、]?\\s*")

    fun parseSession(html: String, taskUrl: String): WorkSession {
        val form = LinkedHashMap<String, String>()
        HIDDEN_INPUT.findAll(html).forEach { m ->
            val input = m.value
            val name = ATTR_NAME.find(input)?.groupValues?.get(1) ?: return@forEach
            if (name.startsWith("answer") || name.startsWith("answertype")) return@forEach
            form[name] = ATTR_VALUE.find(input)?.groupValues?.get(1) ?: ""
        }
        val questions = BLOCK.findAll(html).mapNotNull { parseBlock(it.value) }.toList()
        return WorkSession(
            courseId = form["courseId"].orEmpty(),
            classId = form["classId"].orEmpty(),
            cpi = form["cpi"].orEmpty(),
            workId = form["workRelationId"].orEmpty().ifBlank { form["workId"].orEmpty() },
            answerId = form["workAnswerId"].orEmpty(),
            taskUrl = taskUrl,
            title = form["workName"].orEmpty(),
            fullScore = form["fullScore"].orEmpty(),
            questions = questions,
            form = form,
        )
    }

    private fun parseBlock(block: String): WorkQuestion? {
        val qid = QID_ATTRS.firstNotNullOfOrNull { r -> r.find(block)?.groupValues?.get(1) }
            ?: return null

        val typeName = resolveTypeName(block)
        val typeCode = typeCodeOf(typeName)
        val answerTypeRaw = Regex(
            "name=\"answertype" + Regex.escape(qid) + "\"[^>]*value=\"([^\"]*)\""
        ).find(block)?.groupValues?.get(1).orEmpty()

        // ---------- 题干：h3 + 选项前的补充内容 ----------
        val h3Raw = H3.find(block)?.groupValues?.get(1).orEmpty()
        // h3 里含题号与题型标签，去掉后即为题干文字
        val h3Text = cleanStem(h3Raw)

        // h3 之后、第一个选项之前的内容（图片题干 / 多段文字常放这里）
        val optStart = firstOptionStart(block)
        val afterH3 = run {
            val h3End = block.indexOf("</h3>", ignoreCase = true)
            if (h3End < 0) return@run ""
            val from = h3End + 5
            val to = if (optStart > from) optStart else block.length
            block.substring(from, to)
        }
        val afterH3Text = cleanStem(afterH3)

        val stemImages = extractImageUrls(h3Raw + afterH3)
        // 题干文本：h3 的文字为主；h3 为空时用其后内容；两者都空则空
        val stemText = when {
            h3Text.isNotBlank() && afterH3Text.isNotBlank() && !afterH3Text.contains(h3Text) ->
                "$h3Text $afterH3Text".trim()
            h3Text.isNotBlank() -> h3Text
            else -> afterH3Text
        }

        // ---------- 选项 ----------
        val options = parseOptions(block)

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

    /** 题型名：typename 属性 → colorShallow → 全文括号 → 默认单选 */
    private fun resolveTypeName(block: String): String {
        TYPE_ATTR.firstNotNullOfOrNull { r -> r.find(block)?.groupValues?.get(1)?.trim() }
            ?.let { return it }
        TYPE_IN_SHALLOW.find(block)?.groupValues?.get(1)?.let { s ->
            TYPE_IN_TEXT.find(s)?.groupValues?.get(1)?.let { return it }
            val t = s.trim()
            if (t.isNotBlank() && t.length <= 8) return t
        }
        TYPE_IN_TEXT.find(block)?.groupValues?.get(1)?.let { return it }
        return "单选题"
    }

    private fun typeCodeOf(name: String): Int = when {
        name.contains("多选") || name.contains("不定项") -> 1
        name.contains("判断") -> 3
        name.contains("填空") -> 2
        name.contains("简答") -> 4
        else -> 0
    }

    private fun firstOptionStart(block: String): Int {
        for (r in OPTION_START) {
            val m = r.find(block) ?: continue
            val lt = block.lastIndexOf('<', m.range.first)
            return if (lt >= 0) lt else m.range.first
        }
        return -1
    }

    /**
     * 选项解析（三套结构）：
     *  1. `.answerBg` / `.answer_item` 块：字母取 `.num_option` 文本，正文取 `.answer_p` 或整块去字母
     *  2. `.options li`：每个 li 一个选项
     *  3. 兜底：全文里的 num_option span
     */
    private fun parseOptions(block: String): List<WorkOption> {
        val blocks = OPTION_BLOCK.findAll(block).map { it.value }.toList()
        if (blocks.size >= 2) {
            val parsed = blocks.mapNotNull { parseOneOption(it) }
            if (parsed.size >= 2) return normalizeLetters(parsed)
        }
        // .options li 结构
        val liBlocks = LI_OPTION.findAll(block).map { it.value }.toList()
        if (liBlocks.size >= 2) {
            val parsed = liBlocks.mapNotNull { parseOneOption(it) }
            if (parsed.size >= 2) return normalizeLetters(parsed)
        }
        // 兜底：整块里所有带 num_option 的片段
        val fallback = Regex(
            "<[^>]*class=\"[^\"]*(?:num_option|num_option_dx)[^\"]*\"[\\s\\S]*?(?=<[^>]*class=\"[^\"]*(?:num_option|num_option_dx)|$)"
        ).findAll(block).mapNotNull { parseOneOption(it.value) }.toList()
        return normalizeLetters(fallback)
    }

    /** 单个选项：字母优先 .num_option 文本，其次 data 属性，最后按序号 A/B/C/D */
    private fun parseOneOption(chunk: String): WorkOption? {
        val letterText = OPT_LETTER_TEXT.find(chunk)?.groupValues?.get(1)
            ?.let { cleanInline(it) }
            ?.replace(".", "")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
        val letterData = OPT_LETTER_DATA.find(chunk)?.groupValues?.get(1)?.trim()?.uppercase()
        val display = letterText ?: letterData ?: return null

        val bodyText = OPT_TEXT_CLASS.find(chunk)?.groupValues?.get(1)?.let { cleanInline(it) }
            ?: run {
                // 去掉字母 span 后的剩余
                val noLetter = OPT_LETTER_TEXT.replace(chunk, " ")
                cleanInline(noLetter)
            }
        val img = extractImageUrls(chunk).firstOrNull().orEmpty()
        // 真实页面 randomOptions 乱序时 num_option 的文本是显示字母，data 属性才是提交用字母
        // 例：<span data="D" class="num_option fl">A</span>，display=A、data=D。
        // 旧实现把 data 也写成 display，导致提交字母与服务器答案键错位，10 题随机乱序约只对 3 题（30 分）。
        return WorkOption(display = display, data = letterData ?: display, text = bodyText, imageUrl = img)
    }

    /**
     * 统一字母：判断题的显示文本是「对/错」，true/false 才是提交值；
     * 其余题若字母不是 A-Z（例如被加密字体替换），按出现顺序赋 A/B/C/D。
     */
    private fun normalizeLetters(options: List<WorkOption>): List<WorkOption> {
        // 判断题（真实页面）：data="true"/"false"，可见文本可能是「对/错」也可能是「A/B」。
        // 先按 data 认出来，避免可见字母 A/B 把提交值带成 "A"/"B"（服务端只认 true/false）。
        val yesData = options.firstOrNull { it.data.equals("true", ignoreCase = true) }
        val noData = options.firstOrNull { it.data.equals("false", ignoreCase = true) }
        if (options.size == 2 && yesData != null && noData != null) {
            return listOf(
                yesData.copy(display = "对", data = "true"),
                noData.copy(display = "错", data = "false"),
            )
        }
        if (options.size == 2) {
            val yes = options.firstOrNull { it.display.contains("对") || it.display.contains("正") || it.display.contains("是") }
            val no = options.firstOrNull { it.display.contains("错") || it.display.contains("否") }
            if (yes != null && no != null) {
                return listOf(
                    yes.copy(display = "对", data = "true"),
                    no.copy(display = "错", data = "false"),
                )
            }
        }
        return options.mapIndexed { i, o ->
            val letter = o.display.trim()
            // 提交用的 data 以页面 data 属性为准（randomOptions 乱序时它与 display 不同），
            // 没有 data 属性时才退回 display。
            // 之前这里无条件 data = display，把 parseOneOption 刚解析出的真实 data 又覆盖掉了。
            val dataLetter = o.data.trim().uppercase().takeIf { it.matches(Regex("[A-Z]")) }
            if (letter.matches(Regex("[A-Za-z]"))) {
                o.copy(
                    display = letter.uppercase(),
                    data = dataLetter ?: letter.uppercase(),
                )
            } else {
                val fallback = ('A' + i).toString()
                o.copy(display = fallback, data = dataLetter ?: fallback)
            }
        }
    }

    /** 题干清洗：去 HTML、去题号前缀、去题型括号、压空白 */
    private fun cleanStem(raw: String): String {
        var s = cleanInline(raw)
        s = LEADING_NUM.replace(s, "")
        // 去掉残留的题型括号，如 (单选题)
        s = Regex("[（(]\\s*(?:单选题|多选题|判断题|填空题|简答题|不定项选择题)\\s*[）)]").replace(s, " ")
        return WS.replace(s, " ").trim()
    }

    private fun cleanInline(raw: String): String {
        val stripped = TAG.replace(raw, " ")
        return ChaoxingParser.htmlUnescape(stripped)
    }
}
