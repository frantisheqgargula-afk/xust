package com.zhou.kebiao.update

/**
 * 更新说明解析（v2）。
 *
 * ## 解决的两个问题
 * 1. **内容太多、看不出重点**：原始做法是把 GitHub Release 的 Markdown 正文
 *    （含 `###` 标题、表格、行内代码）整段塞进一个 Text 里。
 * 2. **乱码**：`body.string()` 在无 charset 时退化为 ISO-8859-1，中文全花。
 *    字符集已在 [AppUpdater.fetchText] 改为强制 UTF-8，这里只处理结构。
 *
 * ## 设计
 * 把 Markdown 摊平成两类信息：
 *  - [Section]：带标题的段落（标题 + 条目列表）
 *  - 每条按关键词归类为 [Kind]，UI 用不同颜色区分「新增 / 修复 / 改进 / 其它」
 *
 * 纯函数、无 Android 依赖，可直接单测。
 */
object ReleaseNotesParser {

    /** 条目类别，决定 UI 配色与图标 */
    enum class Kind { ADDED, FIXED, IMPROVED, NOTICE, OTHER }

    data class Item(val text: String, val kind: Kind)

    data class Section(val title: String, val items: List<Item>)

    data class Parsed(
        /** 正文最前面的一段说明（不在任何标题下的引言） */
        val intro: String = "",
        val sections: List<Section> = emptyList(),
    ) {
        val isEmpty: Boolean get() = intro.isBlank() && sections.isEmpty()

        /** 全部条目数，用于决定是否折叠 */
        val itemCount: Int get() = sections.sumOf { it.items.size }
    }

