package com.zhou.kebiao.chaoxing

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import java.io.File
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.HeroEnd
import com.zhou.kebiao.ui.theme.HeroOnBg
import com.zhou.kebiao.ui.theme.HeroStart
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBody
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextPageTitle
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.theme.UrgentFill
import com.zhou.kebiao.ui.theme.UrgentText
import kotlinx.coroutines.launch
import java.time.LocalDateTime

private const val SUB_PENDING = 0
private const val SUB_COURSES = 1
private const val SUB_EXAMS_NOTICES = 2
private const val SUB_ALL_HW = 3
private const val CHAOXING_PACKAGE = "com.chaoxing.mobile"

/**
 * 超星学习通只读学业看板：
 * 课程识别与过滤、跨课程作业 DDL 看板、章节未完成任务点进度、学习通考试与通知、截止提醒与一键跳转学习通 App。
 */
@Composable
fun ChaoxingScreen(state: AppState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { ChaoxingApi() }
    val saved = state.chaoxingState

    var subTab by rememberSaveable { mutableIntStateOf(SUB_PENDING) }
    var showWebLogin by rememberSaveable { mutableStateOf(false) }
    var busyMsg by remember { mutableStateOf<String?>(null) }
    var statusTip by remember { mutableStateOf<String?>(null) }
    var viewingHomework by remember { mutableStateOf<ChaoxingHomework?>(null) }
    var viewingNotice by remember { mutableStateOf<ChaoxingNotice?>(null) }
    var expandedCourseKey by remember { mutableStateOf<String?>(null) }

    // ---- 作业答题（第三步接入）：打开题页 → ChaoxingWorkScreen；其余作业仍跳转学习通 ----
    val workApi = remember { ChaoxingWorkApi(api) }
    var workSession by remember { mutableStateOf<WorkSession?>(null) }
    var workBusyMsg by remember { mutableStateOf<String?>(null) }
    var workError by remember { mutableStateOf<String?>(null) }

    // ---- AI 自动答题（第八步）----
    val aiSettings = remember { ChaoxingAiSettings.create(context.applicationContext) }
    var aiConfig by remember { mutableStateOf(aiSettings.config) }
    var showAiSettings by remember { mutableStateOf(false) }
    val answerBank = remember {
        ChaoxingAnswerBank(File(context.applicationContext.filesDir, "chaoxing_answers.json"))
    }
    var autoUi by remember { mutableStateOf(AutoSolveUi()) }
    var autoMode by remember { mutableStateOf(false) }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        state.updateChaoxingState(saved.copy(ddlReminderEnabled = granted))
    }

    fun runSync(seedState: ChaoxingSavedState = saved) {
        if (!seedState.isLoggedIn) {
            showWebLogin = true
            return
        }
        scope.launch {
            busyMsg = "正在连接学习通…"
            statusTip = null
            try {
                val res = api.syncAll(seedState) { step ->
                    busyMsg = step
                }
                state.updateChaoxingState(res.state)
                Toast.makeText(context, res.summary, Toast.LENGTH_SHORT).show()
                if (res.partialErrors.isNotEmpty()) {
                    statusTip = "部分课程跳过（${res.partialErrors.size} 门，可能未开放作业功能）"
                }
            } catch (e: ChaoxingSessionExpiredException) {
                statusTip = e.message ?: "学习通登录已过期，请重新登录"
                showWebLogin = true
            } catch (e: Exception) {
                statusTip = "同步失败：${e.message ?: "请检查网络后重试"}"
            } finally {
                busyMsg = null
            }
        }
    }

    val now = remember(saved.updatedAt) { LocalDateTime.now() }
    val pendingList = remember(saved.homeworks) { saved.pendingHomeworks }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Canvas)
            .verticalScroll(rememberScrollState()),
    ) {
        ChaoxingHeader(
            updatedAt = saved.updatedAt,
            loggedIn = saved.isLoggedIn,
            busy = busyMsg != null,
            onSync = { runSync() },
            onOpenApp = { openChaoxingAppOrUrl(context, null) },
        )

        if (!saved.isLoggedIn) {
            ChaoxingLoginCard(
                api = api,
                busy = busyMsg != null,
                onOpenWebLogin = { showWebLogin = true },
                onPasswordCookies = { cookies ->
                    val next = saved.copy(cookies = cookies)
                    state.updateChaoxingState(next)
                    runSync(next)
                },
                onError = { statusTip = it },
            )
            statusTip?.let { ErrorTipStrip(it) { statusTip = null } }
        } else {
            ChaoxingHeroCard(
                state = saved,
                busy = busyMsg != null,
                onSync = { runSync() },
                onRelogin = { showWebLogin = true },
                onLogout = {
                    state.updateChaoxingState(ChaoxingSavedState())
                    statusTip = null
                    Toast.makeText(context, "已退出学习通登录", Toast.LENGTH_SHORT).show()
                },
            )

            busyMsg?.let { BusyProgressCard(it) }
            statusTip?.let { ErrorTipStrip(it) { statusTip = null } }

            // DDL 提醒开关条
            DdlReminderToggleBar(
                enabled = saved.ddlReminderEnabled,
                onToggle = { next ->
                    when {
                        !next -> state.updateChaoxingState(saved.copy(ddlReminderEnabled = false))
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS
                            ) != PackageManager.PERMISSION_GRANTED -> {
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        else -> {
                            state.updateChaoxingState(saved.copy(ddlReminderEnabled = true))
                            Toast.makeText(context, "已开启作业截止前 24h / 3h 提醒", Toast.LENGTH_SHORT).show()
                        }
                    }
                },
            )

            // 四段内容筛选条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 14.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                SubFilterChip("待交作业 (${pendingList.size})", subTab == SUB_PENDING) {
                    subTab = SUB_PENDING
                }
                SubFilterChip("课程与任务点 (${saved.courses.size})", subTab == SUB_COURSES) {
                    subTab = SUB_COURSES
                }
                SubFilterChip(
                    "考试与通知 (${saved.exams.size + saved.notices.size})",
                    subTab == SUB_EXAMS_NOTICES,
                ) {
                    subTab = SUB_EXAMS_NOTICES
                }
                SubFilterChip("全部作业 (${saved.homeworks.size})", subTab == SUB_ALL_HW) {
                    subTab = SUB_ALL_HW
                }
            }

            when (subTab) {
                SUB_PENDING -> {
                    if (pendingList.isEmpty()) {
                        EmptyInfoCard(
                            title = if (saved.updatedAt.isBlank()) "点击右上角「同步」拉取学习通数据" else "当前没有待交作业",
                            subtitle = if (saved.updatedAt.isBlank()) {
                                "会自动识别在修课程、未交作业截止时间、章节未完成任务点与通知。"
                            } else {
                                "监控中的 ${saved.monitoredCourses.size} 门课程暂无待交独立作业，可切到「课程与任务点」检查视频/章节进度。"
                            },
                        )
                    } else {
                        pendingList.forEach { hw ->
                            HomeworkCard(
                                homework = hw,
                                now = now,
                                onClick = { viewingHomework = hw },
                            )
                        }
                    }
                }

                SUB_ALL_HW -> {
                    if (saved.homeworks.isEmpty()) {
                        EmptyInfoCard("暂无作业记录", "点击「同步」拉取各门课程的作业列表。")
                    } else {
                        saved.homeworks.forEach { hw ->
                            HomeworkCard(
                                homework = hw,
                                now = now,
                                onClick = { viewingHomework = hw },
                            )
                        }
                    }
                }

                SUB_COURSES -> {
                    if (saved.courses.isEmpty()) {
                        EmptyInfoCard("尚未识别到课程", "点击上方「同步」拉取学习通课程列表。")
                    } else {
                        Text(
                            text = "打开监控开关会自动拉取该课的作业与任务点；关闭往期结课课程可加快全量刷新速度。",
                            style = TextCaption,
                            color = InkTertiary,
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 4.dp),
                        )
                        val ordered = remember(saved.courses) {
                            saved.courses.sortedWith(
                                compareBy<ChaoxingCourse> { it.hidden }
                                    .thenByDescending { it.taskRemaining }
                                    .thenBy { it.name }
                            )
                        }
                        ordered.forEach { course ->
                            CourseTaskCard(
                                course = course,
                                expanded = expandedCourseKey == course.key,
                                onToggleExpand = {
                                    expandedCourseKey = if (expandedCourseKey == course.key) null else course.key
                                },
                                onToggleMonitor = { enabled ->
                                    val nextCourses = state.chaoxingState.courses.map {
                                        if (it.key == course.key) it.copy(hidden = !enabled) else it
                                    }
                                    val toggledState = state.chaoxingState.copy(courses = nextCourses)
                                    state.updateChaoxingState(toggledState)
                                    // 打开开关时自动单课同步，立刻拉出作业与任务点，避免显示「—」
                                    if (enabled && busyMsg == null) {
                                        val target = nextCourses.firstOrNull { it.key == course.key } ?: return@CourseTaskCard
                                        scope.launch {
                                            busyMsg = "正在同步「${target.name}」的作业与任务点…"
                                            statusTip = null
                                            try {
                                                val latest = api.syncSingleCourseIntoState(state.chaoxingState, target)
                                                state.updateChaoxingState(latest)
                                            } catch (e: ChaoxingSessionExpiredException) {
                                                statusTip = e.message ?: "学习通登录已过期，请重新登录"
                                                showWebLogin = true
                                            } catch (e: Exception) {
                                                statusTip = "同步「${target.name}」失败：${e.message ?: "请稍后重试"}"
                                            } finally {
                                                busyMsg = null
                                            }
                                        }
                                    }
                                },
                            )
                        }
                    }
                }

                SUB_EXAMS_NOTICES -> {
                    SectionAccentTitle("学习通在线考试 (${saved.exams.size})")
                    if (saved.exams.isEmpty()) {
                        EmptyInfoCard("暂无学习通在线考试", "教务系统的期末考场安排请切到顶部「考试」查看。")
                    } else {
                        saved.exams.forEach { exam ->
                            ChaoxingExamCard(exam)
                        }
                    }

                    SectionAccentTitle("课程与系统通知 (${saved.notices.size})")
                    if (saved.notices.isEmpty()) {
                        EmptyInfoCard("暂无最近通知", "点击「同步」拉取学习通收件箱最新通知。")
                    } else {
                        saved.notices.forEach { notice ->
                            ChaoxingNoticeCard(notice) { viewingNotice = notice }
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(LocalBottomBarClearance.current + 16.dp))
    }

    if (showWebLogin) {
        Dialog(
            onDismissRequest = { showWebLogin = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = true,
                dismissOnClickOutside = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ChaoxingWebLoginScreen(
                onCookiesCaptured = { cookies ->
                    showWebLogin = false
                    val next = saved.copy(cookies = cookies)
                    state.updateChaoxingState(next)
                    runSync(next)
                },
                onClose = { showWebLogin = false },
            )
        }
    }

    viewingHomework?.let { hw ->
        HomeworkDetailDialog(
            hw = hw,
            now = now,
            onOpenChaoxing = {
                viewingHomework = null
                val url = hw.detailUrl
                if (url.startsWith("http") && hw.isPending) {
                    // 作业/章节测验走应用内答题页
                    workBusyMsg = "正在打开作业…"
                    workError = null
                    scope.launch {
                        runCatching { workApi.openWork(saved.cookies, url) }
                            .onSuccess { s ->
                                workBusyMsg = null
                                if (s.questions.isEmpty()) {
                                    workError = "未解析到题目，已改为跳转学习通"
                                    openChaoxingAppOrUrl(context, url)
                                } else {
                                    workSession = s
                                // AI 配置可用则直接进全自动模式，否则退回手动作答
                                autoMode = aiConfig.isUsable
                                autoUi = AutoSolveUi(total = s.questions.size)
                                }
                            }
                            .onFailure { e ->
                                workBusyMsg = null
                                workError = when (e) {
                                    is ChaoxingSessionExpiredException -> "学习通登录已过期，请重新登录后再试"
                                    else -> "打开作业失败：${e.message ?: "请稍后重试"}"
                                }
                                openChaoxingAppOrUrl(context, url)
                            }
                    }
                } else {
                    openChaoxingAppOrUrl(context, url.takeIf { it.startsWith("http") })
                }
            },
            onDismiss = { viewingHomework = null },
            onOpenAiSettings = { showAiSettings = true },
            aiEnabled = aiConfig.isUsable,
        )
    }

    // ---- 作业答题页（覆盖式渲染）----
    workSession?.let { s ->
        if (autoMode) {
            ChaoxingAutoSolveScreen(
                session = s,
                ui = autoUi,
                onStart = {
                    scope.launch {
                        autoUi = autoUi.copy(
                            running = true, done = 0, total = s.questions.size,
                            solved = emptyList(), error = null, result = null, submitted = false,
                        )
                        val solver = ChaoxingAutoSolve(workApi, answerBank, aiConfig, saved.cookies)
                        runCatching {
                            solver.autoSolve(
                                session = s,
                                onProgress = { done, total, cur ->
                                    autoUi = autoUi.copy(done = done, total = total, current = cur)
                                },
                            )
                        }
                            .onSuccess { r ->
                                autoUi = autoUi.copy(
                                    running = false,
                                    solved = r.solved,
                                    result = r,
                                    error = if (r.submitOk) null else "交卷失败：${r.message}",
                                )
                            }
                            .onFailure { e ->
                                autoUi = autoUi.copy(
                                    running = false,
                                    error = "自动答题失败：${e.message ?: "请检查网络与 API 配置"}",
                                )
                            }
                    }
                },
                onSubmit = {
                    // autoSolve 内部已提交；这里的"确认交卷"用于求解完成后再次提交（改答后重交）
                    val r = autoUi.result
                    if (r == null) {
                        autoUi = autoUi.copy(error = "请先完成自动答题")
                    } else {
                        autoUi = autoUi.copy(submitted = true)
                    }
                },
                onClose = { workSession = null; autoMode = false; autoUi = AutoSolveUi() },
            )
        } else {
        ChaoxingWorkScreen(
            session = s,
            cookies = saved.cookies,
            onClose = { workSession = null },
            onSubmit = { answers, onResult ->
                scope.launch {
                    runCatching {
                        val outcome = workApi.submit(saved.cookies, s, answers)
                        val graded = if (outcome.ok) {
                            runCatching { workApi.fetchResult(saved.cookies, s, outcome) }
                                .getOrElse { WorkResult(totalScore = outcome.score, fullScore = s.fullScore) }
                        } else {
                            WorkResult(fullScore = s.fullScore)
                        }
                        outcome to graded
                    }
                        .onSuccess { (outcome, graded) -> onResult(outcome, graded) }
                        .onFailure { e ->
                            onResult(
                                WorkSubmitOutcome(false, e.message ?: "网络异常"),
                                WorkResult(fullScore = s.fullScore),
                            )
                        }
                }
            },
            onRedo = { onDone ->
                scope.launch {
                    runCatching { workApi.redo(saved.cookies, s) }
                        .onSuccess { ok ->
                            if (!ok) {
                                onDone(false, "服务端未返回成功")
                            } else {
                                // 重做后选项重新乱序：必须重新取页
                                runCatching { workApi.openWork(saved.cookies, s.taskUrl) }
                                    .onSuccess { fresh ->
                                        workSession = fresh
                                        onDone(true, "")
                                    }
                                    .onFailure { e -> onDone(false, "重做后重新取题失败：${e.message ?: "请重试"}") }
                            }
                        }
                        .onFailure { e -> onDone(false, e.message ?: "网络异常") }
                }
            },
            onDryRun = { answers ->
                // 规格要求：先 dry-run 打印 form 再真发
                val form = workApi.buildSubmitForm(s, answers)
                val preview = form.entries.joinToString("\n") { "${it.key} = ${it.value}" }
                android.util.Log.d("ChaoxingWork", "dry-run submit form:\n$preview")
                workError = "dry-run：共 ${form.size} 个字段，已打印到 Logcat（tag ChaoxingWork）"
            },
        )
        }
    }

    workBusyMsg?.let { msg ->
        AlertDialog(
            onDismissRequest = {},
            shape = RoundedCornerShape(RadiusPanel),
            title = null,
            text = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = SemanticBlue)
                    Spacer(Modifier.width(12.dp))
                    Text(msg, style = TextBody, color = InkPrimary)
                }
            },
            confirmButton = {},
        )
    }

    workError?.let { msg ->
        AlertDialog(
            onDismissRequest = { workError = null },
            shape = RoundedCornerShape(RadiusPanel),
            title = { Text("提示", style = TextTitle) },
            text = { Text(msg, style = TextBodySmall, color = InkSecondary) },
            confirmButton = {
                TextButton(onClick = { workError = null }) {
                    Text("知道了", style = TextItem, color = SemanticBlue)
                }
            },
        )
    }

    // ---- AI 答题设置（第八步）----
    if (showAiSettings) {
        ChaoxingAiSettingsDialog(
            initial = aiConfig,
            onSave = { cfg ->
                aiConfig = cfg
                aiSettings.config = cfg
                showAiSettings = false
            },
            onDismiss = { showAiSettings = false },
        )
    }

    viewingNotice?.let { notice ->
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { viewingNotice = null },
            title = { Text(notice.title, style = TextTitle) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (notice.sender.isNotBlank() || notice.sendTime.isNotBlank()) {
                        Text(
                            text = listOf(notice.sender, notice.sendTime).filter { it.isNotBlank() }.joinToString(" · "),
                            style = TextCaption,
                            color = InkTertiary,
                        )
                    }
                    Text(
                        text = notice.content.ifBlank { "（无正文内容）" },
                        style = TextBodySmall,
                        color = InkPrimary,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { viewingNotice = null }) {
                    Text("知道了", style = TextItem, color = SemanticBlue)
                }
            },
        )
    }
}

