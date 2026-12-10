package com.zhou.kebiao.chaoxing

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.FormBody
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class ChaoxingSessionExpiredException(message: String = "学习通登录态已过期，请重新登录") :
    IllegalStateException(message)

data class ChaoxingLoginOutcome(
    val ok: Boolean,
    val message: String,
    val cookies: Map<String, String> = emptyMap(),
)

data class ChaoxingSyncResult(
    val state: ChaoxingSavedState,
    val summary: String,
    val partialErrors: List<String> = emptyList(),
)

/**
 * 超星学习通只读 HTTP 客户端（参考 MIT 项目 DanMo661/xuexitong-cli）。
 * - 严格只读查询：课程、作业 DDL、章节任务点、在线考试与通知。
 * - 分域名隔离 JSESSIONID / route 等站点会话，防止跨子域 Cookie 相互覆盖导致二次刷新失效。
 * - 双源融合识别课程名（backclazzdata JSON + courselistdata HTML + 课程页兜底）。
 */
class ChaoxingApi {
    companion object {
        internal const val UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/118.0.0.0 Safari/537.36"

        const val URL_LOGIN_PAGE =
            "https://passport2.chaoxing.com/login?fid=&newversion=true&refer=https%3A%2F%2Fi.chaoxing.com"
        private const val URL_LOGIN = "https://passport2.chaoxing.com/fanyalogin"
        private const val URL_BASE = "https://i.chaoxing.com/base"
        private const val URL_BACKCLAZZ = "https://mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1"
        private const val URL_COURSELIST = "https://mooc2-ans.chaoxing.com/mooc2-ans/visit/courselistdata"
        private const val URL_STUMIDDLE = "https://mooc1.chaoxing.com/visit/stucoursemiddle"
        private const val URL_WORKLIST = "https://mooc1.chaoxing.com/mooc2/work/list"
        private const val URL_CHAPTER = "https://mooc2-ans.chaoxing.com/mooc2-ans/mycourse/studentcourse"
        private const val URL_EXAMLIST = "https://mooc1-api.chaoxing.com/exam-ans/exam/test/examcode/examlist"
        private const val URL_NOTICELIST = "https://notice.chaoxing.com/pc/notice/getNoticeList"

        /**
         * 仅在单个子域内有效的会话/负载均衡 Cookie；绝不能跨子域共享或覆盖持久化登录态，
         * 否则 notice.chaoxing.com / mooc1-api 的 JSESSIONID/route 会破坏 mooc2-ans 章节页鉴权。
         */
        val HOST_SCOPED_COOKIES = setOf(
            "JSESSIONID",
            "route",
            "SERVERID",
            "SESSION",
            "remember_student",
        )

        val COOKIE_DOMAINS = listOf(
            "https://i.chaoxing.com",
            "https://passport2.chaoxing.com",
            "https://mooc1.chaoxing.com",
            "https://mooc2-ans.chaoxing.com",
            "https://mooc1-api.chaoxing.com",
            "https://notice.chaoxing.com",
        )

        fun filterPersistableCookies(raw: Map<String, String>): Map<String, String> =
            raw.filterKeys { key -> HOST_SCOPED_COOKIES.none { it.equals(key, ignoreCase = true) } }
    }

    /**
     * 共享 SSO 认证 Cookie + 按 host 隔离的临时会话 CookieJar。
     */
    private class ScopedChaoxingCookieJar(initialAuthCookies: Map<String, String>) : CookieJar {
        val sharedAuth = ConcurrentHashMap<String, String>(filterPersistableCookies(initialAuthCookies))
        private val hostScoped = ConcurrentHashMap<String, ConcurrentHashMap<String, String>>()

        private fun isHostOnly(cookie: Cookie): Boolean {
            if (HOST_SCOPED_COOKIES.any { it.equals(cookie.name, ignoreCase = true) }) return true
            return cookie.hostOnly
        }

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
            val host = url.host.lowercase()
            for (c in cookies) {
                if (c.value.isEmpty()) continue
                if (isHostOnly(c)) {
                    hostScoped.computeIfAbsent(host) { ConcurrentHashMap() }[c.name] = c.value
                } else {
                    sharedAuth[c.name] = c.value
                }
            }
        }

