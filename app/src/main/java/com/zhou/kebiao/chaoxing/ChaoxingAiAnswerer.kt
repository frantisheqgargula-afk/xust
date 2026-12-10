package com.zhou.kebiao.chaoxing

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import kotlin.math.min

/**
 * 多模态模型答题（第八步）。
 *
 * 与规格的差异（都是修 bug，不是改设计）：
 * 1. **请求体不再手拼字符串**：规格里 `"...${cfg.model}...${Json.encodeToString(parts)}"` 手拼 JSON，
 *    题干含引号/反斜杠/换行时必然产出非法 JSON。这里全部走 buildJsonObject 结构化生成。
 * 2. **重试带退避**：规格 `repeat(cfg.retries){ try{...}catch{ delay() } }` 未区分错误类型，
 *    429 需要更长退避、4xx（key 错/模型名错）应当直接失败而不是白试 3 次。
 * 3. **不在 try 里 return**：避免某些情况下 withContext 标签歧义。
 *
 * 关键设计（沿用你的思路）：选项按 **data 升序**排序后喂给模型，模型返回下标，
 * 下标直接对应 data 字母，规避 randomOptions 乱序错位。
 */
class ChaoxingAiAnswerer(
    private val config: AiConfig,
    private val cookies: Map<String, String> = emptyMap(),
) {
    companion object {
        const val SYSTEM_PROMPT =
            "你是高等数学与影视专业课程的答题专家。只输出一个 JSON，不要 markdown，不要解释。"
        /** Logcat 过滤用：adb logcat -s ChaoxingAI */
        const val TAG = "ChaoxingAI"
        /** 单次请求体上限，超过就少传几张选项图（防止 413） */
        private const val MAX_BODY_BYTES = 8 * 1024 * 1024
    }

    private val client get() = ChaoxingImageClient

    suspend fun solve(q: WorkQuestion): AiAnswer = withContext(Dispatchers.IO) {
        if (!config.isUsable) return@withContext AiAnswer("", 0f)

        // 判断题的模型语义固定：0=对 1=错
        val prompt = buildPrompt(q)
        val parts = buildContentParts(q)

        var attempt = 0
        var lastError: Throwable? = null
        while (attempt < config.retries) {
            attempt++
            val outcome = runCatching { callOnce(prompt, parts, q) }
            val answer = outcome.getOrNull()
            if (answer != null) return@withContext answer

            val err = outcome.exceptionOrNull() ?: continue
            lastError = err
            val retriable = isRetriable(err)
            if (!retriable) break
            // 429 退避更狠：2s / 4s / 8s
            val waitMs = if (err is RateLimited) 2000L * (1 shl (attempt - 1)) else 800L * attempt
            delay(min(waitMs, 10_000L))
        }
        throw lastError ?: IllegalStateException("AI 调用失败")
    }

    /** 429 专用标记，便于区分退避策略 */
    private class RateLimited(message: String) : IllegalStateException(message)
    /** 4xx（非 429）：key/模型名/参数错误，重试无意义 */
    private class FatalApiError(message: String) : IllegalStateException(message)

    private fun isRetriable(e: Throwable): Boolean = e !is FatalApiError

    private fun callOnce(prompt: String, parts: List<JsonObject>, q: WorkQuestion): AiAnswer {
        // 图没送到就不该发请求：模型看不到题面只会瞎选，还会被当成"答错"
        if (q.stemImages.isNotEmpty() && parts.none { it["type"]?.jsonPrimitive?.contentOrNull == "image_url" }) {
            throw NoImageDelivered("题干图片全部取图失败（共 ${q.stemImages.size} 张）")
        }

        val bodyJson = buildJsonObject {
            put("model", JsonPrimitive(config.model))
            put("temperature", JsonPrimitive(0))
            put("max_tokens", JsonPrimitive(512))
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive(SYSTEM_PROMPT))
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", buildJsonArray { parts.forEach { add(it) } })
                })
            })
        }
        val bodyStr = bodyJson.toString()
        Log.d(TAG, "请求 model=${config.model} parts=${parts.size} " +
            "images=${parts.count { it["type"]?.jsonPrimitive?.contentOrNull == "image_url" }} " +
            "bodyKB=${bodyStr.length / 1024} qid=${q.qid}")

        if (bodyStr.length > MAX_BODY_BYTES) {
            Log.w(TAG, "请求体过大(${bodyStr.length / 1024}KB)，降级为纯文字 qid=${q.qid}")
            return callOnceTextOnly(q)
        }
        val req = Request.Builder()
            .url(config.endpoint.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .post(bodyStr.toRequestBody("application/json".toMediaType()))
            .build()

        client.newCall(req).execute().use { resp ->
            val code = resp.code
            val text = resp.body?.string().orEmpty()
            Log.d(TAG, "响应 qid=${q.qid} code=$code len=${text.length}")
            Log.d(TAG, "响应体前 300 字 qid=${q.qid}: ${text.take(300)}")
            when {
                code == 413 -> throw FatalApiError("HTTP 413：请求体过大，可降低图片质量")
                code == 422 -> throw FatalApiError("HTTP 422：图片 part 格式不被接受")
                code == 429 -> throw RateLimited("HTTP 429 限流")
                code in 400..499 -> throw FatalApiError("HTTP $code：${text.take(200)}")
                !resp.isSuccessful -> error("HTTP $code")
            }
            val content = extractContent(text)
            val answer = parseAnswer(content, q)
            Log.d(TAG, "解析结果 qid=${q.qid} letters='${answer.letters}' conf=${answer.confidence} " +
                "content=${content.take(120)}")
            // 模型明确说看不到图 → 当作失败，不要当成"答错"
            if (answer.letters.isBlank() && looksLikeVisionFailure(content)) {
                throw NoImageDelivered("模型表示无法读取图片：${content.take(120)}")
            }
            return answer
        }
    }

    /** 题干图取图失败：显式异常，避免"请求发出去了但没带图"被误判成模型答错 */
    private class NoImageDelivered(message: String) : IllegalStateException(message)

    /** 模型回复里出现"看不到图片"类表述 */
    private fun looksLikeVisionFailure(content: String): Boolean {
        val s = content.lowercase()
        return listOf(
            "看不到", "无法查看", "无法识别", "未能读取", "cannot see", "can't see",
            "unable to view", "no image", "not able to see", "没有图片", "未收到图片",
        ).any { s.contains(it) }
    }

    /** 体积过大时的降级：不传图片，只用文字题干 + 选项文字 */
    private fun callOnceTextOnly(q: WorkQuestion): AiAnswer {
        val textPrompt = buildPrompt(q) + "\n（图片未能上传，请仅依据文字作答；无法判断时 confidence 给 0）"
        val parts = listOf(contentText(textPrompt))
        val bodyJson = buildJsonObject {
            put("model", JsonPrimitive(config.model))
            put("temperature", JsonPrimitive(0))
            put("max_tokens", JsonPrimitive(512))
            put("messages", buildJsonArray {
                add(buildJsonObject {
                    put("role", JsonPrimitive("system"))
                    put("content", JsonPrimitive(SYSTEM_PROMPT))
                })
                add(buildJsonObject {
                    put("role", JsonPrimitive("user"))
                    put("content", JsonPrimitive(textPrompt))
                })
            })
        }
        val req = Request.Builder()
            .url(config.endpoint.trimEnd('/') + "/chat/completions")
            .header("Authorization", "Bearer ${config.apiKey}")
            .header("Content-Type", "application/json")
            .post(bodyJson.toString().toRequestBody("application/json".toMediaType()))
            .build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("HTTP ${resp.code}")
            return parseAnswer(extractContent(resp.body?.string().orEmpty()), q)
        }
    }

    /** 取 choices[0].message.content，兼容部分厂商把 content 放成数组的情况 */
    private fun extractContent(raw: String): String = runCatching {
        val root = ChaoxingJson.parseToJsonElement(raw).jsonObject
        val msg = root["choices"]?.jsonArray?.firstOrNull()?.jsonObject
            ?.get("message")?.jsonObject
        val content = msg?.get("content")
        content?.jsonPrimitive?.contentOrNull
            ?: content?.jsonArray?.joinToString("") {
                it.jsonObject["text"]?.jsonPrimitive?.contentOrNull.orEmpty()
            }
            ?: ""
    }.getOrDefault(raw)

    private fun buildPrompt(q: WorkQuestion): String {
        val sorted = q.sortedOptionsByData()
        val typeName = when (q.typeCode) {
            1 -> "多选题"
            3 -> "判断题"
            2 -> "填空题"
            4 -> "简答题"
            else -> "单选题"
        }
        val sb = StringBuilder()
        sb.append("题型：").append(typeName).append('\n')
        if (q.stemText.isNotBlank()) sb.append("题目文字：").append(q.stemText).append('\n')
        if (q.stemImages.isNotEmpty()) sb.append("题目图片：见附件前若干张\n")
        sb.append("选项（已按内部顺序排列，编号从 0 开始）：\n")
        sorted.forEachIndexed { i, o ->
            if (o.imageUrl.isNotBlank()) {
                sb.append("  ").append(i).append(": 见附件图片\n")
            } else {
                sb.append("  ").append(i).append(": ").append(o.text).append('\n')
            }
        }
        sb.append("\n要求：\n")
        sb.append("- 单选/判断只选一个；多选选全部正确项。\n")
        if (q.typeCode == 3) sb.append("- 判断题：0=对，1=错。\n")
        sb.append("- 只输出 JSON：{\"pick\":[序号...],\"confidence\":0.0-1.0}\n")
        sb.append("- 不确定时给低 confidence，不要瞎猜具体序号。\n")
        return sb.toString()
    }

    /** 一次请求带全部图片：题干图 + 各选项图（按 data 排序后的顺序） */
    private suspend fun buildContentParts(q: WorkQuestion): List<JsonObject> {
        val parts = mutableListOf<JsonObject>()
        parts.add(contentText(buildPrompt(q)))
        var okImages = 0
        var failImages = 0
        q.stemImages.forEach { url ->
            val part = imagePart(url, q)
            if (part != null) { parts.add(part); okImages++ } else failImages++
        }
        q.sortedOptionsByData().forEach { o ->
            if (o.imageUrl.isNotBlank()) {
                val part = imagePart(o.imageUrl, q)
                if (part != null) { parts.add(part); okImages++ } else failImages++
            }
        }
        if (failImages > 0) {
            Log.w(TAG, "qid=${q.qid} 图片：成功 $okImages 张，失败 $failImages 张")
        }
        return parts
    }

    private suspend fun imagePart(url: String, q: WorkQuestion): JsonObject? {
        val b64 = ImageFetch.toBase64(url, cookies) ?: return null
        return buildJsonObject {
            put("type", JsonPrimitive("image_url"))
            put("image_url", buildJsonObject {
                put("url", JsonPrimitive("data:image/jpeg;base64,$b64"))
            })
        }
    }

    private fun contentText(text: String): JsonObject = buildJsonObject {
        put("type", JsonPrimitive("text"))
        put("text", JsonPrimitive(text))
    }

    /**
     * 解析模型输出。容错：允许外面包 ```json 代码块、允许前后有解释文字。
     */
    fun parseAnswer(raw: String, q: WorkQuestion): AiAnswer {
        val jsonText = extractJsonObject(raw) ?: return AiAnswer("", 0f)
        val obj = runCatching { ChaoxingJson.parseToJsonElement(jsonText).jsonObject }.getOrNull()
            ?: return AiAnswer("", 0f)

        val picks = obj["pick"]?.jsonArray?.mapNotNull { it.jsonPrimitive.intOrNull }?.toList()
            ?: // 兼容模型给 ["A","C"] 或 "AC" 的情况
            obj["pick"]?.jsonPrimitive?.contentOrNull?.let { s ->
                s.filter { it.isDigit() }.mapNotNull { it.digitToIntOrNull() }
            }
            ?: emptyList()

        val conf = obj["confidence"]?.jsonPrimitive?.contentOrNull
            ?.toFloatOrNull()?.coerceIn(0f, 1f) ?: 0f

        val letters = q.picksToAnswer(picks)
        return AiAnswer(letters, conf)
    }

    private fun extractJsonObject(raw: String): String? {
        val start = raw.indexOf('{')
        if (start < 0) return null
        var depth = 0
        for (i in start until raw.length) {
            when (raw[i]) {
                '{' -> depth++
                '}' -> {
                    depth--
                    if (depth == 0) return raw.substring(start, i + 1)
                }
            }
        }
        return null
    }
}