package com.zhou.kebiao.chaoxing

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import java.net.URLDecoder
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.math.abs

data class HomeworkDetailParsed(
    val title: String? = null,
    val questionCount: Int? = null,
    val fullScore: Int? = null,
    val startTime: String? = null,
    val deadline: String? = null,
    val score: String? = null,
)

data class ChapterProgressParsed(
    val done: Int? = null,
    val total: Int? = null,
    val pendingSections: List<String> = emptyList(),
)

data class NoticePageParsed(
    val items: List<ChaoxingNotice> = emptyList(),
    val lastGetId: String = "",
    val lastPage: Boolean = true,
)

data class HomeworkAlarm(
    val homeworkId: String,
    val title: String,
    val detail: String,
    val triggerAt: ZonedDateTime,
)

/**
 * 超星学习通纯 Kotlin 只读协议解析器（参考 MIT 项目 DanMo661/xuexitong-cli）。
 * 所有函数无 Android 运行时依赖，支持独立 JVM 单元测试。
 */
object ChaoxingParser {
    private const val AES_KEY = "u2oh6Vu^HWe4_AES"
    private val LOGIN_MARKERS = listOf("passport2.chaoxing.com/login", "用户登录")
    private val DONE_MARKS = listOf("已完成", "已提交", "待批阅", "已批阅", "已批改")
    private val IMPORTANT_NOTICE_REGEX = Regex("(作业|考试|截止|提醒|打回|重做|补考|重修|重要|紧急)")
    private val FULL_DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

