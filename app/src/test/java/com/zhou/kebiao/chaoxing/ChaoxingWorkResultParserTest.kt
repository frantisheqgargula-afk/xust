package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 第四步验收：得分页解析 + 交卷响应解析。
 * fixture 为按常见得分页结构合成的样本；真实 HTML 到手后替换并校准期望值。
 */
class ChaoxingWorkResultParserTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val result by lazy {
        ChaoxingWorkResultParser.parseResultPage(load("work_result_page.html"))
    }

    @Test
    fun `总分与满分被解析`() {
        assertEquals("85", result.totalScore)
        assertEquals("100", result.fullScore)
        assertTrue(result.hasScore)
    }

    @Test
    fun `逐题对错被识别`() {
        val byId = result.questions.associateBy { it.qid }
        assertEquals(4, result.questions.size)
        assertEquals(true, byId["2001"]?.correct)
        assertEquals(false, byId["2002"]?.correct)
        assertEquals(false, byId["2008"]?.correct)
        assertEquals(true, byId["2011"]?.correct)
    }

    @Test
    fun `对错统计正确`() {
        assertEquals(2, result.rightCount)
        assertEquals(2, result.wrongCount)
        assertEquals(4, result.gradedCount)
        assertEquals(2, result.wrongQuestions.size)
    }

    @Test
    fun `我的答案与正确答案被提取`() {
        val byId = result.questions.associateBy { it.qid }
        assertEquals("B", byId["2002"]?.myAnswer)
        assertEquals("A", byId["2002"]?.rightAnswer)
        assertEquals("AB", byId["2008"]?.myAnswer)
        assertEquals("ABD", byId["2008"]?.rightAnswer)
        assertEquals("true", byId["2011"]?.myAnswer)
    }

    @Test
    fun `逐题得分被提取`() {
        val byId = result.questions.associateBy { it.qid }
        assertEquals("5", byId["2001"]?.score)
        assertEquals("0", byId["2002"]?.score)
    }

    @Test
    fun `题型被识别`() {
        val byId = result.questions.associateBy { it.qid }
        assertEquals("单选题", byId["2001"]?.typeName)
        assertEquals("多选题", byId["2008"]?.typeName)
        assertEquals("判断题", byId["2011"]?.typeName)
    }

    @Test
    fun `摘要文案包含得分与对错`() {
        val s = result.summary()
        assertTrue(s.contains("得分 85"))
        assertTrue(s.contains("对 2 错 2"))
    }

    @Test
    fun `解析不出的页面不崩且不编造分数`() {
        val empty = ChaoxingWorkResultParser.parseResultPage("<html><body>请稍后再试</body></html>")
        assertFalse(empty.hasScore)
        assertEquals("", empty.totalScore)
        assertTrue(empty.questions.isEmpty())
        assertEquals(0, empty.wrongCount)
        assertTrue(empty.summary().contains("已交卷"))
    }

    @Test
    fun `未标注对错的题不列为错题`() {
        val html = """
            <div class="padBom50 questionLi">
              <input type="hidden" typeName="单选题" id="question9001" value="9001">
              我的答案：A
            </div>
            <div class="ZyBottom"></div>
        """.trimIndent()
        val r = ChaoxingWorkResultParser.parseResultPage(html)
        assertEquals(1, r.questions.size)
        assertNull(r.questions[0].correct)
        assertEquals(0, r.wrongCount)
        assertEquals(0, r.gradedCount)
    }

    @Test
    fun `答案相同即使页面有错字标记也判对`() {
        // 页面里"错"字可能来自选项/图示，不再让标记覆盖答案比对
        val html = """
            <div class="padBom50 questionLi">
              <input type="hidden" typeName="单选题" id="question9201" value="9201">
              <span>下列说法错误的是（ ）</span>
              <span class="cuo">错</span>
              <span>我的答案：A</span>
              <span>正确答案：A</span>
            </div>
            <div class="ZyBottom"></div>
        """.trimIndent()
        val r = ChaoxingWorkResultParser.parseResultPage(html)
        assertEquals(true, r.questions[0].correct)
    }

    @Test
    fun `多选答案顺序不同仍判对`() {
        val html = """
            <div class="padBom50 questionLi">
              <input type="hidden" typeName="多选题" id="question9202" value="9202">
              <span>我的答案：DB</span>
              <span>正确答案：BD</span>
            </div>
            <div class="ZyBottom"></div>
        """.trimIndent()
        val r = ChaoxingWorkResultParser.parseResultPage(html)
        assertEquals(true, r.questions[0].correct)
    }

    @Test
    fun `判断题true与对视为同一答案`() {
        assertEquals("true", ChaoxingWorkResultParser.normalizeAnswer("对"))
        assertEquals("false", ChaoxingWorkResultParser.normalizeAnswer("错误"))
        val html = """
            <div class="padBom50 questionLi">
              <input type="hidden" typeName="判断题" id="question9203" value="9203">
              <span>我的答案：true</span>
              <span>正确答案：对</span>
            </div>
            <div class="ZyBottom"></div>
        """.trimIndent()
        val r = ChaoxingWorkResultParser.parseResultPage(html)
        assertEquals(true, r.questions[0].correct)
    }

    @Test
    fun `正文里的对错字样不被误判为标记`() {
        val html = """
            <div class="padBom50 questionLi">
              <input type="hidden" typeName="判断题" id="question9100" value="9100">
              <span>这道题的说法是对还是错？</span>
            </div>
            <div class="ZyBottom"></div>
        """.trimIndent()
        val r = ChaoxingWorkResultParser.parseResultPage(html)
        assertNull("正文含'对/错'不应判定为答对或答错", r.questions[0].correct)
    }

    @Test
    fun `判断题答案对错不同判错`() {
        val html = """
            <div class="padBom50 questionLi">
              <input type="hidden" typeName="判断题" id="question9101" value="9101">
              <span>我的答案：对</span>
              <span>正确答案：错</span>
            </div>
            <div class="ZyBottom"></div>
        """.trimIndent()
        val r = ChaoxingWorkResultParser.parseResultPage(html)
        assertEquals(false, r.questions[0].correct)
    }

    @Test
    fun `交卷响应JSON解析`() {
        val body = """{"status":true,"msg":"提交成功","url":"https://mooc1.chaoxing.com/mooc-ans/work/resultView?x=1"}"""
        val o = ChaoxingWorkResultParser.parseSubmitResponse(body)
        assertTrue(o.ok)
        assertEquals("提交成功", o.message)
        assertTrue(o.resultUrl.contains("resultView"))
    }

    @Test
    fun `交卷失败响应`() {
        val o = ChaoxingWorkResultParser.parseSubmitResponse("""{"status":false,"msg":"作业已提交"}""")
        assertFalse(o.ok)
        assertEquals("作业已提交", o.message)
    }

    @Test
    fun `交卷响应直接带分数`() {
        val o = ChaoxingWorkResultParser.parseSubmitResponse("""{"status":true,"score":92}""")
        assertTrue(o.ok)
        assertEquals("92", o.score)
    }
}