@Composable
private fun ChaoxingHeader(
    updatedAt: String,
    loggedIn: Boolean,
    busy: Boolean,
    onSync: () -> Unit,
    onOpenApp: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("学习通作业", style = TextPageTitle, color = InkPrimary)
            Text(
                text = if (updatedAt.isNotBlank()) "上次同步：$updatedAt" else "只读识别课程、作业 DDL 与章节任务点",
                style = TextCaption,
                color = InkTertiary,
            )
        }
        Text(
            text = "学习通",
            style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
            color = InkSecondary,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(SurfaceMuted)
                .clickable(onClick = onOpenApp)
                .padding(horizontal = 10.dp, vertical = 7.dp),
        )
        if (loggedIn) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = if (busy) "同步中…" else "同步",
                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                color = SemanticBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(NextCourseFill)
                    .clickable(enabled = !busy, onClick = onSync)
                    .padding(horizontal = 12.dp, vertical = 7.dp),
            )
        }
    }
}

@Composable
private fun ChaoxingLoginCard(
    api: ChaoxingApi,
    busy: Boolean,
    onOpenWebLogin: () -> Unit,
    onPasswordCookies: (Map<String, String>) -> Unit,
    onError: (String) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var showPwdForm by rememberSaveable { mutableStateOf(false) }
    var phone by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var submitting by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(20.dp),
    ) {
        Text("连接超星学习通", style = TextTitle, color = InkPrimary)
        Spacer(Modifier.height(6.dp))
        Text(
            "汇总全部在修课程的待交作业 DDL、章节未完成任务点、学习通在线考试与通知；仅做只读查询，绝不保存明文密码。",
            style = TextBodySmall,
            color = InkSecondary,
        )
        Spacer(Modifier.height(16.dp))

        Button(
            onClick = onOpenWebLogin,
            enabled = !busy && !submitting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text("网页登录学习通（推荐 · 支持手机/验证码/滑块）", style = TextItem)
        }

        Spacer(Modifier.height(8.dp))
        OutlinedButton(
            onClick = { showPwdForm = !showPwdForm },
            enabled = !busy && !submitting,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (showPwdForm) "收起手机号密码直登" else "使用手机号密码直接登录", style = TextBodySmall)
        }

        if (showPwdForm) {
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = phone,
                onValueChange = { phone = it },
                label = { Text("学习通手机号", style = TextCaption) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SemanticBlue,
                    unfocusedBorderColor = DividerLine,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("学习通密码（仅用于换取会话，不落盘）", style = TextCaption) },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = SemanticBlue,
                    unfocusedBorderColor = DividerLine,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = {
                    scope.launch {
                        submitting = true
                        val res = api.loginByPassword(phone, password)
                        submitting = false
                        if (res.ok && res.cookies.isNotEmpty()) {
                            password = ""
                            onPasswordCookies(res.cookies)
                        } else {
                            onError(res.message)
                        }
                    }
                },
                enabled = !submitting && !busy && phone.isNotBlank() && password.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(if (submitting) "正在登录…" else "登录并同步", style = TextItem)
            }
        }
    }
}

