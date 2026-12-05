package com.zhou.kebiao.chaoxing

import com.zhou.kebiao.widget.WidgetSnapshotBuilder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

class ChaoxingProtocolTest {

    @Test
    fun aesEncryptDecrypt_roundTrip() {
        val raw = "13800138000"
        val enc = ChaoxingParser.aesEncrypt(raw)
        assertTrue(enc.isNotBlank())
        assertEquals(raw, ChaoxingParser.aesDecrypt(enc))
    }

    @Test
    fun parseProfileAndHiddenInputs() {
        val baseHtml = """
            <html>
              <div id="siteName" title="西安科技大学"></div>
              <a aria-label="账号：张同学">张同学</a>
              <script>var uid = '12345678'; var fid = '2048';</script>
              <input type="hidden" id="workEnc" value="abc123def" />
              <input value="openc999" type="hidden" id="openc" />
            </html>
        """.trimIndent()
        val profile = ChaoxingParser.parseProfile(baseHtml)
        assertEquals("张同学", profile.name)
        assertEquals("西安科技大学", profile.school)
        assertEquals("12345678", profile.uid)
        assertEquals("2048", profile.fid)
        assertEquals("abc123def", ChaoxingParser.hiddenValue(baseHtml, "workEnc"))
        assertEquals("openc999", ChaoxingParser.hiddenValue(baseHtml, "openc"))
    }

    @Test
    fun parseCourses_extractsActiveAndEndedCourses() {
        val html = """
            <li class="course clearfix">
              <a href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=101&clazzid=202&cpi=303">
                <span class="course-name overHidden2" title="数据结构 &amp; 算法">数据结构 &amp; 算法</span>
              </a>
              <p class="line2 color3" title="王教授">王教授</p>
            </li>
            <li class="course clearfix">
              <div class="course-state-end">已结课</div>
              <a href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=404&clazzid=505&cpi=606">
                <span class="course-name" title="高等数学(上)">高等数学(上)</span>
              </a>
              <p class="overHidden2">李老师</p>
            </li>
        """.trimIndent()
        val list = ChaoxingParser.parseCourses(html)
        assertEquals(2, list.size)
        assertEquals("数据结构 & 算法", list[0].name)
        assertEquals("王教授", list[0].teacher)
        assertFalse(list[0].ended)

        assertEquals("高等数学(上)", list[1].name)
        assertEquals("李老师", list[1].teacher)
        assertTrue(list[1].ended)
    }

    @Test
    fun parseHomeworkListAndDetail_andYearRollover() {
        val course = ChaoxingCourse("101", "202", "303", "数据结构")
        val listHtml = """
            <div class="progress"><div><span>2/3</span></div></div>
            <ul>
              <li onclick="goTask(this);" data="https%3A%2F%2Fmooc1.chaoxing.com%2Fmooc-ans%2Fmooc2%2Fwork%2Ftask%3FworkId%3D9001">
                <p class="overHidden2 fl">实验4 图论最短路径</p>
                <p class="status fl">未交</p>
              </li>
              <li onclick="goTask(this);" data="https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?workId=9002">
                <p class="overHidden2 fl">实验3 二叉树遍历</p>
                <p class="status fl">已完成</p>
              </li>
            </ul>
        """.trimIndent()
        val (prog, items) = ChaoxingParser.parseHomeworkList(listHtml, course)
        assertEquals(2 to 3, prog)
        assertEquals(2, items.size)
        assertTrue(items[0].isPending)
        assertEquals("https://mooc1.chaoxing.com/mooc-ans/mooc2/work/task?workId=9001", items[0].detailUrl)
        assertFalse(items[1].isPending)

        val detailHtml = """
            <html><head><title>作业详情</title></head><body>
              <div>作业详情 实验4 图论最短路径 题量：5 满分：100 作答时间：12-26 08:00 至 01-03 23:59 智能分析 92.5 分</div>
            </body></html>
        """.trimIndent()
        val detail = ChaoxingParser.parseHomeworkDetail(detailHtml)
        assertEquals("实验4 图论最短路径", detail.title)
        assertEquals(5, detail.questionCount)
        assertEquals(100, detail.fullScore)
        assertEquals("01-03 23:59", detail.deadline)
        assertEquals("92.5", detail.score)

        // 12月28日看 01-03 23:59 应正确识别为次年 1 月 3 日
        val dt = ChaoxingParser.nearestDateTimeFor(detail.deadline, LocalDate.of(2026, 12, 28))
        assertEquals(LocalDateTime.of(2027, 1, 3, 23, 59), dt)
    }

