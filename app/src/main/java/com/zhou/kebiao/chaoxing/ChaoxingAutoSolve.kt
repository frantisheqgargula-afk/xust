package com.zhou.kebiao.chaoxing

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/**
 * 自动答题编排（第八步）。
 *
 * 流程：缓存命中 → 否则并发问模型 → 映射回 data 字母 → 提交 → 取分 → 错题自愈（最多 2 轮）。
 *
 * 与规格的差异（修 bug）：
 * 1. 规格在 `launch{}` 里直接写 `mutableMapOf/mutableListOf`，多线程无保护 → 数据竞争。
 *    这里改用 `async{}` + `awaitAll()` 收集，最后由单线程汇总写入。
 * 2. 「只对错题重新推理」需要上一轮结果，规格的 `SolveResult` 没带这些信息；
 *    这里显式把 `wrongQids` 传进去做下一轮。
 * 3. 空答兜底 `defaultPick` 用于**避免整份作业因个别题失败而提交失败**，但会在结果里标注。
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

    /** 单题求解来源，用于结果面板展示 */
    enum class Source { CACHE, AI, FALLBACK, FAILED }

    data class QuestionSolve(
        val qid: String,
        val order: Int,
        val answer: String,
        val source: Source,
        val confidence: Float = 0f,
        val wrong: Boolean = false,
    )

    data class SolveResult(
        val submitOk: Boolean,
        val message: String = "",
        val score: String = "",
        val fullScore: String = "",
        val solved: List<QuestionSolve> = emptyList(),
        val lowConfidence: List<Int> = emptyList(),
        val failedCount: Int = 0,
        val redoRounds: Int = 0,
        val wrongQids: Set<String> = emptySet(),
    ) {
        val wrongCount: Int get() = solved.count { it.wrong }
        val totalCount: Int get() = solved.size
    }

    /**
     * 主入口：全自动跑完一份作业。
     * @param onProgress 进度回调（已完成题数, 总题数, 当前题序号）
     * @param shouldRedo 是否允许自动重做（受设置开关控制，且作业必须支持重做）
     */
    suspend fun autoSolve(
        session: WorkSession,
        onProgress: (done: Int, total: Int, current: QuestionSolve?) -> Unit = { _, _, _ -> },
        shouldRedo: Boolean = config.allowAutoRedo,
    ): SolveResult {
        var sessionRef = session
        var solved = solveRound(sessionRef, onlyQids = null, onProgress)
        var outcome = submitAndFetch(sessionRef, solved)
        var redoRounds = 0

        // 错题自愈：删除错误缓存 → 重做 → 只对错题重新推理
        while (
            shouldRedo && redoRounds < MAX_REDO_ROUNDS &&
            outcome.wrongQids.isNotEmpty() && config.isUsable
        ) {
            // 1) 淘汰错误缓存，下一轮必然重新问模型
            sessionRef.questions
                .filter { it.qid in outcome.wrongQids }
                .forEach { bank.evict(it) }
            bank.save()

            // 2) 重做（失败就停，不要空转）
            val redoOk = runCatching { api.redo(cookies, sessionRef) }.getOrDefault(false)
            if (!redoOk) break
            redoRounds++

            // 3) 重做后选项重新乱序 → 必须重新取页
            sessionRef = runCatching { api.openWork(cookies, sessionRef.taskUrl) }
                .getOrDefault(sessionRef)

            val redoSolved = solveRound(sessionRef, onlyQids = outcome.wrongQids, onProgress)
            // 本轮只重算错题，其余沿用上轮答案
            val merged = solved.associateBy { it.qid }.toMutableMap()
            redoSolved.forEach { merged[it.qid] = it }
            solved = sessionRef.questions.mapIndexedNotNull { idx, q ->
                merged[q.qid]?.copy(order = idx + 1)
            }
            outcome = submitAndFetch(sessionRef, solved, redoRounds = redoRounds)
        }

        return outcome.copy(redoRounds = redoRounds)
    }

    /** 跑一轮求解：缓存优先，未命中并发问模型，最后映射成提交值。 */
    private suspend fun solveRound(
        session: WorkSession,
        onlyQids: Set<String>?,
        onProgress: (Int, Int, QuestionSolve?) -> Unit,
    ): List<QuestionSolve> {
        val targets = session.questions.withIndex()
            .filter { onlyQids == null || it.value.qid in onlyQids }
        val total = session.questions.size
        val gate = Semaphore(config.concurrency.coerceIn(1, AiConfig.MAX_CONCURRENCY))
        val answerer = ChaoxingAiAnswerer(config, cookies)
        // 并发计数必须原子，否则 ++done 会丢计数/重复上报
        val progress = java.util.concurrent.atomic.AtomicInteger(0)

        val perQuestion: List<QuestionSolve> = coroutineScope {
            targets.map { indexed ->
                async {
                    val q = indexed.value
                    val order = indexed.index + 1

                    // 1) 缓存命中：0 成本
                    val cached = bank.get(q)
                    if (cached != null && cached.letters.isNotBlank()) {
                        val res = QuestionSolve(q.qid, order, cached.letters, Source.CACHE)
                        onProgress(progress.incrementAndGet(), total, res)
                        return@async res
                    }

                    // 2) 问模型（并发受限）
                    val ai = gate.withPermit {
                        runCatching { answerer.solve(q) }
                            .getOrElse { AiAnswer("", 0f) }
                    }

                    val res = when {
                        ai.letters.isNotBlank() -> {
                            bank.put(q, ai.letters)
                            QuestionSolve(q.qid, order, ai.letters, Source.AI, ai.confidence)
                        }
                        // 3) 兜底：宁可填一个确定值，也不要因为空答让整卷提交失败
                        else -> QuestionSolve(q.qid, order, defaultPick(q), Source.FALLBACK)
                    }
                    onProgress(progress.incrementAndGet(), total, res)
                    res
                }
            }.awaitAll()
        }
        bank.save()
        // 恢复到试卷原始顺序，保证 answerwqbid 与题号一致
        val byQid = perQuestion.associateBy { it.qid }
        return session.questions.mapIndexedNotNull { idx, q ->
            byQid[q.qid]?.copy(order = idx + 1)
        }
    }

    private suspend fun submitAndFetch(
        session: WorkSession,
        solved: List<QuestionSolve>,
        redoRounds: Int = 0,
    ): SolveResult {
        val answers = solved.filter { it.answer.isNotBlank() }.associate { it.qid to it.answer }
        val outcome = runCatching { api.submit(cookies, session, answers) }
            .getOrElse { WorkSubmitOutcome(false, it.message ?: "网络异常") }

        if (!outcome.ok) {
            return SolveResult(
                submitOk = false,
                message = outcome.message,
                solved = solved,
                failedCount = solved.count { it.source == Source.FALLBACK },
                redoRounds = redoRounds,
            )
        }

        val graded = runCatching { api.fetchResult(cookies, session, outcome) }
            .getOrElse { WorkResult(fullScore = session.fullScore) }

        val wrongQids = graded.wrongQuestions.map { it.qid }.toSet()
        // 错题的缓存标记为得分率 0，便于后续淘汰；答案内容不动（下一轮会先 evict）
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
            failedCount = merged.count { it.source == Source.FALLBACK },
            redoRounds = redoRounds,
            wrongQids = wrongQids,
        )
    }

    /**
     * 兜底答案：单选取 data 最小字母、多选取全部 data 字母、判断取 true。
     * 学习通允许空答提交，但空答会让该题必错且部分版本报错，所以给一个确定值更稳。
     */
    fun defaultPick(q: WorkQuestion): String {
        val sorted = q.sortedOptionsByData()
        if (sorted.isEmpty()) return ""
        return when (q.typeCode) {
            1 -> sorted.joinToString("") { it.data }
            3 -> "true"
            else -> sorted.first().data
        }
    }
}