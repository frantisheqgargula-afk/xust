package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * 缓存污染事故的回归测试（第十七步）。
 *
 * ## 事故表现
 * 真机上 Q3-Q7 全部显示"缓存"，作答分别是 BCD/BCD/B/B/B —— 不同题目给出相同答案。
 *
 * ## 根因
 * 1. `stemFingerprint()` 只用题干。题干解析失败时指纹为空或雷同，
 *    **整张卷子的题共用同一个缓存键**，一道题的答案被套用到全部题目。
 * 2. 缓存命中的 confidence 恒为 `1.0f`，绕过了所有低置信度告警。
 * 3. 解析失败的题也被写入缓存，污染持久化。
 */
class ChaoxingAnswerBankPollutionTest {

    private fun q(
        qid: String,
        stem: String = "",
        imgs: List<String> = emptyList(),
        opts: List<String> = emptyList(),
        typeCode: Int = 0,
    ) = WorkQuestion(
        qid = qid,
        typeName = if (typeCode == 1) "多选题" else "单选题",
        typeCode = typeCode,
        stemText = stem,
        stemImages = imgs,
        options = opts.mapIndexed { i, t ->
            val letter = ('A' + i).toString()
            WorkOption(display = letter, data = letter, text = t)
        },
    )

    private fun bank(): ChaoxingAnswerBank =
        ChaoxingAnswerBank(File.createTempFile("bank", ".json").also { it.deleteOnExit() })

    @Test
    fun `题干都为空的题不会共用同一个缓存键`() {
        // 事故场景：解析失败，题干与图片都空，只有选项不同
        val q1 = q("1", opts = listOf("甲公司", "乙公司"))
        val q2 = q("2", opts = listOf("丙公司", "丁公司"))
        assertNotEquals("题干空但选项不同，指纹必须不同", q1.stemFingerprint(), q2.stemFingerprint())
    }

    @Test
    fun `题干相同但选项不同的题不会误命中`() {
        val q1 = q("1", stem = "下列说法正确的是", opts = listOf("甲", "乙"))
        val q2 = q("2", stem = "下列说法正确的是", opts = listOf("丙", "丁"))
        assertNotEquals(q1.stemFingerprint(), q2.stemFingerprint())
    }

    @Test
    fun `完全相同的题才有相同指纹`() {
        val a = q("1", stem = "题干X", opts = listOf("甲", "乙"))
        val b = q("2", stem = "题干X", opts = listOf("甲", "乙"))
        assertEquals("同一道题重做（选项重排）应能命中缓存", a.stemFingerprint(), b.stemFingerprint())
    }

    @Test
    fun `题型不同则指纹不同`() {
        val single = q("1", stem = "题干X", opts = listOf("甲", "乙"), typeCode = 0)
        val multi = q("2", stem = "题干X", opts = listOf("甲", "乙"), typeCode = 1)
        assertNotEquals(single.stemFingerprint(), multi.stemFingerprint())
    }

    @Test
    fun `无题面且无选项的题指纹为空`() {
        val empty = q("1")
        assertEquals("", empty.stemFingerprint())
    }

    @Test
    fun `无题面题不允许写入缓存`() {
        val bank = bank()
        // 只有选项、没有题干 → 身份不足，不写
        val weak = q("1", opts = listOf("甲", "乙"))
        bank.put(weak, "A")
        assertEquals(0, bank.size)
    }

    @Test
    fun `有题干有选项才允许写入`() {
        val bank = bank()
        val good = q("1", stem = "题干X", opts = listOf("甲", "乙"))
        bank.put(good, "B")
        assertEquals(1, bank.size)
        assertEquals("B", bank.get(good)?.letters)
    }

    @Test
    fun `污染缓存不会波及其它题`() {
        val bank = bank()
        val qa = q("1", stem = "题A", opts = listOf("甲", "乙"))
        val qb = q("2", stem = "题B", opts = listOf("丙", "丁"))
        bank.put(qa, "A")
        // qb 未写过，不应命中 qa 的答案（事故里正是这里出错）
        assertNull("不同题不应命中彼此的缓存", bank.get(qb))
    }

    @Test
    fun `清空后不再命中`() {
        val bank = bank()
        val qa = q("1", stem = "题A", opts = listOf("甲", "乙"))
        bank.put(qa, "A")
        assertEquals("A", bank.get(qa)?.letters)
        bank.clear()
        assertNull(bank.get(qa))
        assertEquals(0, bank.size)
    }

    @Test
    fun `图片题干参与指纹`() {
        val a = q("1", imgs = listOf("https://p.ananas.chaoxing.com/a.png"), opts = listOf("甲", "乙"))
        val b = q("2", imgs = listOf("https://p.ananas.chaoxing.com/b.png"), opts = listOf("甲", "乙"))
        assertNotEquals(a.stemFingerprint(), b.stemFingerprint())
        assertTrue(a.stemFingerprint().length == 64)
    }
}