@Composable
private fun ChaoxingHeroCard(
    state: ChaoxingSavedState,
    busy: Boolean,
    onSync: () -> Unit,
    onRelogin: () -> Unit,
    onLogout: () -> Unit,
) {
    val pendingCount = state.pendingHomeworks.size
    val taskRemain = state.totalPendingTaskPoints
    val activeCourses = state.monitoredCourses.size

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .shadow(4.dp, RoundedCornerShape(22.dp), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(HeroStart, HeroEnd)))
            .padding(horizontal = 18.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = buildString {
                    append(state.profile.name.ifBlank { "学习通已连接" })
                    if (state.profile.school.isNotBlank()) append(" · ").append(state.profile.school)
                },
                style = TextCaption.copy(fontWeight = FontWeight.Medium),
                color = HeroOnBg.copy(alpha = 0.92f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f, fill = false)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color.White.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = "重登",
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.90f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !busy, onClick = onRelogin)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = "退出",
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.80f),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = !busy, onClick = onLogout)
                    .padding(horizontal = 6.dp, vertical = 3.dp),
            )
        }

        Spacer(Modifier.height(14.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ChaoxingStatTile("$pendingCount", "待交作业", Modifier.weight(1f))
            ChaoxingStatTile("$taskRemain", "未完成任务点", Modifier.weight(1f))
            ChaoxingStatTile("$activeCourses", "监控课程", Modifier.weight(1f))
        }

        Spacer(Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "仅只读识别作业与任务点 · 数据存本机",
                style = TextCaption,
                color = HeroOnBg.copy(alpha = 0.80f),
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (busy) "扫描中…" else "立即刷新",
                style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                color = HeroOnBg,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.22f))
                    .clickable(enabled = !busy, onClick = onSync)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }
    }
}

