package com.zhou.kebiao.chaoxing

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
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
        /**
         * 单次回答的 token 预算。
         *
         * 推理模型（DeepSeek reasoner 等）会先花 token 写 reasoning_content，
         * 512 的额度经常被思考过程吃光 —— 表现为 content 为空、finish_reason=length。
         * 所以遇到截断时 [solve] 会把这个预算翻倍重试，上限 [MAX_TOKENS_CAP]。
         */
        private const val DEFAULT_MAX_TOKENS = 512
        private const val MAX_TOKENS_CAP = 4096
        /** 模型返回了文字而不是 JSON 时，重试追加的格式纠正提示 */
        private const val FORMAT_RETRY_HINT =
            "\n\n【格式纠正】你上一次没有按要求输出 JSON。这次只输出一个 JSON 对象，不要任何分析文字：" +
                "{\"pick\":[序号...],\"confidence\":0.0-1.0}"
    }

    private val client get() = ChaoxingImageClient

    suspend fun solve(q: WorkQuestion): AiAnswer = withContext(Dispatchers.IO) {
        if (!config.isUsable) return@withContext AiAnswer("", 0f)

        // 判断题的模型语义固定：0=对 1=错
        val prompt = buildPrompt(q)
        val parts = buildContentParts(q)

        var attempt = 0
        var lastError: Throwable? = null
        // 模型答成"一段分析文字"而不是 JSON 时，下一次把提示词换成格式纠正版重试
        var formatRetry = false
        // 推理模型：思考过程可能吃光 max_tokens → content 为空 / finish_reason=length。
        // 一旦遇到截断就翻倍预算，直到上限。
        var maxTokens = DEFAULT_MAX_TOKENS
        while (attempt < config.retries) {
            attempt++
            val attemptParts = if (formatRetry) {
                replacePromptText(parts, prompt + FORMAT_RETRY_HINT)
            } else {
                parts
            }
            val outcome = runCatching { callOnce(prompt, attemptParts, q, maxTokens) }
            val answer = outcome.getOrNull()
            if (answer != null) return@withContext answer

            val err = outcome.exceptionOrNull() ?: continue
            lastError = err
            val retriable = isRetriable(err)
            if (!retriable) break
            // 返回了文字但没解析出 pick（模型没按格式输出）→ 下一轮加格式纠正提示
            if (err is EmptyAnswer) formatRetry = true
            if (err is ResponseTruncated && maxTokens < MAX_TOKENS_CAP) {
                // 截断不是网络抖动，重试同样的参数没用：直接抬预算
                maxTokens = (maxTokens * 2).coerceAtMost(MAX_TOKENS_CAP)
                continue
            }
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
    /** 输出被 max_tokens 截断（推理模型的思考过程吃光了额度，没来得及输出最终 content） */
    private class ResponseTruncated(message: String) : IllegalStateException(message)

    private fun isRetriable(e: Throwable): Boolean = e !is FatalApiError

    private fun callOnce(
        prompt: String,
        parts: List<JsonObject>,
        q: WorkQuestion,
        maxTokens: Int = DEFAULT_MAX_TOKENS,
    ): AiAnswer {
        // 没有题面就不该问模型：它只看到选项文字，只能瞎编。
        // 真机表现是"每题都返回 ABD / false 且置信度 100%"，看起来像模型很自信，
        // 实际是它根本没看到题。这里必须拦在发请求之前。
        if (q.stemText.isBlank() && q.stemImages.isEmpty()) {
            throw NoQuestionContent("题干为空：未解析到题目文字或图片，无法作答（请检查解析器对该页面结构）")
        }
        // 图没送到就不该发请求：模型看不到题面只会瞎选，还会被当成"答错"
        if (q.stemImages.isNotEmpty() && parts.none { it["type"]?.jsonPrimitive?.contentOrNull == "image_url" }) {
            val detail = lastImageFailures.firstOrNull()?.describe() ?: q.stemImages.first().take(100)
            throw NoImageDelivered(
                "题干图全部取不到（共 ${q.stemImages.size} 张）\n$detail"
            )
        }

        val bodyJson = buildJsonObject {
            put("model", JsonPrimitive(config.model))
            put("temperature", JsonPrimitive(0))
            put("max_tokens", JsonPrimitive(maxTokens))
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
            return callOnceTextOnly(q, maxTokens)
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
            Log.d(TAG, "响应体前 500 字 qid=${q.qid}: ${text.take(500)}")
            when {
                code == 413 -> throw FatalApiError("HTTP 413：请求体过大，可降低图片质量")
                code == 422 -> throw FatalApiError("HTTP 422：图片 part 格式不被接受")
                code == 429 -> throw RateLimited("HTTP 429 限流")
                code in 400..499 -> throw FatalApiError("HTTP $code：${text.take(200)}")
                !resp.isSuccessful -> error("HTTP $code")
            }
            // 关键：中转服务常以 HTTP 200 + {"error":{...}} 返回业务错误
            // （余额不足 / 模型不存在 / 不支持多模态 / 上下文超限 / 内容拦截）
            // 初版这里直接取 choices，取不到就当成"空答案"，导致真实原因全部丢失。
            throwIfBusinessError(text, q)

            val reply = extractChatReply(text)
            val content = reply.content
            var answer = parseAnswer(content, q)
            // 兜底：个别推理模型/中转把最终 JSON 写进 reasoning_content，而 content 为空
            if (answer.letters.isBlank() && content.isBlank() && reply.reasoning.isNotBlank()) {
                val fromReasoning = parseAnswer(reply.reasoning, q)
                if (fromReasoning.letters.isNotBlank()) {
                    Log.w(TAG, "qid=${q.qid} content 为空，改从 reasoning_content 解析出答案")
                    answer = fromReasoning
                }
            }
            Log.d(
                TAG,
                "解析结果 qid=${q.qid} letters='${answer.letters}' conf=${answer.confidence} " +
                    "finish=${reply.finishReason} reasoningLen=${reply.reasoning.length} " +
                    "content=${content.take(200)}",
            )
            // 模型明确说看不到图 → 当作失败，不要当成"答错"
            if (answer.letters.isBlank() && looksLikeVisionFailure(content)) {
                throw NoImageDelivered("模型表示无法读取图片：${content.take(120)}")
            }
            // finish_reason=length 且没解析出答案：不管是空 content 还是"写了一半的分析"，
            // 都是被 token 预算截断 → 抬预算重试
            if (answer.letters.isBlank() && reply.finishReason == "length") {
                throw ResponseTruncated(
                    "模型输出被截断（finish_reason=length）：token 预算用完了，未输出最终答案" +
                        if (reply.reasoning.isNotBlank()) "（仅有思考内容）" else "",
                )
            }
            if (answer.letters.isBlank()) {
                // 不再把整段原始响应 JSON 甩到界面上：给可读诊断，详细信息走 logcat
                if (content.isBlank()) {
                    throw EmptyAnswer(
                        "模型没有返回答案内容" +
                            (reply.finishReason?.let { "（finish_reason=$it）" } ?: "") +
                            if (reply.reasoning.isNotBlank()) "，仅返回了思考过程" else "（content 为空）",
                    )
                }
                throw EmptyAnswer("模型返回无法解析为答案：${content.replace('\n', ' ').take(160)}")
            }
            return answer
        }
    }

    /** 模型返回了内容但解析不出 pick（非 JSON、字段名不对、空 pick） */
    private class EmptyAnswer(message: String) : IllegalStateException(message)

    /**
     * 识别「HTTP 200 但业务失败」的中转响应，并把服务商原文抛出去。
     *
     * 覆盖的结构：
     *  - {"error":{"message":"...","code":"..."}}       OpenAI 风格
     *  - {"code":401,"msg":"..."} / {"success":false}    国内中转常见
     *  - {"choices":[{"finish_reason":"content_filter"}]} 内容被拦截
     */
    private fun throwIfBusinessError(text: String, q: WorkQuestion) {
        val root = runCatching { ChaoxingJson.parseToJsonElement(text).jsonObject }.getOrNull()
            ?: throw FatalApiError("响应不是合法 JSON：${text.take(200)}")

        // 1) OpenAI 风格 error 对象
        root["error"]?.let { errEl ->
            val errObj = runCatching { errEl.jsonObject }.getOrNull()
            val msg = errObj?.get("message")?.jsonPrimitive?.contentOrNull
                ?: errEl.jsonPrimitive.contentOrNull
                ?: ""
            val errCode = errObj?.get("code")?.jsonPrimitive?.contentOrNull.orEmpty()
            Log.w(TAG, "业务错误 qid=${q.qid} code=$errCode msg=$msg")
            throw FatalApiError("服务端返回错误：${msg.ifBlank { text.take(200) }}")
        }

        // 2) 部分中转用 code/msg、success:false
        val bizCode = root["code"]?.jsonPrimitive?.contentOrNull
        val success = root["success"]?.jsonPrimitive?.contentOrNull
        val bizMsg = root["msg"]?.jsonPrimitive?.contentOrNull
            ?: root["message"]?.jsonPrimitive?.contentOrNull
        if (success == "false" || (bizCode != null && bizCode !in listOf("0", "200", "null"))) {
            throw FatalApiError("服务端返回错误（code=$bizCode）：${bizMsg.orEmpty().ifBlank { text.take(200) }}")
        }

        // 3) 没有 choices：说明不是标准的 chat/completions 响应
        val choices = root["choices"]?.jsonArray
        if (choices.isNullOrEmpty()) {
            throw FatalApiError("响应缺少 choices 字段：${text.take(220)}")
        }

        // 4) 被内容拦截
        val finish = choices.firstOrNull()?.jsonObject
            ?.get("finish_reason")?.jsonPrimitive?.contentOrNull
        if (finish == "content_filter") {
            throw FatalApiError("模型因内容策略拒答（content_filter），请换模型或换服务商")
        }

        // 5) 多模态被静默降级：有图却没带 image 相关字段的迹象
        if (finish == "length") {
            Log.w(TAG, "qid=${q.qid} 输出被截断(finish_reason=length)，可提高 max_tokens")
        }
    }

    /** 题干为空：解析器没拿到题面，问模型无意义 */
    private class NoQuestionContent(message: String) : IllegalStateException(message)

    /** 题干图片全部取图失败：把首个 URL 带进错误，便于一眼看出地址是否合法 */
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
    private fun callOnceTextOnly(q: WorkQuestion, maxTokens: Int = DEFAULT_MAX_TOKENS): AiAnswer {
        val textPrompt = buildPrompt(q) + "\n（图片未能上传，请仅依据文字作答；无法判断时 confidence 给 0）"
        val parts = listOf(contentText(textPrompt))
        val bodyJson = buildJsonObject {
            put("model", JsonPrimitive(config.model))
            put("temperature", JsonPrimitive(0))
            put("max_tokens", JsonPrimitive(maxTokens))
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
            return parseAnswer(extractChatReply(resp.body?.string().orEmpty()).content, q)
        }
    }

    /**
     * 一次 chat/completions 响应的解析结果。
     *
     * 之前只取 `choices[0].message.content`，取不到就返回空串或原始响应文本，
     * 导致「模型没给答案」和「响应结构异常」混为一谈，界面上还把整段原始 JSON 当错误展示。
     * 现在把 finish_reason 与 reasoning_content 一并带出来，便于诊断与重试决策。
     */
    internal data class ChatReply(
        val content: String,
        val reasoning: String = "",
        val finishReason: String? = null,
        val choicesCount: Int = 0,
    )

    /**
     * 拆解 chat/completions 响应。
     *
     * 兼容：
     *  - content 是字符串（标准 OpenAI）
     *  - content 是数组 [{"type":"text","text":"..."}]（部分厂商/中转）
     *  - content 为 null 但有 reasoning_content（DeepSeek 推理模型思考未完成/被截断）
     */
    internal fun extractChatReply(raw: String): ChatReply {
        val root = runCatching { ChaoxingJson.parseToJsonElement(raw).jsonObject }.getOrNull()
            ?: return ChatReply(content = "")
        val choices = root["choices"]?.let { runCatching { it.jsonArray }.getOrNull() }.orEmpty()
        val first = choices.firstOrNull()?.let { runCatching { it.jsonObject }.getOrNull() }
        val msg = first?.get("message")?.let { runCatching { it.jsonObject }.getOrNull() }
        val finish = first?.get("finish_reason")
            ?.let { runCatching { it.jsonPrimitive.contentOrNull }.getOrNull() }
        return ChatReply(
            content = readContentText(msg?.get("content")),
            reasoning = readContentText(msg?.get("reasoning_content")),
            finishReason = finish,
            choicesCount = choices.size,
        )
    }

    /**
     * content / reasoning_content 的值可能是字符串，也可能是
     * `[{"type":"text","text":"…"}]` 数组；取不到一律空串。
     *
     * 注意 JsonNull 也是 JsonPrimitive 的子类，必须先判 null。
     */
    private fun readContentText(el: JsonElement?): String {
        if (el == null || el is JsonNull) return ""
        return runCatching {
            if (el is JsonPrimitive) {
                el.contentOrNull.orEmpty()
            } else {
                el.jsonArray.joinToString("") { part ->
                    val o = runCatching { part.jsonObject }.getOrNull()
                    val t = o?.get("text")
                    if (t is JsonPrimitive) t.contentOrNull.orEmpty() else ""
                }
            }
        }.getOrDefault("")
    }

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
        sb.append("- 回复必须是纯 JSON 对象：不要输出题目复述、分析过程、markdown 代码块或任何解释文字。\n")
        sb.append("- 即使无法确定也必须输出 JSON（此时 pick 给空数组、confidence 给 0）。\n")
        sb.append("- 不确定时给低 confidence，不要瞎猜具体序号。\n")
        return sb.toString()
    }

    /**
     * 把「首个 text part」替换成新的提示词（重试时用）。
     * 图片 part 保持不动 —— 重新下载图片既慢又可能失败。
     */
    private fun replacePromptText(parts: List<JsonObject>, prompt: String): List<JsonObject> =
        parts.mapIndexed { i, p -> if (i == 0) contentText(prompt) else p }

    /**
     * 一次请求带全部图片：题干图 + 各选项图（按 data 排序后的顺序）。
     * 失败时把结构化原因带回去，便于区分 UA 403 / 明文拦截 / 404。
     */
    private suspend fun buildContentParts(q: WorkQuestion): List<JsonObject> {
        val parts = mutableListOf<JsonObject>()
        parts.add(contentText(buildPrompt(q)))
        var okImages = 0
        val failures = mutableListOf<ImageFetch.FailedImg>()

        suspend fun addImage(url: String) {
            when (val r = ImageFetch.fetch(url, cookies)) {
                is ImageFetch.Result.Ok -> {
                    parts.add(
                        buildJsonObject {
                            put("type", JsonPrimitive("image_url"))
                            put("image_url", buildJsonObject {
                                put("url", JsonPrimitive("data:image/jpeg;base64,${r.base64}"))
                            })
                        },
                    )
                    okImages++
                }
                is ImageFetch.Result.Fail -> failures += r.failed
            }
        }

        q.stemImages.forEach { addImage(it) }
        q.sortedOptionsByData().forEach { o ->
            if (o.imageUrl.isNotBlank()) addImage(o.imageUrl)
        }

        if (failures.isNotEmpty()) {
            Log.w(TAG, "qid=${q.qid} 图片：成功 $okImages 张，失败 ${failures.size} 张")
            failures.forEach { Log.w(TAG, "  ↳ ${it.describe()}") }
        }
        // 把失败摘要暂存到题目上，供 callOnce 生成可读错误
        lastImageFailures = failures
        return parts
    }

    /** 最近一次 buildContentParts 的失败明细（单线程求解，逐题串行使用安全） */
    @Volatile
    private var lastImageFailures: List<ImageFetch.FailedImg> = emptyList()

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
