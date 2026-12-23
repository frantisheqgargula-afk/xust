package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * randomOptions 乱序下 `display` 与 `data` 分离的回归测试。
 *
 * 背景：学习通 randomOptions=true 时，页面卷面字母（display，num_option 文本）
 * 会被重新打乱，真正的提交键是选项 span 上的 `data` 属性（原字母）。
 * 真机表现：旧实现把 data 也写成 display，导致提交字母与服务器答案键错位，
 * 10 题随机乱序大约只对 3 题。
 *
 * 这条链上有两个坑，缺一不可：
 *  1. parseOneOption 必须读 data 属性（否则 data 只能是 display）
 *  2. normalizeLetters 必须保留 data，不能被 display 覆盖回去
 */
class ChaoxingRandomOptionsTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private val mixed by lazy {
        ChaoxingWorkParser.parseSession(
            load("work_mixed_11q.html"),
            "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1",
        )
    }

    private val noData by lazy {
        ChaoxingWorkParser.parseSession(
            load("work_real_dom.html"),
            "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1",
        )
    }

    private fun q2001() = mixed.questions.first { it.qid == "2001" }

    @Test
    fun `乱序页面 display 与 data 分离`() {
        // fixture: <span class="num_option fl" data="C">A</span> ...
        val q = q2001()
        assertEquals(listOf("A", "B", "C", "D"), q.options.map { it.display })
        assertEquals(listOf("C", "A", "B", "D"), q.options.map { it.data })
    }

    @Test
    fun `normalizeLetters 不覆盖 data 属性`() {
        // 回归点：normalizeLetters 曾经无条件 data = display，把上面解析出的 data 又抹掉
        val q = q2001()
        assertTrue("data 不应被 normalizeLetters 改回 display", "C" in q.options.map { it.data })
        assertEquals("C", q.options.first { it.display == "A" }.data)
    }

    @Test
    fun `排序后序号对应 data 字母`() {
        val q = q2001()
        assertEquals(listOf("A", "B", "C", "D"), q.sortedOptionsByData().map { it.data })
        // 模型看到 0 号（data=A），提交必须是 A；2 号（data=C）提交 C
        assertEquals("A", q.picksToAnswer(listOf(0)))
        assertEquals("C", q.picksToAnswer(listOf(2)))
    }

    @Test
    fun `界面按 display 显示、按 data 提交`() {
        val q = q2001()
        // 用户点显示字母 A 的选项 → UI 传 opt.data（C）→ 提交 C
        val clicked = q.options.first { it.display == "A" }
        val answers = compileWorkAnswers(mixed.questions, mapOf("2001" to setOf(clicked.data)))
        assertEquals("C", answers["2001"])
    }

    @Test
    fun `多选乱序卷按 data 字母升序拼接`() {
        val q8 = mixed.questions.first { it.qid == "2008" }
        // 选 data 集合 {D, A, B} 应按字母升序拼成 ABD
        val answers = compileWorkAnswers(mixed.questions, mapOf("2008" to setOf("D", "A", "B")))
        assertEquals("ABD", answers["2008"])
        assertTrue(q8.options.map { it.data }.containsAll(setOf("A", "B", "D")))
    }

    @Test
    fun `判断题仍按 display 对错 映射 true_false`() {
        val q11 = mixed.questions.first { it.qid == "2011" }
        assertEquals(listOf("对", "错"), q11.options.map { it.display })
        assertEquals(listOf("true", "false"), q11.options.map { it.data })
    }

    @Test
    fun `页面没有 data 属性时 data 回退为 display`() {
        // work_real_dom.html 的选项没有 data 属性（真实写法之一），不能因此丢选项
        val q1 = noData.questions.first()
        assertTrue(q1.options.isNotEmpty())
        q1.options.forEach { o ->
            assertTrue("display 应为字母：${o.display}", o.display.matches(Regex("[A-Z]")))
            assertEquals("无 data 属性时应回退为 display", o.display, o.data)
        }
    }

    @Test
    fun `判断题可见字母是AB时仍提交true_false`() {
        // 真实页面：<span class="num_option" data="true">A</span> / data="false">B</span>
        // 旧解析把 data 丢掉 → 提交 "A"/"B"，服务端只认 true/false
        val html = """
            <html><body><form action="#">
              <input type="hidden" name="courseId" value="1">
              <input type="hidden" name="classId" value="2">
              <div class="padBom50 questionLi">
                <h3 class="mark_name"><input type="hidden" typeName="判断题" id="question3001" value="3001">
                  <input type="hidden" name="answertype3001" value="3"></h3>
                <div class="stem_answer">
                  <div class="clearfix"><span>这是一道判断题。</span></div>
                  <div class="clearfix answerBg"><span class="num_option fl" data="true">A</span><div class="fl answer_p">正确</div></div>
                  <div class="clearfix answerBg"><span class="num_option fl" data="false">B</span><div class="fl answer_p">错误</div></div>
                </div>
              </div>
            </form></body></html>
        """.trimIndent()
        val s = ChaoxingWorkParser.parseSession(html, "https://mooc1.chaoxing.com/x")
        val q = s.questions.single()
        assertEquals(listOf("true", "false"), q.options.map { it.data })
        assertEquals(listOf("对", "错"), q.options.map { it.display })
        // 0=对 → true；1=错 → false
        assertEquals("true", q.picksToAnswer(listOf(0)))
        assertEquals("false", q.picksToAnswer(listOf(1)))
    }
}