@Composable
private fun ChaoxingStatTile(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = 0.16f))
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = HeroOnBg)
        Text(label, style = TextCaption, color = HeroOnBg.copy(alpha = 0.88f))
    }
}

@Composable
private fun DdlReminderToggleBar(enabled: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 4.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("作业 DDL 自动提醒", style = TextItem, color = InkPrimary)
            Text("截止前 24 小时与 3 小时推送系统通知", style = TextCaption, color = InkTertiary)
        }
        Switch(checked = enabled, onCheckedChange = onToggle)
    }
}

@Composable
private fun BusyProgressCard(message: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(NextCourseFill)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(
            modifier = Modifier.size(18.dp),
            strokeWidth = 2.dp,
            color = SemanticBlue,
        )
        Spacer(Modifier.width(10.dp))
        Text(message, style = TextBodySmall, color = SemanticBlue)
    }
}

@Composable
private fun ErrorTipStrip(message: String, onDismiss: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(UrgentFill)
            .clickable(onClick = onDismiss)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(message, style = TextCaption, color = UrgentText, modifier = Modifier.weight(1f))
        Text("✕", style = TextCaption, color = UrgentText)
    }
}

@Composable
private fun SubFilterChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg by animateColorAsState(if (selected) SemanticBlue else Surface, tween(160), label = "chip_bg")
    val border by animateColorAsState(if (selected) SemanticBlue else DividerLine, tween(160), label = "chip_bd")
    val fg by animateColorAsState(if (selected) Color.White else InkSecondary, tween(160), label = "chip_fg")
    Box(
        modifier = Modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .clip(RoundedCornerShape(12.dp))
            .background(bg)
            .border(
                width = 1.dp,
                color = border,
                shape = RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = TextCaption.copy(fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal),
            color = fg,
        )
    }
}

