package com.zhou.kebiao.chaoxing

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 自动答题编排（第八步，v2 修订）。
 *
 * ## 相对初版的三处结构性纠错
 *
 * 1. **不再盲填兜底答案。**
 *    初版在 AI 失败时用 `defaultPick()` 填「最小的 data 字母」，导致 10 题全填 A、
 *    一次交卷对 1 错 9 —— 把一次清晰的失败伪装成了一次全错提交，用户完全看不出问题。
 *    现在：求解失败就如实留空并记录失败原因，交卷前由用户决定是否继续。
 *
 * 2. **不再自动提交。**
 *    初版 `autoSolve()` 内部直接 submit，UI 上的「确认交卷」是假的。
 *    现在拆成 [solveAll]（只求解）与 [submitAndGrade]（显式提交），中间必须有用户确认。
 *
 * 3. **失败原因可见。**
 *    每题保留 `error`（HTTP 4xx / 429 / 网络异常），UI 逐题显示，而不是笼统标「兜底」。
 */
class ChaoxingAutoSolve(
    private val api: ChaoxingWorkApi,
    private val bank: ChaoxingAnswerBank,
    private val config: AiConfig,
    private val cookies: Map<String, String>,
) {
    companion object {
        /** 平台通常最多允许重做 2 次 */
        const val MAX_REDO_ROUNDS = 2
    }

    /** 单题求解来源。UNANSWERED 表示没能求解（失败），不再是"兜底填一个值" */
    enum class Source { CACHE, AI, UNANSWERED }

    data class QuestionSolve(
        val qid: String,
        val order: Int,
        val answer: String,
        val source: Source,
        val confidence: Float = 0f,
        val wrong: Boolean = false,
        /** 求解失败原因，仅 Source.UNANSWERED 时有值 */
        val error: String = "",
    ) {
        val answered: Boolean get() = answer.isNotBlank()
    }

    data class SolveResult(
        val submitOk: Boolean = false,
        val message: String = "",
        val score: String = "",
        val fullScore: String = "",
        val solved: List<QuestionSolve> = emptyList(),
        val lowConfidence: List<Int> = emptyList(),
        val redoRounds: Int = 0,
        val wrongQids: Set<String> = emptySet(),
    ) {
        val wrongCount: Int get() = solved.count { it.wrong }
        val totalCount: Int get() = solved.size
        val unansweredCount: Int get() = solved.count { it.source == Source.UNANSWERED }
        val cacheCount: Int get() = solved.count { it.source == Source.CACHE }
        val aiCount: Int get() = solved.count { it.source == Source.AI }

        /** 只要有题没解出来，就不该静默交卷 */
        val hasUnanswered: Boolean get() = unansweredCount > 0
        /** 有可用答案（缓存或 AI 成功）的题数 */
        val usableCount: Int get() = solved.count { it.answered }

        /** 求解成功率 0..1 */
        val successRatio: Float
            get() = if (totalCount == 0) 0f else usableCount.toFloat() / totalCount

        /**
         * 是否允许交卷。
         *
         * 闸门理由（真机事故复盘）：初版在全部求解失败时仍盲填 A 并自动提交，
         * 结果 10 题交上去对 1 错 9，用户完全无法分辨"模型答错"与"链路故障"。
         * 现在成功率低于 [MIN_SUCCESS_RATIO] 直接禁止提交，必须先看失败原因。
         */
        val canSubmit: Boolean get() = successRatio >= MIN_SUCCESS_RATIO

        companion object {
            /** 成功率下限：低于这个值说明链路基本没通，不该浪费一次提交机会 */
            const val MIN_SUCCESS_RATIO = 0.5f
        }
    }

    /**
     * 仅求解，不提交。返回逐题结果（含失败原因）。
     *
     * @param onlyQids 只重算这些题（错题自愈用）；null = 全部
     */
    suspend fun solveAll(
        session: WorkSession,
        onlyQids: Set<String>? = null,
        onProgress: (done: Int, total: Int, current: QuestionSolve?) -> Unit = { _, _, _ -> },
    ): List<QuestionSolve> {
        val targets = session.questions.withIndex()
            .filter { onlyQids == null || it.value.qid in onlyQids }
        val total = session.questions.size
        val gate = Semaphore(config.concurrency.coerceIn(1, AiConfig.MAX_CONCURRENCY))
        val answerer = ChaoxingAiAnswerer(config, cookies)
        val progress = java.util.concurrent.atomic.AtomicInteger(0)

        val perQuestion: List<QuestionSolve> = coroutineScope {
            targets.map { indexed ->
                async {
                    val q = indexed.value
                    val order = indexed.index + 1

                    // 1) 缓存命中：0 成本
                    val cached = bank.get(q)
                    if (cached != null && cached.letters.isNotBlank()) {
                        val res = QuestionSolve(q.qid, order, cached.letters, Source.CACHE, 1f)
                        onProgress(progress.incrementAndGet(), total, res)
                        return@async res
                    }

                    // 2) 问模型。失败要留证据，绝不编造答案
                    val res = gate.withPermit {
                        runCatching { answerer.solve(q) }.fold(
                            onSuccess = { ai ->
                                if (ai.letters.isNotBlank()) {
                                    bank.put(q, ai.letters)
                                    QuestionSolve(q.qid, order, ai.letters, Source.AI, ai.confidence)
                                } else {
                                    // 模型返回了但提取不出答案（JSON 不合规 / 空 pick）
                                    QuestionSolve(
                                        q.qid, order, "", Source.UNANSWERED, 0f,
                                        error = "模型未给出有效答案（可能返回了空 pick 或非 JSON）",
                                    )
                                }
                            },
                            onFailure = { e ->
                                QuestionSolve(
                                    q.qid, order, "", Source.UNANSWERED, 0f,
                                    error = describeFailure(e),
                                )
                            },
                        )
                    }
                    onProgress(progress.incrementAndGet(), total, res)
                    res
                }
            }.awaitAll()
        }
        bank.save()
        val byQid = perQuestion.associateBy { it.qid }
        return session.questions.mapIndexedNotNull { idx, q ->
            byQid[q.qid]?.copy(order = idx + 1)
        }
    }

    /**
     * 显式提交并取分。调用方必须已经得到用户确认。
     * 未作答的题留空提交（学习通允许），但会在结果里如实统计。
     */
    suspend fun submitAndGrade(
        session: WorkSession,
        solved: List<QuestionSolve>,
    ): SolveResult {
        val answers = solved.filter { it.answered }.associate { it.qid to it.answer }
        val outcome = runCatching { api.submit(cookies, session, answers) }
            .getOrElse { WorkSubmitOutcome(false, it.message ?: "网络异常") }

        if (!outcome.ok) {
            return SolveResult(
                submitOk = false,
                /*
                 * 只显示服务端的 msg 是没法排障的（多数情况就是一句"作业提交失败！"）。
                 * 这里把 HTTP 码与服务端原文（截断）一并带出来，用户截图就能定位。
                 */
                message = buildString {
                    append(outcome.message.ifBlank { "服务端未返回成功" })
                    if (outcome.httpCode > 0) append("（HTTP ${outcome.httpCode}）")
                    val raw = outcome.raw.replace('\n', ' ').replace('\r', ' ').trim()
                    if (raw.isNotBlank()) append("\n服务端原文：").append(raw.take(220))
                },
                solved = solved,
                fullScore = session.fullScore,
            )
        }

        val graded = runCatching { api.fetchResult(cookies, session, outcome) }
            .getOrElse { WorkResult(fullScore = session.fullScore) }
        val wrongQids = graded.wrongQuestions.map { it.qid }.toSet()
        session.questions.filter { it.qid in wrongQids }.forEach { bank.markScoreRatio(it, 0f) }

        val merged = solved.map { s -> if (s.qid in wrongQids) s.copy(wrong = true) else s }
        return SolveResult(
            submitOk = true,
            message = graded.summary(),
            score = graded.totalScore,
            fullScore = graded.fullScore.ifBlank { session.fullScore },
            solved = merged,
            lowConfidence = merged.filter {
                it.source == Source.AI && it.confidence < config.lowConfidenceThreshold
            }.map { it.order },
            wrongQids = wrongQids,
        )
    }

    /**
     * 错题自愈：对错题 evict 缓存 → 重做 → 重新取页 → 只重算错题 → 再提交。
     * 每一轮都会返回新的结果，调用方取最后一轮。
     */
    suspend fun redoAndResubmit(
        session: WorkSession,
        previous: SolveResult,
        onSessionRefreshed: (WorkSession) -> Unit = {},
        onProgress: (Int, Int, QuestionSolve?) -> Unit = { _, _, _ -> },
    ): SolveResult {
        if (!config.allowAutoRedo) return previous
        if (previous.wrongQids.isEmpty()) return previous

        var sessionRef = session
        var last = previous
        var rounds = previous.redoRounds

        while (rounds < MAX_REDO_ROUNDS && last.wrongQids.isNotEmpty()) {
            sessionRef.questions.filter { it.qid in last.wrongQids }.forEach { bank.evict(it) }
            bank.save()

            val redoOk = runCatching { api.redo(cookies, sessionRef) }.getOrDefault(false)
            if (!redoOk) break
            rounds++

            // 重做后选项重新乱序 → 必须重新取页
            sessionRef = runCatching { api.openWork(cookies, sessionRef.taskUrl) }
                .getOrDefault(sessionRef)
            onSessionRefreshed(sessionRef)

            val redoSolved = solveAll(sessionRef, onlyQids = last.wrongQids, onProgress = onProgress)
            val merged = last.solved.associateBy { it.qid }.toMutableMap()
            redoSolved.forEach { merged[it.qid] = it }
            val ordered = sessionRef.questions.mapIndexedNotNull { idx, q ->
                merged[q.qid]?.copy(order = idx + 1)
            }
            last = submitAndGrade(sessionRef, ordered).copy(redoRounds = rounds)
        }
        return last
    }

    /**
     * 把异常翻译成人能看懂的原因。这是"失败要可见"的落点。
     *
     * 中转服务（one-api / new-api / 各类代理）最常见的失败形态是
     * **HTTP 200 + 业务错误体**，初版把它当成"空答案"吞掉，界面上只能看到
     * "模型未给出有效答案"，完全无法定位。现在这些服务商原文会被原样带到界面上。
     */
    private fun describeFailure(e: Throwable): String {
        val msg = e.message.orEmpty()
        return when {
            // 业务错误原文优先透传，别再套一层模糊描述
            msg.startsWith("题干图全部取不到") -> msg
            msg.startsWith("题干图取图失败") -> msg
            msg.startsWith("题干为空") -> msg
            msg.startsWith("服务端返回错误") -> msg
            msg.startsWith("响应缺少 choices") -> msg
            msg.startsWith("响应不是合法 JSON") -> msg
            msg.startsWith("模型返回无法解析为答案") -> msg
            msg.startsWith("模型表示无法读取图片") -> msg
            msg.startsWith("题干图片全部取图失败") -> msg
            msg.startsWith("模型输出被截断") -> msg
            msg.startsWith("模型没有返回答案内容") -> msg
            msg.contains("content_filter") -> msg
            msg.contains("401") -> "API Key 无效或被中转拒绝（401）"
            msg.contains("403") -> "无权访问该模型（403）"
            msg.contains("404") -> "Endpoint 路径或模型名不存在（404）"
            msg.contains("400") -> "请求被拒绝（400）：可能是该模型不支持图片输入，或图片过大"
            msg.contains("422") -> "图片 part 格式不被接受（422）"
            msg.contains("413") -> "请求体过大（413），可换更小的图片尺寸"
            msg.contains("429") -> "请求过于频繁被限流（429），把并发降到 1-2 再试"
            msg.contains("HTTP 5") -> "服务商异常（$msg），稍后重试"
            msg.contains("timeout", ignoreCase = true) -> "请求超时，检查网络或中转可用性"
            msg.contains("未配置") || msg.contains("isUsable") -> "AI 未配置"
            else -> msg.ifBlank { "未知错误：${e::class.simpleName}" }
        }
    }
}
