package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ChaoxingWorkApi.buildSubmitForm 单测（第二步验收，纯函数、无需网络）。
 * 验证交卷表单装配：隐藏字段透传、每题 answer/answertype、answerwqbid、pyFlag。
 */
class ChaoxingWorkApiTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val api = ChaoxingWorkApi()
    private val session by lazy {
        ChaoxingWorkParser.parseSession(load("work_mixed_11q.html"), "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1")
    }

    @Test
    fun `隐藏字段被完整透传`() {
        val form = api.buildSubmitForm(session, emptyMap())
        assertEquals("265959825", form["courseId"])
        assertEquals("151596030", form["classId"])
        assertEquals("568465273", form["cpi"])
        assertEquals("7788990011", form["workAnswerId"])
        assertEquals("5566778899", form["workRelationId"])
        assertEquals("true", form["randomOptions"])
    }

    @Test
    fun `每题answer与answertype按qid生成且用原值`() {
        val answers = mapOf("2001" to "C", "2008" to "ABD", "2011" to "true")
        val form = api.buildSubmitForm(session, answers)
        assertEquals("C", form["answer2001"])
        assertEquals("ABD", form["answer2008"])
        assertEquals("true", form["answer2011"])
        // answertype 用 hidden 原值，而非退化 typeCode
        assertEquals("0", form["answertype2001"])
        assertEquals("1", form["answertype2008"])
        assertEquals("3", form["answertype2011"])
    }

    @Test
    fun `未作答的题提交空字符串`() {
        val form = api.buildSubmitForm(session, mapOf("2001" to "C"))
        assertEquals("", form["answer2002"])
        assertEquals("", form["answer2011"])
    }

    @Test
    fun `answerwqbid为全部题号逗号拼接且尾部带逗号`() {
        val form = api.buildSubmitForm(session, emptyMap())
        val expected = session.questions.joinToString(",") { it.qid } + ","
        assertEquals(expected, form["answerwqbid"])
        assertTrue(form["answerwqbid"]!!.endsWith(","))
    }

    @Test
    fun `pyFlag为空且不重复`() {
        val form = api.buildSubmitForm(session, emptyMap())
        assertEquals("", form["pyFlag"])
        // LinkedHashMap 保证键唯一：统计 pyFlag 只应出现一次
        assertEquals(1, form.keys.count { it == "pyFlag" })
    }

    @Test
    fun `动态键数量正确`() {
        val form = api.buildSubmitForm(session, emptyMap())
        val answerKeys = form.keys.filter { it.matches(Regex("answer\\d+")) }
        val typeKeys = form.keys.filter { it.matches(Regex("answertype\\d+")) }
        assertEquals(11, answerKeys.size)
        assertEquals(11, typeKeys.size)
        // 除了 answer{qid} / answerwqbid 之外不应有其它 answer 前缀键（answertype* 是另一类，需排除）
        val stray = form.keys.filter {
            it.startsWith("answer") && !it.startsWith("answertype") &&
                !it.matches(Regex("answer\\d+")) && it != "answerwqbid"
        }
        assertTrue("发现多余 answer 前缀键: $stray", stray.isEmpty())
    }
}
