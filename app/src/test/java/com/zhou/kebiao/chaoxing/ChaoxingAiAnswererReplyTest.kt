package com.zhou.kebiao.chaoxing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * chat/completions 响应拆解回归测试。
 *
 * 事故背景（v2.4.3 真机）：DeepSeek 推理模型在某一题（第 8 题）上把 max_tokens 花在了
 * `reasoning_content` 思考过程上，`message.content` 为空、`finish_reason=length`。
 * 旧实现：
 *   - extractContent 取不到 content 时兜底返回空串，界面又把原始响应 JSON 当错误展示
 *   - max_tokens 硬编码 512，没有截断重试
 * 现在：带出 finish_reason / reasoning_content，截断时由 solve() 翻倍预算重试。
 */
class ChaoxingAiAnswererReplyTest {

    private val answerer = ChaoxingAiAnswerer(AiConfig(apiKey = "test"))

    private val q = WorkQuestion(
        qid = "8", typeName = "单选题", typeCode = 0,
        options = listOf(
            WorkOption(display = "A", data = "A"),
            WorkOption(display = "B", data = "B"),
            WorkOption(display = "C", data = "C"),
            WorkOption(display = "D", data = "D"),
        ),
    )

    @Test
    fun `标准响应取到 content`() {
        val raw = """{"choices":[{"message":{"content":"{\"pick\":[0],\"confidence\":0.9}"},"finish_reason":"stop"}]}"""
        val r = answerer.extractChatReply(raw)
        assertEquals("""{"pick":[0],"confidence":0.9}""", r.content)
        assertEquals("stop", r.finishReason)
        assertEquals(1, r.choicesCount)
        assertEquals("", r.reasoning)
    }

    @Test
    fun `content 为数组形式也能取到`() {
        val raw = """{"choices":[{"message":{"content":[{"type":"text","text":"{\"pick\":[1]}"}]}}]}"""
        assertEquals("""{"pick":[1]}""", answerer.extractChatReply(raw).content)
    }

    @Test
    fun `推理模型只给思考过程时能识别为截断`() {
        val raw = """{
            "id":"chatcmpl-1",
            "object":"chat.completion",
            "model":"deepseek-v4.1-flash-1214",
            "choices":[{
                "index":0,
                "message":{"role":"assistant","content":null,"reasoning_content":"先看题干，选项 B 似乎更合理……"},
                "finish_reason":"length"
            }]
        }""".trimIndent()
        val r = answerer.extractChatReply(raw)
        assertEquals("", r.content)
        assertTrue(r.reasoning.contains("先看题干"))
        assertEquals("length", r.finishReason)
        assertEquals(1, r.choicesCount)
    }

    @Test
    fun `content 为 JsonNull 时不崩且视为空`() {
        val raw = """{"choices":[{"message":{"content":null},"finish_reason":"stop"}]}"""
        val r = answerer.extractChatReply(raw)
        assertEquals("", r.content)
        assertEquals("stop", r.finishReason)
    }

    @Test
    fun `没有 choices 时返回空内容且计数为零`() {
        val raw = """{"error":{"message":"Insufficient balance"}}"""
        val r = answerer.extractChatReply(raw)
        assertEquals("", r.content)
        assertEquals(0, r.choicesCount)
        assertNull(r.finishReason)
    }

    @Test
    fun `非法 JSON 不崩且返回空内容`() {
        val r = answerer.extractChatReply("<html>502 Bad Gateway</html>")
        assertEquals("", r.content)
        assertEquals(0, r.choicesCount)
    }

    @Test
    fun `reasoning_content 里若含可用 JSON 可兜底解析`() {
        val raw = """{"choices":[{"message":{
            "content":"",
            "reasoning_content":"思考：题目问的是…… 最终 {\"pick\":[2],\"confidence\":0.8} 完毕"
        },"finish_reason":"stop"}]}"""
        val r = answerer.extractChatReply(raw)
        // content 为空时，调用方会尝试从 reasoning_content 解析
        assertEquals("", r.content)
        val fromReasoning = answerer.parseAnswer(r.reasoning, q)
        assertEquals("C", fromReasoning.letters)
        assertEquals(0.8f, fromReasoning.confidence, 0.001f)
    }
}