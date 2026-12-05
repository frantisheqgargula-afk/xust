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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import com.zhou.kebiao.ui.components.LiquidNavItem
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.liquidTabTransitionSpec
import com.zhou.kebiao.ui.settings.SettingsScreen
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.SemanticBlue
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
    val scope = rememberCoroutineScope()
    var tab by rememberSaveable { mutableIntStateOf(requestedTab) }
    var academicSubTab by rememberSaveable { mutableIntStateOf(requestedAcademicSubTab) }
    var lifeSubTab by rememberSaveable { mutableIntStateOf(requestedLifeSubTab) }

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
        showWebSync = true
    }

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) appState.setClassReminder(false)
    }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            WidgetRefresher.refreshAll(context.applicationContext)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            appState.classReminderEnabled &&
            ContextCompat.checkSelfPermission(
                context, Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // 启动 2.5 秒后低频静默检查更新（每 12 小时最多检查一次，避免拖慢冷启动）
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
                AnimatedContent(
                    targetState = tab,
                    transitionSpec = { liquidTabTransitionSpec(targetState > initialState) },
                    label = "main_tab",
                    modifier = Modifier.fillMaxSize(),
                ) { activeTab ->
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

            LiquidGlassBottomBar(
                items = navItems,
                selectedIndex = tab,
                onSelect = { tab = it },
                modifier = Modifier.align(Alignment.BottomCenter),
            )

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
