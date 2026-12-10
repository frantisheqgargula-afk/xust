package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 图片 URL 提取的回归测试（第十九步）。
 *
 * ## 真机现象
 * 7 道题题干全部显示"（图片题干）"，但每题都报"题干图片全部取图失败（共 1 张）"。
 * 说明 stemImages 非空（有抓到 URL），但那个 URL 取不到图。
 *
 * ## 根因
 * 旧正则 `src="(https?://...)"` 严格要求绝对地址，漏掉超星常见的三种写法：
 *   - 协议相对：//p.ananas.chaoxing.com/...
 *   - 站内相对：/star3/origin/...
 *   - 单引号属性：src='...'
 * 漏掉后正则可能匹配到页面里其它绝对地址（或直接为空），导致取图必失败。
 */
class ChaoxingImageUrlTest {

    private fun parse(html: String) =
        ChaoxingWorkParser.parseSession(html, "https://mooc1.chaoxing.com/mooc2/work/dowork")

    private fun htmlWithStemImg(srcAttr: String) = """
        <form>
        <div class="padBom50 questionLi" data="9001">
          <h3 class="mark_name">1.<span class="colorShallow">（单选题）</span>看图作答</h3>
          <div class="stem_answer">
            <img $srcAttr>
          </div>
          <div class="clearfix answerBg"><span class="num_option fl">A</span><div class="fl answer_p">1</div></div>
          <div class="clearfix answerBg"><span class="num_option fl">B</span><div class="fl answer_p">2</div></div>
        </div>
        </form>
    """.trimIndent()

    @Test
    fun `绝对地址被提取`() {
        val q = parse(htmlWithStemImg("""src="https://p.ananas.chaoxing.com/star3/origin/a.png"""")).questions[0]
        assertEquals(1, q.stemImages.size)
        assertEquals("https://p.ananas.chaoxing.com/star3/origin/a.png", q.stemImages[0])
    }

    @Test
    fun `协议相对地址被补全为 https`() {
        val q = parse(htmlWithStemImg("""src="//p.ananas.chaoxing.com/star3/origin/b.png"""")).questions[0]
        assertEquals(1, q.stemImages.size)
        assertEquals("https://p.ananas.chaoxing.com/star3/origin/b.png", q.stemImages[0])
    }

    @Test
    fun `站内相对路径被补全为超星图片域名`() {
        val q = parse(htmlWithStemImg("""src="/star3/origin/c.png"""")).questions[0]
        assertEquals(1, q.stemImages.size)
        assertTrue("应补全为绝对地址，实际=${q.stemImages[0]}", q.stemImages[0].startsWith("https://"))
        assertTrue(q.stemImages[0].endsWith("/star3/origin/c.png"))
    }

    @Test
    fun `单引号属性被识别`() {
        val q = parse(htmlWithStemImg("""src='https://p.ananas.chaoxing.com/star3/origin/d.png'""")).questions[0]
        assertEquals(1, q.stemImages.size)
        assertTrue(q.stemImages[0].contains("d.png"))
    }

    @Test
    fun `属性顺序变化仍能识别`() {
        val q = parse(
            htmlWithStemImg("""class="img" src="https://p.ananas.chaoxing.com/e.png" width="300"""")
        ).questions[0]
        assertEquals(1, q.stemImages.size)
        assertTrue(q.stemImages[0].contains("e.png"))
    }

    @Test
    fun `data内联图片被排除`() {
        val q = parse(
            htmlWithStemImg("""src="data:image/png;base64,iVBORw0KGgoAAAANSUhEUg"""")
        ).questions[0]
        // 内联 base64 不是网络图片，不应进入 stemImages（否则会当成取图失败）
        assertTrue("data: 内联图片应被排除", q.stemImages.isEmpty())
    }

    @Test
    fun `非图片域名不被误当成题干图`() {
        // 页面里的统计脚本常带绝对地址，不应被当成题干图
        val html = """
            <form>
            <div class="padBom50 questionLi" data="9002">
              <h3 class="mark_name">1.<span class="colorShallow">（单选题）</span>纯文字题</h3>
              <div class="stem_answer">
                <div class="clearfix answerBg"><span class="num_option fl">A</span><div class="fl answer_p">甲</div></div>
                <div class="clearfix answerBg"><span class="num_option fl">B</span><div class="fl answer_p">乙</div></div>
              </div>
            </div>
            </form>
        """.trimIndent()
        val q = parse(html).questions[0]
        assertTrue("纯文字题不应有题干图", q.stemImages.isEmpty())
        assertTrue(q.stemText.contains("纯文字题"))
    }

    @Test
    fun `多个图片地址去重`() {
        val html = """
            <form>
            <div class="padBom50 questionLi" data="9003">
              <h3 class="mark_name">1.<span class="colorShallow">（单选题）</span>两图</h3>
              <div class="stem_answer">
                <img src="https://p.ananas.chaoxing.com/x.png">
                <img src="https://p.ananas.chaoxing.com/x.png">
                <div class="clearfix answerBg"><span class="num_option fl">A</span><div class="fl answer_p">1</div></div>
                <div class="clearfix answerBg"><span class="num_option fl">B</span><div class="fl answer_p">2</div></div>
              </div>
            </div>
            </form>
        """.trimIndent()
        val q = parse(html).questions[0]
        assertEquals("重复图片应去重", 1, q.stemImages.size)
    }
}