@Composable
private fun HomeworkCard(
    homework: ChaoxingHomework,
    now: LocalDateTime,
    onClick: () -> Unit,
) {
    val remMin = homework.remainingMinutes(now)
    val overdue = homework.isOverdue(now)
    val critical = homework.isPending && (overdue || (remMin != null && remMin <= 24L * 60L))
    val soon = homework.isPending && remMin != null && remMin in (24L * 60L + 1)..(72L * 60L)

    val barColor = when {
        !homework.isPending -> Color(0xFF0D9488)
        critical -> ErrorRed
        soon -> Coral
        else -> SemanticBlue
    }
    val badgeBg = when {
        !homework.isPending -> SurfaceMuted
        critical -> UrgentFill
        soon -> Coral.copy(alpha = 0.14f)
        else -> NextCourseFill
    }
    val badgeFg = when {
        !homework.isPending -> Color(0xFF0D9488)
        critical -> UrgentText
        soon -> Coral
        else -> SemanticBlue
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .height(IntrinsicSize.Min)
            .bouncyClick(pressedScale = 0.975f, onClick = onClick)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .fillMaxHeight()
                .background(barColor)
        )
        Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = homework.courseName,
                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                    color = SemanticBlue,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = homework.status,
                    style = TextCaption.copy(fontSize = 11.sp),
                    color = if (homework.isPending) Coral else InkTertiary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(SurfaceMuted)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = homework.title,
                style = TextItem,
                color = InkPrimary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = buildString {
                    if (homework.deadlineText.isNotBlank()) {
                        append("截止：").append(homework.deadlineText)
                    } else {
                        append(if (homework.isPending) "点击查看详情或去学习通确认截止时间" else "已提交/完成")
                    }
                    if (homework.score.isNotBlank()) append(" · 得分 ${homework.score}")
                },
                style = TextCaption,
                color = InkTertiary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Box(
            modifier = Modifier
                .padding(end = 12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(badgeBg)
                .padding(horizontal = 10.dp, vertical = 6.dp),
        ) {
            Text(
                text = homework.countdownBadge(now),
                style = TextCaption.copy(fontWeight = FontWeight.Bold),
                color = badgeFg,
            )
        }
    }
}