        override fun loadForRequest(url: HttpUrl): List<Cookie> {
            val host = url.host.lowercase()
            val merged = LinkedHashMap<String, String>(sharedAuth)
            hostScoped[host]?.let { merged.putAll(it) }
            return merged.entries.mapNotNull { (name, value) ->
                runCatching {
                    Cookie.Builder()
                        .name(name)
                        .value(value)
                        .domain(host)
                        .path("/")
                        .build()
                }.getOrNull()
            }
        }
    }

    private fun buildClient(jar: ScopedChaoxingCookieJar): OkHttpClient =
        OkHttpClient.Builder()
            .cookieJar(jar)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(22, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

    /**
     * 作业 / 章节测验答题复用同一个 CookieJar（登录态一致，避免 3004/登录页）。
     * 注意：本类无成员状态，Cookie 必须由调用方传入（来自 ChaoxingSavedState.cookies）。
     * 这不是规格里"buildClient(jar)"那种写法——原写法引用的是局部变量 jar，类里并不存在，会编译失败。
     */
    internal fun workClient(cookies: Map<String, String>): OkHttpClient =
        buildClient(ScopedChaoxingCookieJar(cookies))

    private fun executeGet(
        client: OkHttpClient,
        url: HttpUrl,
        referer: String? = null,
    ): Pair<String, String> {
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .get()
        if (!referer.isNullOrBlank()) {
            builder.header("Referer", referer)
        }
        client.newCall(builder.build()).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            val body = resp.body?.string().orEmpty()
            return finalUrl to body
        }
    }

    private fun executePost(
        client: OkHttpClient,
        url: String,
        form: Map<String, String>,
        referer: String? = null,
    ): Pair<String, String> {
        val fb = FormBody.Builder()
        form.forEach { (k, v) -> fb.add(k, v) }
        val builder = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept-Language", "zh-CN,zh;q=0.9")
            .post(fb.build())
        if (!referer.isNullOrBlank()) {
            builder.header("Referer", referer)
        }
        client.newCall(builder.build()).execute().use { resp ->
            val finalUrl = resp.request.url.toString()
            val body = resp.body?.string().orEmpty()
            return finalUrl to body
        }
    }

    /**
     * 手机号 + 密码直登（不保存明文密码，仅保存跨子域认证 Cookie；若触发滑块/风控则提示改用网页登录）。
     */
    suspend fun loginByPassword(phone: String, password: String): ChaoxingLoginOutcome =
        withContext(Dispatchers.IO) {
            val cleanPhone = phone.trim()
            if (cleanPhone.isBlank() || password.isBlank()) {
                return@withContext ChaoxingLoginOutcome(false, "请输入手机号和密码")
            }
            val jar = ScopedChaoxingCookieJar(emptyMap())
            val client = buildClient(jar)
            runCatching {
                val (_, body) = executePost(
                    client,
                    URL_LOGIN,
                    mapOf(
                        "fid" to "-1",
                        "uname" to ChaoxingParser.aesEncrypt(cleanPhone),
                        "password" to ChaoxingParser.aesEncrypt(password),
                        "refer" to "https%3A%2F%2Fi.chaoxing.com",
                        "t" to "true",
                        "forbidotherlogin" to "0",
                        "validate" to "",
                        "doubleFactorLogin" to "0",
                        "independentId" to "0",
                    ),
                )
                val obj = ChaoxingJson.parseToJsonElement(body).jsonObject
                val ok = (obj["status"] as? JsonPrimitive)?.booleanOrNull == true
                val msg = (obj["msg2"] as? JsonPrimitive)?.contentOrNull
                    ?: (obj["msg"] as? JsonPrimitive)?.contentOrNull
                    ?: if (ok) "登录成功" else "登录失败，请检查密码或改用网页登录（支持滑块验证码）"
                val authCookies = jar.sharedAuth.toMap()
                if (ok && authCookies.isNotEmpty()) {
                    ChaoxingLoginOutcome(true, "登录成功", authCookies)
                } else {
                    ChaoxingLoginOutcome(false, msg)
                }
            }.getOrElse { e ->
                ChaoxingLoginOutcome(false, "网络异常：${e.message ?: "请稍后重试"}")
            }
        }

    /**
     * 全量只读同步：个人资料 + 双源课程识别 + 跨课程作业 DDL + 章节任务点 + 学习通考试 + 通知。
     */
    suspend fun syncAll(
        currentState: ChaoxingSavedState,
        onProgress: (String) -> Unit = {},
    ): ChaoxingSyncResult = withContext(Dispatchers.IO) {
        if (currentState.cookies.isEmpty()) {
            throw ChaoxingSessionExpiredException("尚未登录学习通")
        }

        val jar = ScopedChaoxingCookieJar(currentState.cookies)
        val client = buildClient(jar)

        onProgress("正在验证学习通登录状态…")
        val (baseFinalUrl, baseHtml) = executeGet(client, URL_BASE.toHttpUrl())
        if (ChaoxingParser.isLoginPage(baseFinalUrl, baseHtml)) {
            throw ChaoxingSessionExpiredException("学习通登录态已失效，请重新登录")
        }
        val profile = ChaoxingParser.parseProfile(baseHtml)
        val fid = profile.fid.ifBlank { "427" }

        onProgress("正在获取学习通课程列表…")
        val (htmlCourses, jsonCourses) = coroutineScope {
            val htmlJob = async {
                val courseUrl = URL_COURSELIST.toHttpUrl().newBuilder()
                    .addQueryParameter("courseType", "1")
                    .addQueryParameter("courseFid", fid)
                    .addQueryParameter("courseTeacherid", "0")
                    .addQueryParameter("courseOrderBy", "0")
                    .build()
                val (cFinalUrl, courseHtml) = executeGet(client, courseUrl, referer = URL_BASE)
                if (ChaoxingParser.isLoginPage(cFinalUrl, courseHtml)) {
                    throw ChaoxingSessionExpiredException("学习通会话已过期，请重新登录")
                }
                ChaoxingParser.parseCourses(courseHtml)
            }
            val jsonJob = async {
                runCatching {
                    val (_, backJson) = executeGet(client, URL_BACKCLAZZ.toHttpUrl(), referer = URL_BASE)
                    ChaoxingParser.parseBackClazzDataJson(backJson)
                }.getOrDefault(emptyList())
            }
            htmlJob.await() to jsonJob.await()
        }

        val mergedRawCourses = mergeCoursesFromSources(htmlCourses, jsonCourses)
        val prevMap = currentState.courses.associateBy { it.key }
        val initialCourses = mergedRawCourses.map { c ->
            val prev = prevMap[c.key]
            val hidden = prev?.hidden ?: c.ended
            val resolvedName = when {
                !isPlaceholderName(c.name) -> c.name
                prev != null && !isPlaceholderName(prev.name) -> prev.name
                else -> c.name
            }
            // 保留已缓存的作业/任务点进度：关闭监控或单次章节瞬时失败时不会把已有数据抹成「—」
            c.copy(
                name = resolvedName,
                teacher = c.teacher.ifBlank { prev?.teacher.orEmpty() },
                hidden = hidden,
                hwDone = prev?.hwDone,
                hwTotal = prev?.hwTotal,
                taskDone = prev?.taskDone,
                taskTotal = prev?.taskTotal,
                pendingSections = prev?.pendingSections.orEmpty(),
            )
        }

        val monitored = initialCourses.filterNot { it.hidden }
        val today = LocalDate.now()
        val now = LocalDateTime.now()
        val semaphore = Semaphore(3)
        val partialErrors = mutableListOf<String>()

        onProgress("正在并行扫描 ${monitored.size} 门课程作业、任务点、考试与通知…")
        val (scannedResults, exams, notices) = coroutineScope {
            val examsJob = async {
                runCatching {
                    val (_, exHtml) = executeGet(client, URL_EXAMLIST.toHttpUrl(), referer = URL_BASE)
                    ChaoxingParser.parseExamRows(exHtml)
                }.getOrDefault(currentState.exams)
            }
            val noticesJob = async {
                runCatching { fetchRecentNotices(client) }.getOrDefault(currentState.notices)
            }
            val courseJobs = monitored.map { course ->
                async {
                    semaphore.withPermit {
                        scanSingleCourse(client, course, today)
                    }
                }
            }
            Triple(courseJobs.awaitAll(), examsJob.await(), noticesJob.await())
        }

        val scannedMap = scannedResults.associateBy { it.first.key }
        val updatedCourses = initialCourses.map { c ->
            scannedMap[c.key]?.first ?: c
        }
        val allHomeworks = mutableListOf<ChaoxingHomework>()
        scannedResults.forEach { (updatedCourse, hws) ->
            allHomeworks += hws
            if (updatedCourse.syncError.isNotBlank()) {
                partialErrors += "${updatedCourse.name}：${updatedCourse.syncError}"
            }
        }

        val sortedHomeworks = ChaoxingParser.sortHomeworksByUrgency(allHomeworks, now)
        val updatedAt = now.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))

        val nextState = currentState.copy(
            cookies = jar.sharedAuth.toMap(),
            profile = profile,
            courses = updatedCourses,
            homeworks = sortedHomeworks,
            exams = exams,
            notices = notices,
            updatedAt = updatedAt,
        )

        val pendingCount = sortedHomeworks.count { it.isPending }
        val taskRem = nextState.totalPendingTaskPoints
        val summary = "同步完成：${monitored.size} 门课程 · $pendingCount 项待交作业 · $taskRem 个未完成任务点"
        ChaoxingSyncResult(state = nextState, summary = summary, partialErrors = partialErrors)
    }

    /**
     * 快速单课同步：当用户把某门课程的监控开关从「关闭」重新打开时立即拉取该课的作业与任务点，
     * 无需等待全量同步，也不会丢失其他课程已有数据。
     */
    suspend fun syncSingleCourseIntoState(
        currentState: ChaoxingSavedState,
        targetCourse: ChaoxingCourse,
    ): ChaoxingSavedState = withContext(Dispatchers.IO) {
        if (currentState.cookies.isEmpty()) {
            throw ChaoxingSessionExpiredException("尚未登录学习通")
        }
        val jar = ScopedChaoxingCookieJar(currentState.cookies)
        val client = buildClient(jar)
        val today = LocalDate.now()
        val now = LocalDateTime.now()

        val (updatedCourse, newHws) = scanSingleCourse(client, targetCourse.copy(hidden = false), today)
        val updatedCourses = currentState.courses.map { c ->
            if (c.key == updatedCourse.key) updatedCourse else c
        }
        val otherHws = currentState.homeworks.filterNot { it.courseId == updatedCourse.courseId }
        val sortedHomeworks = ChaoxingParser.sortHomeworksByUrgency(otherHws + newHws, now)

        currentState.copy(
            cookies = jar.sharedAuth.toMap(),
            courses = updatedCourses,
            homeworks = sortedHomeworks,
            updatedAt = now.format(DateTimeFormatter.ofPattern("MM-dd HH:mm")),
        )
    }

    private fun mergeCoursesFromSources(
        htmlCourses: List<ChaoxingCourse>,
        jsonCourses: List<ChaoxingCourse>,
    ): List<ChaoxingCourse> {
        if (jsonCourses.isEmpty()) return htmlCourses
        if (htmlCourses.isEmpty()) return jsonCourses

        val jsonByKey = jsonCourses.associateBy { it.key }
        val out = mutableListOf<ChaoxingCourse>()
        val seen = mutableSetOf<String>()

        for (hc in htmlCourses) {
            seen += hc.key
            val jc = jsonByKey[hc.key]
            out += if (jc != null) {
                hc.copy(
                    name = jc.name.takeUnless(::isPlaceholderName) ?: hc.name,
                    teacher = hc.teacher.ifBlank { jc.teacher },
                    cpi = hc.cpi.ifBlank { jc.cpi },
                    ended = hc.ended || jc.ended,
                )
            } else {
                hc
            }
        }
        for (jc in jsonCourses) {
            if (seen.add(jc.key) && jc.cpi.isNotBlank()) {
                out += jc
            }
        }
        return out
    }

    private fun isPlaceholderName(name: String): Boolean =
        name.isBlank() || name.startsWith("未命名课程(") || name == "?"

    private fun scanSingleCourse(
        client: OkHttpClient,
        course: ChaoxingCourse,
        today: LocalDate,
    ): Pair<ChaoxingCourse, List<ChaoxingHomework>> {
        return runCatching {
            val midUrl = URL_STUMIDDLE.toHttpUrl().newBuilder()
                .addQueryParameter("courseid", course.courseId)
                .addQueryParameter("clazzid", course.clazzId)
                .addQueryParameter("cpi", course.cpi)
                .addQueryParameter("ismooc2", "1")
                .addQueryParameter("v", "2")
                .build()
            val (midFinalUrl, midHtml) = executeGet(client, midUrl, referer = URL_BASE)
            if (ChaoxingParser.isLoginPage(midFinalUrl, midHtml)) {
                throw ChaoxingSessionExpiredException()
            }

            // 如果列表页依然没拿到课程名，用中转页标题兜底
            var resolvedCourse = course
            if (isPlaceholderName(resolvedCourse.name)) {
                ChaoxingParser.extractCourseNameFromPage(midHtml)?.let { extracted ->
                    resolvedCourse = resolvedCourse.copy(name = extracted)
                }
            }

            val workEnc = ChaoxingParser.hiddenValue(midHtml, "workEnc")
            val openc = ChaoxingParser.hiddenValue(midHtml, "openc")
            val pageEnc = ChaoxingParser.hiddenValue(midHtml, "enc")

            // 1. 作业列表 + 待交作业详情（取精准截止时间）
            var hwProgress: Pair<Int, Int>? = null
            val hwItems = mutableListOf<ChaoxingHomework>()
            if (workEnc.isNotBlank()) {
                val workUrl = URL_WORKLIST.toHttpUrl().newBuilder()
                    .addQueryParameter("courseId", resolvedCourse.courseId)
                    .addQueryParameter("classId", resolvedCourse.clazzId)
                    .addQueryParameter("cpi", resolvedCourse.cpi)
                    .addQueryParameter("ut", "s")
                    .addQueryParameter("openc", openc)
                    .addQueryParameter("enc", workEnc)
                    .addQueryParameter("t", System.currentTimeMillis().toString())
                    .addQueryParameter("stuenc", pageEnc)
                    .addQueryParameter("isdisplaytable", "2")
                    .build()
                val (_, workHtml) = executeGet(client, workUrl, referer = midFinalUrl)
                if (!workHtml.contains("没有此页面访问权限")) {
                    val (prog, parsedList) = ChaoxingParser.parseHomeworkList(workHtml, resolvedCourse)
                    hwProgress = prog
                    for (item in parsedList) {
                        if (item.isPending && item.detailUrl.startsWith("http")) {
                            val enriched = runCatching {
                                val (_, detailHtml) = executeGet(
                                    client,
                                    item.detailUrl.toHttpUrl(),
                                    referer = workUrl.toString(),
                                )
                                val detail = ChaoxingParser.parseHomeworkDetail(detailHtml)
                                val dt = ChaoxingParser.nearestDateTimeFor(detail.deadline, today)
                                item.copy(
                                    title = detail.title?.takeIf { it.isNotBlank() } ?: item.title,
                                    deadlineText = detail.deadline ?: item.deadlineText,
                                    deadlineIso = dt?.toString().orEmpty(),
                                    startTimeText = detail.startTime.orEmpty(),
                                    score = detail.score.orEmpty(),
                                    questionCount = detail.questionCount,
                                    fullScore = detail.fullScore,
                                )
                            }.getOrDefault(item)
                            hwItems += enriched
                        } else {
                            hwItems += item
                        }
                    }
                }
            }

            // 2. 章节未完成任务点统计（先检查 midHtml 是否已直接落地在章节页，否则带 Referer 拉 studentcourse）
            var chapterProgress = ChaoxingParser.parseChapterProgress(midHtml)
            var chapterFetchedOk = chapterProgress.total != null
            if (!chapterFetchedOk && pageEnc.isNotBlank()) {
                val chapterUrl = URL_CHAPTER.toHttpUrl().newBuilder()
                    .addQueryParameter("courseid", resolvedCourse.courseId)
                    .addQueryParameter("clazzid", resolvedCourse.clazzId)
                    .addQueryParameter("cpi", resolvedCourse.cpi)
                    .addQueryParameter("enc", pageEnc)
                    .addQueryParameter("openc", openc)
                    .addQueryParameter("fromMiddle", "1")
                    .addQueryParameter("ut", "s")
                    .addQueryParameter("t", System.currentTimeMillis().toString())
                    .build()
                runCatching {
                    val (_, chHtml) = executeGet(client, chapterUrl, referer = midFinalUrl)
                    if (!chHtml.contains("没有此页面访问权限")) {
                        if (isPlaceholderName(resolvedCourse.name)) {
                            ChaoxingParser.extractCourseNameFromPage(chHtml)?.let { extracted ->
                                resolvedCourse = resolvedCourse.copy(name = extracted)
                            }
                        }
                        val parsed = ChaoxingParser.parseChapterProgress(chHtml)
                        if (parsed.total != null || parsed.pendingSections.isNotEmpty()) {
                            chapterProgress = parsed
                            chapterFetchedOk = true
                        }
                    }
                }
            }

            // 若章节页本次解析成功则更新；若瞬时失败则保留之前成功同步过的任务点进度，避免刷新后突然变空
            val updated = resolvedCourse.copy(
                hwDone = hwProgress?.first ?: resolvedCourse.hwDone,
                hwTotal = hwProgress?.second ?: resolvedCourse.hwTotal,
                taskDone = if (chapterFetchedOk) chapterProgress.done else resolvedCourse.taskDone,
                taskTotal = if (chapterFetchedOk) chapterProgress.total else resolvedCourse.taskTotal,
                pendingSections = if (chapterFetchedOk) {
                    chapterProgress.pendingSections
                } else {
                    resolvedCourse.pendingSections
                },
                syncError = "",
            )
            // 如果在扫章节页时才兜底解析出真名，同步修正该课作业上的 courseName
            val finalHws = hwItems.map { hw ->
                if (hw.courseName != updated.name) hw.copy(courseName = updated.name) else hw
            }
            updated to finalHws
        }.getOrElse { e ->
            if (e is ChaoxingSessionExpiredException) throw e
            course.copy(syncError = (e.message ?: "同步失败").take(40)) to emptyList()
        }
    }

    private fun fetchRecentNotices(client: OkHttpClient): List<ChaoxingNotice> {
        val all = mutableListOf<ChaoxingNotice>()
        var lastId = ""
        for (page in 0 until 2) {
            val (_, jsonStr) = executePost(
                client,
                URL_NOTICELIST,
                mapOf(
                    "type" to "0",
                    "notice_type" to "0",
                    "lastValue" to lastId,
                    "sort" to "0",
                    "folderUUID" to "",
                    "kw" to "",
                    "startTime" to "",
                    "endTime" to "",
                    "gKw" to "",
                    "gName" to "",
                    "year" to "",
                    "tag" to "",
                    "fidsCode" to "",
                    "filterSenderPuids" to "",
                    "filterTags" to "",
                ),
                referer = "https://notice.chaoxing.com/pc/notice/myNotice",
            )
            val parsed = ChaoxingParser.parseNoticeListJson(jsonStr)
            all += parsed.items
            lastId = parsed.lastGetId
            if (parsed.lastPage || parsed.items.isEmpty() || all.size >= 30) break
        }
        return all.take(30)
    }
}