    @Test
    fun parseChapterProgress_extractsTotalsAndPendingSections() {
        val html = """
            <div>已完成任务点: <span class="num">14</span>/18</div>
            <ul>
              <li>
                <div class="chapter_item" title="红黑树原理">
                  <span class="catalog_sbar">4.2</span>
                  <span class="icon_yiwanc"></span>
                </div>
              </li>
              <li>
                <div class="chapter_item" title="图的广度优先搜索">
                  <span class="catalog_sbar">5.1</span>
                  <span class="catalog_points_yi">2</span>
                </div>
              </li>
            </ul>
        """.trimIndent()
        val parsed = ChaoxingParser.parseChapterProgress(html)
        assertEquals(14, parsed.done)
        assertEquals(18, parsed.total)
        assertEquals(1, parsed.pendingSections.size)
        assertTrue(parsed.pendingSections[0].contains("5.1 图的广度优先搜索"))
        assertTrue(parsed.pendingSections[0].contains("2"))
    }

    @Test
    fun parseExamsAndNotices_handlesIsReadAndImportantFlags() {
        val examHtml = """
            <table>
              <tr class="dataTr">
                <td>1</td><td>数据结构期中测验</td><td>2026-12-10 14:00 至 2026-12-10 16:00</td>
                <td>120分钟</td><td>未开始</td><td>未作答</td><td>--</td><td>线上闭卷</td><td>操作</td>
              </tr>
            </table>
        """.trimIndent()
        val exams = ChaoxingParser.parseExamRows(examHtml)
        assertEquals(1, exams.size)
        assertEquals("数据结构期中测验", exams[0].name)
        assertEquals("2026-12-10T14:00", exams[0].startIso)

        val noticeJson = """
            {
              "status": true,
              "notices": {
                "lastGetId": "n_99",
                "lastPage": true,
                "list": [
                  {
                    "idCode": "n1",
                    "title": "关于实验4作业截止时间延长的通知",
                    "content": "<p>请同学们务必在周五前提交</p>",
                    "senderName": "王教授",
                    "sendTime": "2026-12-03 18:00",
                    "isread": "0"
                  },
                  {
                    "idCode": "n2",
                    "title": "欢迎使用课程空间",
                    "content": "系统消息",
                    "senderName": "系统通知",
                    "sendTime": "2026-12-01 09:00",
                    "isread": "1"
                  }
                ]
              }
            }
        """.trimIndent()
        val parsed = ChaoxingParser.parseNoticeListJson(noticeJson)
        assertEquals("n_99", parsed.lastGetId)
        assertEquals(2, parsed.items.size)
        assertTrue(parsed.items[0].unread)
        assertTrue(parsed.items[0].important)
        assertFalse(parsed.items[1].unread)
        assertFalse(parsed.items[1].important)
    }

    @Test
    fun sortUrgency_alarms_andHomeworkWidgetSnapshot() {
        val now = LocalDateTime.of(2026, 12, 3, 12, 0)
        val urgentHw = ChaoxingHomework(
            id = "h1",
            courseId = "c1",
            courseName = "数据结构",
            title = "实验4",
            status = "未交",
            deadlineText = "12-04 18:00",
            deadlineIso = "2026-12-04T18:00",
        )
        val laterHw = ChaoxingHomework(
            id = "h2",
            courseId = "c2",
            courseName = "大学物理",
            title = "第9章习题",
            status = "待做",
            deadlineText = "12-10 23:59",
            deadlineIso = "2026-12-10T23:59",
        )
        val doneHw = ChaoxingHomework(
            id = "h3",
            courseId = "c1",
            courseName = "数据结构",
            title = "实验3",
            status = "已完成",
            deadlineText = "12-01 23:59",
            deadlineIso = "2026-12-01T23:59",
        )

        val sorted = ChaoxingParser.sortHomeworksByUrgency(listOf(doneHw, laterHw, urgentHw), now)
        assertEquals(listOf("h1", "h2", "h3"), sorted.map { it.id })

        val alarms = ChaoxingParser.upcomingHomeworkAlarms(
            listOf(urgentHw, doneHw),
            ZonedDateTime.of(now, ZoneId.of("Asia/Shanghai")),
        )
        // h1 距截止 30 小时，应同时生成 24h 前和 3h 前两条提醒；h3 已完成不生成提醒
        assertEquals(2, alarms.size)
        assertTrue(alarms[0].title.contains("24"))
        assertTrue(alarms[1].title.contains("3"))

        val loggedOutSnap = WidgetSnapshotBuilder.buildHomework(ChaoxingSavedState(), now)
        assertNotNull(loggedOutSnap.emptyMessage)

        val state = ChaoxingSavedState(
            cookies = mapOf("UID" to "1"),
            courses = listOf(ChaoxingCourse("c1", "cl1", "p1", "数据结构", taskDone = 8, taskTotal = 10)),
            homeworks = sorted,
            updatedAt = "12-03 12:00",
        )
        val snap = WidgetSnapshotBuilder.buildHomework(state, now)
        assertNull(snap.emptyMessage)
        assertEquals("待交 2", snap.countBadge)
        assertTrue(snap.hasUrgent)
        assertEquals("实验4", snap.rows[0].title)
        assertTrue(snap.rows[0].isUrgent)
        assertFalse(snap.rows[1].isUrgent)
    }

