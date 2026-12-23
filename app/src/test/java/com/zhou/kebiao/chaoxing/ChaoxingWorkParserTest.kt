package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * ChaoxingWorkParser 单测（第一步验收）。
 *
 * fixture 位于 src/test/resources/chaoxing/，为"按学习通真实结构复刻"的合成样本。
 * 拿到真实作业页 HTML 后替换 fixture 并复核断言即可。
 */
class ChaoxingWorkParserTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8)
            .use { it.readText() }

    private val mixed by lazy { ChaoxingWorkParser.parseSession(load("work_mixed_11q.html"), "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1") }
    private val single by lazy { ChaoxingWorkParser.parseSession(load("work_single_23q.html"), "https://mooc1.chaoxing.com/mooc2/work/dowork?x=2") }

    @Test
    fun `混合卷解析出 11 题且分布正确`() {
        assertEquals(11, mixed.questions.size)
        assertEquals(7, mixed.questions.count { it.typeCode == 0 })
        assertEquals(3, mixed.questions.count { it.typeCode == 1 })
        assertEquals(1, mixed.questions.count { it.typeCode == 3 })
    }

    @Test
    fun `隐藏表单字段完整`() {
        assertEquals("265959825", mixed.courseId)
        assertEquals("151596030", mixed.classId)
        assertEquals("568465273", mixed.cpi)
        assertEquals("5566778899", mixed.workId)      // 来自 workRelationId
        assertEquals("7788990011", mixed.answerId)    // 来自 workAnswerId
        assertEquals("100", mixed.fullScore)
        assertEquals("true", mixed.form["randomOptions"])
        // answer*/answertype* 不应进入通用 form
        assertTrue(mixed.form.keys.none { it.startsWith("answer") })
    }

    @Test
    fun `randomOptions 乱序时 data 保留页面 data 属性`() {
        // 页面：<span class="num_option fl" data="C">A</span> …
        // display 是卷面显示的字母，data 才是提交用字母（乱序时两者不同）。
        // 注意 normalizeLetters 不能把 data 覆盖回 display —— 否则补丁等于白打。
        val q1 = mixed.questions.first { it.qid == "2001" }
        assertEquals(4, q1.options.size)
        assertEquals(listOf("A", "B", "C", "D"), q1.options.map { it.display })
        assertEquals(listOf("C", "A", "B", "D"), q1.options.map { it.data })
        assertEquals("0", q1.options[0].text)
    }

    @Test
    fun `乱序映射能力仍保留为防御性行为`() {
        // 若某些页面确实提供独立 data（例如固定选项顺序的题型），
        // picksToAnswer 仍按 data 排序映射，不用 display。
        val custom = WorkQuestion(
            qid = "x", typeName = "单选题", typeCode = 0,
            options = listOf(
                WorkOption(display = "A", data = "C"),
                WorkOption(display = "B", data = "A"),
                WorkOption(display = "C", data = "B"),
                WorkOption(display = "D", data = "D"),
            ),
        )
        assertEquals(listOf("A", "B", "C", "D"), custom.sortedOptionsByData().map { it.data })
        // 选 0 号（data=A）提交 A；选 2 号（data=C，对应显示 A）提交 C
        assertEquals("A", custom.picksToAnswer(listOf(0)))
        assertEquals("C", custom.picksToAnswer(listOf(2)))
    }

    @Test
    fun `图片题干被正确提取`() {
        val q1 = mixed.questions.first { it.qid == "2001" }
        assertEquals(1, q1.stemImages.size)
        assertTrue(q1.stemImages[0].contains("q2001_stem.png"))
        // 无图题不应有图
        val q2 = mixed.questions.first { it.qid == "2002" }
        assertTrue(q2.stemImages.isEmpty())
    }

    @Test
    fun `判断题选项data为true_false`() {
        val q11 = mixed.questions.first { it.qid == "2011" }
        assertEquals(3, q11.typeCode)
        assertEquals(listOf("true", "false"), q11.options.map { it.data })
    }

    @Test
    fun `answertype原值被保留用于提交`() {
        assertEquals("0", mixed.questions.first { it.qid == "2001" }.answerTypeRaw)
        assertEquals("1", mixed.questions.first { it.qid == "2008" }.answerTypeRaw)
        assertEquals("3", mixed.questions.first { it.qid == "2011" }.answerTypeRaw)
        // answerTypeFor 优先返回原值
        assertEquals("1", mixed.answerTypeFor(mixed.questions.first { it.qid == "2008" }))
    }

    @Test
    fun `所有选项data非空`() {
        mixed.questions.forEach { q ->
            q.options.forEach { assertTrue("qid=${q.qid} 选项 data 为空", it.data.isNotEmpty()) }
        }
    }

    @Test
    fun `23题全单选卷解析正确`() {
        assertEquals(23, single.questions.size)
        assertTrue(single.questions.all { it.typeCode == 0 })
        // 23 题每题 4 选项
        assertTrue(single.questions.all { it.options.size == 4 })
        assertEquals("5566778800", single.workId)
    }
}
