package com.zhou.kebiao.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.zhou.kebiao.chaoxing.AutoSolveUi
import com.zhou.kebiao.chaoxing.ChaoxingWorkApi
import com.zhou.kebiao.chaoxing.ChaoxingAutoSolveScreen
import com.zhou.kebiao.chaoxing.ChaoxingAutoSolve
import com.zhou.kebiao.chaoxing.ChaoxingApi
import com.zhou.kebiao.chaoxing.ChaoxingAnswerBank
import com.zhou.kebiao.chaoxing.ChaoxingAiSettingsDialog
import com.zhou.kebiao.chaoxing.ChaoxingAiSettings
import androidx.compose.material3.Surface
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import com.zhou.kebiao.data.AutoBackup
import com.zhou.kebiao.ui.components.NoticeTone
import com.zhou.kebiao.ui.components.InlineNotice
import com.zhou.kebiao.data.rememberOnlineState
import com.zhou.kebiao.data.TimetableStore
import com.zhou.kebiao.life.LIFE_TAB_PARCEL
import com.zhou.kebiao.life.LIFE_TAB_QUZHI
import com.zhou.kebiao.life.LifeScreen
import com.zhou.kebiao.notify.AutoMuteManager
import com.zhou.kebiao.notify.ClassReminder
import com.zhou.kebiao.notify.LiveCapsuleNotifier
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_CHAOXING
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_EXAMS
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_GRADES
import com.zhou.kebiao.ui.academic.ACADEMIC_SUB_ROOMS
import com.zhou.kebiao.ui.academic.AcademicScreen
import com.zhou.kebiao.ui.components.LiquidGlassBottomBar
import com.zhou.kebiao.ui.components.glass.LiquidGlassNavBarGl
import com.zhou.kebiao.ui.components.LiquidNavItem
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.liquidTabTransitionSpec
import com.zhou.kebiao.ui.settings.SettingsScreen
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.today.TodayScreen
import com.zhou.kebiao.ui.web.SyncTarget
import com.zhou.kebiao.ui.web.WebImportScreen
import com.zhou.kebiao.ui.week.WeekScreen
import com.zhou.kebiao.update.AppReleaseInfo
import com.zhou.kebiao.update.AppUpdateDialog
import com.zhou.kebiao.update.AppUpdater
import com.zhou.kebiao.update.UpdateCheckResult
import com.zhou.kebiao.widget.WidgetRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

const val TAB_TODAY = 0
const val TAB_WEEK = 1
const val TAB_ACADEMIC = 2
const val TAB_LIFE = 3
const val TAB_SETTINGS = 4

/**
 * 底部导航栏的玻璃实现。
 *
 * - [Optics]：Compose 绘制近似（默认）。零兼容风险，弹窗层级正常。
 * - [GlRefraction]：GLES 3.0 真折射。观感最接近真实玻璃，
 *   但需要一块独立的 GLSurfaceView 层，**会盖住 Compose 的 Dialog / Popup**。
 *   因此默认关闭，由「设置」里的实验开关启用。
 */
enum class GlassEngine { Optics, GlRefraction }