    private val HEADING = Regex("^#{1,6}\\s*(.+)$")
    private val BULLET = Regex("^\\s*(?:[-*+]|\\d+[.)])\\s+(.+)$")
    private val TABLE_ROW = Regex("^\\s*\\|.*\\|\\s*$")
    private val TABLE_SEP = Regex("^\\s*\\|?\\s*:?-{2,}.*$")
    private val HR = Regex("^\\s*(?:-{3,}|\\*{3,}|_{3,})\\s*$")
    /** 元信息行（versionCode/versionName 等），属于机器可读字段，不该展示给用户 */
    private val META_LINE = Regex(
        "^\\s*(?:versionCode|versionName|tagName|sha256|apkSizeBytes|publishedAt)\\s*[:：=]",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 对条目做类别判定。
     *
     * 优先级：提示 > 修复 > 改进 > 新增。
     * 否则「已知限制：不支持填空」会因含"支持"被误判成"新增"。
     *
     * 另一个坑：条目里如果只是**描述分类本身**（例如「按「新增 / 修复 / 改进」
     * 自动分类」），其中的"修复"并不是在说修了 bug。这里先把书名号/引号内的
     * 内容剔除再判定，避免这类自我指涉误分类。
     */
    fun classify(raw: String): Kind {
        // 去掉「」『』""'' 引号内的内容，它们是标签名而非动作描述
        val stripped = raw
            .replace(Regex("「[^」]*」"), " ")
            .replace(Regex("『[^』]*』"), " ")
            .replace(Regex("\"[^\"]*\""), " ")
            .replace(Regex("'[^']*'"), " ")
        val s = stripped.lowercase()
        return when {
            listOf("已知", "限制", "注意", "说明：", "警告", "提示", "不支持", "暂不", "breaking")
                .any { s.contains(it) } -> Kind.NOTICE
            listOf("修复", "修好", "修正", "解决", "fix", "bug", "崩溃", "crash")
                .any { s.contains(it) } -> Kind.FIXED
            listOf("优化", "改进", "提升", "完善", "调整", "重写", "更清晰", "更直观", "更流畅", "体验",
               "improve", "optimi", "refactor")
                .any { s.contains(it) } -> Kind.IMPROVED
            listOf("新增", "添加", "支持", "加入", "add ", "new", "feat")
                .any { s.contains(it) } -> Kind.ADDED
            else -> Kind.OTHER
        }
    }

    /**
     * 解析 Markdown 正文。
     *
     * 规则：
     *  - `#`~`######` 开新 Section
     *  - `-` / `*` / `1.` 作为条目
     *  - 表格行、分隔线、图片等直接忽略（更新弹窗里没意义且占地方）
     *  - **首个标题之前的文字**，以及**文档标题（首个标题）之下的引言文字**，
     *    都归入 intro —— 这是"本次更新是什么"的一句话概述，应当突出显示。
     */
    fun parse(markdown: String): Parsed {
        val introLines = mutableListOf<String>()
        val sections = mutableListOf<Pair<String, MutableList<Item>>>()
        var currentTitle: String? = null
        var currentItems: MutableList<Item> = mutableListOf()
        var headingCount = 0

        fun flush() {
            val t = currentTitle ?: return
            if (currentItems.isNotEmpty()) {
                sections += t to currentItems
            }
            currentItems = mutableListOf()
        }

        for (rawLine in markdown.lineSequence()) {
            val line = rawLine.trimEnd()
            val trimmed = line.trim()
            if (trimmed.isBlank()) continue
            if (HR.matches(trimmed)) continue
            // versionCode: 29 这类机器字段不展示
            if (META_LINE.containsMatchIn(trimmed)) continue
            if (TABLE_SEP.matches(trimmed)) continue
            if (TABLE_ROW.matches(trimmed)) continue
            // 图片/徽章这类内容对"更新了什么"没有信息量
            if (trimmed.startsWith("![") || trimmed.startsWith("<img")) continue

            val heading = HEADING.find(trimmed)
            if (heading != null) {
                flush()
                headingCount++
                currentTitle = clean(heading.groupValues[1])
                continue
            }

            val bullet = BULLET.find(trimmed)
            val text = clean(bullet?.groupValues?.get(1) ?: trimmed)
            if (text.isBlank()) continue

            val isFirstSection = headingCount <= 1
            when {
                // 首个标题之前，或"文档标题"段下的普通文字 → 引言
                headingCount == 0 -> introLines += text
                isFirstSection && bullet == null -> introLines += text
                else -> {
                    /*
                     * 归类优先用条目自身关键词；但有两种情况要让段标题说了算：
                     *  1) 条目判不出类别（OTHER）
                     *  2) 段标题本身就是明确的类别（如「提示」「修复」），
                     *     此时条目多为该类的具体列举，即使字面含别类词也应跟随段标题
                     */
                    val bySelf = classify(text)
                    val byTitle = classify(currentTitle.orEmpty())
                    val titleIsStrong = byTitle == Kind.NOTICE || byTitle == Kind.FIXED ||
                        byTitle == Kind.IMPROVED
                    val kind = when {
                        titleIsStrong -> byTitle
                        bySelf == Kind.OTHER -> byTitle.let { if (it == Kind.OTHER) Kind.IMPROVED else it }
                        else -> bySelf
                    }
                    currentItems += Item(text, kind)
                }
            }
        }
        flush()

        return Parsed(
            intro = clean(introLines.joinToString(" ")),
            sections = sections.map { (t, items) -> Section(t, items.toList()) },
        )
    }

    /**
     * 去掉 Markdown 标记：行内代码、加粗、斜体、链接、HTML 标签。
     *
     * 注意顺序与循环：`**` 与反引号可能交替嵌套（例如"不再显示 `**`"），
     * 单次替换会留下孤立星号，所以这里反复清理直到稳定。
     */
    fun clean(raw: String): String {
        var s = raw
        s = s.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")   // [文字](链接) → 文字
        s = s.replace(Regex("<[^>]+>"), "")                       // HTML 标签
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")

        // 反复剥离 Markdown 标记，直到不再变化（处理嵌套/交替情况）
        repeat(4) {
            val before = s
            s = s.replace(Regex("`{1,3}"), "")
            s = s.replace(Regex("\\*{1,3}([^*]+)\\*{1,3}"), "$1")
            s = s.replace(Regex("_{1,2}([^_]+)_{1,2}"), "$1")
            if (s == before) return@repeat
        }
        // 残留的孤立标记直接删掉，避免出现"和 **"这类残缺文字
        s = s.replace(Regex("\\*+"), "")
        s = s.replace(Regex("`+"), "")
        s = s.replace(Regex("(?<=\\s)_{1,2}|_{1,2}(?=\\s)"), "")
        // 段首的 # 号（万一标题分支没命中，别把 ### 漏给用户看）
        s = s.replace(Regex("^#{1,6}\\s*"), "")
        s = s.replace(Regex("\\s#{1,6}\\s"), " ")
        // 尾部残留的 # 号（如 "标题A ###"）
        s = s.replace(Regex("\\s*#{1,6}\\s*$"), "")

        return s.replace(Regex("\\s+"), " ").trim()
    }

    /**
     * 优雅回退：结构化解析拿不到任何分段时，把正文压成**不含任何 Markdown 标记**的纯文本。
     *
     * 参考 DPIS 的做法（Markwon 渲染失败则回退净化后的纯文本）：
     * 无论走哪条路径，用户都不应该看到 `###`、`**`、`|表格|` 这些原始标记。
     */
    fun fallbackPlainText(markdown: String, maxChars: Int = 600): String {
        val text = markdown.lineSequence()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .filterNot { TABLE_ROW.matches(it) || TABLE_SEP.matches(it) || HR.matches(it) }
            .filterNot { META_LINE.containsMatchIn(it) }
            .filterNot { it.startsWith("![") || it.startsWith("<img") }
            .map { line ->
                val h = HEADING.find(line)
                if (h != null) clean(h.groupValues[1]) + "："
                else clean(BULLET.find(line)?.groupValues?.get(1) ?: line)
            }
            .joinToString(" ")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (text.length > maxChars) text.take(maxChars) + "…" else text
    }
}