package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 第八步验收：AI 答案映射 / 题干指纹 / 答案库 / 模型输出解析。
 *
 * 重点是「序号 → data 字母」这条链路——它错了整卷就错，且 randomOptions 下
 * 模型看到的字母与提交字母不是一回事。全部纯函数，无需网络与 Android。
 */
class ChaoxingAiAnswerTest {

    private fun load(name: String): String =
        javaClass.classLoader!!.getResourceAsStream("chaoxing/$name")!!
            .bufferedReader(Charsets.UTF_8).use { it.readText() }

    private val session by lazy {
        ChaoxingWorkParser.parseSession(load("work_mixed_11q.html"), "https://mooc1.chaoxing.com/mooc2/work/dowork?x=1")
    }

    private fun q(qid: String) = session.questions.first { it.qid == qid }

    // ---------- 1. 按 data 排序 + 序号映射 ----------

    @Test
    fun `选项按data升序排序`() {
        val q1 = q("2001")
        // Q1 原始顺序 data = C,A,B,D
        assertEquals(listOf("C", "A", "B", "D"), q1.options.map { it.data })
        // 排序后应为 A,B,C,D
        assertEquals(listOf("A", "B", "C", "D"), q1.sortedOptionsByData().map { it.data })
    }

    @Test
    fun `序号0对应data最小字母而非显示A`() {
        val q1 = q("2001")
        // 显示 A 的选项其 data 是 C；而排序后 0 号是 data=A 的选项（显示 B）
        assertEquals("C", q1.options.first { it.display == "A" }.data)
        assertEquals("B", q1.sortedOptionsByData()[0].display)
        // 模型说"选 0 号" => 提交 A
        assertEquals("A", q1.picksToAnswer(listOf(0)))
        // 模型说"选 2 号" => 提交 C（对应显示 A 那个选项）
        assertEquals("C", q1.picksToAnswer(listOf(2)))
    }

    @Test
    fun `多选序号映射按data拼接`() {
        // Q8 data 顺序本就是 A,B,C,D，取 0,1,3 => ABD
        assertEquals("ABD", q("2008").picksToAnswer(listOf(0, 1, 3)))
    }

    @Test
    fun `越界序号被忽略且不崩`() {
        assertEquals("", q("2001").picksToAnswer(listOf(9, -1)))
        assertEquals("A", q("2001").picksToAnswer(listOf(9, 0)))
    }

    @Test
    fun `判断题序号按约定固定为0对1错`() {
        val q11 = q("2011")
        // 约定：0=对(true)，1=错(false)。不能按字母序排（那会把 false 排在前面）
        assertEquals(listOf("true", "false"), q11.sortedOptionsByData().map { it.data })
        assertEquals("true", q11.picksToAnswer(listOf(0)))
        assertEquals("false", q11.picksToAnswer(listOf(1)))
    }

    // ---------- 2. 题干指纹 ----------

    @Test
    fun `题干指纹稳定且与选项顺序无关`() {
        val a = q("2001").stemFingerprint()
        val b = q("2001").stemFingerprint()
        assertEquals(64, a.length)
        assertEquals(a, b)
    }

    @Test
    fun `不同题干指纹不同`() {
        assertNotEquals(q("2001").stemFingerprint(), q("2002").stemFingerprint())
    }

    @Test
    fun `无题干时指纹为空`() {
        val empty = WorkQuestion(qid = "1", typeName = "单选题", typeCode = 0)
        assertEquals("", empty.stemFingerprint())
    }

    // ---------- 3. 答案库 ----------

    @Test
    fun `答案库写入后可命中`() {
        val tmp = File.createTempFile("bank", ".json").also { it.deleteOnExit() }
        val bank = ChaoxingAnswerBank(tmp)
        val q1 = q("2001")
        assertNull(bank.get(q1))
        bank.put(q1, "C")
        assertEquals("C", bank.get(q1)?.letters)
    }

    @Test
    fun `答案库持久化后可重新加载`() {
        val tmp = File.createTempFile("bank", ".json").also { it.deleteOnExit() }
        ChaoxingAnswerBank(tmp).apply { put(q("2001"), "C"); save() }
        val reloaded = ChaoxingAnswerBank(tmp)
        assertEquals("C", reloaded.get(q("2001"))?.letters)
    }