@Composable
fun AppRoot(
    state: AppState? = null,
    requestedTab: Int = TAB_TODAY,
    requestedAcademicSubTab: Int = ACADEMIC_SUB_CHAOXING,
    requestedLifeSubTab: Int = LIFE_TAB_QUZHI,
    tabSignal: Int = 0,
) {
    val context = LocalContext.current
    val appState = state ?: remember {
        val app = context.applicationContext
        AppState(app, TimetableStore(File(app.filesDir, "timetable.json")))
    }
    // A-1：数据异步载入。AppState 构造只给默认值，真实数据在 IO 线程回填，
    // 避免冷启动首帧被 8 个 JSON 的同步磁盘读阻塞。
    LaunchedEffect(appState) {
        if (!appState.hydrated) {
            appState.hydrate()
        }
    }
    // A-2：跨 tab 保存 UI 状态（滚动位置、子标签、展开态）。
    // 必须在 AnimatedContent 外层创建，否则切换时随子树一起销毁。
    val saveableStateHolder = rememberSaveableStateHolder()
    val scope = rememberCoroutineScope()
    // D-1：网络状态。断网时顶部显示持久细条，避免用户等 15-22 秒超时
    val onlineState = rememberOnlineState()
    val online by onlineState
    // F-1：通知权限只自动请求一次，且在有课表之后（情境化）
    var notificationAsked by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(requestedTab) }
    var academicSubTab by rememberSaveable { mutableIntStateOf(requestedAcademicSubTab) }
    var lifeSubTab by rememberSaveable { mutableIntStateOf(requestedLifeSubTab) }

    // ---- 液态玻璃引擎开关（实验）----
    // GlRefraction 需要独立 GLSurfaceView 层，会盖住 Compose 弹窗，故默认关闭。
    // 开关状态持久化在 ui_prefs，设置页可切换。
    val glassPrefs = remember {
        context.getSharedPreferences("ui_prefs", android.content.Context.MODE_PRIVATE)
    }
    var glassEngine by remember {
        mutableStateOf(
            if (glassPrefs.getBoolean(com.zhou.kebiao.ui.settings.KEY_GLASS_GL, false)) {
                GlassEngine.GlRefraction
            } else {
                GlassEngine.Optics
            },
        )
    }
    // GL 折射需要「背后内容」的真实 View。当前无可靠的承载方式：
