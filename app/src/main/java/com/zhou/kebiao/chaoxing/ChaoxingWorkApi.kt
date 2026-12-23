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

        /**
         * 两次尝试：
         *  1) 页面全部隐藏字段 + 答案（原样照搬表单，通常能成功）
         *  2) 失败后改用「最小字段集」重试 —— 只发两条开源实现都发的字段，
         *     并去掉页面里可能与本次提交不匹配的上传/校验令牌
         *     （uploadTimeStamp / uploadEnc / matchEnc / standardEnc / cfid 等）。
         *
         * 为什么要有第 2 次：服务端对"参数不匹配"只回一句"作业提交失败！"，
         * 没有任何字段级提示。第一次失败说明没交上去，重试不会造成重复提交。
         */
        fun post(form: Map<String, String>): WorkSubmitOutcome {
            val body = FormBody.Builder().apply {
                form.forEach { (k, v) -> add(k, v) }
            }.build()
            val req = Request.Builder()
                .url(URL_SUBMIT)
                .header("User-Agent", ChaoxingApi.UA)
                .header("Accept", "application/json, text/javascript, */*; q=0.01")
                .header("Accept-Language", "zh-CN,zh;q=0.9")
                .header("X-Requested-With", "XMLHttpRequest")
                .header("Origin", "https://mooc1.chaoxing.com")
                .header("Referer", session.taskUrl)
                .post(body)
                .build()
            return client.newCall(req).execute().use { resp ->
                val text = resp.body?.string().orEmpty()
                android.util.Log.d(
                    "ChaoxingWorkSubmit",
                    "submit http=${resp.code} fields=${form.size} body=${text.take(400)}",
                )
                ChaoxingWorkResultParser.parseSubmitResponse(text, resp.code)
            }
        }

        val first = post(buildSubmitForm(session, answers))
        if (first.ok) return@withContext first

        // 已经明确是"已提交/次数用尽"之类的业务拒绝时，再试也没意义
        val refuseRetry = listOf("已提交", "已经提交", "次数", "截止", "未开始", "已结束")
            .any { first.message.contains(it) }
        if (refuseRetry) return@withContext first

        val second = post(buildMinimalSubmitForm(session, answers))
        if (second.ok) return@withContext second
        // 两次都失败：把两边的原文都带回去，便于定位
        second.copy(
            message = listOf(first.message, second.message)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" / ")
                .ifBlank { "服务端未返回成功" },
            raw = "①${first.raw}\n②${second.raw}",
        )
    }

    /**
     * 最小字段集（对齐 yatori-go-core / Samueli924/chaoxing 两套可运行实现）。
     *
     * 刻意**不**发送页面里的 uploadTimeStamp / uploadEnc / matchEnc / standardEnc /
     * cfid / mooc2 / limitWorkSubmitTimes：这些是上传附件与页面校验用的令牌，
     * 用旧页面抓到的值提交有可能让服务端整体判失败。
     */
    fun buildMinimalSubmitForm(
        session: WorkSession,
        answers: Map<String, String>,
    ): LinkedHashMap<String, String> {
        val f = session.form
        val out = LinkedHashMap<String, String>()
        out["pyFlag"] = ""
        out["courseId"] = f["courseId"].orEmpty()
        out["classId"] = f["classId"].orEmpty()
        out["api"] = f["api"].orEmpty().ifBlank { "1" }
        out["workAnswerId"] = f["workAnswerId"].orEmpty()
        // 两条参考实现都会带 answerId；页面若未提供，用 workAnswerId 兜底
        out["answerId"] = f["answerId"]?.takeIf { it.isNotBlank() }
            ?: f["workAnswerId"].orEmpty()
        out["totalQuestionNum"] = f["totalQuestionNum"].orEmpty()
        out["fullScore"] = f["fullScore"].orEmpty().ifBlank { "100.0" }
        out["knowledgeid"] = f["knowledgeid"].orEmpty().ifBlank { "0" }
        out["oldSchoolId"] = f["oldSchoolId"].orEmpty()
        out["oldWorkId"] = f["oldWorkId"].orEmpty()
        out["jobid"] = f["jobid"].orEmpty()
        out["workRelationId"] = f["workRelationId"].orEmpty()
        out["enc"] = f["enc"].orEmpty()
        out["enc_work"] = f["enc_work"].orEmpty()
        out["userId"] = f["userId"].orEmpty()
        out["cpi"] = f["cpi"].orEmpty()
        out["workTimesEnc"] = f["workTimesEnc"].orEmpty()
        // randomOptions 固定 false：参考实现用 data 字母提交答案，这里保持一致
        out["randomOptions"] = "false"
        out["isAccessibleCustomFid"] = f["isAccessibleCustomFid"].orEmpty().ifBlank { "0" }
        session.questions.forEach { q ->
            out["answer${q.qid}"] = answers[q.qid].orEmpty()
            out["answertype${q.qid}"] = session.answerTypeFor(q)
        }
        out["answerwqbid"] = session.questions.joinToString(",") { it.qid } + ","
        return out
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
