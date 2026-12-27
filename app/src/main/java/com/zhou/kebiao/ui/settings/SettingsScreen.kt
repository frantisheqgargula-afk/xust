package com.zhou.kebiao.ui.settings

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.isTraversalGroup
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.traversalIndex
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.zhou.kebiao.data.AppBackupManager
import com.zhou.kebiao.data.AutoBackup
import com.zhou.kebiao.data.CrashGuard
import com.zhou.kebiao.data.SyncStamp
import com.zhou.kebiao.notify.AutoMuteManager
import com.zhou.kebiao.ui.AppState
import com.zhou.kebiao.ui.UiPrefs
import com.zhou.kebiao.ui.components.GlassDemoCard
import com.zhou.kebiao.ui.components.GlassSearchBar
import com.zhou.kebiao.ui.components.LiquidSegmentedBar
import com.zhou.kebiao.ui.components.LocalBottomBarClearance
import com.zhou.kebiao.ui.components.bouncyClick
import com.zhou.kebiao.ui.components.describeError
import com.zhou.kebiao.ui.components.prismalBackdrop
import com.zhou.kebiao.ui.components.rememberGlassBackdrop
import com.zhou.kebiao.ui.theme.ActivePalette
import com.zhou.kebiao.ui.theme.AppThemeStyle
import com.zhou.kebiao.ui.theme.Canvas
import com.zhou.kebiao.ui.theme.CardPadding
import com.zhou.kebiao.ui.theme.Coral
import com.zhou.kebiao.ui.theme.DarkModeOption
import com.zhou.kebiao.ui.theme.DividerLine
import com.zhou.kebiao.ui.theme.ElevationCard
import com.zhou.kebiao.ui.theme.ErrorRed
import com.zhou.kebiao.ui.theme.InkPrimary
import com.zhou.kebiao.ui.theme.InkSecondary
import com.zhou.kebiao.ui.theme.InkTertiary
import com.zhou.kebiao.ui.theme.NextCourseFill
import com.zhou.kebiao.ui.theme.PagePaddingH
import com.zhou.kebiao.ui.theme.RadiusCard
import com.zhou.kebiao.ui.theme.RadiusPanel
import com.zhou.kebiao.ui.theme.RowLine
import com.zhou.kebiao.ui.theme.SemanticBlue
import com.zhou.kebiao.ui.theme.ShadowSoft
import com.zhou.kebiao.ui.theme.Space2
import com.zhou.kebiao.ui.theme.Space4
import com.zhou.kebiao.ui.theme.Space8
import com.zhou.kebiao.ui.theme.Space12
import com.zhou.kebiao.ui.theme.Space16
import com.zhou.kebiao.ui.theme.Space32
import com.zhou.kebiao.ui.theme.Surface
import com.zhou.kebiao.ui.theme.SurfaceMuted
import com.zhou.kebiao.ui.theme.TextBodySmall
import com.zhou.kebiao.ui.theme.TextCaption
import com.zhou.kebiao.ui.theme.TextItem
import com.zhou.kebiao.ui.theme.TextPageTitle
import com.zhou.kebiao.ui.theme.TextTitle
import com.zhou.kebiao.ui.theme.TouchTargetMin
import com.zhou.kebiao.update.AppReleaseInfo
import com.zhou.kebiao.update.AppUpdater
import com.zhou.kebiao.update.UpdateCheckResult
import com.zhou.kebiao.widget.WidgetRefresher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
    state: AppState,
    onRequestSyncAll: () -> Unit = {},
    onUpdateAvailable: (AppReleaseInfo) -> Unit = {},
) {
    val timetable = state.timetable
    var editing by remember { mutableStateOf<SettingField?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var settingQuery by rememberSaveable { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val context = LocalContext.current
    val currentVersionName = remember { AppUpdater.installedVersionName(context) }
    val notificationsAllowed = NotificationManagerCompat.from(context).areNotificationsEnabled()
    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        state.setClassReminder(granted)
    }

    val wallpaperPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val ok = state.saveWallpaper(uri)
                Toast.makeText(
                    context,
                    if (ok) "课表背景图已设置" else "读取图片失败，请换一张试试",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val backupExporter = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) { AppBackupManager.exportToUri(context, uri) }
                res.onSuccess {
                    Toast.makeText(context, "已导出全量备份（${it.files.size} 项数据）", Toast.LENGTH_LONG).show()
                }.onFailure {
                    Toast.makeText(context, "导出失败：" + describeError(it), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val backupImporter = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                // B-2：恢复会覆盖当前全部数据，先自动快照，给用户一条退路
                withContext(Dispatchers.IO) { AutoBackup(context).snapshot("恢复前") }
                val res = withContext(Dispatchers.IO) { AppBackupManager.importFromUri(context, uri) }
                res.onSuccess { summary ->
                    state.reloadAllAfterRestore()
                    Toast.makeText(
                        context,
                        "已恢复 ${summary.restoredFiles} 项数据与 ${summary.restoredPrefs} 项设置",
                        Toast.LENGTH_LONG,
                    ).show()
                }.onFailure {
                    Toast.makeText(context, "恢复失败：" + describeError(it), Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    val hasDndPermission = AutoMuteManager.hasDndPermission(context)
    val kbText = remember(context) { SyncStamp.label(context, SyncStamp.KEY_TIMETABLE).ifBlank { "课表：尚未同步" } }
    val gradeText = remember(context) { SyncStamp.label(context, SyncStamp.KEY_GRADES).ifBlank { "成绩：尚未同步" } }
    val kbStale = remember(context) { SyncStamp.isStale(context, SyncStamp.KEY_TIMETABLE, 7) }
    val gradeStale = remember(context) { SyncStamp.isStale(context, SyncStamp.KEY_GRADES, 1) }
    val autoSnaps = remember(context) { AutoBackup(context).list() }
    val crashLogs = remember(context) { CrashGuard.listAll(context) }

    val groups = buildList<SettingSearchGroup<SettingContent>> {
        add(settingsGroup("外观与主题") {
            val themes = AppThemeStyle.entries
            control("配色主题", *themes.map { it.label }.toTypedArray()) { title ->
                Text(title, style = TextItem, color = InkPrimary)
                Spacer(Modifier.height(Space8))
                Row(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(Space8),
                ) {
                    themes.forEach { style ->
                        val (dotA, dotB) = when (style) {
                            AppThemeStyle.ICE_BLUE -> Color(0xFF2563EB) to Color(0xFFE0F2FE)
                            AppThemeStyle.DYNAMIC -> Color(0xFF7C3AED) to Color(0xFF0D9488)
                            AppThemeStyle.WARM_CREAM -> Color(0xFFB85A45) to Color(0xFFFBF4E7)
                        }
                        ThemeSwatchCard(
                            style = style,
                            dotA = dotA,
                            dotB = dotB,
                            selected = state.themeStyle == style,
                            onClick = { state.updateThemeStyle(style) },
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }

            val darkOptions = DarkModeOption.entries
            val darkLabels = darkOptions.map { it.label }
            control("深浅模式", *darkLabels.toTypedArray()) { title ->
                Text(title, style = TextItem, color = InkPrimary)
                Spacer(Modifier.height(Space8))
                LiquidSegmentedBar(
                    items = darkLabels,
                    selectedIndex = darkOptions.indexOf(state.darkModeOption).coerceAtLeast(0),
                    onSelect = { idx -> state.updateDarkMode(darkOptions[idx]) },
                    compact = true,
                )
            }

            control("液态玻璃", "Prismal", "折射") { title ->
                Text(title, style = TextItem, color = InkPrimary)
                Spacer(Modifier.height(Space8))
                // 演示有独立采样源，避免玻璃面板采样自身。
                GlassDemoCard(isDark = ActivePalette.isDark)
            }

            row(
                title = "课表自定义背景图",
                value = if (state.hasWallpaper) "已设置（点击更换）" else "点击从相册选择",
            ) {
                wallpaperPicker.launch(arrayOf("image/*"))
            }

            if (state.hasWallpaper) {
                slider(
                    title = "课程卡片不透明度",
                    value = state.cardOpacityPercent,
                    unit = "%",
                    range = UiPrefs.MIN_CARD_OPACITY_PERCENT..UiPrefs.MAX_CARD_OPACITY_PERCENT,
                    aliases = listOf("背景图", "透明度"),
                    onValueChange = { state.updateCardOpacityPercent(it) },
                )
                action("清除课表背景图", color = ErrorRed) {
                    state.clearWallpaper()
                    Toast.makeText(context, "已清除课表背景图", Toast.LENGTH_SHORT).show()
                }
            }
        })

        add(settingsGroup("教务同步与校外网络") {
            val syncTitle = "一键同步西科大教务"
            val syncValue = "课表 / 成绩 / 考试"
            val syncWarning = "数据已有一段时间未更新，建议重新同步".takeIf { kbStale || gradeStale }
            add(SettingSearchItem<SettingContent>(syncTitle, listOfNotNull(syncValue, kbText, gradeText, syncWarning)) {
                SettingRow(syncTitle, syncValue, onClick = onRequestSyncAll)
                Column(Modifier.fillMaxWidth().padding(start = CardPadding, end = CardPadding, bottom = Space12)) {
                    Text(kbText, style = TextCaption, color = if (kbStale) Coral else InkSecondary)
                    Spacer(Modifier.height(Space2))
                    Text(gradeText, style = TextCaption, color = if (gradeStale) Coral else InkSecondary)
                    if (syncWarning != null) {
                        Spacer(Modifier.height(Space4))
                        Text(syncWarning, style = TextCaption, color = Coral)
                    }
                }
            })
            toggle(
                title = "校外 WebVPN 模式",
                description = "校外无法直连教务系统时开启，经学校 WebVPN 登录",
                checked = state.webVpnEnabled,
                onCheckedChange = { state.updateWebVpnEnabled(it) },
            )
            row(
                title = "WebVPN 入口地址",
                value = state.webVpnUrl.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                aliases = listOf(state.webVpnUrl),
            ) {
                editing = SettingField.WEBVPN_URL
            }
        })

        add(settingsGroup("课表显示") {
            toggle(
                title = "隐藏非本周课程",
                description = "课表只显示当前周要上的课，隐藏灰色非本周格子",
                checked = state.hideInactiveCourses,
                onCheckedChange = { state.updateHideInactiveCourses(it) },
            )
            slider(
                title = "课表行高",
                value = state.gridRowHeightDp,
                unit = " dp",
                range = UiPrefs.MIN_GRID_ROW_HEIGHT_DP..UiPrefs.MAX_GRID_ROW_HEIGHT_DP,
                steps = (UiPrefs.MAX_GRID_ROW_HEIGHT_DP - UiPrefs.MIN_GRID_ROW_HEIGHT_DP) /
                    UiPrefs.GRID_ROW_HEIGHT_STEP_DP - 1,
                description = "调小后一屏能多看几节；调大卡片更宽松",
                aliases = listOf("课程卡片高度"),
                onValueChange = { state.setGridRowHeight(it) },
            )
        })

        add(settingsGroup("学期") {
            row("学期名称", timetable.semesterName) {
                editing = SettingField.SEMESTER_NAME
            }
            row("开学第一周周一", timetable.firstMonday) {
                editing = SettingField.FIRST_MONDAY
            }
            row("学期总周数", "${timetable.totalWeeks} 周") {
                editing = SettingField.TOTAL_WEEKS
            }
        })

        add(settingsGroup("桌面小组件") {
            val title = "立即刷新小组件"
            val value = "课表 / 倒计时 / 学习通 / 取件码"
            val hint = "长按桌面空白处 → 添加小组件 → 找到「西科助手」，支持「西科今日课表」「下节课与考试倒计时」「西科学习通作业」「西科取件码」（自动适配系统深浅色）。"
            add(SettingSearchItem<SettingContent>(title, listOf(value, hint)) {
                SettingRow(title, value) {
                    WidgetRefresher.refreshAll(context.applicationContext)
                    Toast.makeText(context, "已刷新全部桌面小组件", Toast.LENGTH_SHORT).show()
                }
                Text(
                    hint,
                    style = TextCaption,
                    color = InkSecondary,
                    modifier = Modifier.padding(start = CardPadding, end = CardPadding, bottom = Space12),
                )
            })
        })

        add(settingsGroup("提醒与实况") {
            toggle(
                title = "上课前 12 分钟提醒",
                description = "用系统通知提醒课程、时间与地点",
                checked = state.classReminderEnabled,
                onCheckedChange = { next ->
                    when {
                        !next -> state.setClassReminder(false)

                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(
                                context, Manifest.permission.POST_NOTIFICATIONS,
                            ) != PackageManager.PERMISSION_GRANTED ->
                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)

                        else -> state.setClassReminder(true)
                    }
                },
            )
            if (state.classReminderEnabled && !notificationsAllowed) {
                action("系统通知被关掉了，提醒不会出现。点这里去打开", color = ErrorRed) {
                    context.startActivity(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
                    )
                }
            }

            toggle(
                title = "锁屏 / 顶栏实时实况窗",
                description = "上课中、课前 90 分钟与 U净洗衣运行中在锁屏和通知栏实时倒计时",
                checked = state.liveCapsuleEnabled,
                onCheckedChange = { next ->
                    if (next && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(
                            context, Manifest.permission.POST_NOTIFICATIONS,
                        ) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                    state.setLiveCapsule(next)
                },
            )

            toggle(
                title = "上课自动静音 / 震动联动",
                description = "上课前 2 分钟自动切换，连堂课无缝保持，下课自动恢复原铃声",
                checked = state.autoMuteEnabled,
                onCheckedChange = { next ->
                    state.setAutoMute(next)
                    if (next && state.autoMuteSilent && !hasDndPermission) {
                        Toast.makeText(context, "切彻底静音需授权勿扰权限，未授权将自动先用震动模式", Toast.LENGTH_LONG).show()
                    }
                },
            )

            if (state.autoMuteEnabled) {
                val muteOptions = listOf("上课时震动", "彻底静音")
                control("上课静音模式", *muteOptions.toTypedArray()) { title ->
                    Text(title, style = TextItem, color = InkPrimary)
                    Spacer(Modifier.height(Space8))
                    LiquidSegmentedBar(
                        items = muteOptions,
                        selectedIndex = if (state.autoMuteSilent) 1 else 0,
                        onSelect = { idx ->
                            val wantSilent = idx == 1
                            state.setAutoMuteSilentMode(wantSilent)
                            if (wantSilent && !hasDndPermission) {
                                AutoMuteManager.openDndSettings(context)
                            }
                        },
                        compact = true,
                    )
                }
                if (state.autoMuteSilent && !hasDndPermission) {
                    action("切换「彻底静音」需要系统勿扰权限，点此去授权（未授权时自动用震动替代）") {
                        AutoMuteManager.openDndSettings(context)
                    }
                }
            }
        })

        add(settingsGroup("备份与数据迁移") {
            row("导出全部本地备份", "含课表/成绩/学习通/U净/趣智/取件码") {
                val stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                backupExporter.launch("xust-helper-backup-$stamp.json")
            }
            row("从备份文件恢复", "从旧版升级或换机一键迁移数据") {
                backupImporter.launch(arrayOf("application/json", "*/*"))
            }
            // B-2：自动备份。同步/恢复/导入前会自动快照，保留最近 3 份。
            row(
                title = "自动备份",
                value = if (autoSnaps.isEmpty()) "暂无（同步或恢复前会自动生成）"
                else "最近 ${autoSnaps.size} 份 · 最新 ${autoSnaps.first().name.take(13)}",
                editable = autoSnaps.isNotEmpty(),
            ) {
                if (autoSnaps.isEmpty()) return@row
                // 直接用最早一份（最接近"没出错之前"）回滚
                scope.launch {
                    val target = autoSnaps.first()
                    val ok = withContext(Dispatchers.IO) {
                        AutoBackup(context).snapshot("回滚前").let {
                            AutoBackup(context).restore(target)
                        }
                    }
                    ok.onSuccess {
                        state.reloadAllAfterRestore()
                        Toast.makeText(context, "已回滚到 ${target.name.take(13)}", Toast.LENGTH_LONG).show()
                    }.onFailure {
                        Toast.makeText(context, "回滚失败：" + describeError(it), Toast.LENGTH_LONG).show()
                    }
                }
            }
        })

        add(settingsGroup("关于") {
            // I：崩溃日志。只存本机，用户可自行决定是否导出给开发者。
            row(
                title = "崩溃日志",
                value = if (crashLogs.isEmpty()) "暂无记录（应用运行正常）"
                else "最近 ${crashLogs.size} 次 · ${crashLogs.first().name.removeSuffix(".txt")}",
                editable = crashLogs.isNotEmpty(),
            ) {
                if (crashLogs.isEmpty()) return@row
                scope.launch {
                    val text = withContext(Dispatchers.IO) {
                        crashLogs.take(3).joinToString("\n\n---\n\n") { it.readText(Charsets.UTF_8) }
                    }
                    val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "西科助手崩溃日志")
                        putExtra(android.content.Intent.EXTRA_TEXT, text)
                    }
                    runCatching {
                        context.startActivity(
                            android.content.Intent.createChooser(share, "导出崩溃日志"),
                        )
                    }
                }
            }
            row(
                title = "检查软件更新",
                value = if (checkingUpdate) "正在检查…" else "当前 v$currentVersionName",
                editable = !checkingUpdate,
            ) {
                if (checkingUpdate) return@row
                scope.launch {
                    checkingUpdate = true
                    val res = AppUpdater.checkLatestRelease(context)
                    checkingUpdate = false
                    when (res) {
                        is UpdateCheckResult.UpdateAvailable -> onUpdateAvailable(res.info)
                        is UpdateCheckResult.UpToDate -> {
                            val msg = if (res.note.isNotBlank()) {
                                "${res.note}（当前 v${res.currentVersionName}）"
                            } else {
                                "当前已是最新版本 (v${res.currentVersionName})"
                            }
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                        is UpdateCheckResult.Error -> {
                            Toast.makeText(context, "检查失败：${res.message}", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            row(
                title = "GitHub 发布页",
                value = "${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO}",
            ) {
                runCatching {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse(AppUpdater.RELEASES_PAGE_URL))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            }
            row("适配院校", "西安科技大学（正方新教务）")
            row("隐私说明", "不存教务密码，数据仅存本机")
            row("编辑作息时间", "去「课表」页点左侧时间栏")
            row("开源致谢 (MIT)", "timetable · linyu · ujing · xxt · parcel")
        })
    }

    val queryTerms = remember(settingQuery) { settingQueryTerms(settingQuery) }
    val searching = queryTerms.isNotEmpty()
    val visibleGroups = filterSettings(groups, queryTerms)
    val browseScroll = rememberScrollState()
    val searchScroll = rememberScrollState()
    val focusManager = LocalFocusManager.current
    LaunchedEffect(queryTerms) {
        if (searching) searchScroll.scrollTo(0)
    }

    // 搜索栏是滚动采样层的兄弟节点，不采样自身。
    val searchBackdrop = rememberGlassBackdrop()
    Box(
        Modifier.fillMaxSize().imePadding().semantics { isTraversalGroup = true },
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .background(Canvas)
                .prismalBackdrop(searchBackdrop)
                .verticalScroll(if (searching) searchScroll else browseScroll),
        ) {
            Spacer(Modifier.height(TouchTargetMin + Space16)) // 搜索栏高度及上下留白
            Text(
                text = "设置",
                style = TextPageTitle,
                color = InkPrimary,
                modifier = Modifier.padding(start = PagePaddingH, top = Space12, bottom = Space2)
                    .semantics { heading() },
            )
            if (searching && visibleGroups.isEmpty()) {
                SettingsSearchEmpty {
                    settingQuery = ""
                    focusManager.clearFocus()
                }
            } else {
                visibleGroups.forEach { group ->
                    key(group.title) {
                        SettingGroup(group.title) {
                            group.items.forEachIndexed { index, item ->
                                key(item.title) {
                                    item.content()
                                    if (index != group.items.lastIndex) SettingDivider()
                                }
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(LocalBottomBarClearance.current + Space16))
        }
        GlassSearchBar(
            backdrop = searchBackdrop,
            query = settingQuery,
            onQueryChange = { settingQuery = it },
            isDark = ActivePalette.isDark,
            modifier = Modifier.fillMaxWidth().padding(horizontal = Space16, vertical = Space8)
                .semantics {
                    isTraversalGroup = true
                    traversalIndex = -1f
                },
        )
    }

    when (editing) {
        null -> Unit

        SettingField.SEMESTER_NAME -> InputDialog(
            title = "学期名称",
            initial = timetable.semesterName,
            hint = "例如 2026-2027 第1学期",
            validate = { if (it.isBlank()) "学期名称不能为空" else null },
            onDismiss = { editing = null },
            onSave = { state.setSemesterName(it.trim()); editing = null },
        )

        SettingField.FIRST_MONDAY -> InputDialog(
            title = "开学第一周周一",
            initial = timetable.firstMonday,
            hint = "写成 yyyy-MM-dd，例如 2026-08-31",
            validate = { raw ->
                if (runCatching { LocalDate.parse(raw.trim()) }.isSuccess) null
                else "要写成 yyyy-MM-dd，例如 2026-08-31"
            },
            onDismiss = { editing = null },
            onSave = { state.setFirstMonday(it.trim()); editing = null },
        )

        SettingField.TOTAL_WEEKS -> InputDialog(
            title = "学期总周数",
            initial = timetable.totalWeeks.toString(),
            hint = "课表页只能翻到第 1 到第 N 周",
            validate = { raw ->
                val weeks = raw.trim().toIntOrNull()
                when {
                    weeks == null -> "总周数要填数字"
                    weeks < 1 || weeks > 30 -> "总周数要在 1 到 30 之间"
                    else -> null
                }
            },
            onDismiss = { editing = null },
            onSave = { raw ->
                raw.trim().toIntOrNull()?.let(state::setTotalWeeks)
                editing = null
            },
        )

        SettingField.WEBVPN_URL -> InputDialog(
            title = "WebVPN 入口地址",
            initial = state.webVpnUrl,
            hint = "以 http:// 或 https:// 开头，默认 ${UiPrefs.DEFAULT_WEBVPN_URL}",
            validate = { raw ->
                val t = raw.trim()
                when {
                    t.isBlank() -> null
                    t.startsWith("http://") || t.startsWith("https://") -> null
                    else -> "地址需以 http:// 或 https:// 开头"
                }
            },
            onDismiss = { editing = null },
            onSave = { raw ->
                state.updateWebVpnUrl(raw.trim())
                editing = null
            },
        )
    }
}

@Composable
private fun ThemeSwatchCard(
    style: AppThemeStyle,
    dotA: Color,
    dotB: Color,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val bg by animateColorAsState(if (selected) NextCourseFill else SurfaceMuted, tween(180), label = "swatch_bg")
    val border by animateColorAsState(if (selected) SemanticBlue else DividerLine, tween(180), label = "swatch_bd")
    Column(
        modifier = modifier
            .bouncyClick(pressedScale = 0.94f, onClick = onClick)
            .semantics {
                role = Role.RadioButton
                this.selected = selected
            }
            .heightIn(min = TouchTargetMin)
            .clip(RoundedCornerShape(14.dp))
            .background(bg)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = border,
                shape = RoundedCornerShape(14.dp),
            )
            .padding(horizontal = 8.dp, vertical = 10.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Box(Modifier.size(14.dp).clip(CircleShape).background(dotA))
            Box(
                Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(dotB)
                    .border(0.5.dp, DividerLine, CircleShape)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = style.label,
            style = TextCaption.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) SemanticBlue else InkPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/** 液态玻璃引擎开关的 SharedPreferences 键（与 AppRoot 共用） */
const val KEY_GLASS_GL = "glass_gl_refraction"

private enum class SettingField { SEMESTER_NAME, FIRST_MONDAY, TOTAL_WEEKS, WEBVPN_URL }

private typealias SettingContent = @Composable () -> Unit

private fun settingsGroup(
    title: String,
    content: MutableList<SettingSearchItem<SettingContent>>.() -> Unit,
): SettingSearchGroup<SettingContent> = SettingSearchGroup(title, buildList(builderAction = content))

private fun MutableList<SettingSearchItem<SettingContent>>.row(
    title: String,
    value: String,
    editable: Boolean = true,
    aliases: List<String> = emptyList(),
    onClick: (() -> Unit)? = null,
) {
    add(SettingSearchItem<SettingContent>(title, listOf(value) + aliases) {
        SettingRow(title, value, onClick = onClick.takeIf { editable })
    })
}

private fun MutableList<SettingSearchItem<SettingContent>>.control(
    title: String,
    vararg terms: String,
    content: @Composable (String) -> Unit,
) {
    add(SettingSearchItem<SettingContent>(title, terms.toList()) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CardPadding, vertical = Space12)) {
            content(title)
        }
    })
}

private fun MutableList<SettingSearchItem<SettingContent>>.toggle(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    add(SettingSearchItem<SettingContent>(title, listOf(description)) {
        Row(
            modifier = Modifier.fillMaxWidth()
                .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
                .heightIn(min = TouchTargetMin)
                .padding(horizontal = CardPadding, vertical = Space8),
            horizontalArrangement = Arrangement.spacedBy(Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space2)) {
                Text(title, style = TextItem, color = InkPrimary)
                Text(description, style = TextCaption, color = InkSecondary)
            }
            Switch(checked = checked, onCheckedChange = null)
        }
    })
}

private fun MutableList<SettingSearchItem<SettingContent>>.slider(
    title: String,
    value: Int,
    unit: String,
    range: IntRange,
    steps: Int = 0,
    description: String? = null,
    aliases: List<String> = emptyList(),
    onValueChange: (Int) -> Unit,
) {
    val formattedValue = "$value$unit"
    add(SettingSearchItem<SettingContent>(title, listOfNotNull(formattedValue, description) + aliases) {
        Column(Modifier.fillMaxWidth().padding(horizontal = CardPadding, vertical = Space8)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, modifier = Modifier.weight(1f), style = TextItem, color = InkPrimary)
                Spacer(Modifier.width(Space8))
                Text(formattedValue, style = TextBodySmall, color = SemanticBlue)
            }
            Slider(
                value = value.toFloat(),
                onValueChange = { onValueChange(it.roundToInt()) },
                modifier = Modifier.semantics { contentDescription = title },
                valueRange = range.first.toFloat()..range.last.toFloat(),
                steps = steps,
                colors = SliderDefaults.colors(
                    thumbColor = SemanticBlue,
                    activeTrackColor = SemanticBlue,
                    inactiveTrackColor = DividerLine,
                ),
            )
            if (description != null) Text(description, style = TextCaption, color = InkSecondary)
        }
    })
}

private fun MutableList<SettingSearchItem<SettingContent>>.action(
    title: String,
    color: Color? = null,
    onClick: () -> Unit,
) {
    add(SettingSearchItem<SettingContent>(title, emptyList()) {
        TextButton(
            onClick = onClick,
            modifier = Modifier.padding(horizontal = Space4).heightIn(min = TouchTargetMin),
            contentPadding = PaddingValues(horizontal = Space12, vertical = Space8),
        ) {
            Text(title, style = TextCaption.copy(fontWeight = FontWeight.SemiBold), color = color ?: SemanticBlue)
        }
    })
}

@Composable
private fun SettingsSearchEmpty(onClear: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = PagePaddingH, vertical = Space32),
        verticalArrangement = Arrangement.spacedBy(Space8),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            "没有找到相关设置",
            style = TextTitle,
            color = InkPrimary,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
        Text(
            "试试“主题”“提醒”或“备份”，也可清除搜索后重新浏览。",
            style = TextBodySmall,
            color = InkSecondary,
            textAlign = TextAlign.Center,
        )
        TextButton(onClick = onClear, modifier = Modifier.heightIn(min = TouchTargetMin)) {
            Text("清除搜索", style = TextItem, color = SemanticBlue)
        }
    }
}

@Composable
private fun SettingGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Space16)) {
        Row(
            modifier = Modifier.padding(start = Space4, top = Space16, bottom = Space8),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(width = Space4, height = Space12)
                    .clip(RoundedCornerShape(Space2))
                    .background(DividerLine)
            )
            Spacer(Modifier.width(Space8))
            Text(
                title,
                style = TextBodySmall.copy(fontWeight = FontWeight.SemiBold),
                color = InkSecondary,
                modifier = Modifier.semantics { heading() },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .shadow(
                    ElevationCard,
                    RoundedCornerShape(RadiusCard),
                    ambientColor = ShadowSoft,
                    spotColor = ShadowSoft,
                )
                .clip(RoundedCornerShape(RadiusCard))
                .background(Surface),
            content = content,
        )
    }
}

@Composable
private fun SettingRow(
    label: String,
    value: String,
    onClick: (() -> Unit)? = null,
) {
    val behavior = if (onClick == null) Modifier else Modifier
        .bouncyClick(pressedScale = 0.985f, haptic = false, onClick = onClick)
        .semantics { role = Role.Button }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .then(behavior)
            .heightIn(min = TouchTargetMin)
            .padding(horizontal = CardPadding, vertical = Space12),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = TextItem, color = InkPrimary)
        Spacer(Modifier.width(Space8))
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = value,
                modifier = Modifier.weight(1f, fill = false),
                style = TextBodySmall,
                color = if (onClick != null) SemanticBlue else InkSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onClick != null) {
                Text("  ›", style = TextItem, color = InkSecondary)
            }
        }
    }
}

@Composable
private fun SettingDivider() {
    HorizontalDivider(color = RowLine, thickness = 1.dp, modifier = Modifier.padding(start = CardPadding))
}

@Composable
private fun InputDialog(
    title: String,
    initial: String,
    hint: String,
    validate: (String) -> String?,
    onDismiss: () -> Unit,
    onSave: (String) -> Unit,
) {
    var value by remember(initial) { mutableStateOf(initial) }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        shape = RoundedCornerShape(RadiusPanel),
        onDismissRequest = onDismiss,
        title = { Text(title, style = TextTitle) },
        text = {
            Column {
                OutlinedTextField(
                    value = value,
                    onValueChange = { value = it },
                    singleLine = true,
                    textStyle = TextBodySmall,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = SemanticBlue,
                        unfocusedBorderColor = DividerLine,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(hint, style = TextCaption, color = InkTertiary, modifier = Modifier.padding(top = 6.dp))
                if (error != null) {
                    Text(error!!, style = TextCaption, color = ErrorRed)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val problem = validate(value)
                if (problem == null) onSave(value) else error = problem
            }) {
                Text("保存", style = TextItem, color = SemanticBlue)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", style = TextBodySmall, color = InkTertiary) }
        },
    )
}