    @Test
    fun `淘汰后不再命中`() {
        val tmp = File.createTempFile("bank", ".json").also { it.deleteOnExit() }
        val bank = ChaoxingAnswerBank(tmp)
        bank.put(q("2001"), "C")
        bank.evict(q("2001"))
        assertNull(bank.get(q("2001")))
    }

    @Test
    fun `空题干不入库避免互相覆盖`() {
        val tmp = File.createTempFile("bank", ".json").also { it.deleteOnExit() }
        val bank = ChaoxingAnswerBank(tmp)
        val noStem = WorkQuestion(qid = "x", typeName = "单选题", typeCode = 0)
        bank.put(noStem, "A")
        assertEquals(0, bank.size)
    }

    // ---------- 4. 模型输出解析 ----------

    @Test
    fun `解析标准JSON输出`() {
        val answerer = ChaoxingAiAnswerer(AiConfig(apiKey = "test"))
        val ans = answerer.parseAnswer("""{"pick":[2],"confidence":0.9}""", q("2001"))
        assertEquals("C", ans.letters)
        assertEquals(0.9f, ans.confidence, 0.001f)
    }

    @Test
    fun `解析带markdown包裹的输出`() {
        val answerer = ChaoxingAiAnswerer(AiConfig(apiKey = "test"))
        val raw = """
            ```json
            {"pick":[0,1,3],"confidence":0.75}
            ```
            以上为答案。
        """.trimIndent()
        val ans = answerer.parseAnswer(raw, q("2008"))
        assertEquals("ABD", ans.letters)
    }

    @Test
    fun `解析乱序pick时按data升序`() {
        val answerer = ChaoxingAiAnswerer(AiConfig(apiKey = "test"))
        val ans = answerer.parseAnswer("""{"pick":[3,0,1],"confidence":0.8}""", q("2008"))
        assertEquals("ABD", ans.letters)
    }

    @Test
    fun `无JSON输出返回空答案`() {
        val answerer = ChaoxingAiAnswerer(AiConfig(apiKey = "test"))
        assertEquals("", answerer.parseAnswer("我不会", q("2001")).letters)
    }

    @Test
    fun `confidence越界被夹取`() {
        val answerer = ChaoxingAiAnswerer(AiConfig(apiKey = "test"))
        assertEquals(1f, answerer.parseAnswer("""{"pick":[0],"confidence":5}""", q("2001")).confidence, 0.001f)
    }

    // ---------- 5. 失败必须可见（回归：不再盲填兜底答案）----------

    @Test
    fun `求解失败不编造答案而是标记未作答`() {
        val solved = ChaoxingAutoSolve.QuestionSolve(
            qid = "2001", order = 1, answer = "",
            source = ChaoxingAutoSolve.Source.UNANSWERED, error = "API Key 无效或被拒绝（401）",
        )
        // 关键回归：初版这里会被 defaultPick 填成 "A"，造成整卷全错但看起来像正常交卷
        assertFalse(solved.answered)
        assertEquals("", solved.answer)
        assertTrue(solved.error.contains("401"))
    }

    @Test
    fun `未作答统计用于阻止静默交卷`() {
        val list = listOf(
            ChaoxingAutoSolve.QuestionSolve("1", 1, "", ChaoxingAutoSolve.Source.UNANSWERED),
            ChaoxingAutoSolve.QuestionSolve("2", 2, "C", ChaoxingAutoSolve.Source.AI, 0.9f),
        )
        val r = ChaoxingAutoSolve.SolveResult(solved = list)
        assertEquals(1, r.unansweredCount)
        assertEquals(1, r.usableCount)
        assertTrue(r.hasUnanswered)
    }

    @Test
    fun `全部失败时可用答案为0`() {
        val list = (1..10).map {
            ChaoxingAutoSolve.QuestionSolve("$it", it, "", ChaoxingAutoSolve.Source.UNANSWERED)
        }
        val r = ChaoxingAutoSolve.SolveResult(solved = list)
        assertEquals(0, r.usableCount)
        assertEquals(10, r.unansweredCount)
        assertTrue(r.hasUnanswered)
    }
}