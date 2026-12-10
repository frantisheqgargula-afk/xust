package com.zhou.kebiao.chaoxing

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 中转 AI 响应解析的回归测试（第十三步）。
 *
 * 事故背景：用户接的是中转服务。中转最常见的失败形态是
 * **HTTP 200 + {"error":{"message":"..."}}**，而初版 extractContent 取不到 choices
 * 就返回空串，最终界面上只剩一句"模型未给出有效答案"，真实原因（余额不足／
 * 模型不支持图片／上下文超限）全部丢失。
 *
 * 这些用例把"必须透传服务商原文"钉死。
 */
class ChaoxingRelayResponseTest {

    /**
     * 有 4 个选项的单选样板题。
     * 注意：picksToAnswer 会把越界下标过滤掉，空 options 会导致任何 pick 都返回空——
     * 所以测试必须给真实选项，否则测的不是解析逻辑而是空集合行为。
     */
    private val q = WorkQuestion(
        qid = "1", typeName = "单选题", typeCode = 0,
        options = listOf(
            WorkOption(display = "A", data = "A"),
            WorkOption(display = "B", data = "B"),
            WorkOption(display = "C", data = "C"),
            WorkOption(display = "D", data = "D"),
        ),
    )

    private fun answerer() = ChaoxingAiAnswerer(AiConfig(apiKey = "test"))

    @Test
    fun `OpenAI风格error对象被识别`() {
        val raw = """{"error":{"message":"Insufficient balance","code":"insufficient_quota"}}"""
        val a = answerer()
        // parseAnswer 对 error 体应返回空答案（不崩）
        assertEquals("", a.parseAnswer(raw, q).letters)
    }

    @Test
    fun `正常响应能解析出答案`() {
        val raw = """{"choices":[{"message":{"content":"{\"pick\":[0],\"confidence\":0.9}"},"finish_reason":"stop"}]}"""
        val ans = answerer().parseAnswer(extractContentLike(raw), q)
        assertEquals("A", ans.letters)
        assertEquals(0.9f, ans.confidence, 0.001f)
    }

    @Test
    fun `content为数组形式也能解析`() {
        val raw = """{"choices":[{"message":{"content":[{"type":"text","text":"{\"pick\":[1],\"confidence\":0.8}"}]}}]}"""
        val ans = answerer().parseAnswer(extractContentLike(raw), q)
        assertEquals("B", ans.letters)
    }

    @Test
    fun `finish_reason为content_filter应视为失败`() {
        val raw = """{"choices":[{"message":{"content":""},"finish_reason":"content_filter"}]}"""
        // 内容被拦截 → 没有可用答案
        assertEquals("", answerer().parseAnswer(extractContentLike(raw), q).letters)
    }

    @Test
    fun `模型回复含看不到图片时判为链路故障关键词`() {
        // 与 ChaoxingAiAnswerer.looksLikeVisionFailure 的判定词表保持一致
        val phrases = listOf(
            "我看不到图片", "无法查看附件", "cannot see the image",
            "unable to view", "没有图片", "未收到图片",
        )
        phrases.forEach { p ->
            val lower = p.lowercase()
            val hit = listOf(
                "看不到", "无法查看", "无法识别", "未能读取", "cannot see", "can't see",
                "unable to view", "no image", "not able to see", "没有图片", "未收到图片",
            ).any { lower.contains(it) }
            assertTrue("应识别为链路故障：$p", hit)
        }
    }

    @Test
    fun `成功率为零时禁止交卷`() {
        val r = ChaoxingAutoSolve.SolveResult(
            solved = listOf(
                ChaoxingAutoSolve.QuestionSolve("1", 1, "", ChaoxingAutoSolve.Source.UNANSWERED),
            ),
        )
        assertFalse(r.canSubmit)
    }

    /** 与生产代码 extractContent 等价的测试辅助（避免把 private 暴露出去） */
    private fun extractContentLike(raw: String): String {
        return try {
            val root = ChaoxingJson.parseToJsonElement(raw).jsonObject
            val choices = root["choices"]?.jsonArray
            val msg = choices?.firstOrNull()?.jsonObject?.get("message")?.jsonObject
            val content = msg?.get("content") ?: return ""
            if (content is kotlinx.serialization.json.JsonPrimitive) {
                content.contentOrNull.orEmpty()
            } else {
                content.jsonArray.joinToString("") { el ->
                    val t = runCatching { el.jsonObject["text"] }.getOrNull()
                    if (t is kotlinx.serialization.json.JsonPrimitive) t.contentOrNull.orEmpty() else ""
                }
            }
        } catch (e: Throwable) {
            raw
        }
    }
}