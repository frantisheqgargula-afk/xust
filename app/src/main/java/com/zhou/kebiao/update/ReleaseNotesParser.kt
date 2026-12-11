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

    /**
     * 对条目做类别判定。
     *
     * 优先级很重要：先判"提示"再判"新增"。
     * 否则「已知限制：不支持填空题」会因为含"支持"被误判成"新增"。
     */
    fun classify(raw: String): Kind {
        val s = raw.lowercase()
        return when {
            // 1) 提示/限制类优先，避免"不支持xxx"被当成"新增支持"
            listOf("已知", "限制", "注意", "说明：", "警告", "不支持", "暂不", "breaking")
                .any { s.contains(it) } -> Kind.NOTICE
            // 2) 修复
            listOf("修复", "修好", "修正", "解决", "fix", "bug", "崩溃", "crash")
                .any { s.contains(it) } -> Kind.FIXED
            // 3) 改进（先于新增，「优化支持」应算改进）
            listOf("优化", "改进", "提升", "完善", "调整", "重写", "improve", "optimi", "refactor")
                .any { s.contains(it) } -> Kind.IMPROVED
            // 4) 新增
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
                    // 条目自身关键词优先；若判为 OTHER，用所在段标题兜底
                    val bySelf = classify(text)
                    val kind = if (bySelf == Kind.OTHER) classify(currentTitle.orEmpty()) else bySelf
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

    /** 去掉 Markdown 标记：行内代码、加粗、斜体、链接、HTML 标签 */
    fun clean(raw: String): String {
        var s = raw
        s = s.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")   // [文字](链接) → 文字
        s = s.replace(Regex("`{1,3}"), "")                        // 行内代码/代码块标记
        s = s.replace(Regex("\\*{1,3}([^*]+)\\*{1,3}"), "$1")     // **粗体** / *斜体*
        s = s.replace(Regex("_{1,2}([^_]+)_{1,2}"), "$1")
        s = s.replace(Regex("<[^>]+>"), "")                       // HTML 标签
        s = s.replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
        return s.replace(Regex("\\s+"), " ").trim()
    }
}