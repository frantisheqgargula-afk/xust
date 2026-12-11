package com.zhou.kebiao.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 更新说明解析的回归测试。
 *
 * 用户反馈：更新弹窗里内容非常多、看不出重点、还有乱码。
 *  - 乱码根因：`body.string()` 在响应头无 charset 时退化为 ISO-8859-1（已在 AppUpdater 改为强制 UTF-8）
 *  - 内容过多：原始 Markdown 整段塞进 Text
 *
 * 这里锁定"能正确结构化成 新增/修复/改进"的行为。
 */
class ReleaseNotesParserTest {

    private val realBody = """
        ### 西科助手 v2.2.4-ai-r11（学习通作业 AI 自动答题 · 实验）

        本次为**实验版本**，新增学习通作业自动答题能力。请先读完下面的说明再使用。

        #### 新增：作业 AI 自动答题

        - 点击待办作业 → 取题 → 多模态模型逐题求解 → 回填 → 确认交卷
        - 逐题显示答案来源（本地缓存 / AI）、置信度、失败原因
        - 成功率低于 50% 时**禁止交卷**

        #### 配置

        需要填三项，模型必须支持图片输入：

        | 项 | 说明 |
        |---|---|
        | Endpoint | 如 `https://api.siliconflow.cn/v1` |
        | Model | 如 `qwen-vl-max` |

        #### 关键技术修复

        - **作业页解析**：按真实 DOM 结构重写
        - **答案库指纹**：以「题型 + 题干 + 选项」为键
        - **取图三道关卡**：
          - 强制 https，绕开 Android 明文流量拦截
          - 桌面浏览器 UA，规避图片防盗链 403

        #### 界面修复

        - 答题页顶栏不再被状态栏遮挡
        - 按返回键回到作业列表
    """.trimIndent()

    @Test
    fun `解析出分段结构`() {
        val p = ReleaseNotesParser.parse(realBody)
        assertFalse(p.isEmpty)
        assertTrue("应解析出多个段落，实际=${p.sections.size}", p.sections.size >= 3)
        assertTrue(p.sections.any { it.title.contains("新增") })
        assertTrue(p.sections.any { it.title.contains("修复") })
    }

    @Test
    fun `引言被单独提取`() {
        val p = ReleaseNotesParser.parse(realBody)
        assertTrue("引言应包含实验版本说明", p.intro.contains("实验版本"))
        // 引言不应混入条目
        assertFalse(p.intro.contains("点击待办作业"))
    }

    @Test
    fun `表格与分隔线被剔除`() {
        val p = ReleaseNotesParser.parse(realBody)
        val all = p.sections.flatMap { it.items }.map { it.text }
        assertTrue("不应保留表格行", all.none { it.contains("Endpoint |") })
        assertTrue("不应保留分隔线", all.none { it.startsWith("|---") })
        assertTrue("不应保留 Markdown 表格符", all.none { it.startsWith("|") })
    }

    @Test
    fun `行内代码与加粗标记被清理`() {
        val p = ReleaseNotesParser.parse(realBody)
        val all = p.sections.flatMap { it.items }.map { it.text }
        assertTrue("不应残留反引号", all.none { it.contains("`") })
        assertTrue("不应残留星号", all.none { it.contains("**") })
    }

    @Test
    fun `条目被正确归类`() {
        val p = ReleaseNotesParser.parse(realBody)
        val all = p.sections.flatMap { it.items }
        // 含"禁止交卷"的条目也应保留（在新增段里）
        assertTrue(all.any { it.kind == ReleaseNotesParser.Kind.FIXED })
        assertTrue(all.any { it.kind == ReleaseNotesParser.Kind.ADDED })
    }

    @Test
    fun `分类关键词覆盖中英文`() {
        assertEquals(ReleaseNotesParser.Kind.FIXED, ReleaseNotesParser.classify("修复取图失败的问题"))
        assertEquals(ReleaseNotesParser.Kind.FIXED, ReleaseNotesParser.classify("fix crash on start"))
        assertEquals(ReleaseNotesParser.Kind.ADDED, ReleaseNotesParser.classify("新增 AI 自动答题"))
        assertEquals(ReleaseNotesParser.Kind.ADDED, ReleaseNotesParser.classify("add dark mode"))
        assertEquals(ReleaseNotesParser.Kind.IMPROVED, ReleaseNotesParser.classify("优化解析性能"))
        assertEquals(ReleaseNotesParser.Kind.NOTICE, ReleaseNotesParser.classify("已知限制：不支持填空"))
    }

    @Test
    fun `空输入不崩溃`() {
        val p = ReleaseNotesParser.parse("")
        assertTrue(p.isEmpty)
        assertEquals(0, p.itemCount)
    }