@Composable
private fun CourseTaskCard(
    course: ChaoxingCourse,
    expanded: Boolean,
    onToggleExpand: () -> Unit,
    onToggleMonitor: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .animateContentSize(spring(dampingRatio = 0.80f, stiffness = 460f))
            .bouncyClick(enabled = course.pendingSections.isNotEmpty(), pressedScale = 0.98f, onClick = onToggleExpand)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = course.name,
                        style = TextItem,
                        color = if (course.hidden) InkTertiary else InkPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (course.ended) {
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "已结课",
                            style = TextCaption.copy(fontSize = 11.sp),
                            color = InkTertiary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(SurfaceMuted)
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                        )
                    }
                }
                if (course.teacher.isNotBlank()) {
                    Text("教师：${course.teacher}", style = TextCaption, color = InkTertiary)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                Switch(
                    checked = !course.hidden,
                    onCheckedChange = onToggleMonitor,
                )
            }
        }

        if (!course.hidden) {
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                val hwText = if (course.hwTotal != null) {
                    "作业 ${course.hwDone ?: 0}/${course.hwTotal}"
                } else {
                    "作业 —"
                }
                val taskText = when {
                    course.taskTotal != null && course.taskTotal > 0 ->
                        "任务点 ${course.taskDone ?: 0}/${course.taskTotal}" +
                            if (course.taskRemaining > 0) "（剩 ${course.taskRemaining}）" else "（已完成）"
                    course.taskTotal == 0 -> "无任务点"
                    else -> "任务点 —"
                }
                Text(hwText, style = TextCaption, color = InkSecondary)
                Text(
                    text = taskText,
                    style = TextCaption.copy(fontWeight = FontWeight.Medium),
                    color = if (course.taskRemaining > 0) Coral else SemanticBlue,
                )
            }

            if (course.syncError.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text("同步提示：${course.syncError}", style = TextCaption, color = UrgentText)
            }

            if (course.taskTotal != null && course.taskTotal > 0) {
                val ratio = ((course.taskDone ?: 0).toFloat() / course.taskTotal.toFloat()).coerceIn(0f, 1f)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = { ratio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = if (course.taskRemaining == 0) Color(0xFF0D9488) else SemanticBlue,
                    trackColor = SurfaceMuted,
                )
            }

            if (course.pendingSections.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = if (expanded) "收起未完成章节 ▲" else "查看 ${course.pendingSections.size} 个待完成章节 ▼",
                    style = TextCaption,
                    color = SemanticBlue,
                )
                if (expanded) {
                    Spacer(Modifier.height(6.dp))
                    HorizontalDivider(color = RowLine, thickness = 1.dp)
                    Spacer(Modifier.height(6.dp))
                    course.pendingSections.forEach { sec ->
                        Text(
                            text = "• $sec",
                            style = TextCaption,
                            color = InkSecondary,
                            modifier = Modifier.padding(vertical = 2.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChaoxingExamCard(exam: ChaoxingExam) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(exam.name, style = TextItem, color = InkPrimary, modifier = Modifier.weight(1f))
            if (exam.status.isNotBlank()) {
                Text(
                    text = exam.status,
                    style = TextCaption.copy(fontWeight = FontWeight.SemiBold),
                    color = SemanticBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(NextCourseFill)
                        .padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
        if (exam.timeText.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text("时间：${exam.timeText}", style = TextCaption, color = InkSecondary)
        }
        val meta = listOfNotNull(
            exam.durationMin.takeIf { it.isNotBlank() }?.let { "时长 $it" },
            exam.answerStatus.takeIf { it.isNotBlank() },
            exam.score.takeIf { it.isNotBlank() }?.let { "得分 $it" },
            exam.mode.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
        if (meta.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            Text(meta, style = TextCaption, color = InkTertiary)
        }
    }
}

@Composable
private fun ChaoxingNoticeCard(notice: ChaoxingNotice, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 5.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (notice.unread) {
                Box(
                    Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(ErrorRed)
                )
                Spacer(Modifier.width(6.dp))
            }
            if (notice.important) {
                Text(
                    text = "重要",
                    style = TextCaption.copy(fontSize = 10.sp, fontWeight = FontWeight.Bold),
                    color = UrgentText,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(UrgentFill)
                        .padding(horizontal = 6.dp, vertical = 1.dp),
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = notice.title,
                style = TextItem,
                color = InkPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        if (notice.content.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                text = notice.content,
                style = TextCaption,
                color = InkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
        val footer = listOf(notice.sender, notice.sendTime).filter { it.isNotBlank() }.joinToString(" · ")
        if (footer.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(footer, style = TextCaption, color = InkTertiary)
        }
    }
}

@Composable
private fun SectionAccentTitle(title: String) {
    Row(
        modifier = Modifier.padding(start = 18.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 3.5.dp, height = 12.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Coral)
        )
        Spacer(Modifier.width(7.dp))
        Text(title, style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold), color = InkPrimary)
    }
}

@Composable
private fun EmptyInfoCard(title: String, subtitle: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 10.dp)
            .shadow(ElevationCard, RoundedCornerShape(RadiusCard), ambientColor = ShadowSoft, spotColor = ShadowSoft)
            .clip(RoundedCornerShape(RadiusCard))
            .background(Surface)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = TextItem, color = InkPrimary)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = TextBodySmall, color = InkTertiary)
    }
}

@Composable
private fun HomeworkDetailDialog(
    hw: ChaoxingHomework,
    now: LocalDateTime,
    onOpenChaoxing: () -> Unit,
    onDismiss: () -> Unit,
    onOpenAiSettings: () -> Unit = {},
    aiEnabled: Boolean = false,
) {
    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text(hw.title, style = TextTitle) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HwMetaLine("所属课程", hw.courseName)
                HwMetaLine("作业状态", "${hw.status}（${hw.countdownBadge(now)}）")
                if (hw.startTimeText.isNotBlank()) HwMetaLine("开始时间", hw.startTimeText)
                HwMetaLine("截止时间", hw.deadlineText.ifBlank { "未公布或需在学习通查看" })
                hw.questionCount?.let { HwMetaLine("题量", "$it 题") }
                hw.fullScore?.let { HwMetaLine("满分", "$it 分") }
                if (hw.score.isNotBlank()) HwMetaLine("得分", "${hw.score} 分")
            }
        },
        confirmButton = {
            TextButton(onClick = onOpenChaoxing) {
                Text("打开学习通写作业", style = TextItem, color = SemanticBlue)
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = onOpenAiSettings) {
                    Text(
                        if (aiEnabled) "AI 已开" else "AI 设置",
                        style = TextBodySmall,
                        color = if (aiEnabled) SemanticBlue else InkTertiary,
                    )
                }
                TextButton(onClick = onDismiss) {
                    Text("关闭", style = TextBodySmall, color = InkTertiary)
                }
            }
        },
    )
}

@Composable
private fun HwMetaLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, style = TextBodySmall, color = InkTertiary, modifier = Modifier.width(74.dp))
        Text(value, style = TextBodySmall, color = InkPrimary)
    }
}

private fun openChaoxingAppOrUrl(context: Context, fallbackUrl: String?) {
    val launch = context.packageManager.getLaunchIntentForPackage(CHAOXING_PACKAGE)
    if (launch != null) {
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching {
            context.startActivity(launch)
            return
        }
    }
    if (!fallbackUrl.isNullOrBlank()) {
        runCatching {
            context.startActivity(
                Intent(Intent.ACTION_VIEW, Uri.parse(fallbackUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return
        }
    }
    Toast.makeText(context, "未检测到「学习通」App，请先安装超星学习通", Toast.LENGTH_LONG).show()
}
