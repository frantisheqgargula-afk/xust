package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 题干提取的回归测试（第十五步）。
 *
 * 事故复盘：真机上 7 道题的题干列全是「—」，模型只看到选项文字，
 * 于是每题都编出 ABD / false 并给 100% 置信度。
 * 根因是 ParseBlock 硬编码 `class="stem_answer"`，真实页面用了别的容器名。
 *
 * 这里用"变体结构"fixture 钉死回退策略。
 */
class ChaoxingStemExtractionTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val variant by lazy {
        ChaoxingWorkParser.parseSession(
            load("work_variant_real.html"),
            "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1",
        )
    }

    @Test
    fun `变体结构也能解析出题目`() {
        assertEquals(3, variant.questions.size)
    }

    @Test
    fun `mark_content容器里的题干被提取`() {
        val q = variant.questions.first { it.qid == "5001" }
        assertTrue("题干不应为空，实际='${q.stemText}'", q.stemText.isNotBlank())
        assertTrue(q.stemText.contains("矩阵秩"))
    }

    @Test
    fun `Zy_questionStem容器里的图片题干被提取`() {
        val q = variant.questions.first { it.qid == "5002" }
        assertEquals(1, q.stemImages.size)
        assertTrue(q.stemImages[0].contains("q5002.png"))
        assertTrue(q.stemText.contains("极限"))
    }

    @Test
    fun `无容器的裸题干也能取到`() {
        val q = variant.questions.first { it.qid == "5003" }
        assertTrue("裸题干应被兜底提取，实际='${q.stemText}'", q.stemText.isNotBlank())
        assertTrue(q.stemText.contains("可交换"))
    }

    @Test
    fun `题干不应混入选项文字`() {
        variant.questions.forEach { q ->
            assertFalse("qid=${q.qid} 题干混入了选项文本：${q.stemText}",
                q.stemText.contains("秩等于行数") || q.stemText.contains("零矩阵的秩为 1"))
        }
    }

    @Test
    fun `选项解析不受容器class写法影响`() {
        val q = variant.questions.first { it.qid == "5001" }
        assertEquals(4, q.options.size)
        assertEquals(listOf("A", "B", "C", "D"), q.options.map { it.display })
        // 该 fixture 提供 data 属性；真实页面用 num_option 文本。
        // 两版解析器都应产出可用的 options，data 非空即可。
        assertTrue(q.options.all { it.data.isNotBlank() })
        assertEquals("A", q.picksToAnswer(listOf(0)))
    }

    @Test
    fun `判断题题型与选项识别正确`() {
        val q = variant.questions.first { it.qid == "5003" }
        assertEquals(3, q.typeCode)
        assertEquals(listOf("true", "false"), q.sortedOptionsByData().map { it.data })
    }

    @Test
    fun `题干为空的题会被标记而不是静默通过`() {
        // 构造一个只有题号和选项、完全没有题干的题块
        val html = """
            <form>
            <div class="padBom50 questionLi">
              <input type="hidden" typeName="单选题" id="question6001" value="6001">
              <div class="answerBg"><span data="A">A</span><div class="fl answer_p">甲公司</div></div>
              <div class="answerBg"><span data="B">B</span><div class="fl answer_p">乙公司</div></div>
            </div>
            </form>
        """.trimIndent()
        val s = ChaoxingWorkParser.parseSession(html, "u")
        assertEquals(1, s.questions.size)
        val q = s.questions[0]
        // 这种题必须能被上层识别为"无题面"，从而拒绝问模型
        assertTrue(q.stemText.isBlank())
        assertTrue(q.stemImages.isEmpty())
    }
}