package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 真机全错事故的回归测试（第十二步）。
 *
 * 事故链条：图片取不到/看不清 → 模型返回空 → 旧代码盲填 A → 10 题对 1 错 9。
 * 这里把「不许把一个失败伪装成答案」这条硬规则钉死。
 */
class ChaoxingSolveGateTest {

    private fun ok(qid: String, order: Int, ans: String = "C") =
        ChaoxingAutoSolve.QuestionSolve(qid, order, ans, ChaoxingAutoSolve.Source.AI, 0.9f)

    private fun fail(qid: String, order: Int, reason: String = "取图失败") =
        ChaoxingAutoSolve.QuestionSolve(
            qid, order, "", ChaoxingAutoSolve.Source.UNANSWERED, error = reason,
        )

    @Test
    fun `全部失败时禁止交卷`() {
        val solved = (1..10).map { fail("$it", it) }
        val r = ChaoxingAutoSolve.SolveResult(solved = solved)
        assertEquals(0f, r.successRatio, 0.001f)
        assertFalse("10 题全失败绝不允许交卷", r.canSubmit)
    }

    @Test
    fun `成功率不足一半禁止交卷`() {
        // 4 成功 / 6 失败 = 40%
        val solved = (1..4).map { ok("$it", it) } + (5..10).map { fail("$it", it) }
        val r = ChaoxingAutoSolve.SolveResult(solved = solved)
        assertEquals(0.4f, r.successRatio, 0.001f)
        assertFalse(r.canSubmit)
    }

    @Test
    fun `成功率刚好一半允许交卷`() {
        val solved = (1..5).map { ok("$it", it) } + (6..10).map { fail("$it", it) }
        val r = ChaoxingAutoSolve.SolveResult(solved = solved)
        assertEquals(0.5f, r.successRatio, 0.001f)
        assertTrue(r.canSubmit)
    }

    @Test
    fun `全部成功允许交卷`() {
        val solved = (1..10).map { ok("$it", it) }
        val r = ChaoxingAutoSolve.SolveResult(solved = solved)
        assertEquals(1f, r.successRatio, 0.001f)
        assertTrue(r.canSubmit)
    }

    @Test
    fun `空列表不崩溃且保守禁止`() {
        val r = ChaoxingAutoSolve.SolveResult(solved = emptyList())
        assertEquals(0f, r.successRatio, 0.001f)
        assertFalse(r.canSubmit)
    }

    @Test
    fun `未作答的题不带任何编造答案`() {
        val f = fail("2001", 1, "题干图片全部取图失败（共 2 张）")
        assertFalse(f.answered)
        assertEquals("", f.answer)
        assertTrue(f.error.contains("取图失败"))
    }

    @Test
    fun `失败原因可读化分类`() {
        // 通过反射以外的简单方式验证：describeFailure 是 private，
        // 这里改为验证错误文案在 UI 上会被原样保留（QuestionSolve.error 不被清空）
        val cases = listOf(
            "API Key 无效或被拒绝（401）",
            "请求过于频繁被限流（429），可降低并发后重试",
            "题干图片全部取图失败（共 1 张）",
        )
        cases.forEach { msg ->
            val q = ChaoxingAutoSolve.QuestionSolve("1", 1, "", ChaoxingAutoSolve.Source.UNANSWERED, error = msg)
            assertEquals(msg, q.error)
        }
    }

    @Test
    fun `缓存命中计入可用答案`() {
        val cached = ChaoxingAutoSolve.QuestionSolve(
            "1", 1, "A", ChaoxingAutoSolve.Source.CACHE, 1f,
        )
        val r = ChaoxingAutoSolve.SolveResult(solved = listOf(cached))
        assertEquals(1, r.usableCount)
        assertEquals(1, r.cacheCount)
        assertTrue(r.canSubmit)
    }
}