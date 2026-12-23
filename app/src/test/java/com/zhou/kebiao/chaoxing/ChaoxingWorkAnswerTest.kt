package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * compileWorkAnswers 单测（第三步验收：作答态 → 提交值）。
 * 重点验证三条易错规则：用 data 而非 display、多选 data 升序拼接、判断 true/false。
 */
class ChaoxingWorkAnswerTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val session by lazy {
        ChaoxingWorkParser.parseSession(load("work_mixed_11q.html"), "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1")
    }

    @Test
    fun `单选取data值提交`() {
        // randomOptions 乱序：显示字母是 A 的选项，提交键是页面 data 属性（本 fixture 为 C）。
        // compileWorkAnswers 一律用 data，保证不会把卷面显示字母当答案提交。
        val q1 = session.questions.first { it.qid == "2001" }
        val optA = q1.options.first { it.display == "A" }
        assertEquals("C", optA.data)

        val answers = compileWorkAnswers(session.questions, mapOf("2001" to setOf(optA.data)))
        assertEquals("C", answers["2001"])
    }

    @Test
    fun `多选按data升序拼接`() {
        val q8 = session.questions.first { it.qid == "2008" }
        // 故意乱序传入
        val answers = compileWorkAnswers(session.questions, mapOf("2008" to setOf("D", "A", "B")))
        assertEquals("ABD", answers["2008"])
        assertTrue(q8.options.map { it.data }.containsAll(setOf("A", "B", "D")))
    }

    @Test
    fun `判断提交true_false原值`() {
        val answers = compileWorkAnswers(session.questions, mapOf("2011" to setOf("true")))
        assertEquals("true", answers["2011"])
        val answers2 = compileWorkAnswers(session.questions, mapOf("2011" to setOf("false")))
        assertEquals("false", answers2["2011"])
    }

    @Test
    fun `未作答题不产生键`() {
        val answers = compileWorkAnswers(session.questions, mapOf("2001" to setOf("C")))
        assertEquals(1, answers.size)
        assertTrue("2002" !in answers)
    }

    @Test
    fun `单选误存多值时按排序取首个保证确定性`() {
        // 单选若错误地存了多个值，按 data 排序取首个（不依赖 Set 遍历顺序）
        val answers = compileWorkAnswers(session.questions, mapOf("2001" to setOf("C", "A")))
        assertEquals("A", answers["2001"])
    }

    @Test
    fun `空白值被忽略`() {
        val answers = compileWorkAnswers(session.questions, mapOf("2001" to setOf("")))
        assertTrue("2001" !in answers)
    }
}
