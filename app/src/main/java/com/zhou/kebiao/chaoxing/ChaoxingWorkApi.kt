package com.zhou.kebiao.chaoxing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl

/**
 * 学习通作业 / 章节测验答题 API（第二步：Api）。
 *
 * 复用 [ChaoxingApi] 的同一套 CookieJar（通过 [ChaoxingApi.workClient]），保证登录态一致，
 * 否则会出现 3004 / 被重定向到登录页。
 *
 * 边界：只做作业(addStudentWorkNew)与章节测验；不接考试域(exam-ans)。
 */
class ChaoxingWorkApi(private val api: ChaoxingApi = ChaoxingApi()) {

    companion object {
        private const val URL_SUBMIT = "https://mooc1.chaoxing.com/mooc-ans/work/addStudentWorkNew"
        private const val URL_REDO = "https://mooc1.chaoxing.com/mooc-ans/work/phone/redo"
        private const val REFERER_LIST = "https://mooc1.chaoxing.com/mooc2/work/list"
    }

    /**
     * 打开作业/测验详情页并解析。detailUrl 已带全签名（workId/answerId/enc），无需自行拼 enc。
     */
    suspend fun openWork(cookies: Map<String, String>, detailUrl: String): WorkSession =
        withContext(Dispatchers.IO) {
            if (cookies.isEmpty()) throw ChaoxingSessionExpiredException("尚未登录学习通")
            val client = api.workClient(cookies)
            val req = Request.Builder()
                .url(detailUrl)
                .header("User-Agent", ChaoxingApi.UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Referer", REFERER_LIST)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val html = resp.body?.string().orEmpty()
                if (ChaoxingParser.isLoginPage(finalUrl, html)) throw ChaoxingSessionExpiredException()
                ChaoxingWorkParser.parseSession(html, detailUrl)
            }
        }

    /**
     * 构造交卷表单（纯函数，便于 dry-run 打印、单测；不发起请求）。
     * answers: qid -> 提交值（单选=该题 data 字母；多选=data 字母升序拼接如 "ACD"；判断=true/false）。
     */
    fun buildSubmitForm(session: WorkSession, answers: Map<String, String>): LinkedHashMap<String, String> {
        val out = LinkedHashMap<String, String>()
        // 1) 页面全部 hidden（跳过会被下面动态覆盖的 answerwqbid / pyFlag，以及每题 answer*/answertype*）
        session.form.forEach { (k, v) ->
            if (k == "answerwqbid" || k == "pyFlag") return@forEach
            if (k.startsWith("answer") || k.startsWith("answertype")) return@forEach
            out[k] = v
        }
        // 2) 每题 answer{qid} / answertype{qid}
        session.questions.forEach { q ->
            out["answer${q.qid}"] = answers[q.qid].orEmpty()
            out["answertype${q.qid}"] = session.answerTypeFor(q)
        }
        // 3) 汇总字段
        out["answerwqbid"] = session.questions.joinToString(",") { it.qid } + ","
        out["pyFlag"] = ""
        return out
    }

    /**
     * 交卷。返回结构化结果（是否成功、服务端消息、可用的结果页地址、即时分数）。
     *
     * 原规格只返回 Boolean，导致 UI 拿不到分数、刷分闭环不成立；这里升级为 [WorkSubmitOutcome]。
     */
    suspend fun submit(
        cookies: Map<String, String>,
        session: WorkSession,
        answers: Map<String, String>,
    ): WorkSubmitOutcome = withContext(Dispatchers.IO) {
        if (cookies.isEmpty()) throw ChaoxingSessionExpiredException("尚未登录学习通")
        val client = api.workClient(cookies)
        val form = buildSubmitForm(session, answers)
        val body = FormBody.Builder().apply {
            form.forEach { (k, v) -> add(k, v) }
        }.build()
        val req = Request.Builder()
            .url(URL_SUBMIT)
            .header("User-Agent", ChaoxingApi.UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .header("X-Requested-With", "XMLHttpRequest")
            .header("Origin", "https://mooc1.chaoxing.com")
            .header("Referer", session.taskUrl)
            .post(body)
            .build()
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string().orEmpty()
            ChaoxingWorkResultParser.parseSubmitResponse(text)
        }
    }

    /**
     * 交卷后抓得分页并解析。
     *
     * 优先级：交卷响应里给的结果页地址 → 回退到重新 GET 原 detailUrl（多数作业交卷后该地址即结果页）。
     * 两者都拿不到分数时返回 hasScore=false 的空结果，由 UI 降级显示"已交卷"。
     */
    suspend fun fetchResult(
        cookies: Map<String, String>,
        session: WorkSession,
        submitOutcome: WorkSubmitOutcome? = null,
    ): WorkResult = withContext(Dispatchers.IO) {
        if (cookies.isEmpty()) throw ChaoxingSessionExpiredException("尚未登录学习通")
        // 交卷响应已直接带分数：先用它做兜底，但仍尝试抓结果页拿逐题对错
        val inlineScore = submitOutcome?.score?.takeIf { it.isNotBlank() }.orEmpty()
        val client = api.workClient(cookies)
        val candidates = buildList {
            submitOutcome?.resultUrl?.takeIf { it.startsWith("http") }?.let { add(it) }
            add(session.taskUrl)
        }
        for (url in candidates) {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ChaoxingApi.UA)
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("Referer", session.taskUrl)
                .get()
                .build()
            val parsed = client.newCall(req).execute().use { resp ->
                val finalUrl = resp.request.url.toString()
                val html = resp.body?.string().orEmpty()
                if (ChaoxingParser.isLoginPage(finalUrl, html)) throw ChaoxingSessionExpiredException()
                ChaoxingWorkResultParser.parseResultPage(html)
            }
            if (parsed.hasScore || parsed.gradedCount > 0) {
                return@withContext parsed.copy(
                    totalScore = parsed.totalScore.ifBlank { inlineScore },
                    fullScore = parsed.fullScore.ifBlank { session.fullScore },
                )
            }
        }
        // 全部候选都没解析到：用响应里的即时分数兜底，否则返回空结果由 UI 降级
        WorkResult(totalScore = inlineScore, fullScore = session.fullScore)
    }

    /**
     * 重做（刷分）。必须 GET + 三个头；用 POST 会返回"重做失败"。
     * 重做后选项会重新乱序，需重新 openWork 取新页面再答，旧答案字母不可复用。
     */
    suspend fun redo(cookies: Map<String, String>, session: WorkSession): Boolean =
        withContext(Dispatchers.IO) {
            if (cookies.isEmpty()) throw ChaoxingSessionExpiredException("尚未登录学习通")
            val client = api.workClient(cookies)
            val url = URL_REDO.toHttpUrl().newBuilder()
                .addQueryParameter("courseId", session.courseId)
                .addQueryParameter("classId", session.classId)
                .addQueryParameter("cpi", session.cpi)
                .addQueryParameter("workId", session.workId)
                .addQueryParameter("workAnswerId", session.answerId)
                .build()
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", ChaoxingApi.UA)
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Origin", "https://mooc1.chaoxing.com")
                .header("Referer", session.taskUrl)
                .get()
                .build()
            client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                text.contains("\"status\":1") || text.contains("\"status\": 1")
            }
        }
}