    fun aesEncrypt(text: String): String {
        val keyBytes = AES_KEY.toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(keyBytes))
        return Base64.getEncoder().encodeToString(cipher.doFinal(text.toByteArray(Charsets.UTF_8)))
    }

    fun aesDecrypt(b64Text: String): String {
        val keyBytes = AES_KEY.toByteArray(Charsets.UTF_8)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), IvParameterSpec(keyBytes))
        return String(cipher.doFinal(Base64.getDecoder().decode(b64Text)), Charsets.UTF_8)
    }

    fun isLoginPage(url: String, html: String): Boolean =
        LOGIN_MARKERS.any { marker -> url.contains(marker) || html.contains(marker) }

    fun isHomeworkPending(status: String): Boolean {
        val s = status.trim()
        return DONE_MARKS.none { mark -> s.contains(mark) }
    }

    fun htmlUnescape(input: String): String {
        if (!input.contains('&')) return input
        var out = input
            .replace("&nbsp;", " ")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&apos;", "'")
            .replace("&#39;", "'")
        out = Regex("&#(\\d+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull()?.let { cp ->
                if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
            } ?: m.value
        }
        out = Regex("&#[xX]([0-9a-fA-F]+);").replace(out) { m ->
            m.groupValues[1].toIntOrNull(16)?.let { cp ->
                if (cp in 1..0x10FFFF) String(Character.toChars(cp)) else m.value
            } ?: m.value
        }
        return out
    }

    fun stripHtmlTags(html: String): String {
        val noScript = Regex("<script[\\s\\S]*?</script>|<style[\\s\\S]*?</style>", RegexOption.IGNORE_CASE)
            .replace(html, " ")
        val noTags = Regex("<[^>]+>").replace(noScript, " ")
        return htmlUnescape(noTags).replace(Regex("\\s+"), " ").trim()
    }

    fun hiddenValue(pageHtml: String, inputId: String): String {
        val esc = Regex.escape(inputId)
        val p1 = Regex("""id="$esc"[^>]*value="([^"]*)"""")
        val p2 = Regex("""value="([^"]*)"[^>]*id="$esc"""")
        return p1.find(pageHtml)?.groupValues?.get(1)
            ?: p2.find(pageHtml)?.groupValues?.get(1)
            ?: ""
    }

    fun parseProfile(baseHtml: String): ChaoxingProfile {
        val name = Regex("""aria-label="账号：([^"<]{1,24})"""").find(baseHtml)?.groupValues?.get(1)
            ?: Regex("""账号：([^<\s]{1,24})""").find(baseHtml)?.groupValues?.get(1)
            ?: ""
        val school = Regex("""id="siteName"[^>]*title="([^"]+)"""").find(baseHtml)?.groupValues?.get(1)
            ?: ""
        val uid = Regex("""var\s+uid\s*=\s*'?(\d+)'?""").find(baseHtml)?.groupValues?.get(1)
            ?: ""
        val fid = Regex(""""fid"\s*:\s*"?(\d+)"?""").find(baseHtml)?.groupValues?.get(1)
            ?: Regex("""var\s+fid\s*=\s*'(\d+)'""").find(baseHtml)?.groupValues?.get(1)
            ?: "427"
        return ChaoxingProfile(
            name = htmlUnescape(name.trim()),
            school = htmlUnescape(school.trim()),
            uid = uid,
            fid = fid,
        )
    }

    /**
     * 解析 `mooc1-api.chaoxing.com/mycourse/backclazzdata?view=json&rss=1` 结构化课程 JSON。
     * 返回包含准确课程名、教师名、是否已结课的课程列表。
     */
    fun parseBackClazzDataJson(jsonStr: String): List<ChaoxingCourse> {
        val root = runCatching { ChaoxingJson.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
            ?: return emptyList()
        val channels = root["channelList"] as? JsonArray ?: return emptyList()
        val out = mutableListOf<ChaoxingCourse>()
        val seen = mutableSetOf<Pair<String, String>>()

        for (elem in channels) {
            val ch = elem as? JsonObject ?: continue
            val content = ch["content"] as? JsonObject ?: continue
            val clazzId = (content["id"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: (ch["key"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: continue
            val cpi = (ch["cpi"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: (content["cpi"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: ""
            val courseObj = content["course"] as? JsonObject ?: continue
            val dataArr = courseObj["data"] as? JsonArray ?: continue
            val firstCourse = dataArr.firstOrNull() as? JsonObject ?: continue

            val courseId = (firstCourse["id"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val rawName = (firstCourse["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            if (courseId.isBlank() || rawName.isBlank()) continue
            if (!seen.add(courseId to clazzId)) continue

            val teacher = (firstCourse["teacherfactor"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: (content["teacherfactor"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?: ""
            // state == 1 表示已结课
            val stateVal = (content["state"] as? JsonPrimitive)?.contentOrNull?.trim()
            val ended = stateVal == "1"

            out += ChaoxingCourse(
                courseId = courseId,
                clazzId = clazzId,
                cpi = cpi,
                name = htmlUnescape(rawName),
                teacher = htmlUnescape(teacher),
                ended = ended,
            )
        }
        return out
    }

    /**
     * 从 `courselistdata` HTML 解析课程列表。
     * 正确统计嵌套 `<li>...</li>` 层级，避免课程封面里的操作菜单（`<ul><li>置顶</li><li>退课</li></ul>`）
     * 提前截断导致 `<div class="course-info">` 中的课程名和教师名丢失。
     */
    fun parseCourses(html: String): List<ChaoxingCourse> {
        val courses = mutableListOf<ChaoxingCourse>()
        val seen = mutableSetOf<Triple<String, String, String>>()
        val courseRegex = Regex("""stucoursemiddle\?courseid=(\d+)&(?:amp;)?clazzid=(\d+)&(?:amp;)?cpi=(\d+)""")

        // 先按外层课程卡片 <li ... class="course..." ...>...</li> 准确切片
        val cardBlocks = extractBalancedCourseCards(html)
        for (block in cardBlocks) {
            val m = courseRegex.find(block) ?: continue
            val cid = m.groupValues[1]
            val clazz = m.groupValues[2]
            val cpi = m.groupValues[3]
            if (!seen.add(Triple(cid, clazz, cpi))) continue
            courses += parseCourseFromBlock(block, cid, clazz, cpi)
        }

        // 兜底：若页面未使用标准 <li class="course..."> 结构，再扫全部 stucoursemiddle 链接并向后多取 3500 字符
        for (m in courseRegex.findAll(html)) {
            val cid = m.groupValues[1]
            val clazz = m.groupValues[2]
            val cpi = m.groupValues[3]
            if (!seen.add(Triple(cid, clazz, cpi))) continue

            val blockStart = (m.range.first - 400).coerceAtLeast(0)
            // 截到下一门不同课程的 stucoursemiddle 之前，确保不会吞进下一门课的已结课标记
            val nextOther = courseRegex.findAll(html, m.range.last + 1)
                .firstOrNull { it.groupValues[1] != cid || it.groupValues[2] != clazz }
            val maxEnd = (m.range.last + 3500).coerceAtMost(html.length)
            val blockEnd = if (nextOther != null && nextOther.range.first < maxEnd) {
                nextOther.range.first
            } else {
                maxEnd
            }
            val block = html.substring(blockStart, blockEnd)
            courses += parseCourseFromBlock(block, cid, clazz, cpi)
        }
        return courses
    }

    private fun extractBalancedCourseCards(html: String): List<String> {
        val startRegex = Regex("""<li\b[^>]*class="[^"]*\bcourse\b[^"]*"[^>]*>""", RegexOption.IGNORE_CASE)
        val liTagRegex = Regex("""<(/?)li\b[^>]*>""", RegexOption.IGNORE_CASE)
        val cards = mutableListOf<String>()
        var cursor = 0
        while (cursor < html.length) {
            val startMatch = startRegex.find(html, cursor) ?: break
            var depth = 0
            var endPos = -1
            for (tag in liTagRegex.findAll(html, startMatch.range.first)) {
                val isClose = tag.groupValues[1] == "/"
                if (isClose) {
                    depth--
                    if (depth == 0) {
                        endPos = tag.range.last + 1
                        break
                    }
                } else {
                    depth++
                }
            }
            if (endPos > startMatch.range.first) {
                cards += html.substring(startMatch.range.first, endPos)
                cursor = endPos
            } else {
                cursor = startMatch.range.last + 1
            }
        }
        return cards
    }

    private fun parseCourseFromBlock(
        block: String,
        cid: String,
        clazz: String,
        cpi: String,
    ): ChaoxingCourse {
        val rawName = Regex("""class="[^"]*course-name[^"]*"[^>]*title="([^"]+)"""").find(block)?.groupValues?.get(1)
            ?: Regex("""title="([^"]+)"[^>]*class="[^"]*course-name[^"]*"""").find(block)?.groupValues?.get(1)
            ?: Regex("""<span[^>]*class="[^"]*course-name[^"]*"[^>]*>([\s\S]*?)</span>""").find(block)
                ?.groupValues?.get(1)?.let(::stripHtmlTags)
            ?: Regex("""<h3[^>]*>[\s\S]*?<a[^>]*title="([^"]+)"[^>]*>""").find(block)?.groupValues?.get(1)
            ?: Regex("""<a[^>]*class="[^"]*color1[^"]*"[^>]*>([\s\S]*?)</a>""").find(block)
                ?.groupValues?.get(1)?.let(::stripHtmlTags)
            ?: ""
        val cleanName = htmlUnescape(rawName.trim()).ifBlank { "未命名课程($cid)" }

        var teacher = Regex("""<p[^>]*class="[^"]*line2[^"]*color3[^"]*"[^>]*title="([^"]+)"""").find(block)
            ?.groupValues?.get(1)?.trim().orEmpty()
        if (teacher.isBlank()) {
            teacher = Regex("""<p[^>]*class="[^"]*line2[^"]*color3[^"]*"[^>]*>([\s\S]*?)</p>""").find(block)
                ?.groupValues?.get(1)?.let(::stripHtmlTags).orEmpty()
        }
        if (teacher.isBlank()) {
            for (pm in Regex("""<p[^>]*class="[^"]*overHidden2[^"]*"[^>]*>([^<]{2,20})</p>""").findAll(block)) {
                val txt = pm.groupValues[1].trim()
                if (txt.isNotBlank() && txt != rawName.trim() && txt != cleanName) {
                    teacher = txt
                    break
                }
            }
        }

        val ended = block.contains("已结课") ||
            block.contains("已结束") ||
            block.contains("course-state-end") ||
            block.contains("not-open-tip")

        return ChaoxingCourse(
            courseId = cid,
            clazzId = clazz,
            cpi = cpi,
            name = cleanName,
            teacher = htmlUnescape(teacher),
            ended = ended,
        )
    }

    /**
     * 兜底从课程中转页 / 章节页提取真实课程名称（避免任何情况下出现「未命名课程」）。
     */
    fun extractCourseNameFromPage(html: String): String? {
        val candidates = listOf(
            Regex("""<h1[^>]*class="[^"]*courseName[^"]*"[^>]*>([\s\S]*?)</h1>"""),
            Regex("""<span[^>]*class="[^"]*courseName[^"]*"[^>]*title="([^"]+)""""),
            Regex("""<p[^>]*class="[^"]*courseName[^"]*"[^>]*title="([^"]+)""""),
            Regex("""<input[^>]*id="courseName"[^>]*value="([^"]+)""""),
            Regex("""<title>([\s\S]*?)</title>"""),
        )
        for (regex in candidates) {
            val raw = regex.find(html)?.groupValues?.get(1)?.let(::stripHtmlTags)?.trim().orEmpty()
            val cleaned = raw
                .removeSuffix("- 学习通")
                .removeSuffix("-超星学习通")
                .removeSuffix(" - 超星")
                .trim()
            if (cleaned.isNotBlank() &&
                cleaned != "学习通" &&
                cleaned != "超星学习通" &&
                !cleaned.contains("用户登录") &&
                !cleaned.contains("访问权限")
            ) {
                return cleaned
            }
        }
        return null
    }

    fun parseHomeworkList(
        html: String,
        course: ChaoxingCourse,
    ): Pair<Pair<Int, Int>?, List<ChaoxingHomework>> {
        val progress = Regex("""<span>(\d+)/(\d+)</span>\s*</div>\s*</div>""")
            .find(html)
            ?.let { m ->
                val d = m.groupValues[1].toIntOrNull()
                val t = m.groupValues[2].toIntOrNull()
                if (d != null && t != null) d to t else null
            }

        val liRegex = Regex("""<li\b[^>]*onclick="goTask\(this\);"[^>]*data="([^"]+)"[\s\S]*?</li>""")
        val titleRegex = Regex("""<p[^>]*class="[^"]*overHidden2[^"]*"[^>]*>([\s\S]*?)</p>""")
        val statusRegex = Regex("""<p[^>]*class="[^"]*status[^"]*"[^>]*>([\s\S]*?)</p>""")
        val timeHintRegex = Regex("""<div[^>]*class="[^"]*time[^"]*"[^>]*>([\s\S]*?)</div>""")

        val out = mutableListOf<ChaoxingHomework>()
        liRegex.findAll(html).forEachIndexed { idx, m ->
            val block = m.value
            val rawUrl = htmlUnescape(m.groupValues[1].trim())
            val url = safeUrlDecode(rawUrl)
            val title = titleRegex.find(block)?.groupValues?.get(1)?.let(::stripHtmlTags).orEmpty()
            if (title.isBlank()) return@forEachIndexed
            val status = statusRegex.find(block)?.groupValues?.get(1)?.let(::stripHtmlTags).orEmpty()
            val timeHint = timeHintRegex.find(block)?.groupValues?.get(1)?.let(::stripHtmlTags).orEmpty()

            val workIdMatch = Regex("""workId=(\d+)""").find(url)
            val hwId = workIdMatch?.groupValues?.get(1)?.let { "${course.courseId}:$it" }
                ?: "${course.courseId}:${course.clazzId}:$idx:${title.hashCode()}"

            out += ChaoxingHomework(
                id = hwId,
                courseId = course.courseId,
                courseName = course.name,
                title = title,
                status = status.ifBlank { "待查看" },
                detailUrl = if (url.startsWith("http")) url else "",
                deadlineText = timeHint.takeIf { it.contains("剩余") || it.contains("截止") }.orEmpty(),
            )
        }
        return progress to out
    }

    fun parseHomeworkDetail(html: String): HomeworkDetailParsed {
        val text = stripHtmlTags(html)
        var title: String? = null
        val qMarker = Regex("""题量[:：]""").find(text)
        if (qMarker != null) {
            val head = text.substring(0, qMarker.range.first)
            val k = head.lastIndexOf("作业详情")
            if (k >= 0) {
                val cand = head.substring(k + 4).trim()
                if (cand.isNotBlank()) title = cand
            }
        }
        val questionCount = Regex("""题量[:：]\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()
        val fullScore = Regex("""满分[:：]\s*(\d+)""").find(text)?.groupValues?.get(1)?.toIntOrNull()

        var startTime: String? = null
        var deadline: String? = null
        val rangeFull = Regex(
            """作答时间[:：]\s*(\d{4}-\d{1,2}-\d{1,2}\s+\d{1,2}:\d{2})\s*至\s*(\d{4}-\d{1,2}-\d{1,2}\s+\d{1,2}:\d{2})"""
        ).find(text)
        val rangeShort = Regex(
            """作答时间[:：]\s*(\d{1,2}-\d{1,2}\s+\d{1,2}:\d{2})\s*至\s*(\d{1,2}-\d{1,2}\s+\d{1,2}:\d{2})"""
        ).find(text)
        if (rangeFull != null) {
            startTime = rangeFull.groupValues[1]
            deadline = rangeFull.groupValues[2]
        } else if (rangeShort != null) {
            startTime = rangeShort.groupValues[1]
            deadline = rangeShort.groupValues[2]
        } else {
            val singleEnd = Regex(
                """截止时间[:：]\s*((?:\d{4}-)?\d{1,2}-\d{1,2}\s+\d{1,2}:\d{2})"""
            ).find(text)
            if (singleEnd != null) {
                deadline = singleEnd.groupValues[1]
            }
        }

        val score = Regex("""智能分析\s*(\d+(?:\.\d+)?)\s*分""").find(text)?.groupValues?.get(1)
            ?: Regex("""(?:得分|总评|成绩|批阅)[:：]?\s*(\d+(?:\.\d+)?)\s*分""").find(text)?.groupValues?.get(1)

        return HomeworkDetailParsed(
            title = title,
            questionCount = questionCount,
            fullScore = fullScore,
            startTime = startTime,
            deadline = deadline,
            score = score,
        )
    }

    /**
     * 解析学习通作业截止时间（支持 `yyyy-MM-dd HH:mm` 以及缺年份的 `MM-DD HH:mm`），
     * 缺年份时自动从 `去年 / 今年 / 明年` 中挑选离今天最近的合法日期（妥善处理 12 月 → 1 月跨年）。
     */
    fun nearestDateTimeFor(raw: String?, today: LocalDate): LocalDateTime? {
        val s = raw?.trim().orEmpty()
        if (s.isBlank()) return null

        val full = Regex("""^(\d{4})-(\d{1,2})-(\d{1,2})\s+(\d{1,2}):(\d{2})$""").find(s)
        if (full != null) {
            return runCatching {
                LocalDateTime.of(
                    full.groupValues[1].toInt(),
                    full.groupValues[2].toInt(),
                    full.groupValues[3].toInt(),
                    full.groupValues[4].toInt(),
                    full.groupValues[5].toInt(),
                )
            }.getOrNull()
        }

        val short = Regex("""^(\d{1,2})-(\d{1,2})\s+(\d{1,2}):(\d{2})$""").find(s) ?: return null
        val month = short.groupValues[1].toIntOrNull() ?: return null
        val day = short.groupValues[2].toIntOrNull() ?: return null
        val hour = short.groupValues[3].toIntOrNull() ?: return null
        val minute = short.groupValues[4].toIntOrNull() ?: return null

        var best: LocalDateTime? = null
        var bestDiff = Long.MAX_VALUE
        for (year in listOf(today.year - 1, today.year, today.year + 1)) {
            val cand = runCatching { LocalDateTime.of(year, month, day, hour, minute) }.getOrNull() ?: continue
            val diff = abs(ChronoUnit.DAYS.between(today, cand.toLocalDate()))
            if (diff < bestDiff) {
                bestDiff = diff
                best = cand
            }
        }
        return best
    }

    fun parseChapterProgress(html: String): ChapterProgressParsed {
        val progMatch = Regex(
            """已完成任务点\s*[:：]\s*(?:<[^>]+>\s*)*(\d+)(?:\s*</[^>]+>)*\s*/\s*(?:<[^>]+>\s*)*(\d+)"""
        ).find(html)
            ?: Regex("""任务点完成数\s*[:：]?\s*(\d+)\s*/\s*(\d+)""").find(stripHtmlTags(html))
        var done = progMatch?.groupValues?.get(1)?.toIntOrNull()
        var total = progMatch?.groupValues?.get(2)?.toIntOrNull()

        val pending = mutableListOf<String>()
        var sumPendingPts = 0
        var finishedSections = 0
        val secRegex = Regex("""<div[^>]*class="[^"]*chapter_item[^"]*"[^>]*title="([^"]*)"""")
        for (m in secRegex.findAll(html)) {
            val segEnd = (m.range.first + 2200).coerceAtMost(html.length)
            val rawSeg = html.substring(m.range.first, segEnd)
            val liEnd = rawSeg.indexOf("</li>")
            val seg = if (liEnd > 0) rawSeg.substring(0, liEnd) else rawSeg

            val num = Regex("""<span[^>]*class="[^"]*catalog_sbar[^"]*"[^>]*>([\d.]+)</span>""").find(seg)
                ?.groupValues?.get(1) ?: continue
            if (seg.contains("icon_yiwanc")) {
                finishedSections++
                continue
            }
            val pts = Regex("""<span[^>]*class="[^"]*catalog_points_yi[^"]*"[^>]*>(\d+)</span>""").find(seg)
                ?.groupValues?.get(1)?.toIntOrNull() ?: continue
            if (pts > 0) {
                sumPendingPts += pts
                if (pending.size < 15) {
                    val title = htmlUnescape(m.groupValues[1].trim())
                    pending += "$num $title（剩 ${pts} 个任务点）"
                }
            }
        }
        // 若顶部总进度条文案改版但小节任务点成功解析，仍能给出准确进度估算
        if (done == null && total == null && (sumPendingPts > 0 || finishedSections > 0)) {
            done = finishedSections
            total = finishedSections + sumPendingPts
        }
        return ChapterProgressParsed(done = done, total = total, pendingSections = pending)
    }

    fun parseExamRows(html: String): List<ChaoxingExam> {
        val out = mutableListOf<ChaoxingExam>()
        val trRegex = Regex("""<tr[^>]*class="[^"]*dataTr[^"]*"[^>]*>([\s\S]*?)</tr>""")
        val tdRegex = Regex("""<td[^>]*>([\s\S]*?)</td>""")
        val startRegex = Regex("""(\d{4}-\d{2}-\d{2})\s+(\d{1,2}:\d{2})""")
        val endRegex = Regex("""至\s*(\d{4}-\d{2}-\d{2})\s+(\d{1,2}:\d{2})""")

        for (tr in trRegex.findAll(html)) {
            val tds = tdRegex.findAll(tr.groupValues[1]).map { stripHtmlTags(it.groupValues[1]) }.toList()
            if (tds.size < 8) continue
            val name = tds[1]
            val timeStr = tds[2]
            if (name.isBlank()) continue

            val sm = startRegex.find(timeStr)
            val em = endRegex.find(timeStr)
            val startIso = sm?.let {
                runCatching {
                    LocalDateTime.parse("${it.groupValues[1]} ${it.groupValues[2].padStart(5, '0')}", FULL_DT_FMT).toString()
                }.getOrDefault("")
            }.orEmpty()
            val endIso = em?.let {
                runCatching {
                    LocalDateTime.parse("${it.groupValues[1]} ${it.groupValues[2].padStart(5, '0')}", FULL_DT_FMT).toString()
                }.getOrDefault("")
            }.orEmpty()

            out += ChaoxingExam(
                name = name,
                timeText = timeStr,
                startIso = startIso,
                endIso = endIso,
                durationMin = tds[3],
                status = tds[4],
                answerStatus = tds[5],
                score = tds[6],
                mode = tds[7],
            )
        }
        return out
    }

    fun parseNoticeListJson(jsonStr: String): NoticePageParsed {
        val root = runCatching { ChaoxingJson.parseToJsonElement(jsonStr).jsonObject }.getOrNull()
            ?: return NoticePageParsed()
        val ok = (root["status"] as? JsonPrimitive)?.booleanOrNull == true
        if (!ok) return NoticePageParsed()

        val noticesObj = root["notices"] as? JsonObject ?: return NoticePageParsed()
        val lastGetId = (noticesObj["lastGetId"] as? JsonPrimitive)?.contentOrNull.orEmpty()
        val lastPage = (noticesObj["lastPage"] as? JsonPrimitive)?.booleanOrNull ?: true
        val arr = noticesObj["list"] as? JsonArray ?: return NoticePageParsed(emptyList(), lastGetId, lastPage)

        val items = arr.mapIndexedNotNull { idx, elem ->
            val obj = elem as? JsonObject ?: return@mapIndexedNotNull null
            val title = (obj["title"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            val content = (obj["content"] as? JsonPrimitive)?.contentOrNull?.let(::stripHtmlTags).orEmpty()
            if (title.isBlank() && content.isBlank()) return@mapIndexedNotNull null
            val id = (obj["idCode"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["id"] as? JsonPrimitive)?.contentOrNull
                ?: "notice-$idx-${title.hashCode()}"
            val sender = (obj["senderName"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["name"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["createrName"] as? JsonPrimitive)?.contentOrNull
                ?: ""
            val sendTime = (obj["sendTime"] as? JsonPrimitive)?.contentOrNull
                ?: (obj["createTime"] as? JsonPrimitive)?.contentOrNull
                ?: ""
            // isread 是 '0'/'1' 字符串（'0' = 未读）
            val unread = (obj["isread"] as? JsonPrimitive)?.contentOrNull?.trim() == "0"
            val important = IMPORTANT_NOTICE_REGEX.containsMatchIn(title) ||
                IMPORTANT_NOTICE_REGEX.containsMatchIn(content.take(80))
            ChaoxingNotice(
                id = id,
                title = title.ifBlank { content.take(30) },
                content = content,
                sender = sender.trim(),
                sendTime = sendTime.trim(),
                unread = unread,
                important = important,
            )
        }
        return NoticePageParsed(items = items, lastGetId = lastGetId, lastPage = lastPage)
    }

    /**
     * 排序优先级：
     * 0 = 待交且未截止（按截止时间由近到远）
     * 1 = 待交但已截止（最近刚截止的在前）
     * 2 = 待交且截止时间未知
     * 3 = 已提交 / 已完成 / 待批阅
     */
    fun sortHomeworksByUrgency(
        list: List<ChaoxingHomework>,
        now: LocalDateTime = LocalDateTime.now(),
    ): List<ChaoxingHomework> = list.sortedWith(
        compareBy<ChaoxingHomework> { hw ->
            when {
                !hw.isPending -> 3
                hw.deadlineDateTime() == null -> 2
                hw.deadlineDateTime()!!.isBefore(now) -> 1
                else -> 0
            }
        }.thenBy { hw ->
            val dt = hw.deadlineDateTime()
            when {
                dt == null -> Long.MAX_VALUE
                hw.isPending && dt.isBefore(now) -> -ChronoUnit.MINUTES.between(dt, now) // 刚截止优先
                else -> ChronoUnit.MINUTES.between(now, dt)
            }
        }.thenBy { it.courseName }.thenBy { it.title }
    )

    /**
     * 为每条未截止的待交作业生成「截止前 24 小时」与「截止前 3 小时」本地提醒点。
     */
    fun upcomingHomeworkAlarms(
        homeworks: List<ChaoxingHomework>,
        now: ZonedDateTime = ZonedDateTime.now(),
        zone: ZoneId = now.zone,
    ): List<HomeworkAlarm> {
        val leadOffsets = listOf(24L to "还有 24 小时截止", 3L to "仅剩 3 小时截止！")
        val out = mutableListOf<HomeworkAlarm>()
        for (hw in homeworks) {
            if (!hw.isPending) continue
            val dl = hw.deadlineDateTime() ?: continue
            val dlZoned = dl.atZone(zone)
            if (!dlZoned.isAfter(now)) continue
            for ((hours, hint) in leadOffsets) {
                val trigger = dlZoned.minusHours(hours)
                if (trigger.isAfter(now)) {
                    out += HomeworkAlarm(
                        homeworkId = "${hw.id}:${hours}h",
                        title = "作业 DDL：$hint",
                        detail = "【${hw.courseName}】${hw.title}（截止 ${hw.deadlineText.ifBlank { dl.format(FULL_DT_FMT) }}）",
                        triggerAt = trigger,
                    )
                }
            }
        }
        return out.sortedBy { it.triggerAt }
    }

    private fun safeUrlDecode(raw: String): String =
        if (raw.contains("%3A", ignoreCase = true) || raw.contains("%2F", ignoreCase = true)) {
            runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        } else {
            raw
        }
}