// 把页面塞进 AndroidView 会导致 content 不被渲染（曾造成整页白屏）。
// 因此保持为 null，GL 模式会安全回退到绘制近似版。
    var glassBackdropView by remember { mutableStateOf<android.view.View?>(null) }

    LaunchedEffect(tabSignal) {
        if (tabSignal > 0) {
            tab = requestedTab.coerceIn(TAB_TODAY, TAB_SETTINGS)
            if (tab == TAB_ACADEMIC) {
                academicSubTab = requestedAcademicSubTab.coerceIn(ACADEMIC_SUB_CHAOXING, ACADEMIC_SUB_ROOMS)
            } else if (tab == TAB_LIFE) {
                lifeSubTab = requestedLifeSubTab.coerceIn(LIFE_TAB_QUZHI, LIFE_TAB_PARCEL)
            }
        }
    }

    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) scope.launch { appState.importPdf(uri) }
    }

    var showImportChooser by rememberSaveable { mutableStateOf(false) }
    var showWebSync by rememberSaveable { mutableStateOf(false) }
    var syncTargets by remember { mutableStateOf(SyncTarget.entries.toSet()) }
    var pendingUpdate by remember { mutableStateOf<AppReleaseInfo?>(null) }
    val updatePrefs = remember { UiPrefs(context.applicationContext) }

    fun openSync(targets: Set<SyncTarget>) {
        syncTargets = targets
        // B-2：覆盖类操作前自动快照。教务同步会整批替换课表/成绩/考试，
        // 万一同步结果异常（例如教务返回空数据），用户还能回到同步前。
        // 快照在 IO 线程做，失败不阻断同步（见 AutoBackup.snapshot 已内部 catch）。
        scope.launch {
            withContext(Dispatchers.IO) {
                AutoBackup(context.applicationContext).snapshot("同步前")
            }
        }
        showWebSync = true
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        // 拒绝后不要静默关掉提醒；只是保持提醒关闭状态，设置页会有横幅提示可重新开启
        if (!granted) appState.setClassReminder(false)
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            WidgetRefresher.refreshAll(context.applicationContext)
        }
        /*
         * F-1：通知权限改为**情境化请求**。
         *
         * 旧实现在冷启动立刻弹 POST_NOTIFICATIONS —— 用户还没看到任何价值
         * 就被要权限，拒绝率高，而且拒绝后 `setClassReminder(false)` 会悄悄关掉提醒，
         * 用户完全不知道发生了什么。
         *
         * 现在拆成两段：
         *  1. 首次启动**不请求**，直接去这里做静默准备（刷新小组件、检查更新）
         *  2. 等用户真的有了课表（导入/同步成功）再请求 —— 见下方 LaunchedEffect
         */
        delay(2500L)
        val nowMs = System.currentTimeMillis()
        if (nowMs - updatePrefs.lastUpdateCheckMs >= 12L * 3600L * 1000L) {
            updatePrefs.lastUpdateCheckMs = nowMs
            val res = AppUpdater.checkLatestRelease(context.applicationContext)
            if (res is UpdateCheckResult.UpdateAvailable &&
                res.info.tagName != updatePrefs.ignoredUpdateTag
            ) {
                pendingUpdate = res.info
            }
        }
    }

    /*
     * F-1：有课表 + 提醒开着 + 还没授权 → 在“用户已经看到价值”时请求权限。
     *
     * 触发时机：首次导入/同步课表后。此时用户刚看到课表，能理解
     * “上课提醒”为什么要通知权限，接受度最高。
     * 用 hasAskedNotification 标记确保只自动弹一次，避免反复打扰。
     */
    LaunchedEffect(appState.timetable.courses.size, appState.classReminderEnabled) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return@LaunchedEffect
        if (appState.timetable.courses.isEmpty()) return@LaunchedEffect
        if (!appState.classReminderEnabled) return@LaunchedEffect
        if (notificationAsked) return@LaunchedEffect
        val granted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            notificationAsked = true
            return@LaunchedEffect
        }
        // 有课表了才请求：这是"情境化"的关键
        notificationAsked = true
        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    LaunchedEffect(appState.timetable, appState.classReminderEnabled) {
        withContext(Dispatchers.IO) {
            if (appState.classReminderEnabled) {
                ClassReminder.reschedule(context.applicationContext, appState.timetable)
            } else {
                ClassReminder.cancelAll(context.applicationContext)
            }
        }
    }

    LaunchedEffect(appState.timetable, appState.autoMuteEnabled, appState.autoMuteSilent) {
        withContext(Dispatchers.IO) {
            AutoMuteManager.reschedule(
                context.applicationContext,
                appState.timetable,
                appState.autoMuteEnabled,
                appState.autoMuteSilent,
            )
        }
    }

    LaunchedEffect(appState.timetable, appState.liveCapsuleEnabled) {
        withContext(Dispatchers.IO) {
            LiveCapsuleNotifier.refreshClassCapsule(
                context.applicationContext,
                appState.timetable,
                appState.liveCapsuleEnabled,
            )
        }
    }

    val navItems = listOf(
        LiquidNavItem("今天", Icons.Filled.Home),
        LiquidNavItem("课表", Icons.Filled.DateRange),
        LiquidNavItem("学业", Icons.Filled.Star, badgeCount = appState.chaoxingState.pendingHomeworks.size),
        LiquidNavItem("生活", Icons.Filled.Favorite, badgeCount = appState.parcelState.pendingItems.size),
        LiquidNavItem("设置", Icons.Filled.Settings),
    )

    Scaffold(
        containerColor = Canvas,
        contentWindowInsets = WindowInsets.statusBars,
    ) { inner ->
        Box(Modifier.fillMaxSize().padding(inner)) {
            CompositionLocalProvider(LocalBottomBarClearance provides 96.dp) {
                Column(Modifier.fillMaxSize()) {
                    // D-1：断网时顶部持久细条。之前的实现没有任何网络感知，
                    // 用户点同步后要等 15-22 秒超时才收到错误。
                    if (!online) {
                        InlineNotice(
                            text = "当前无网络 · 同步与刷新不可用",
                            tone = NoticeTone.Warning,
                        )
                    }
                    Box(Modifier.fillMaxSize().weight(1f)) {
                        AnimatedContent(
                    targetState = tab,
                    transitionSpec = { liquidTabTransitionSpec(targetState > initialState) },
                    label = "main_tab",
                    modifier = Modifier.fillMaxSize(),
                ) { activeTab ->
                    /**
                     * A-2：用 [SaveableStateHolder] 保存每个 tab 的 UI 状态。
                     *
                     * `AnimatedContent` 在切 tab 时会销毁旧的 composable，
                     * 其中的 `rememberScrollState()` / `rememberSaveable` 随之丢失 ——
                     * 表现为"切走再切回来，列表滚回顶部、展开态重置"。
                     *
                     * `saveableStateHolder.SaveableStateProvider(key)` 会按 key 保存并恢复
                     * 子树里的所有可保存状态，比逐个改 `rememberSaveable` 更彻底。
                     */
                    saveableStateHolder.SaveableStateProvider(activeTab) {
                        when (activeTab) {
                        TAB_TODAY -> TodayScreen(
                            state = appState,
                            onRequestSync = { openSync(SyncTarget.entries.toSet()) },
                            onOpenExams = {
                                academicSubTab = ACADEMIC_SUB_EXAMS
                                tab = TAB_ACADEMIC
                            },
                            onOpenHomework = {
                                academicSubTab = ACADEMIC_SUB_CHAOXING
                                tab = TAB_ACADEMIC
                            },
                            onOpenParcels = {
                                lifeSubTab = LIFE_TAB_PARCEL
                                tab = TAB_LIFE
                            },
                        )
                        TAB_WEEK -> WeekScreen(
                            state = appState,
                            onRequestImport = { showImportChooser = true },
                        )
                        TAB_ACADEMIC -> AcademicScreen(
                            state = appState,
                            selectedSubTab = academicSubTab,
                            onSelectSubTab = { academicSubTab = it },
                            onRequestSyncGrades = { openSync(setOf(SyncTarget.GRADES, SyncTarget.EXAMS)) },
                            onRequestSyncExams = { openSync(setOf(SyncTarget.EXAMS, SyncTarget.GRADES)) },
                        )
                        TAB_LIFE -> LifeScreen(
                            state = appState,
                            selectedSubTab = lifeSubTab,
                            onSelectSubTab = { lifeSubTab = it },
                        )
                        else -> SettingsScreen(
                            state = appState,
                            onRequestSyncAll = { openSync(SyncTarget.entries.toSet()) },
                            onUpdateAvailable = { pendingUpdate = it },
                        )
                        }
                    }
                    }
                }
            }
            }

            // 悬浮玻璃栏下方的柔和背景渐隐，提升文字叠加可读性
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(84.dp)
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, Canvas.copy(alpha = 0.68f))
                        )
                    ),
            )

            /**
             * 底部导航栏。
             *
             * [glassEngine] 切换两套实现：
             *  - [GlassEngine.Optics]（默认）：Compose 绘制近似，零兼容风险，
             *    Dialog / Popup 层级正常。
             *  - [GlassEngine.GlRefraction]：GLES 3.0 真折射，观感最接近真实玻璃，
             *    但需要一块独立的 GLSurfaceView 层 —— 它会盖住 Compose 的弹窗，
             *    因此仅在「设置 → 液态玻璃（实验）」开启时使用。
             */
            if (glassEngine == GlassEngine.GlRefraction) {
                /**
                 * GL 折射版底栏。
                 *
                 * [glassBackdropView] 需要一块**独立的、不承载页面内容**的背景 View。
                 * 早期实现曾把整个页面塞进 AndroidView 来取得该 View，
                 * 结果 content 未被渲染 → 整页白屏。这里不再包裹内容，
                 * 仅在没有 backdrop 时回退到绘制近似版，保证界面永远可用。
                 */
                if (glassBackdropView != null) {
                    LiquidGlassNavBarGl(
                        items = navItems,
                        selectedIndex = tab,
                        onSelect = { tab = it },
                        backdropView = glassBackdropView,
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                } else {
                    // 没有可用的背景 View：回退，避免 GL 层画不出东西
                    LiquidGlassBottomBar(
                        items = navItems,
                        selectedIndex = tab,
                        onSelect = { tab = it },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }
            } else {
                LiquidGlassBottomBar(
                    items = navItems,
                    selectedIndex = tab,
                    onSelect = { tab = it },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            if (appState.importing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Canvas.copy(alpha = 0.6f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = SemanticBlue)
                }
            }
        }
    }

    // ---- 作业答题全屏覆盖层 ----
    // 必须画在 Scaffold 之外：否则会被顶部子标签挤压、底部被悬浮玻璃导航栏遮挡。
    appState.workFlow?.let { flow ->
        WorkFlowOverlay(state = appState, flow = flow)
    }

    if (showImportChooser) {
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { showImportChooser = false },
            title = { Text("同步与导入") },
            text = {
                Column {
                    Text("同步西科大教务：登录后一键拉取课表、历年成绩与考试安排（支持 WebVPN）。")
                    Spacer(Modifier.height(6.dp))
                    Text("选择本地 PDF：导入已下载好的课表 PDF 文件。")
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showImportChooser = false
                    openSync(SyncTarget.entries.toSet())
                }) {
                    Text("同步教务系统")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showImportChooser = false
                    picker.launch(arrayOf("application/pdf"))
                }) {
                    Text("选择本地 PDF")
                }
            },
        )
    }

    if (showWebSync) {
        Dialog(
            onDismissRequest = { showWebSync = false },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            WebImportScreen(
                state = appState,
                initialTargets = syncTargets,
                onClose = { showWebSync = false },
            )
        }
    }

    appState.importError?.let { reason ->
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { appState.dismissImportError() },
            title = { Text("没能导入") },
            text = { Text(reason) },
            confirmButton = {
                TextButton(onClick = { appState.dismissImportError() }) { Text("知道了") }
            },
        )
    }

    // B-1：数据损坏提示。
    // 旧实现会把损坏的 JSON 静默当成"首次启动"，用户看到空课表却毫无提示。
    // 现在原文件已保留为 .corrupted-时间.json，这里明确告知并提供恢复入口。
    appState.corruptionNotice?.let { notice ->
        AlertDialog(
            shape = RoundedCornerShape(RadiusPanel),
            onDismissRequest = { appState.dismissCorruptionNotice() },
            title = { Text("${notice.label}读取失败", style = TextTitle) },
            text = {
                Column {
                    Text(
                        "数据文件无法解析，已保留原始文件备份，当前显示为空${notice.label}。",
                        style = TextBodySmall,
                        color = InkPrimary,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("原因：${notice.reason}", style = TextCaption, color = InkTertiary)
                    if (notice.hasBackup) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "备份：${notice.backupPath.substringAfterLast('/')}",
                            style = TextCaption,
                            color = SemanticBlue,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "建议重新同步教务数据，或在「备份与数据迁移」里尝试恢复。",
                        style = TextCaption,
                        color = InkTertiary,
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { appState.dismissCorruptionNotice() }) {
                    Text("知道了", style = TextItem, color = SemanticBlue)
                }
            },
        )
    }

    pendingUpdate?.let { info ->
        AppUpdateDialog(
            info = info,
            onIgnoreVersion = {
                updatePrefs.ignoredUpdateTag = info.tagName
                pendingUpdate = null
            },
            onDismiss = { pendingUpdate = null },
        )
    }
}

