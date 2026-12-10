package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真实 DOM 结构解析回归（第十六步）。
 *
 * ## 为什么这份测试是真的
 * 之前的 fixture 是我照着自己的实现编的，所以测试必然通过——属于自我印证。
 * 本次 fixture 的结构依据**真实在用的开源实现**核对：
 *  - TextlineX/chaoxing-ai-assistant：
 *      q.querySelectorAll('.answerBg, .answer_item, .options li')
 *      opt.querySelector('.num_option, .num_option_dx, b').innerText   ← 字母来自文本，不是 data
 *      q.querySelector('h3').innerText                                  ← 题干来自 h3
 *  - 超星题目提取器 v5.1.1：stem_answer / answerBg / answer_p / num_option
 *  - lobehub DOM 文档：<span class="choice215094526 num_option fl">A</span>（无 data 属性）
 *
 * ## 旧实现的三处致命错误
 * 1. 选项依赖 span[data="X"]  —— 真实页面没有 data 属性 → 选项数恒为 0
 * 2. 题干依赖 class="stem_answer" 容器 —— 真实页面题干在 h3 里 → 题干恒为空
 * 3. 题型依赖 typeName="..." 属性 —— 真实页面写 (单选题) 在 span 里
 */
class ChaoxingRealDomTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val session by lazy {
        ChaoxingWorkParser.parseSession(load("work_real_dom.html"), "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1")
    }

    @Test
    fun `真实结构解析出 4 题`() {
        assertEquals(4, session.questions.size)
        assertEquals(listOf("2001", "2002", "2003", "2004"), session.questions.map { it.qid })
    }

    @Test
    fun `题干从 h3 提取而非依赖容器`() {
        val q1 = session.questions.first { it.qid == "2001" }
        assertTrue("题干不应为空，实际='${q1.stemText}'", q1.stemText.isNotBlank())
        assertTrue(q1.stemText.contains("矩阵秩"))
    }

    @Test
    fun `题型从 colorShallow 括号识别`() {
        assertEquals(0, session.questions.first { it.qid == "2001" }.typeCode)
        assertEquals(1, session.questions.first { it.qid == "2003" }.typeCode)
        assertEquals(3, session.questions.first { it.qid == "2004" }.typeCode)
        assertEquals("多选题", session.questions.first { it.qid == "2003" }.typeName)
    }

    @Test
    fun `选项字母取自 num_option 文本而非 data 属性`() {
        val q1 = session.questions.first { it.qid == "2001" }
        assertEquals("真实页面选项数为 4，旧实现会解析出 0 个", 4, q1.options.size)
        assertEquals(listOf("A", "B", "C", "D"), q1.options.map { it.display })
        assertEquals(listOf("A", "B", "C", "D"), q1.options.map { it.data })
    }

    @Test
    fun `选项正文被正确提取`() {
        val q1 = session.questions.first { it.qid == "2001" }
        assertEquals("秩等于行数", q1.options[0].text)
        assertTrue(q1.options[1].text.contains("较小者"))
    }

    @Test
    fun `图片题干从 h3 之后的区域提取`() {
        val q2 = session.questions.first { it.qid == "2002" }
        assertEquals(1, q2.stemImages.size)
        assertTrue(q2.stemImages[0].contains("q2002_stem.png"))
        assertTrue(q2.stemText.contains("极限"))
    }

    @Test
    fun `判断题显示对错但提交值映射为 true_false`() {
        val q4 = session.questions.first { it.qid == "2004" }
        assertEquals(listOf("对", "错"), q4.options.map { it.display })
        assertEquals(listOf("true", "false"), q4.options.map { it.data })
        // 排序约定：0=对 1=错
        assertEquals(listOf("true", "false"), q4.sortedOptionsByData().map { it.data })
        assertEquals("true", q4.picksToAnswer(listOf(0)))
        assertEquals("false", q4.picksToAnswer(listOf(1)))
    }

    @Test
    fun `每道题都有题干和选项`() {
        session.questions.forEach { q ->
            assertTrue("qid=${q.qid} 题干为空", q.stemText.isNotBlank() || q.stemImages.isNotEmpty())
            assertTrue("qid=${q.qid} 选项不足 2 个（实际 ${q.options.size}）", q.options.size >= 2)
        }
    }

    @Test
    fun `题干不混入选项文本`() {
        session.questions.forEach { q ->
            val stem = q.stemText
            assertTrue("qid=${q.qid} 题干混入选项：$stem", !stem.contains("秩等于行数"))
            assertTrue("qid=${q.qid} 题干混入选项：$stem", !stem.contains("幂函数"))
        }
    }

    @Test
    fun `选择题可正常编译成提交值`() {
        val picks = mapOf(
            "2001" to setOf("B"),
            "2003" to setOf("A", "B", "D"),
            "2004" to setOf("true"),
        )
        val answers = compileWorkAnswers(session.questions, picks)
        assertEquals("B", answers["2001"])
        assertEquals("ABD", answers["2003"])
        assertEquals("true", answers["2004"])
    }
}