    @Test
    fun parseCourses_handlesNestedActionMenuLiInsideCourseCover() {
        // 还原超星真实 courselistdata HTML：course-cover 内部嵌套 <ul class="hanlde-list"><li>退课</li></ul>，
        // 真正的 <span class="course-name"> 在后面的 <div class="course-info"> 里。
        val realLikeHtml = """
            <ul id="courseList">
              <li class="course clearfix" courseId="2410001" clazzId="9810001">
                <div class="course-cover">
                  <a href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=2410001&amp;clazzid=9810001&amp;cpi=5510001&amp;ismooc2=1">
                    <img src="cover.jpg" />
                  </a>
                  <ul class="hanlde-list">
                    <li class="move-to">置顶</li>
                    <li class="quit-course">退课</li>
                  </ul>
                </div>
                <div class="course-info">
                  <h3 class="inlineBlock">
                    <a class="color1" href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=2410001&amp;clazzid=9810001&amp;cpi=5510001">
                      <span class="course-name overHidden2" title="操作系统原理">操作系统原理</span>
                    </a>
                  </h3>
                  <p class="line2 color3" title="赵教授">赵教授</p>
                </div>
              </li>
              <li class="course clearfix">
                <div class="course-cover">
                  <a href="https://mooc1.chaoxing.com/visit/stucoursemiddle?courseid=2410002&clazzid=9810002&cpi=5510002">
                    <img src="cover2.jpg" />
                  </a>
                  <div class="not-open-tip">已结课</div>
                </div>
                <div class="course-info">
                  <span class="course-name" title="离散数学">离散数学</span>
                  <p class="line2 color3">钱老师</p>
                </div>
              </li>
            </ul>
        """.trimIndent()

        val parsed = ChaoxingParser.parseCourses(realLikeHtml)
        assertEquals(2, parsed.size)
        assertEquals("操作系统原理", parsed[0].name)
        assertEquals("赵教授", parsed[0].teacher)
        assertFalse(parsed[0].ended)

        assertEquals("离散数学", parsed[1].name)
        assertEquals("钱老师", parsed[1].teacher)
        assertTrue(parsed[1].ended)
    }

    @Test
    fun parseBackClazzDataJson_andCoursePageTitle_andCookieFiltering() {
        val backJson = """
            {
              "result": 1,
              "channelList": [
                {
                  "cpi": 778899,
                  "content": {
                    "id": 112233,
                    "state": 0,
                    "course": {
                      "data": [
                        {
                          "id": 445566,
                          "name": "计算机网络",
                          "teacherfactor": "孙教授"
                        }
                      ]
                    }
                  }
                },
                {
                  "cpi": 778900,
                  "content": {
                    "id": 112234,
                    "state": 1,
                    "course": {
                      "data": [
                        {
                          "id": 445567,
                          "name": "大学体育",
                          "teacherfactor": "周老师"
                        }
                      ]
                    }
                  }
                }
              ]
            }
        """.trimIndent()
        val list = ChaoxingParser.parseBackClazzDataJson(backJson)
        assertEquals(2, list.size)
        assertEquals("计算机网络", list[0].name)
        assertEquals("孙教授", list[0].teacher)
        assertEquals("778899", list[0].cpi)
        assertFalse(list[0].ended)
        assertEquals("大学体育", list[1].name)
        assertTrue(list[1].ended)

        assertEquals(
            "编译原理",
            ChaoxingParser.extractCourseNameFromPage("<html><head><title>编译原理 - 学习通</title></head></html>"),
        )

        val filtered = ChaoxingApi.filterPersistableCookies(
            mapOf(
                "UID" to "123",
                "_uid" to "123",
                "vc3" to "token",
                "JSESSIONID" to "host-only-session",
                "route" to "lb-node-1",
            )
        )
        assertEquals(setOf("UID", "_uid", "vc3"), filtered.keys)
    }
}