/**
 * 作业答题全屏覆盖层。
 *
 * 为什么要在这里而不是 ChaoxingScreen 内部：
 * 初版把答题页塞进 AcademicScreen 的子标签内容区，结果：
 *  1) 顶部仍显示「作业/成绩/考试/空教室」标签行，页面被挤掉一大块；
 *  2) 底部「重新求解 / 确认交卷」被悬浮玻璃导航栏盖住，点不到。
 * 全屏页必须画在 Scaffold 的 content 之上，这里用 Surface 铺满并吃掉返回手势。
 */
@Composable
private fun WorkFlowOverlay(state: AppState, flow: WorkFlowState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val api = remember { ChaoxingApi() }
    val workApi = remember { ChaoxingWorkApi(api) }
    val aiSettings = remember { ChaoxingAiSettings.create(context.applicationContext) }
    val bank = remember {
        ChaoxingAnswerBank(File(context.applicationContext.filesDir, "chaoxing_answers.json"))
    }
    val cookies = state.chaoxingState.cookies
    var cfg by remember { mutableStateOf(aiSettings.config) }
    var ui by remember { mutableStateOf(AutoSolveUi(total = flow.session.questions.size)) }
    var showSettings by remember { mutableStateOf(false) }
    var session by remember { mutableStateOf(flow.session) }
    // 「‹ 返回」与系统返回键共用同一套逻辑，避免两处行为不一致
    var showExitConfirm by remember { mutableStateOf(false) }

    fun requestClose() {
        // 求解/提交进行中：明确告知，避免"按了返回没反应"被当成卡死
        if (ui.running || ui.submitting) {
            ui = ui.copy(error = "正在${if (ui.submitting) "提交" else "求解"}中，请稍候再退出")
            return
        }
        if (ui.solved.isNotEmpty() && !ui.submitted) {   // 已求解未提交 → 二次确认
            showExitConfirm = true
        } else {
            state.closeWorkFlow()
        }
    }

    /**
     * 系统返回键。
     *
     * 事故修复：初版覆盖层没有 BackHandler，返回键直接穿透到 Activity，
     * 表现为"按返回整个 App 直接退出"，而不是回到上一个界面。
     * 项目里其它全屏页（WebImportScreen / EmptyRoomScreen）都有 BackHandler，这里漏了。
     */
    androidx.activity.compose.BackHandler {
        requestClose()
    }

    androidx.compose.material3.Surface(
        Modifier.fillMaxSize(),
        color = Canvas,
    ) {
        // 覆盖层画在 Scaffold 之外，拿不到 Scaffold 的 contentWindowInsets，
        // 必须自己加状态栏/导航栏内边距，否则「返回」会被状态栏图标压住。
        Box(
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
        ) {
            ChaoxingAutoSolveScreen(
            session = session,
            ui = ui,
            onSolve = {
                scope.launch {
                    ui = ui.copy(
                        running = true, done = 0, total = session.questions.size,
                        solved = emptyList(), result = null, error = null,
                        solvedReady = false, submitted = false,
                    )
                    val solver = ChaoxingAutoSolve(workApi, bank, cfg, cookies)
                    runCatching { solver.solveAll(session) { done, total, cur ->
                        ui = ui.copy(done = done, total = total, current = cur)
                    } }
                        .onSuccess { list ->
                            ui = ui.copy(running = false, solved = list, solvedReady = true)
                        }
                        .onFailure { e ->
                            ui = ui.copy(running = false, error = "求解失败：${e.message ?: "未知错误"}")
                        }
                }
            },
            onSubmit = {
                scope.launch {
                    ui = ui.copy(submitting = true, error = null)
                    val solver = ChaoxingAutoSolve(workApi, bank, cfg, cookies)
                    runCatching { solver.submitAndGrade(session, ui.solved) }
                        .onSuccess { r ->
                            ui = ui.copy(
                                submitting = false,
                                submitted = r.submitOk,
                                result = r,
                                error = if (r.submitOk) null else "交卷失败：${r.message}",
                            )
                        }
                        .onFailure { e ->
                            ui = ui.copy(submitting = false, error = "交卷失败：${e.message ?: "网络异常"}")
                        }
                }
            },
            onRedo = {
                scope.launch {
                    val base = ui.result ?: return@launch
                    ui = ui.copy(running = true, error = null)
                    val solver = ChaoxingAutoSolve(workApi, bank, cfg, cookies)
                    runCatching {
                        solver.redoAndResubmit(
                            session = session,
                            previous = base,
                            onSessionRefreshed = { session = it },
                        ) { done, total, cur ->
                            ui = ui.copy(done = done, total = total, current = cur)
                        }
                    }
                        .onSuccess { r ->
                            ui = ui.copy(running = false, result = r, solved = r.solved)
                        }
                        .onFailure { e ->
                            ui = ui.copy(running = false, error = "重做失败：${e.message ?: "网络异常"}")
                        }
                }
            },
            onClose = { requestClose() },
            onOpenAiSettings = { showSettings = true },
            onClearBank = {
                bank.clear()
                ui = AutoSolveUi(total = session.questions.size)
            },
        )
        }
    }

    // 已求解但未提交时退出，给一次确认（避免误触返回丢掉整轮求解结果）
    if (showExitConfirm) {
        AlertDialog(
            onDismissRequest = { showExitConfirm = false },
            shape = RoundedCornerShape(RadiusPanel),
            title = { Text("退出本次答题？", style = TextTitle) },
            text = {
                Text(
                    "已求解 ${ui.solved.count { it.answered }}/${ui.total} 题但尚未交卷，退出后本次结果不会保存。",
                    style = TextBodySmall,
                    color = InkSecondary,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showExitConfirm = false
                    state.closeWorkFlow()
                }) { Text("退出", style = TextItem, color = Coral) }
            },
            dismissButton = {
                TextButton(onClick = { showExitConfirm = false }) {
                    Text("继续答题", style = TextItem, color = SemanticBlue)
                }
            },
        )
    }

    if (showSettings) {
        ChaoxingAiSettingsDialog(
            initial = cfg,
            onSave = { newCfg ->
                cfg = newCfg
                aiSettings.config = newCfg
                showSettings = false
            },
            onDismiss = { showSettings = false },
        )
    }
}