    @Test
    fun `纯文本无标题时作为引言`() {
        val p = ReleaseNotesParser.parse("包含功能增强与体验优化")
        assertTrue(p.intro.contains("体验优化"))
        assertTrue(p.sections.isEmpty())
        assertFalse(p.isEmpty)
    }

    @Test
    fun `中文不乱码`() {
        // 直接验证解析器处理 UTF-8 中文字符串的结果正确（字符集问题在 AppUpdater 侧修复）
        val p = ReleaseNotesParser.parse("## 修复\n- 答题页顶栏不再被状态栏遮挡")
        assertEquals(1, p.sections.size)
        assertEquals("修复", p.sections[0].title)
        assertEquals("答题页顶栏不再被状态栏遮挡", p.sections[0].items[0].text)
    }

    @Test
    fun `描述分类本身的文字不被误判`() {
        // "按「新增/修复/改进」自动分类" 里的"修复"不是动作，只是标签名
        val k = ReleaseNotesParser.classify("按「新增 / 修复 / 改进 / 提示」自动分类，每类用不同颜色标签区分")
        assertEquals(ReleaseNotesParser.Kind.OTHER, k)
    }

    @Test
    fun `嵌套反引号与星号能清干净`() {
        // 真实场景：说明里写"不再显示 `**`"，反引号与星号交替
        val cleaned = ReleaseNotesParser.clean("不再显示 `` ` `` 和 `**`")
        assertFalse("不得残留星号: $cleaned", cleaned.contains("*"))
        assertFalse("不得残留反引号: $cleaned", cleaned.contains("`"))
    }

    @Test
    fun `提示段下的条目跟随段标题`() {
        val md = "### 提示\n- 本次为纯体验改进，覆盖安装不影响已有数据"
        val p = ReleaseNotesParser.parse(md)
        assertEquals(ReleaseNotesParser.Kind.NOTICE, p.sections[0].items[0].kind)
    }

    @Test
    fun `描述性段标题归为改进`() {
        val md = "### 更新说明更清晰\n- 默认只展示要点，可点展开查看全部"
        val p = ReleaseNotesParser.parse(md)
        assertEquals(ReleaseNotesParser.Kind.IMPROVED, p.sections[0].items[0].kind)
    }

    @Test
    fun `残留井号被清理`() {
        val c = ReleaseNotesParser.clean("### 更新说明更清晰")
        assertFalse("不得残留 #: $c", c.contains("#"))
        assertEquals("更新说明更清晰", c)
    }

    @Test
    fun `解析不出结构时回退为无标记纯文本`() {
        // 模拟"格式超出预期"：只有零散标记，没有可识别标题
        val weird = "### 标题A ###\n| a | b |\n|---|---|\n- `代码` **粗体** 文字"
        val plain = ReleaseNotesParser.fallbackPlainText(weird)
        assertFalse("回退文本不得含 #: $plain", plain.contains("#"))
        assertFalse("回退文本不得含表格符: $plain", plain.contains("|"))
        assertFalse("回退文本不得含反引号: $plain", plain.contains("`"))
        assertFalse("回退文本不得含星号: $plain", plain.contains("*"))
        assertTrue(plain.contains("标题A"))
        assertTrue(plain.contains("粗体"))
    }

    @Test
    fun `回退文本超长时截断并加省略号`() {
        val long = "## 标题\n" + (1..200).joinToString("\n") { "- 第 $it 条说明" }
        val plain = ReleaseNotesParser.fallbackPlainText(long, maxChars = 50)
        assertTrue(plain.length <= 51)
        assertTrue(plain.endsWith("…"))
    }

    @Test
    fun `版本元信息行不展示给用户`() {
        val md = """
            versionCode: 29
            versionName: 2.2.5-3

            ### 修复

            - 修复检查更新误报
        """.trimIndent()
        val p = ReleaseNotesParser.parse(md)
        assertEquals("versionCode 行不应进入正文", "", p.intro)
        assertTrue(p.sections.isNotEmpty())
        assertTrue(p.sections[0].items[0].text.contains("误报"))
        // 回退路径也要过滤
        val plain = ReleaseNotesParser.fallbackPlainText("versionCode: 29\n纯文本说明")
        assertFalse("回退文本不得含 versionCode", plain.contains("versionCode"))
        assertTrue(plain.contains("纯文本说明"))
    }

    @Test
    fun `链接语法被还原为文字`() {
        val cleaned = ReleaseNotesParser.clean("参考 [文档](https://example.com) 说明")
        assertTrue(cleaned.contains("文档"))
        assertFalse(cleaned.contains("https://example.com"))
    }

    @Test
    fun `徽章图片被忽略`() {
        val p = ReleaseNotesParser.parse("## 修复\n- 修好了一项\n![badge](https://img.shields.io/x.svg)")
        val all = p.sections.flatMap { it.items }.map { it.text }
        assertTrue("不应保留徽章", all.none { it.contains("badge") })
    }
}